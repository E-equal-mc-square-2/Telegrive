package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.serialization.Serializable

/**
 * Firestore document models & Backend Callable DTOs.
 * Rules compliance:
 * - Zero `is`-prefixed Boolean fields in Firestore models.
 * - All constructor parameters have default values.
 * - Annotated with @Keep and @IgnoreExtraProperties.
 * - @DocumentId on `id` (never stored inside document body).
 */

@Keep
@IgnoreExtraProperties
data class UserProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = "user",
    val installationId: String = "",
    val telegramUserId: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ReleaseDoc(
    @DocumentId val id: String = "",
    val versionName: String = "",
    val versionCode: Int = 0,
    val releaseName: String = "",
    val releaseNotes: String = "",
    val channel: String = "production",
    val status: String = "draft",
    val sourceType: String = "android_app",
    val apkFileName: String = "",
    val apkSizeBytes: Long = 0L,
    val apkSha256: String = "",
    val packageName: String = "com.kiloodrive.mm.app",
    val signingCertSha256: String = "",
    val mandatoryUpdate: Boolean = false,
    val minimumSupportedVersionCode: Int = 1,
    val enabled: Boolean = false,
    val stagingStoragePath: String = "",
    val telegramChannelId: String = "",
    val telegramMessageId: Long = 0L,
    val telegramFileId: String = "",
    val telegramFileUniqueId: String = "",
    val idempotencyKey: String = "",
    val failureReason: String = "",
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    val publishedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppConfigDoc(
    @DocumentId val id: String = "",
    val latestReleaseId: String = "",
    val latestVersionName: String = "1.0.0",
    val latestVersionCode: Int = 0,
    val minimumSupportedVersionCode: Int = 1,
    val mandatoryUpdate: Boolean = false,
    val updatesEnabled: Boolean = true,
    val relayBaseUrl: String = "",
    val telegramChannelId: String = "",
    val telegramBotUsername: String = "Telegrive_Update_Bot",
    val stagingMaxBytes: Long = 314_572_800L,
    val ticketTtlSeconds: Int = 180,
    val updatedByUid: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LicenseDoc(
    @DocumentId val id: String = "",
    val keyHash: String = "",
    val keyPrefix: String = "",
    val planId: String = "",
    val planName: String = "",
    val planType: String = "MONTHLY",
    val quotaBytes: Long = 0L,
    val durationDays: Int = 30,
    val fixedExpiresAtEpochMs: Long = 0L,
    val status: String = "unused",
    val assignedUid: String = "",
    val boundTelegramUserId: Long = 0L,
    val boundInstallationId: String = "",
    val issuedCertificateId: String = "",
    val signedCertificateToken: String = "",
    val paymentStatus: String = "pending",
    val paymentAmountMmk: Long = 0L,
    val note: String = "",
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    val activatedAt: Timestamp? = null,
    val expiresAtEpochMs: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CustomerDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val telegramUserId: Long = 0L,
    val telegramUsername: String = "",
    val displayName: String = "",
    val email: String = "",
    val activeLicenseId: String = "",
    val activePlanName: String = "",
    val licenseStatus: String = "unused",
    val paymentStatus: String = "pending",
    val totalPaidMmk: Long = 0L,
    val notes: String = "",
    val lastDeviceInstallationId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ReleaseJobDoc(
    @DocumentId val id: String = "",
    val releaseId: String = "",
    val sourceType: String = "android_app",
    val status: String = "queued",
    val attemptCount: Int = 1,
    val idempotencyKey: String = "",
    val stagingStoragePath: String = "",
    val autoPublish: Boolean = false,
    val errorMessage: String = "",
    val telegramMessageId: Long = 0L,
    val telegramFileId: String = "",
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AuditLogDoc(
    @DocumentId val id: String = "",
    val actorUid: String = "",
    val actorEmail: String = "",
    val action: String = "",
    val category: String = "system",
    val targetId: String = "",
    val summary: String = "",
    val severity: String = "info",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Serializable
data class OwnerAccessDto(
    val isOwner: Boolean = false,
    val uid: String = "",
    val email: String = "",
    val expiresAtEpochMs: Long = 0L
)

@Serializable
data class DashboardStatsDto(
    val activeLicenses: Int = 0,
    val unusedLicenses: Int = 0,
    val expiringSoonLicenses: Int = 0,
    val expiredLicenses: Int = 0,
    val revokedLicenses: Int = 0,
    val totalCustomers: Int = 0,
    val paidRevenueMmk: Long = 0L,
    val latestVersionName: String = "1.0.0",
    val latestVersionCode: Int = 0,
    val updatesEnabled: Boolean = false,
    val failedTelegramJobs: Int = 0,
    val pendingTelegramJobs: Int = 0,
    val totalReleases: Int = 0
)

@Serializable
data class SecretsStatusDto(
    val botToken: Boolean = false,
    val ed25519PrivateKey: Boolean = false,
    val downloadTicketSecret: Boolean = false,
    val relayInternalSecret: Boolean = false,
    val telegramWebhookSecret: Boolean = false
)

@Serializable
data class SystemHealthDto(
    val firestoreLatencyMs: Long = 0L,
    val relayHealthy: Boolean = false,
    val relayStatusText: String = "",
    val relayBaseUrl: String = "",
    val localBotApiUrl: String = "",
    val telegramChannelId: String = "",
    val secretsConfigured: SecretsStatusDto = SecretsStatusDto()
)

@Serializable
data class TelegramConnectionDto(
    val connected: Boolean = false,
    val botUsername: String = "",
    val localBotApiMode: Boolean = false,
    val botApiBaseUrl: String = "",
    val channelId: String = "",
    val channelTitle: String = "",
    val channelReachable: Boolean = false,
    val error: String? = null
)

@Serializable
data class GeneratedKeyItemDto(
    val licenseId: String = "",
    val rawKey: String = "",
    val keyPrefix: String = "",
    val planName: String = "",
    val planType: String = "MONTHLY",
    val durationDays: Int = 30,
    val fixedExpiresAtEpochMs: Long = 0L
)

@Serializable
data class GenerateKeysResultDto(
    val count: Int = 0,
    val keys: List<GeneratedKeyItemDto> = emptyList()
)

@Serializable
data class ActivationResultDto(
    val licenseId: String = "",
    val issuedCertificateId: String = "",
    val certificateToken: String = "",
    val expiresAtEpochMs: Long = 0L,
    val planName: String = "",
    val status: String = ""
)

@Serializable
data class ValidateLicenseResultDto(
    val valid: Boolean = false,
    val status: String = "",
    val planName: String = "",
    val quotaBytes: Long = 0L,
    val expiresAtEpochMs: Long = 0L,
    val boundTelegramUserId: Long = 0L,
    val certificateToken: String? = null
)

data class ParsedApkMetadata(
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val signingCertSha256: String
)

@Keep
@IgnoreExtraProperties
data class PricingTierFirestoreItem(
    val id: String = "",
    val label: String = "",
    val quotaBytes: Long = 0L,
    val monthlyPriceMmk: Long = 0L,
    val yearlyDiscountPercent: Int = 25,
    val promoLabel: String = "",
    val promoDiscountPercent: Int = 0,
    val enabled: Boolean = true
) {
    fun toDomain(): com.example.domain.model.PricingTier = com.example.domain.model.PricingTier(
        id = id,
        label = label,
        quotaBytes = quotaBytes,
        monthlyPriceMmk = monthlyPriceMmk,
        yearlyDiscountPercent = yearlyDiscountPercent,
        promoLabel = promoLabel.takeIf { it.isNotBlank() },
        promoDiscountPercent = promoDiscountPercent,
        isEnabled = enabled
    )

    companion object {
        fun fromDomain(t: com.example.domain.model.PricingTier): PricingTierFirestoreItem =
            PricingTierFirestoreItem(
                id = t.id,
                label = t.label,
                quotaBytes = t.quotaBytes,
                monthlyPriceMmk = t.monthlyPriceMmk,
                yearlyDiscountPercent = t.yearlyDiscountPercent,
                promoLabel = t.promoLabel.orEmpty(),
                promoDiscountPercent = t.promoDiscountPercent,
                enabled = t.isEnabled
            )
    }
}

@Keep
@IgnoreExtraProperties
data class PricingCatalogDoc(
    @DocumentId val id: String = "",
    val catalogVersion: Int = 1,
    val tiers: List<PricingTierFirestoreItem> = emptyList(),
    val announcementId: String = "",
    val announcementTitle: String = "",
    val announcementMessage: String = "",
    val announcementBadge: String = "",
    val effectiveNote: String = "",
    val changedSummary: String = "",
    val aiGenerated: Boolean = true,
    val publishedAtEpochMs: Long = 0L,
    val updatedByUid: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toAnnouncement(): com.example.domain.model.PriceAnnouncement? {
        if (announcementTitle.isBlank() || announcementMessage.isBlank()) return null
        return com.example.domain.model.PriceAnnouncement(
            id = announcementId.ifBlank { "ann_$publishedAtEpochMs" },
            title = announcementTitle,
            message = announcementMessage,
            highlightBadge = announcementBadge.ifBlank { "Plan Update" },
            effectiveNote = effectiveNote,
            changedSummary = changedSummary,
            aiGenerated = aiGenerated,
            publishedAtEpochMs = publishedAtEpochMs,
            publishedByUid = updatedByUid
        )
    }
}
