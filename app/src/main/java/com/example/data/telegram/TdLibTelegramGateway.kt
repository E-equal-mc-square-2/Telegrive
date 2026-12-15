package com.example.data.telegram

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.TelegriveConstants
import com.example.domain.model.TelegramAuthStep
import com.example.domain.model.TelegramUser
import com.example.domain.telegram.RemoteChannelSnapshot
import com.example.domain.telegram.RemoteFileRecord
import com.example.domain.telegram.TelegramGateway
import com.example.domain.telegram.TelegramRateLimitException
import com.example.domain.telegram.TelegramSessionExpiredException
import com.example.domain.telegram.TelegramUploadResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Genuine Telegram MTProto integration backed by TDLib (libtdjson.so via io.github.tdlib-android).
 * No Bot API is used. Customer credentials remain strictly inside TDLib's encrypted local directory.
 */
class TdLibTelegramGateway(private val context: Context) : TelegramGateway {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _authStep = MutableStateFlow<TelegramAuthStep>(TelegramAuthStep.Initializing)
    override val authStep: StateFlow<TelegramAuthStep> = _authStep.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    override val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val incomingMetadata = MutableSharedFlow<RemoteMetadataEnvelope>(extraBufferCapacity = 32)
    private val fileProgressListeners = ConcurrentHashMap<Int, (TdApi.File) -> Unit>()
    private val pendingSendCompletions = ConcurrentHashMap<Long, CompletableDeferred<TdApi.Message>>()

    @Volatile
    private var client: Client? = null

    @Volatile
    private var lastPhoneNumber: String = ""

    @Volatile
    private var currentUser: TelegramUser? = null

    private fun configuredApiId(): Int = BuildConfig.TELEGRAM_API_ID.trim().toIntOrNull() ?: 0
    private fun configuredApiHash(): String = BuildConfig.TELEGRAM_API_HASH.trim()

    override fun start() {
        val apiId = configuredApiId()
        val apiHash = configuredApiHash()
        if (apiId <= 0 || apiHash.isBlank() || apiHash == "MY_TELEGRAM_API_HASH") {
            _authStep.value = TelegramAuthStep.ConfigurationRequired(
                "Telegram MTProto requires TELEGRAM_API_ID and TELEGRAM_API_HASH from my.telegram.org. " +
                    "Configure them in the AI Studio Secrets panel and rebuild to sign in with your Telegram account."
            )
            return
        }

        if (client != null) return

        try {
            Client.execute(TdApi.SetLogVerbosityLevel(0))
            client = Client.create(
                { update -> handleUpdate(update) },
                { exception ->
                    _authStep.value = TelegramAuthStep.Error(
                        exception?.localizedMessage ?: "TDLib runtime error",
                        _authStep.value
                    )
                },
                null
            )
        } catch (t: Throwable) {
            _authStep.value = TelegramAuthStep.Error(
                "Unable to initialize native TDLib MTProto client: ${t.localizedMessage}",
                null
            )
        }
    }

