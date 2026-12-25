package com.example.domain.model

import kotlinx.serialization.Serializable

object TelegriveConstants {
    const val APP_DISPLAY_NAME = "KilooDrive"
    const val OWNER_TELEGRAM_USER_ID: Long = 2140020900L
    const val OWNER_TELEGRAM_HANDLE = "@E_equal_mc_squared"
    const val OWNER_TELEGRAM_URL = "https://t.me/E_equal_mc_squared"
    const val STORAGE_CHANNEL_TITLE = "KilooDrive Private Cloud"
    const val LEGACY_STORAGE_CHANNEL_TITLE = "Telegrive Private Cloud"
    const val STORAGE_CHANNEL_TAG = "[TELEGRIVE_VAULT_V1]"
    const val UPDATE_CHANNEL_TITLE = "KilooDrive App Updates"
    const val UPDATE_CHANNEL_TAG = "[KILOODRIVE_UPDATES_V1]"
    const val METADATA_MESSAGE_PREFIX = "TELEGRIVE_META_V1:"
    const val COMPACT_METADATA_PREFIX = "KD_SYNC_V1."
    const val UPDATE_METADATA_PREFIX = "KILOODRIVE_UPDATE_V1:"
    const val ROOT_FOLDER_ID = "root"
    const val PRIVATE_SPACE_FOLDER_ID = "private_space"
    const val TELEGRAM_STANDARD_MAX_FILE_BYTES = 2L * 1024L * 1024L * 1024L // 2 GB standard API limit
    const val THREE_DAYS_MS = 3L * 24L * 60L * 60L * 1000L
    const val ONE_DAY_MS = 24L * 60L * 60L * 1000L

    fun isOwnerUserId(userId: Long?): Boolean = userId == OWNER_TELEGRAM_USER_ID
    fun isOwnerUser(user: TelegramUser?): Boolean = user?.userId == OWNER_TELEGRAM_USER_ID

    /**
     * Lossless compact sync token (not an unrecoverable encryption key): hides raw JSON debug text
     * from Telegram captions while allowing any device signed into the same Telegram account
     * to restore all files and folders automatically with zero key-loss risk.
     */
    const val SAFE_MAX_CAPTION_CHARS = 900

    fun encodeMetadataCaption(jsonString: String): String {
        val encoded = java.util.Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(jsonString.toByteArray(Charsets.UTF_8))
        return "$COMPACT_METADATA_PREFIX$encoded"
    }

    /**
     * Produces a caption strictly under Telegram's 1024-character limit to eliminate
     * HTTP 400 "MESSAGE_CAPTION_TOO_LONG" failures. Trims optional fields before
     * shortening the filename while preserving originalName/fileId/dates where possible.
     */
    fun encodeSafeMetadataCaption(
        envelope: RemoteMetadataEnvelope,
        json: kotlinx.serialization.json.Json
    ): String {
        val full = encodeMetadataCaption(json.encodeToString(RemoteMetadataEnvelope.serializer(), envelope))
        if (full.length <= SAFE_MAX_CAPTION_CHARS) return full

        val stripped = envelope.copy(
            albumName = null,
            sha256Hash = envelope.sha256Hash?.take(16)
        )
        val medium = encodeMetadataCaption(json.encodeToString(RemoteMetadataEnvelope.serializer(), stripped))
        if (medium.length <= SAFE_MAX_CAPTION_CHARS) return medium

        val safeName = envelope.originalName?.take(48) ?: envelope.name?.take(48)
        val minimal = RemoteMetadataEnvelope(
            opId = envelope.opId.take(16),
            entityType = envelope.entityType,
            timestampMs = envelope.timestampMs,
            fileId = envelope.fileId,
            parentFolderId = envelope.parentFolderId,
            name = safeName,
            originalName = safeName,
            mimeType = envelope.mimeType,
            sizeBytes = envelope.sizeBytes,
            capturedAtMs = envelope.capturedAtMs,
            addedAtMs = envelope.addedAtMs,
            uploadedAtMs = envelope.uploadedAtMs
        )
        val encodedMin = encodeMetadataCaption(json.encodeToString(RemoteMetadataEnvelope.serializer(), minimal))
        return if (encodedMin.length <= 1020) encodedMin else encodedMin.take(1020)
    }

