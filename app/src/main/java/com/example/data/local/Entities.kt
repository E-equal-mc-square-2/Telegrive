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
    val isTrashed: Boolean = false,
    val trashedAtMs: Long? = null,
    val isPrivateSpace: Boolean = false,
    val isEncryptedClientSide: Boolean = false,
    val albumName: String? = null,
    val sha256Hash: String? = null,
    val syncState: String = "SYNCED" // SYNCED, PENDING_UPLOAD, UPLOADING, PENDING_META, FAILED
)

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