    private fun handleUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> handleAuthState(obj.authorizationState)
            is TdApi.UpdateConnectionState -> {
                _isConnected.value = obj.state is TdApi.ConnectionStateReady
            }
            is TdApi.UpdateFile -> {
                fileProgressListeners[obj.file.id]?.invoke(obj.file)
            }
            is TdApi.UpdateMessageSendSucceeded -> {
                pendingSendCompletions.remove(obj.oldMessageId)?.complete(obj.message)
            }
            is TdApi.UpdateMessageSendFailed -> {
                pendingSendCompletions.remove(obj.oldMessageId)?.completeExceptionally(
                    mapTdError(obj.error)
                )
            }
            is TdApi.UpdateNewMessage -> {
                val text = (obj.message.content as? TdApi.MessageText)?.text?.text
                if (text != null && text.startsWith(TelegriveConstants.METADATA_MESSAGE_PREFIX)) {
                    val raw = text.removePrefix(TelegriveConstants.METADATA_MESSAGE_PREFIX)
                    runCatching { json.decodeFromString<RemoteMetadataEnvelope>(raw) }
                        .getOrNull()
                        ?.let { incomingMetadata.tryEmit(it) }
                }
            }
        }
    }

    private fun handleAuthState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> sendTdlibParameters()
            is TdApi.AuthorizationStateWaitPhoneNumber -> _authStep.value = TelegramAuthStep.WaitPhoneOrQr
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> {
                _authStep.value = TelegramAuthStep.WaitQrCode(state.link)
            }
            is TdApi.AuthorizationStateWaitCode -> {
                val length = (state.codeInfo.type as? TdApi.AuthenticationCodeTypeTelegramMessage)?.length
                    ?: (state.codeInfo.type as? TdApi.AuthenticationCodeTypeSms)?.length
                    ?: 5
                val hint = when (state.codeInfo.type) {
                    is TdApi.AuthenticationCodeTypeTelegramMessage -> "Sent to your active Telegram app"
                    is TdApi.AuthenticationCodeTypeSms -> "Sent via SMS"
                    is TdApi.AuthenticationCodeTypeCall -> "Incoming verification call"
                    else -> "Check Telegram for your login code"
                }
                _authStep.value = TelegramAuthStep.WaitCode(
                    phoneNumber = state.codeInfo.phoneNumber.ifBlank { lastPhoneNumber },
                    codeLength = length,
                    deliveryHint = hint
                )
            }
            is TdApi.AuthorizationStateWaitEmailAddress -> {
                _authStep.value = TelegramAuthStep.WaitEmailAddress(
                    hint = "Telegram requires email verification for this login."
                )
            }
            is TdApi.AuthorizationStateWaitEmailCode -> {
                _authStep.value = TelegramAuthStep.WaitEmailCode(
                    emailPattern = state.codeInfo.emailAddressPattern,
                    codeLength = state.codeInfo.length
                )
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                _authStep.value = TelegramAuthStep.WaitPassword(
                    passwordHint = state.passwordHint,
                    hasRecoveryEmail = state.hasRecoveryEmailAddress
                )
            }
            is TdApi.AuthorizationStateReady -> {
                scope.launch {
                    val userRes = getCurrentUser()
                    userRes.onSuccess { user ->
                        currentUser = user
                        _authStep.value = TelegramAuthStep.Ready(user)
                    }.onFailure { err ->
                        _authStep.value = TelegramAuthStep.Error(
                            err.localizedMessage ?: "Failed to load Telegram profile",
                            TelegramAuthStep.WaitPhoneOrQr
                        )
                    }
                }
            }
            is TdApi.AuthorizationStateLoggingOut -> {
                _authStep.value = TelegramAuthStep.Initializing
            }
            is TdApi.AuthorizationStateClosed -> {
                client = null
                currentUser = null
                _isConnected.value = false
                start()
            }
        }
    }

    private fun sendTdlibParameters() {
        val dbDir = File(context.filesDir, "tdlib_db").apply { mkdirs() }
        val filesDir = File(context.filesDir, "tdlib_files").apply { mkdirs() }
        val params = TdApi.SetTdlibParameters(
            false,
            dbDir.absolutePath,
            filesDir.absolutePath,
            ByteArray(0),
            true,
            true,
            true,
            false,
            configuredApiId(),
            configuredApiHash(),
            "en",
            Build.MODEL ?: "Android",
            Build.VERSION.RELEASE ?: "14",
            BuildConfig.VERSION_NAME
        )
        scope.launch {
            sendAsync(params).onFailure { err ->
                _authStep.value = TelegramAuthStep.Error(
                    "TDLib initialization failed: ${err.localizedMessage}",
                    null
                )
            }
        }
    }

    override suspend fun submitPhoneNumber(phoneNumber: String): Result<Unit> {
        lastPhoneNumber = phoneNumber.trim()
        val settings = TdApi.PhoneNumberAuthenticationSettings(
            false,
            false,
            false,
            false,
            false,
            null,
            emptyArray()
        )
        return sendAsync(TdApi.SetAuthenticationPhoneNumber(lastPhoneNumber, settings)).map { }
    }

    override suspend fun requestQrCodeLogin(): Result<Unit> {
        return sendAsync(TdApi.RequestQrCodeAuthentication(LongArray(0))).map { }
    }

    override suspend fun submitVerificationCode(code: String): Result<Unit> {
        return sendAsync(TdApi.CheckAuthenticationCode(code.trim())).map { }
    }

    override suspend fun submitEmailAddress(email: String): Result<Unit> {
        return sendAsync(TdApi.SetAuthenticationEmailAddress(email.trim())).map { }
    }

    override suspend fun submitEmailCode(code: String): Result<Unit> {
        return sendAsync(
            TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(code.trim()))
        ).map { }
    }

    override suspend fun submitPassword(password: String): Result<Unit> {
        return sendAsync(TdApi.CheckAuthenticationPassword(password)).map { }
    }

    override suspend fun resendCode(): Result<Unit> {
        return sendAsync(TdApi.ResendAuthenticationCode(TdApi.ResendCodeReasonUserRequest())).map { }
    }

    override suspend fun logout(): Result<Unit> {
        return sendAsync(TdApi.LogOut()).map { }
    }

    override suspend fun getCurrentUser(): Result<TelegramUser> {
        return sendAsync(TdApi.GetMe()).mapCatching { obj ->
            val u = obj as? TdApi.User ?: error("Unexpected GetMe response")
            val username = u.usernames?.editableUsername?.takeIf { it.isNotBlank() }
            TelegramUser(
                userId = u.id,
                firstName = u.firstName,
                lastName = u.lastName,
                username = username,
                phoneNumber = u.phoneNumber.takeIf { it.isNotBlank() }
            )
        }
    }

    override suspend fun findExistingStorageChannel(preferredChannelId: Long): Result<Long?> {
        return runCatching {
            var foundId: Long? = null
            if (preferredChannelId != 0L) {
                val chatObj = sendAsync(TdApi.GetChat(preferredChannelId)).getOrNull() as? TdApi.Chat
                if (chatObj != null && chatObj.type is TdApi.ChatTypeSupergroup) {
                    foundId = chatObj.id
                }
            }
            if (foundId == null) {
                val chatsObj = sendAsync(TdApi.GetChats(TdApi.ChatListMain(), 100)).getOrThrow() as TdApi.Chats
                for (chatId in chatsObj.chatIds) {
                    val chat = sendAsync(TdApi.GetChat(chatId)).getOrNull() as? TdApi.Chat ?: continue
                    val supergroupType = chat.type as? TdApi.ChatTypeSupergroup ?: continue
                    if (!supergroupType.isChannel) continue
                    if (chat.title == TelegriveConstants.STORAGE_CHANNEL_TITLE) {
                        foundId = chat.id
                        break
                    }
                    val fullInfo = sendAsync(TdApi.GetSupergroupFullInfo(supergroupType.supergroupId))
                        .getOrNull() as? TdApi.SupergroupFullInfo
                    if (fullInfo?.description?.contains(TelegriveConstants.STORAGE_CHANNEL_TAG) == true) {
                        foundId = chat.id
                        break
                    }
                }
            }
            if (foundId != null) {
                runCatching { sendAsync(TdApi.AddChatToList(foundId, TdApi.ChatListArchive())) }
            }
            foundId
        }
    }

    override suspend fun createStorageChannel(): Result<Long> {
        val description = "Private Telegrive Cloud Storage Channel ${TelegriveConstants.STORAGE_CHANNEL_TAG}. Do not delete."
        return sendAsync(
            TdApi.CreateNewSupergroupChat(
                TelegriveConstants.STORAGE_CHANNEL_TITLE,
                false,
                true,
                description,
                null,
                0,
                false
            )
        ).mapCatching { obj ->
            val chatId = (obj as? TdApi.Chat)?.id ?: error("Channel creation did not return Chat")
            runCatching { sendAsync(TdApi.AddChatToList(chatId, TdApi.ChatListArchive())) }
            chatId
        }
    }

    override suspend fun uploadFile(
        channelId: Long,
        localFile: File,
        fileName: String,
        captionMetadata: String,
        onProgress: (Int) -> Unit
    ): Result<TelegramUploadResult> {
        return runCatching {
            val content = TdApi.InputMessageDocument(
                TdApi.InputDocument(TdApi.InputFileLocal(localFile.absolutePath), null, false),
                TdApi.FormattedText(captionMetadata, emptyArray())
            )
            val sentMsg = sendAsync(
                TdApi.SendMessage(channelId, null, null, null, null, content)
            ).getOrThrow() as TdApi.Message

            val initialDoc = (sentMsg.content as? TdApi.MessageDocument)?.document?.document
            val trackedFileId = initialDoc?.id ?: 0
            if (trackedFileId != 0) {
                fileProgressListeners[trackedFileId] = { file ->
                    val total = file.expectedSize.coerceAtLeast(1L)
                    val pct = ((file.remote.uploadedSize * 100L) / total).toInt().coerceIn(0, 99)
                    onProgress(pct)
                }
            }

            val completion = CompletableDeferred<TdApi.Message>()
            pendingSendCompletions[sentMsg.id] = completion
            try {
                val finalMessage = withTimeout(30 * 60 * 1000L) {
                    completion.await()
                }
                onProgress(100)
                val finalDoc = (finalMessage.content as? TdApi.MessageDocument)?.document?.document
                TelegramUploadResult(
                    telegramMessageId = finalMessage.id,
                    telegramFileId = finalDoc?.id ?: trackedFileId,
                    telegramRemoteFileId = finalDoc?.remote?.id ?: ""
                )
            } finally {
                if (trackedFileId != 0) fileProgressListeners.remove(trackedFileId)
                pendingSendCompletions.remove(sentMsg.id)
            }
        }
    }

    override suspend fun sendMetadataEnvelope(channelId: Long, envelopeJson: String): Result<Long> {
        val text = "${TelegriveConstants.METADATA_MESSAGE_PREFIX}$envelopeJson"
        val content = TdApi.InputMessageText(TdApi.FormattedText(text, emptyArray()), null, true)
        return sendAsync(
            TdApi.SendMessage(channelId, null, null, null, null, content)
        ).mapCatching { obj ->
            (obj as TdApi.Message).id
        }
    }

    override suspend fun downloadFile(
        telegramFileId: Int?,
        telegramRemoteFileId: String?,
        destinationFile: File,
        onProgress: (Int) -> Unit
    ): Result<File> {
        return runCatching {
            val resolvedFile = when {
                telegramFileId != null && telegramFileId > 0 -> {
                    sendAsync(TdApi.GetFile(telegramFileId)).getOrNull() as? TdApi.File
                }
                !telegramRemoteFileId.isNullOrBlank() -> {
                    sendAsync(TdApi.GetRemoteFile(telegramRemoteFileId, null)).getOrNull() as? TdApi.File
                }
                else -> null
            } ?: error("Missing Telegram file reference")

            if (resolvedFile.local.isDownloadingCompleted && resolvedFile.local.path.isNotBlank()) {
                val src = File(resolvedFile.local.path)
                if (src.exists()) {
                    destinationFile.parentFile?.mkdirs()
                    src.copyTo(destinationFile, overwrite = true)
                    onProgress(100)
                    return@runCatching destinationFile
                }
            }

            val doneDeferred = CompletableDeferred<String>()
            fileProgressListeners[resolvedFile.id] = { file ->
                val total = file.size.coerceAtLeast(1L)
                val pct = ((file.local.downloadedSize * 100L) / total).toInt().coerceIn(0, 99)
                onProgress(pct)
                if (file.local.isDownloadingCompleted && file.local.path.isNotBlank()) {
                    doneDeferred.complete(file.local.path)
                }
            }

            try {
                sendAsync(TdApi.DownloadFile(resolvedFile.id, 16, 0, 0, false)).getOrThrow()
                val localPath = withTimeout(30 * 60 * 1000L) { doneDeferred.await() }
                val src = File(localPath)
                destinationFile.parentFile?.mkdirs()
                src.copyTo(destinationFile, overwrite = true)
                onProgress(100)
                destinationFile
            } finally {
                fileProgressListeners.remove(resolvedFile.id)
            }
        }
    }

    override suspend fun fetchChannelHistory(channelId: Long): Result<RemoteChannelSnapshot> {
        return runCatching {
            val chat = sendAsync(TdApi.GetChat(channelId)).getOrThrow() as TdApi.Chat
            val files = mutableListOf<RemoteFileRecord>()
            val envelopes = mutableListOf<RemoteMetadataEnvelope>()

            var fromMessageId = 0L
            var pages = 0
            while (pages < 50) {
                val history = sendAsync(
                    TdApi.GetChatHistory(channelId, fromMessageId, 0, 100, false)
                ).getOrThrow() as TdApi.Messages
                if (history.messages.isEmpty()) break

                for (msg in history.messages) {
                    when (val content = msg.content) {
                        is TdApi.MessageText -> {
                            val text = content.text.text
                            if (text.startsWith(TelegriveConstants.METADATA_MESSAGE_PREFIX)) {
                                val raw = text.removePrefix(TelegriveConstants.METADATA_MESSAGE_PREFIX)
                                runCatching { json.decodeFromString<RemoteMetadataEnvelope>(raw) }
                                    .getOrNull()
                                    ?.let { envelopes.add(it) }
                            }
                        }
                        is TdApi.MessageDocument -> {
                            val doc = content.document
                            val caption = content.caption.text
                            val envelope = if (caption.startsWith(TelegriveConstants.METADATA_MESSAGE_PREFIX)) {
                                runCatching {
                                    json.decodeFromString<RemoteMetadataEnvelope>(
                                        caption.removePrefix(TelegriveConstants.METADATA_MESSAGE_PREFIX)
                                    )
                                }.getOrNull()
                            } else null

                            files.add(
                                RemoteFileRecord(
                                    telegramMessageId = msg.id,
                                    telegramFileId = doc.document.id,
                                    telegramRemoteFileId = doc.document.remote.id,
                                    fileName = envelope?.name ?: doc.fileName,
                                    mimeType = envelope?.mimeType ?: doc.mimeType,
                                    sizeBytes = envelope?.sizeBytes ?: doc.document.size,
                                    createdAtMs = (msg.date.toLong()) * 1000L,
                                    captionEnvelope = envelope
                                )
                            )
                        }
                        else -> Unit
                    }
                }

                fromMessageId = history.messages.last().id
                pages++
            }

            RemoteChannelSnapshot(
                channelId = channelId,
                title = chat.title,
                files = files,
                metadataEnvelopes = envelopes.sortedBy { it.timestampMs }
            )
        }
    }

    override suspend fun deleteMessagesPermanently(channelId: Long, messageIds: List<Long>): Result<Unit> {
        if (messageIds.isEmpty()) return Result.success(Unit)
        return sendAsync(TdApi.DeleteMessages(channelId, messageIds.toLongArray(), true)).map { }
    }

    override fun observeIncomingMetadataUpdates(): Flow<RemoteMetadataEnvelope> = incomingMetadata.asSharedFlow()

    private suspend fun sendAsync(function: TdApi.Function<*>): Result<TdApi.Object> {
        val activeClient = client ?: return Result.failure(IllegalStateException("Telegram client not initialized"))
        return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            activeClient.send(function) { result ->
                if (!cont.isActive) return@send
                if (result is TdApi.Error) {
                    cont.resume(Result.failure(mapTdError(result)))
                } else {
                    cont.resume(Result.success(result))
                }
            }
        }
    }

    private fun mapTdError(error: TdApi.Error): Exception {
        val msg = error.message
        if (error.code == 429 || msg.contains("FLOOD_WAIT", ignoreCase = true) || msg.contains("Too Many Requests", ignoreCase = true)) {
            val seconds = Regex("\\d+").find(msg)?.value?.toIntOrNull() ?: 30
            return TelegramRateLimitException(seconds, "Telegram rate limit reached. Retry after ${seconds}s.")
        }
        if (error.code == 401 || msg.contains("AUTH_KEY", ignoreCase = true) || msg.contains("SESSION", ignoreCase = true)) {
            return TelegramSessionExpiredException("Telegram session expired or revoked ($msg). Please sign in again.")
        }
        return Exception("Telegram error (${error.code}): $msg")
    }
}