    /**
     * Decodes both compact KD_SYNC_V1. tokens and legacy TELEGRIVE_META_V1: plaintext JSON captions.
     */
    fun decodeMetadataPayload(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        return when {
            rawText.startsWith(COMPACT_METADATA_PREFIX) -> {
                val b64 = rawText.removePrefix(COMPACT_METADATA_PREFIX).trim()
                runCatching {
                    String(java.util.Base64.getUrlDecoder().decode(b64), Charsets.UTF_8)
                }.getOrNull()
            }
            rawText.startsWith(METADATA_MESSAGE_PREFIX) -> {
                rawText.removePrefix(METADATA_MESSAGE_PREFIX)
            }
            else -> null
        }
    }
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
    CAPTURED_AT,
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
    val field: SortField = SortField.CAPTURED_AT,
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

enum class LicenseStatus(val label: String, val badgeLabel: String) {
    UNLICENSED("No Active License", "UNLICENSED"),
    ACTIVE("Valid • Active", "VALID"),
    EXPIRING_SOON("Valid • Expiring Soon", "VALID"),
    EXPIRED("Expired (Locked)", "EXPIRED"),
    REVOKED("Revoked", "REVOKED"),
    INVALID_SIGNATURE("Invalid Signature", "INVALID SIGNATURE"),
    DEVICE_MISMATCH("Device Mismatch", "DEVICE MISMATCH"),
    ACCOUNT_MISMATCH("Account Mismatch", "ACCOUNT MISMATCH"),
    INVALID("Invalid License", "INVALID")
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
    val note: String = "",
    val boundPhoneHash: String = "",
    val boundDeviceIdHash: String = "",
    val durationMonths: Int = 0,
    val planTierId: String = "",
    val planSecretTag: String = ""
) {
    /**
     * Legacy pipe-delimited canonical signing string preserved solely for verifying
     * pre-existing Ed25519-signed v1/v2 KDV1/TGV1 certificates during migration.
     */
    fun canonicalSigningString(): String {
        val base = listOf(
            "v=$version",
            "id=$licenseId",
            "uid=$telegramUserId",
            "quota=$quotaBytes",
            "plan=$planName",
            "type=${planType.name}",
            "iat=$issuedAtEpochMs",
            "act=$activatedAtEpochMs",
            "exp=$expiresAtEpochMs"
        )
        val hasV2Fields = version >= 2 ||
            boundPhoneHash.isNotEmpty() ||
            boundDeviceIdHash.isNotEmpty() ||
            durationMonths > 0 ||
            planTierId.isNotEmpty() ||
            planSecretTag.isNotEmpty()
        return if (!hasV2Fields) {
            base.joinToString("|")
        } else {
            (base + listOf(
                "phone=$boundPhoneHash",
                "dev=$boundDeviceIdHash",
                "months=$durationMonths",
                "tier=$planTierId",
                "psec=$planSecretTag"
            )).joinToString("|")
        }
    }

    /**
     * Deterministic canonical UTF-8 JSON serialization covering every security-relevant
     * license field in strict alphabetical key order (RFC 8259 / JCS compatible).
     * Modifying any single field invalidates the Ed25519 signature.
     */
    fun canonicalJsonSigningString(): String {
        return buildString {
            append('{')
            append("\"activatedAtEpochMs\":").append(activatedAtEpochMs).append(',')
            append("\"boundDeviceIdHash\":").append(quoteJson(boundDeviceIdHash)).append(',')
            append("\"boundPhoneHash\":").append(quoteJson(boundPhoneHash)).append(',')
            append("\"durationMonths\":").append(durationMonths).append(',')
            append("\"expiresAtEpochMs\":").append(expiresAtEpochMs).append(',')
            append("\"issuedAtEpochMs\":").append(issuedAtEpochMs).append(',')
            append("\"licenseId\":").append(quoteJson(licenseId)).append(',')
            append("\"note\":").append(quoteJson(note)).append(',')
            append("\"planName\":").append(quoteJson(planName)).append(',')
            append("\"planSecretTag\":").append(quoteJson(planSecretTag)).append(',')
            append("\"planTierId\":").append(quoteJson(planTierId)).append(',')
            append("\"planType\":").append(quoteJson(planType.name)).append(',')
            append("\"quotaBytes\":").append(quotaBytes).append(',')
            append("\"telegramUserId\":").append(telegramUserId).append(',')
            append("\"version\":").append(version)
            append('}')
        }
    }

    fun canonicalSigningMessage(): String {
        return if (version >= 3) canonicalJsonSigningString() else canonicalSigningString()
    }

    companion object {
        private fun quoteJson(value: String): String {
            val sb = StringBuilder(value.length + 2)
            sb.append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> {
                        if (ch.code < 0x20) {
                            sb.append("\\u%04x".format(ch.code))
                        } else {
                            sb.append(ch)
                        }
                    }
                }
            }
            sb.append('"')
            return sb.toString()
        }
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
        PricingTier("tier_free", "Free Core (Unlimited Telegram Storage)", Long.MAX_VALUE / 4, 0L, 0, "Free Forever — features only", 0, null, null, true),
        PricingTier("tier_pro_monthly", "Pro Monthly (Placeholder)", Long.MAX_VALUE / 4, 3_000L, 0, "Features only • No storage limit", 0, 30, 3_000L, true),
        PricingTier("tier_pro_yearly", "Pro Yearly (Placeholder)", Long.MAX_VALUE / 4, 2_417L, 0, "29,000 MMK / yr placeholder", 0, 365, 29_000L, true),
        PricingTier("tier_student", "Student (Placeholder)", Long.MAX_VALUE / 4, 1_500L, 0, "1,500 MMK / mo placeholder", 0, 30, 1_500L, true),
        PricingTier("tier_lifetime", "Lifetime First 500 (Placeholder)", Long.MAX_VALUE / 4, 79_000L, 0, "One-time placeholder", 0, 36500, 79_000L, true),
    )
}

@Serializable
data class PriceAnnouncement(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val highlightBadge: String = "Plan Update",
    val effectiveNote: String = "",
    val changedSummary: String = "",
    val aiGenerated: Boolean = true,
    val publishedAtEpochMs: Long = 0L,
    val publishedByUid: String = ""
)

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
    val isHiddenFromPhotos: Boolean? = null,
    val isTrashed: Boolean? = null,
    val isPrivateSpace: Boolean? = null,
    val isEncryptedClientSide: Boolean? = null,
    val originalName: String? = null,
    val capturedAtMs: Long? = null,
    val addedAtMs: Long? = null,
    val uploadedAtMs: Long? = null
)

@Serializable
data class TelegramAppUpdateEnvelope(
    val version: String,
    val versionCode: Int,
    val releaseName: String,
    val releaseNotes: String = "",
    val sha256: String = "",
    val apkSizeBytes: Long = 0L,
    val mandatoryUpdate: Boolean = false,
    val minimumSupportedVersionCode: Int = 1,
    val publishedAtEpochMs: Long = 0L,
    val channel: String = "production",
    val updatesEnabled: Boolean = true,
    val packageName: String = "com.kiloodrive.mm.app"
)
