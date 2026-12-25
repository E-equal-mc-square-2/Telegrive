package com.example.data.charlotte

import com.example.domain.model.TelegriveConstants
import com.example.security.SecureVaultStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

interface CharlotteCommandExecutor {
    suspend fun executeReadOnly(request: CharlotteDirectRequest): CharlotteDirectResult
    suspend fun executeApproved(request: CharlotteDirectRequest): CharlotteDirectResult
}

/**
 * Owner-only Charlotte Direct Management controller.
 * - Uses Kiloo's existing paired-device channel (NO MCP, NO Cloudflare Worker, NO public endpoint).
 * - Strictly bound to TelegriveConstants.OWNER_TELEGRAM_USER_ID and the paired device ID/token.
 * - Reports honestly when offline and queues requests instead of pretending they ran.
 * - Instant kill switch clears pairing/pending queue immediately.
 */
class CharlotteDirectManager(
    private val vaultStorage: SecureVaultStorage
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _isEnabled = MutableStateFlow(vaultStorage.isCharlotteDirectEnabled())
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private val _pairedDeviceLabel = MutableStateFlow(vaultStorage.loadCharlotteDeviceLabel())
    val pairedDeviceLabel: StateFlow<String> = _pairedDeviceLabel.asStateFlow()

    private val _pendingApprovals = MutableStateFlow<List<CharlottePendingApproval>>(emptyList())
    val pendingApprovals: StateFlow<List<CharlottePendingApproval>> = _pendingApprovals.asStateFlow()

    private val _offlineQueue = MutableStateFlow<List<CharlotteDirectRequest>>(emptyList())
    val offlineQueue: StateFlow<List<CharlotteDirectRequest>> = _offlineQueue.asStateFlow()

    private val _actionLog = MutableStateFlow<List<CharlotteActionLogEntry>>(loadLog())
    val actionLog: StateFlow<List<CharlotteActionLogEntry>> = _actionLog.asStateFlow()

    fun isAuthorizedOwner(currentTelegramUserId: Long?): Boolean {
        return TelegriveConstants.isOwnerUserId(currentTelegramUserId)
    }

    fun generatePairToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return "kd_pair_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun pairDevice(
        currentTelegramUserId: Long?,
        deviceId: String,
        deviceLabel: String,
        pairToken: String,
        enabled: Boolean = true
    ): Result<Unit> = runCatching {
        require(isAuthorizedOwner(currentTelegramUserId)) {
            "Charlotte Direct Management is locked exclusively to Kiloo's owner account."
        }
        val cleanId = deviceId.trim()
        val cleanLabel = deviceLabel.trim().ifBlank { "Paired Phone" }
        val cleanToken = pairToken.trim()
        if (enabled) {
            require(cleanId.length >= 6) { "Paired device ID is required." }
            require(cleanToken.length >= 20) { "Pair token must be at least 20 characters." }
        }
        vaultStorage.saveCharlottePairing(cleanId, cleanLabel, cleanToken, enabled)
        _isEnabled.value = enabled
        _pairedDeviceLabel.value = cleanLabel
        appendLog(
            action = if (enabled) "device_paired" else "link_paused",
            tier = 2,
            status = if (enabled) CharlotteCommandStatus.APPROVED.name else CharlotteCommandStatus.EXECUTED.name,
            summary = if (enabled) "Paired '$cleanLabel' for Charlotte Direct Management." else "Charlotte Direct paused."
        )
    }

    fun disconnectKillSwitch(
        currentTelegramUserId: Long?,
        clearPairing: Boolean = true
    ): Result<Unit> = runCatching {
        require(isAuthorizedOwner(currentTelegramUserId)) {
            "Only Kiloo can use the Disconnect Charlotte kill switch."
        }
        if (clearPairing) {
            vaultStorage.disconnectAndClearCharlotte()
            _pairedDeviceLabel.value = ""
        } else {
            vaultStorage.setCharlotteDirectEnabled(false)
        }
        _isEnabled.value = false
        _pendingApprovals.value = emptyList()
        _offlineQueue.value = emptyList()
        appendLog(
            action = "kill_switch",
            tier = 3,
            status = CharlotteCommandStatus.EXECUTED.name,
            summary = "Disconnected Charlotte immediately; pending approvals & offline queue cleared."
        )
    }

    fun verifyPairToken(providedToken: String): Boolean {
        val stored = vaultStorage.loadCharlottePairToken().trim()
        if (stored.isBlank() || providedToken.isBlank()) return false
        return MessageDigest.isEqual(
            stored.toByteArray(Charsets.UTF_8),
            providedToken.trim().toByteArray(Charsets.UTF_8)
        )
    }

    suspend fun handleDirectRequest(
        currentTelegramUserId: Long?,
        providedToken: String,
        request: CharlotteDirectRequest,
        deviceOnline: Boolean,
        executor: CharlotteCommandExecutor
    ): CharlotteDirectResult {
        if (!isAuthorizedOwner(currentTelegramUserId) ||
            !TelegriveConstants.isOwnerUserId(request.targetOwnerTelegramId)
        ) {
            appendLog(request.action, 3, CharlotteCommandStatus.BLOCKED.name, "Blocked non-owner management request.")
            return CharlotteDirectResult(
                requestId = request.id,
                ok = false,
                status = CharlotteCommandStatus.BLOCKED.name,
                message = "Forbidden: owner Telegram account required."
            )
        }
        if (!vaultStorage.isCharlotteDirectEnabled()) {
            appendLog(request.action, 2, CharlotteCommandStatus.BLOCKED.name, "Blocked request while Charlotte is disconnected.")
            return CharlotteDirectResult(
                requestId = request.id,
                ok = false,
                status = CharlotteCommandStatus.BLOCKED.name,
                message = "Charlotte is disconnected."
            )
        }
        val expectedDeviceId = vaultStorage.loadCharlotteDeviceId().trim()
        if (expectedDeviceId.isBlank() || request.pairedDeviceId.trim() != expectedDeviceId) {
            appendLog(request.action, 3, CharlotteCommandStatus.BLOCKED.name, "Blocked request from unpaired device.")
            return CharlotteDirectResult(
                requestId = request.id,
                ok = false,
                status = CharlotteCommandStatus.BLOCKED.name,
                message = "Unauthorized: unpaired device."
            )
        }
        if (!verifyPairToken(providedToken)) {
            appendLog(request.action, 3, CharlotteCommandStatus.BLOCKED.name, "Blocked request with invalid pairing token.")
            return CharlotteDirectResult(
                requestId = request.id,
                ok = false,
                status = CharlotteCommandStatus.BLOCKED.name,
                message = "Unauthorized: invalid pairing token."
            )
        }
        val tier = CharlotteActionCatalog.tierByAction[request.action]
        if (tier == null) {
            appendLog(request.action, 3, CharlotteCommandStatus.BLOCKED.name, "Rejected unsupported action '${request.action}'.")
            return CharlotteDirectResult(
                requestId = request.id,
                ok = false,
                status = CharlotteCommandStatus.BLOCKED.name,
                message = "Unsupported action: ${request.action}"
            )
        }
        if (!deviceOnline) {
            _offlineQueue.value = (_offlineQueue.value + request).takeLast(25)
            appendLog(request.action, tier.level, CharlotteCommandStatus.QUEUED_OFFLINE.name, "Phone offline — waiting for connection.")
            return CharlotteDirectResult(
                requestId = request.id,
                ok = false,
                status = CharlotteCommandStatus.QUEUED_OFFLINE.name,
                message = "Phone is offline — request queued and not executed yet."
            )
        }

        return when (tier) {
            CharlotteSafetyTier.TIER_1_READ_ONLY -> {
                val raw = executor.executeReadOnly(request)
                val safeData = CharlotteActionCatalog.redactSensitiveMap(raw.data)
                appendLog(request.action, tier.level, CharlotteCommandStatus.EXECUTED.name, raw.message)
                raw.copy(status = CharlotteCommandStatus.EXECUTED.name, data = safeData)
            }
            CharlotteSafetyTier.TIER_2_APPROVAL, CharlotteSafetyTier.TIER_3_DESTRUCTIVE -> {
                val requiredPhrase = CharlotteActionCatalog.confirmationPhraseByAction[request.action].orEmpty()
                val summary = formatSummary(request)
                _pendingApprovals.value = _pendingApprovals.value + CharlottePendingApproval(
                    request = request,
                    tier = tier.level,
                    summary = summary,
                    requiredPhrase = requiredPhrase
                )
                appendLog(request.action, tier.level, CharlotteCommandStatus.PENDING_APPROVAL.name, summary)
                CharlotteDirectResult(
                    requestId = request.id,
                    ok = true,
                    status = CharlotteCommandStatus.PENDING_APPROVAL.name,
                    message = if (tier == CharlotteSafetyTier.TIER_3_DESTRUCTIVE) {
                        "Waiting for Kiloo's approval + typed confirmation ($requiredPhrase)."
                    } else {
                        "Waiting for Kiloo's approval on phone."
                    }
                )
            }
        }
    }

    suspend fun approvePending(
        currentTelegramUserId: Long?,
        requestId: String,
        typedConfirmation: String,
        executor: CharlotteCommandExecutor
    ): Result<CharlotteDirectResult> {
        if (!isAuthorizedOwner(currentTelegramUserId)) {
            return Result.failure(SecurityException("Owner account required."))
        }
        val pending = _pendingApprovals.value.firstOrNull { it.request.id == requestId }
            ?: return Result.failure(IllegalArgumentException("Approval request not found."))
        if (pending.tier == 3 && !typedConfirmation.trim().equals(pending.requiredPhrase, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Type '${pending.requiredPhrase}' to confirm."))
        }
        _pendingApprovals.value = _pendingApprovals.value.filterNot { it.request.id == requestId }
        val result = executor.executeApproved(pending.request)
        val safeResult = result.copy(
            status = CharlotteCommandStatus.APPROVED.name,
            data = CharlotteActionCatalog.redactSensitiveMap(result.data)
        )
        appendLog(pending.request.action, pending.tier, CharlotteCommandStatus.APPROVED.name, safeResult.message)
        return Result.success(safeResult)
    }

    fun rejectPending(currentTelegramUserId: Long?, requestId: String) {
        if (!isAuthorizedOwner(currentTelegramUserId)) return
        val pending = _pendingApprovals.value.firstOrNull { it.request.id == requestId } ?: return
        _pendingApprovals.value = _pendingApprovals.value.filterNot { it.request.id == requestId }
        appendLog(pending.request.action, pending.tier, CharlotteCommandStatus.REJECTED.name, "Rejected: ${pending.summary}")
    }

    suspend fun flushOfflineQueue(
        currentTelegramUserId: Long?,
        executor: CharlotteCommandExecutor
    ): List<CharlotteDirectResult> {
        if (!isAuthorizedOwner(currentTelegramUserId) || !vaultStorage.isCharlotteDirectEnabled()) return emptyList()
        val pending = _offlineQueue.value
        if (pending.isEmpty()) return emptyList()
        _offlineQueue.value = emptyList()
        val token = vaultStorage.loadCharlottePairToken()
        return pending.map { req ->
            handleDirectRequest(
                currentTelegramUserId = currentTelegramUserId,
                providedToken = token,
                request = req,
                deviceOnline = true,
                executor = executor
            )
        }
    }

    private fun formatSummary(request: CharlotteDirectRequest): String {
        val detail = request.arguments["name"] ?: request.arguments["fileId"] ?: request.arguments["query"] ?: ""
        return if (detail.isNotBlank()) "${request.action}: $detail" else request.action
    }

    private fun appendLog(action: String, tier: Int, status: String, summary: String) {
        val entry = CharlotteActionLogEntry(
            id = UUID.randomUUID().toString(),
            action = action,
            tier = tier,
            status = status,
            summary = summary.take(220),
            timestampMs = System.currentTimeMillis()
        )
        val updated = (listOf(entry) + _actionLog.value).take(100)
        _actionLog.value = updated
        runCatching {
            vaultStorage.saveCharlotteActionLogJson(json.encodeToString(updated))
        }
    }

    private fun loadLog(): List<CharlotteActionLogEntry> {
        val raw = vaultStorage.loadCharlotteActionLogJson() ?: return emptyList()
        return runCatching { json.decodeFromString<List<CharlotteActionLogEntry>>(raw) }.getOrDefault(emptyList())
    }
}
