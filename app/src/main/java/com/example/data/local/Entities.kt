package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.model.FileCategory

@Entity(
    tableName = "cloud_folders",
    indices = [Index("parentId"), Index("isPrivateSpace")]
)
data class CloudFolderEntity(
    @PrimaryKey val id: String,
    val parentId: String,
    val name: String,
    val isHidden: Boolean = false,
    val isPrivateSpace: Boolean = false,
    val createdAtMs: Long,
    val modifiedAtMs: Long,
    val remoteMessageId: Long? = null,
    val syncState: String = "SYNCED" // SYNCED, PENDING_SYNC, FAILED
)

@Entity(
    tableName = "cloud_files",
    indices = [
        Index("folderId"),
        Index("category"),
        Index("isTrashed"),
        Index("isPrivateSpace"),
        Index("sha256Hash"),
        Index("telegramMessageId")
    ]
)
data class CloudFileEntity(
    @PrimaryKey val id: String,
    val folderId: String,
    val name: String,
    val mimeType: String,
    val category: String = FileCategory.OTHER.name,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val modifiedAtMs: Long,
    val lastOpenedAtMs: Long = 0L,
    val telegramMessageId: Long? = null,
    val telegramFileId: Int? = null,
    val telegramRemoteFileId: String? = null,
    val thumbnailLocalPath: String? = null,
    val localCachedPath: String? = null,
    val isDownloadedOffline: Boolean = false,
    val isFavorite: Boolean = false,
    val isHiddenFromPhotos: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAtMs: Long? = null,
    val isPrivateSpace: Boolean = false,
    val isEncryptedClientSide: Boolean = false,
    val albumName: String? = null,
    val sha256Hash: String? = null,
    val syncState: String = "SYNCED", // SYNCED, PENDING_UPLOAD, UPLOADING, PENDING_META, FAILED
    val originalName: String = "",
    val capturedAtMs: Long = 0L,
    val addedAtMs: Long = 0L,
    val uploadedAtMs: Long = 0L,
    val partManifestId: String? = null
) {
    /**
     * Authoritative timeline timestamp for sorting & grouping:
     * prefers authentic capture date, then addedAt, then createdAt.
     */
    fun sortTimestampMs(): Long =
        capturedAtMs.takeIf { it > 0L }
            ?: addedAtMs.takeIf { it > 0L }
            ?: createdAtMs

    fun displayName(): String = com.example.util.FileNameUtils.resolveDisplayName(
        originalName = originalName,
        fallbackName = name,
        mimeType = mimeType,
        createdAtMs = sortTimestampMs()
    )

    fun exportFileName(): String = com.example.util.FileNameUtils.resolveExportFileName(
        originalName = originalName,
        fallbackName = name,
        mimeType = mimeType,
        createdAtMs = sortTimestampMs()
    )
}

@Entity(
    tableName = "pending_operations",
    indices = [Index("status"), Index("operationType"), Index("createdAtMs")]
)
data class PendingOperationEntity(
    @PrimaryKey val id: String,
    val operationType: String, // UPLOAD, DOWNLOAD, METADATA_SYNC, DELETE_PERMANENT
    val targetFileId: String? = null,
    val targetFolderId: String? = null,
    val displayName: String,
    val localPathOrUri: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long = 0L,
    val payloadJson: String = "",
    val status: String = "QUEUED", // QUEUED, RUNNING, PAUSED, FAILED, COMPLETED
    val progressPercent: Int = 0,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val requiresWifi: Boolean = false,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "backup_albums")
data class BackupAlbumEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val isEnabled: Boolean = true,
    val lastScannedAtMs: Long = 0L,
    val backedUpCount: Int = 0
)

@Entity(
    tableName = "backup_history",
    indices = [Index("timestampMs"), Index("sha256Hash")]
)
data class BackupHistoryEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val albumName: String,
    val sizeBytes: Long,
    val sha256Hash: String?,
    val status: String, // BACKED_UP, SKIPPED_DUPLICATE, FAILED
    val errorMessage: String? = null,
    val timestampMs: Long
)

@Entity(tableName = "pricing_tiers")
data class PricingTierEntity(
    @PrimaryKey val id: String,
    val label: String,
    val quotaBytes: Long,
    val monthlyPriceMmk: Long,
    val yearlyDiscountPercent: Int = 25,
    val promoLabel: String? = null,
    val promoDiscountPercent: Int = 0,
    val customDurationDays: Int? = null,
    val customPriceMmk: Long? = null,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0
)

@Entity(
    tableName = "share_links",
    indices = [Index("fileId"), Index(value = ["token"], unique = true)]
)
data class ShareLinkEntity(
    @PrimaryKey val id: String,
    val token: String,
    val fileId: String,
    val fileName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val botUsername: String = "",
    val webShareBaseUrl: String = "",
    val createdAtMs: Long,
    val expiresAtMs: Long? = null,
    val passwordHash: String = "",
    val passwordSalt: String = "",
    val maxDownloads: Int = 0, // 0 = unlimited
    val downloadCount: Int = 0,
    val viewOnly: Boolean = false,
    val isRevoked: Boolean = false
)

@Entity(
    tableName = "part_manifests",
    indices = [Index("fileId")]
)
data class PartManifestEntity(
    @PrimaryKey val id: String,
    val fileId: String,
    val originalName: String,
    val mimeType: String,
    val totalSizeBytes: Long,
    val wholeFileSha256: String,
    val partSizeBytes: Long,
    val partCount: Int,
    val manifestTelegramMessageId: Long? = null,
    val status: String = "PENDING", // PENDING, UPLOADING, VERIFIED, DOWNLOADING, FAILED
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "part_records",
    primaryKeys = ["manifestId", "partIndex"],
    indices = [Index("manifestId")]
)
data class PartRecordEntity(
    val manifestId: String,
    val partIndex: Int, // 1-based (.part001, .part002, ...)
    val partFileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val telegramMessageId: Long? = null,
    val telegramRemoteFileId: String? = null,
    val localTempPath: String? = null,
    val status: String = "PENDING", // PENDING, UPLOADED, DOWNLOADED, CORRUPTED, FAILED
    val retryCount: Int = 0,
    val lastError: String? = null
)

