package com.example.domain.model

import kotlinx.serialization.Serializable

object TelegriveConstants {
    const val OWNER_TELEGRAM_HANDLE = "@E_equal_mc_squared"
    const val OWNER_TELEGRAM_URL = "https://t.me/E_equal_mc_squared"
    const val STORAGE_CHANNEL_TITLE = "Telegrive Private Cloud"
    const val STORAGE_CHANNEL_TAG = "[TELEGRIVE_VAULT_V1]"
    const val METADATA_MESSAGE_PREFIX = "TELEGRIVE_META_V1:"
    const val ROOT_FOLDER_ID = "root"
    const val PRIVATE_SPACE_FOLDER_ID = "private_space"
    const val TELEGRAM_STANDARD_MAX_FILE_BYTES = 2L * 1024L * 1024L * 1024L // 2 GB standard API limit
    const val THREE_DAYS_MS = 3L * 24L * 60L * 60L * 1000L
    const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
}

@Serializable
enum class FileCategory(val label: String) {
    IMAGE("Images"),
    VIDEO("Videos"),
    AUDIO("Audio"),
    DOCUMENT("Documents"),
    ARCHIVE("Archives"),
    OTHER("Other");

    companion object {
        fun fromMimeAndName(mimeType: String, fileName: String): FileCategory {
            val lowerMime = mimeType.lowercase()
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return when {
                lowerMime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif") -> IMAGE
                lowerMime.startsWith("video/") || ext in setOf("mp4", "mov", "mkv", "webm", "avi") -> VIDEO
                lowerMime.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "wav", "flac", "ogg") -> AUDIO
                lowerMime == "application/pdf" || lowerMime.startsWith("text/") || ext in setOf("pdf", "txt", "md", "csv", "json", "doc", "docx", "xls", "xlsx", "ppt", "pptx") -> DOCUMENT
                ext in setOf("zip", "rar", "7z", "tar", "gz") -> ARCHIVE
                else -> OTHER
            }
        }
    }
}

enum class SortField {
    NAME,
    SIZE,
    CREATED_AT,
    MODIFIED_AT,
    TYPE
}

enum class SortDirection {
    ASC,
    DESC
}

data class SortOption(
    val field: SortField = SortField.MODIFIED_AT,
    val direction: SortDirection = SortDirection.DESC
)

enum class ViewLayoutMode {
    LIST,
    GRID
}

enum class SyncStatus(val label: String) {
    ONLINE("Online"),
    OFFLINE("Offline"),
    SYNCING("Syncing"),
    UPLOADING("Uploading"),
    DOWNLOADING("Downloading"),
    SYNC_FAILED("Sync failed")
}

@Serializable
enum class LicensePlanType(val label: String) {
    MONTHLY("Monthly"),
    YEARLY("Yearly"),
    CUSTOM("Custom")
}

enum class LicenseStatus(val label: String) {
    UNLICENSED("No Active License"),
    ACTIVE("Active"),
    EXPIRING_SOON("Expiring Soon"),
    EXPIRED("Expired (Locked)"),
    REVOKED("Revoked"),
    INVALID("Invalid")
}

@Serializable
data class LicensePayload(
    val licenseId: String,
    val telegramUserId: Long,
    val quotaBytes: Long,
    val planName: String,
    val planType: LicensePlanType,
    val issuedAtEpochMs: Long,
    val activatedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val version: Int = 1,
    val note: String = ""
) {
    /**
     * Canonical deterministic payload string signed by the owner's Ed25519 private key.
     * Both the customer verification module and the standalone owner License Generator use
     * this exact canonical format.
     */
    fun canonicalSigningString(): String {
        return listOf(
            "v=$version",
            "id=$licenseId",
            "uid=$telegramUserId",
            "quota=$quotaBytes",
            "plan=$planName",
            "type=${planType.name}",
            "iat=$issuedAtEpochMs",
            "act=$activatedAtEpochMs",
            "exp=$expiresAtEpochMs"
        ).joinToString("|")
    }
}

@Serializable
data class SignedLicenseCertificate(
    val payload: LicensePayload,
    val signatureBase64: String
)

@Serializable
data class RevocationListPayload(
    val issuedAtEpochMs: Long,
    val revokedLicenseIds: List<String>,
    val version: Int = 1
) {
    fun canonicalSigningString(): String {
        val sortedIds = revokedLicenseIds.sorted().joinToString(",")
        return "rev_v=$version|iat=$issuedAtEpochMs|ids=$sortedIds"
    }
}

@Serializable
data class SignedRevocationList(
    val payload: RevocationListPayload,
    val signatureBase64: String
)

@Serializable
data class PricingTier(
    val id: String,
    val label: String,
    val quotaBytes: Long,
    val monthlyPriceMmk: Long,
    val yearlyDiscountPercent: Int = 25,
    val promoLabel: String? = null,
    val promoDiscountPercent: Int = 0,
    val customDurationDays: Int? = null,
    val customPriceMmk: Long? = null,
    val isEnabled: Boolean = true
) {
    fun effectiveMonthlyPriceMmk(): Long {
        if (promoDiscountPercent <= 0) return monthlyPriceMmk
        return (monthlyPriceMmk * (100 - promoDiscountPercent)) / 100
    }

    fun effectiveYearlyPriceMmk(): Long {
        val annualBase = effectiveMonthlyPriceMmk() * 12L
        return (annualBase * (100 - yearlyDiscountPercent)) / 100
    }
}

