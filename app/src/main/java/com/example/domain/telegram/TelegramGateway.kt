package com.example.domain.telegram

import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.TelegramAppUpdateEnvelope
import com.example.domain.model.TelegramAuthStep
import com.example.domain.model.TelegramUser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

data class TelegramUploadResult(
    val telegramMessageId: Long,
    val telegramFileId: Int,
    val telegramRemoteFileId: String
)

data class RemoteChannelSnapshot(
    val channelId: Long,
    val title: String,
    val files: List<RemoteFileRecord>,
    val metadataEnvelopes: List<RemoteMetadataEnvelope>
)

data class RemoteFileRecord(
    val telegramMessageId: Long,
    val telegramFileId: Int,
    val telegramRemoteFileId: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val captionEnvelope: RemoteMetadataEnvelope?,
    val telegramThumbFileId: Int? = null,
    val telegramThumbRemoteFileId: String? = null
)

data class TelegramChannelOption(
    val channelId: Long,
    val title: String,
    val isUpdateChannel: Boolean
)

data class TelegramChannelAppUpdate(
    val channelId: Long,
    val messageId: Long,
    val telegramFileId: Int,
    val telegramRemoteFileId: String,
    val fileName: String,
    val envelope: TelegramAppUpdateEnvelope
)

class TelegramRateLimitException(val retryAfterSeconds: Int, message: String) : Exception(message)
class TelegramSessionExpiredException(message: String) : Exception(message)

interface TelegramGateway {
    val authStep: StateFlow<TelegramAuthStep>
    val isConnected: StateFlow<Boolean>

    fun start()
    suspend fun submitPhoneNumber(phoneNumber: String): Result<Unit>
    suspend fun requestQrCodeLogin(): Result<Unit>
    suspend fun submitVerificationCode(code: String): Result<Unit>
    suspend fun submitEmailAddress(email: String): Result<Unit>
    suspend fun submitEmailCode(code: String): Result<Unit>
    suspend fun submitPassword(password: String): Result<Unit>
    suspend fun resendCode(): Result<Unit>
    suspend fun logout(): Result<Unit>

    suspend fun getCurrentUser(): Result<TelegramUser>
    suspend fun findExistingStorageChannel(preferredChannelId: Long = 0L): Result<Long?>
    suspend fun createStorageChannel(): Result<Long>

    suspend fun uploadFile(
        channelId: Long,
        localFile: File,
        fileName: String,
        captionMetadata: String,
        onProgress: (Int) -> Unit,
        thumbnailFile: File? = null
    ): Result<TelegramUploadResult>

    suspend fun sendMetadataEnvelope(
        channelId: Long,
        envelopeJson: String
    ): Result<Long>

    suspend fun editFileMetadataCaption(
        channelId: Long,
        messageId: Long,
        captionMetadata: String
    ): Result<Unit>

    suspend fun findAllMessageIdsForFile(
        channelId: Long,
        fileId: String
    ): Result<List<Long>>

    suspend fun downloadFile(
        telegramFileId: Int?,
        telegramRemoteFileId: String?,
        destinationFile: File,
        onProgress: (Int) -> Unit
    ): Result<File>

    suspend fun fetchChannelHistory(channelId: Long): Result<RemoteChannelSnapshot>

    suspend fun deleteMessagesPermanently(channelId: Long, messageIds: List<Long>): Result<Unit>

    suspend fun listAvailableChannels(): Result<List<TelegramChannelOption>>
    suspend fun findAppUpdateChannel(preferredChannelId: Long = 0L): Result<Long?>
    suspend fun createAppUpdateChannel(): Result<Long>
    suspend fun publishAppUpdateToChannel(
        channelId: Long,
        apkFile: File,
        envelope: TelegramAppUpdateEnvelope,
        onProgress: (Int) -> Unit
    ): Result<Long>
    suspend fun fetchChannelAppUpdates(channelId: Long): Result<List<TelegramChannelAppUpdate>>

    fun observeIncomingMetadataUpdates(): Flow<RemoteMetadataEnvelope>
}
