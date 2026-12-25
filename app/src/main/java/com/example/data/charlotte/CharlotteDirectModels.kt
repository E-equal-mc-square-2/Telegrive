package com.example.data.charlotte

import kotlinx.serialization.Serializable

enum class CharlotteSafetyTier(val level: Int, val label: String) {
    TIER_1_READ_ONLY(1, "Read-Only"),
    TIER_2_APPROVAL(2, "Approval Required"),
    TIER_3_DESTRUCTIVE(3, "Typed Confirmation")
}

enum class CharlotteCommandStatus {
    QUEUED_OFFLINE,
    EXECUTED,
    PENDING_APPROVAL,
    APPROVED,
    REJECTED,
    BLOCKED
}

@Serializable
data class CharlotteDirectRequest(
    val id: String,
    val action: String,
    val targetOwnerTelegramId: Long,
    val pairedDeviceId: String,
    val arguments: Map<String, String> = emptyMap(),
    val createdAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class CharlottePendingApproval(
    val request: CharlotteDirectRequest,
    val tier: Int,
    val summary: String,
    val requiredPhrase: String = ""
)

@Serializable
data class CharlotteActionLogEntry(
    val id: String,
    val action: String,
    val tier: Int,
    val status: String,
    val summary: String,
    val timestampMs: Long
)

@Serializable
data class CharlotteDirectResult(
    val requestId: String,
    val ok: Boolean,
    val status: String,
    val message: String,
    val data: Map<String, String> = emptyMap()
)

/**
 * Paired-device transport abstraction for Charlotte Direct Management.
 * No MCP server and no Cloudflare Worker bridge: uses Kiloo's existing
 * paired-device link and reports honestly when the phone is offline.
 */
interface PairedDeviceLink {
    fun isDeviceOnline(): Boolean
    suspend fun deliverResult(result: CharlotteDirectResult)
}

object CharlotteActionCatalog {
    val tierByAction: Map<String, CharlotteSafetyTier> = mapOf(
        // Tier 1: read-only (no approval required)
        "storage_stats" to CharlotteSafetyTier.TIER_1_READ_ONLY,
        "list_files" to CharlotteSafetyTier.TIER_1_READ_ONLY,
        "search_files" to CharlotteSafetyTier.TIER_1_READ_ONLY,
        "get_file_info" to CharlotteSafetyTier.TIER_1_READ_ONLY,
        "transfer_status" to CharlotteSafetyTier.TIER_1_READ_ONLY,
        "backup_status" to CharlotteSafetyTier.TIER_1_READ_ONLY,
        // Tier 2: approval required in chat / on phone
        "request_upload" to CharlotteSafetyTier.TIER_2_APPROVAL,
        "request_download" to CharlotteSafetyTier.TIER_2_APPROVAL,
        "rename_file" to CharlotteSafetyTier.TIER_2_APPROVAL,
        "move_file" to CharlotteSafetyTier.TIER_2_APPROVAL,
        "fix_names_sorting" to CharlotteSafetyTier.TIER_2_APPROVAL,
        "retry_transfers" to CharlotteSafetyTier.TIER_2_APPROVAL,
        "pause_transfers" to CharlotteSafetyTier.TIER_2_APPROVAL,
        "set_backup_enabled" to CharlotteSafetyTier.TIER_2_APPROVAL,
        "create_share_link" to CharlotteSafetyTier.TIER_2_APPROVAL,
        "revoke_share_link" to CharlotteSafetyTier.TIER_2_APPROVAL,
        // Tier 3: approval + exact typed confirmation phrase
        "trash_file" to CharlotteSafetyTier.TIER_3_DESTRUCTIVE,
        "empty_trash" to CharlotteSafetyTier.TIER_3_DESTRUCTIVE,
        "change_plan" to CharlotteSafetyTier.TIER_3_DESTRUCTIVE,
        "disconnect_devices" to CharlotteSafetyTier.TIER_3_DESTRUCTIVE
    )

    val confirmationPhraseByAction: Map<String, String> = mapOf(
        "trash_file" to "TRASH",
        "empty_trash" to "EMPTY TRASH",
        "change_plan" to "CHANGE PLAN",
        "disconnect_devices" to "DISCONNECT"
    )

    private val sensitiveKeyPattern = Regex(
        "(token|secret|password|session|private.?key|aes|vault.?key|license.?key|api.?hash|auth|pair.?code)",
        RegexOption.IGNORE_CASE
    )

    /**
     * Strictly redacts Telegram session, AES/vault keys, license keys, and credentials
     * from any result or log entry returned through the paired-device link.
     */
    fun redactSensitiveMap(input: Map<String, String>): Map<String, String> {
        return input.mapValues { (key, value) ->
            when {
                sensitiveKeyPattern.containsMatchIn(key) -> "[REDACTED]"
                value.startsWith("KDV1.") || value.startsWith("TGV1.") -> "[REDACTED_LICENSE]"
                value.length > 260 -> value.take(260) + "…"
                else -> value
            }
        }
    }
}