object DefaultPricingCatalog {
    const val GB = 1024L * 1024L * 1024L
    const val TB = 1024L * GB

    val initialTiers: List<PricingTier> = listOf(
        PricingTier("tier_kiddo", "Kiddo (10 GB)", 10L * GB, 0L, 0, "Forever Free (Active by Default)", 0, null, null, true),
        PricingTier("tier_50gb", "Vanta Pulse (50 GB)", 50L * GB, 5_000L, 25, "🔥 Forever 30% Off Sale", 30, null, null, true),
        PricingTier("tier_100gb", "Nebula Vault (100 GB)", 100L * GB, 10_000L, 25, "🔥 Forever 30% Off Sale", 30, null, null, true),
        PricingTier("tier_250gb", "Quantum Core (250 GB)", 250L * GB, 22_000L, 25, "🔥 Forever 30% Off Sale", 30, null, null, true),
        PricingTier("tier_500gb", "Aether Cloud (500 GB)", 500L * GB, 40_000L, 25, "🔥 Forever 30% Off Sale", 30, null, null, true),
        PricingTier("tier_1tb", "Eternity Prime (1 TB)", 1L * TB, 70_000L, 25, "🔥 Forever 30% Off Sale", 30, null, null, true),
        PricingTier("tier_2tb", "Titan Infinite (2 TB)", 2L * TB, 120_000L, 25, "🔥 Forever 30% Off Sale", 30, null, null, true),
        PricingTier("tier_5tb", "Cosmos Titan (5 TB)", 5L * TB, 240_000L, 25, "🔥 Forever 30% Off Sale", 30, null, null, true),
        PricingTier("tier_10tb", "Galaxy Supreme (10 TB)", 10L * TB, 400_000L, 25, "🔥 Forever 30% Off Sale", 30, null, null, true),
    )
}

data class TelegramUser(
    val userId: Long,
    val firstName: String,
    val lastName: String,
    val username: String?,
    val phoneNumber: String?
) {
    val displayName: String
        get() = listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank {
            username?.let { "@$it" } ?: "Telegram User $userId"
        }
}

sealed interface TelegramAuthStep {
    data class ConfigurationRequired(val reason: String) : TelegramAuthStep
    data object Initializing : TelegramAuthStep
    data object WaitPhoneOrQr : TelegramAuthStep
    data class WaitQrCode(val loginLink: String) : TelegramAuthStep
    data class WaitCode(val phoneNumber: String, val codeLength: Int, val deliveryHint: String) : TelegramAuthStep
    data class WaitEmailAddress(val hint: String) : TelegramAuthStep
    data class WaitEmailCode(val emailPattern: String, val codeLength: Int) : TelegramAuthStep
    data class WaitPassword(val passwordHint: String, val hasRecoveryEmail: Boolean) : TelegramAuthStep
    data class Ready(val user: TelegramUser) : TelegramAuthStep
    data class Error(val message: String, val recoverableStep: TelegramAuthStep?) : TelegramAuthStep
}

enum class StorageChannelState {
    UNKNOWN,
    CHECKING,
    NEEDS_CREATION_CONSENT,
    CONNECTED
}

data class StorageBreakdown(
    val totalQuotaBytes: Long,
    val usedBytes: Long,
    val byCategoryBytes: Map<FileCategory, Long>,
    val byFolderBytes: Map<String, Long>,
    val deduplicatedSavedBytes: Long = 0L
) {
    val availableBytes: Long get() = (totalQuotaBytes - usedBytes).coerceAtLeast(0L)
    val usageFraction: Float
        get() = if (totalQuotaBytes <= 0L) 0f else (usedBytes.toFloat() / totalQuotaBytes.toFloat()).coerceIn(0f, 1f)
}

data class LicenseEvaluation(
    val status: LicenseStatus,
    val certificate: SignedLicenseCertificate?,
    val daysRemaining: Long?,
    val hoursRemaining: Long?,
    val warningBannerMessage: String?,
    val errorDetail: String? = null
) {
    val isPremiumUnlocked: Boolean
        get() = status == LicenseStatus.ACTIVE || status == LicenseStatus.EXPIRING_SOON || certificate == null
}

@Serializable
data class RemoteMetadataEnvelope(
    val opId: String,
    val entityType: String, // "FILE", "FOLDER", "FILE_PATCH", "DELETE"
    val timestampMs: Long,
    val fileId: String? = null,
    val folderId: String? = null,
    val parentFolderId: String? = null,
    val name: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val createdAtMs: Long? = null,
    val modifiedAtMs: Long? = null,
    val telegramMessageId: Long? = null,
    val telegramFileRemoteId: String? = null,
    val sha256Hash: String? = null,
    val albumName: String? = null,
    val thumbnailMessageId: Long? = null,
    val isFavorite: Boolean? = null,
    val isTrashed: Boolean? = null,
    val isPrivateSpace: Boolean? = null,
    val isEncryptedClientSide: Boolean? = null
)
