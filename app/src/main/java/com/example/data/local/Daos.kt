package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CloudFolderDao {
    @Query("SELECT * FROM cloud_folders ORDER BY name COLLATE NOCASE ASC")
    fun observeAllFolders(): Flow<List<CloudFolderEntity>>

    @Query("SELECT * FROM cloud_folders WHERE parentId = :parentId ORDER BY name COLLATE NOCASE ASC")
    fun observeFoldersInParent(parentId: String): Flow<List<CloudFolderEntity>>

    @Query("SELECT * FROM cloud_folders WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CloudFolderEntity?

    @Query("SELECT * FROM cloud_folders")
    suspend fun getAllSnapshot(): List<CloudFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: CloudFolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(folders: List<CloudFolderEntity>)

    @Query("DELETE FROM cloud_folders WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM cloud_folders")
    suspend fun clearAll()
}

@Dao
interface CloudFileDao {
    @Query("SELECT * FROM cloud_files ORDER BY CASE WHEN capturedAtMs > 0 THEN capturedAtMs WHEN addedAtMs > 0 THEN addedAtMs ELSE createdAtMs END DESC")
    fun observeAllFiles(): Flow<List<CloudFileEntity>>

    @Query("SELECT * FROM cloud_files WHERE isTrashed = 0 AND isPrivateSpace = 0 ORDER BY CASE WHEN capturedAtMs > 0 THEN capturedAtMs WHEN addedAtMs > 0 THEN addedAtMs ELSE createdAtMs END DESC")
    fun observeActivePublicFiles(): Flow<List<CloudFileEntity>>

    @Query("SELECT * FROM cloud_files WHERE isTrashed = 0 AND isPrivateSpace = 1 ORDER BY CASE WHEN capturedAtMs > 0 THEN capturedAtMs WHEN addedAtMs > 0 THEN addedAtMs ELSE createdAtMs END DESC")
    fun observePrivateSpaceFiles(): Flow<List<CloudFileEntity>>

    @Query("SELECT * FROM cloud_files WHERE isTrashed = 1 ORDER BY trashedAtMs DESC")
    fun observeTrashedFiles(): Flow<List<CloudFileEntity>>

    @Query("SELECT * FROM cloud_files WHERE isTrashed = 0 AND isFavorite = 1 AND isPrivateSpace = 0 ORDER BY CASE WHEN capturedAtMs > 0 THEN capturedAtMs WHEN addedAtMs > 0 THEN addedAtMs ELSE createdAtMs END DESC")
    fun observeFavoriteFiles(): Flow<List<CloudFileEntity>>

    @Query("SELECT * FROM cloud_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CloudFileEntity?

    @Query("SELECT * FROM cloud_files WHERE telegramMessageId = :messageId LIMIT 1")
    suspend fun getByTelegramMessageId(messageId: Long): CloudFileEntity?

    @Query("SELECT COUNT(*) FROM cloud_files WHERE telegramMessageId = :messageId")
    suspend fun countByTelegramMessageId(messageId: Long): Int

    @Query("SELECT * FROM cloud_files WHERE sha256Hash = :hash AND isTrashed = 0 LIMIT 1")
    suspend fun findActiveBySha256(hash: String): CloudFileEntity?

    @Query("SELECT * FROM cloud_files WHERE isTrashed = 0")
    suspend fun getAllActiveSnapshot(): List<CloudFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: CloudFileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(files: List<CloudFileEntity>)

    @Query("DELETE FROM cloud_files WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM cloud_files")
    suspend fun clearAll()
}

@Dao
interface PendingOperationDao {
    @Query("SELECT * FROM pending_operations WHERE status != 'COMPLETED' ORDER BY createdAtMs ASC")
    fun observeActiveOperations(): Flow<List<PendingOperationEntity>>

    @Query("SELECT * FROM pending_operations WHERE status IN ('QUEUED', 'FAILED') ORDER BY createdAtMs ASC")
    suspend fun getRunnableOperations(): List<PendingOperationEntity>

    @Query("SELECT * FROM pending_operations WHERE status != 'COMPLETED' ORDER BY createdAtMs ASC")
    suspend fun getActiveOperationsSnapshot(): List<PendingOperationEntity>

    @Query("SELECT * FROM pending_operations WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PendingOperationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(op: PendingOperationEntity)

    @Query("UPDATE pending_operations SET status = :status, updatedAtMs = :now WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM pending_operations WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM pending_operations WHERE targetFileId = :fileId AND operationType != 'DELETE_PERMANENT'")
    suspend fun deletePendingForFileExceptDelete(fileId: String)

    @Query("DELETE FROM pending_operations WHERE status = 'COMPLETED'")
    suspend fun clearCompleted()

    @Query("DELETE FROM pending_operations")
    suspend fun clearAll()
}

@Dao
interface BackupDao {
    @Query("SELECT * FROM backup_albums ORDER BY displayName ASC")
    fun observeAlbums(): Flow<List<BackupAlbumEntity>>

    @Query("SELECT * FROM backup_albums WHERE isEnabled = 1")
    suspend fun getEnabledAlbumsSnapshot(): List<BackupAlbumEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlbum(album: BackupAlbumEntity)

    @Query("DELETE FROM backup_albums WHERE treeUri = :treeUri")
    suspend fun deleteAlbum(treeUri: String)

    @Query("SELECT * FROM backup_history ORDER BY timestampMs DESC LIMIT 100")
    fun observeHistory(): Flow<List<BackupHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: BackupHistoryEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM backup_history WHERE sha256Hash = :hash AND status = 'BACKED_UP')")
    suspend fun hasBackedUpHash(hash: String): Boolean
}

@Dao
interface PricingTierDao {
    @Query("SELECT * FROM pricing_tiers ORDER BY sortOrder ASC, quotaBytes ASC")
    fun observeAllTiers(): Flow<List<PricingTierEntity>>

    @Query("SELECT * FROM pricing_tiers ORDER BY sortOrder ASC, quotaBytes ASC")
    suspend fun getAllSnapshot(): List<PricingTierEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tier: PricingTierEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tiers: List<PricingTierEntity>)

    @Query("DELETE FROM pricing_tiers WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ShareLinkDao {
    @Query("SELECT * FROM share_links ORDER BY createdAtMs DESC")
    fun observeAllLinks(): Flow<List<ShareLinkEntity>>

    @Query("SELECT * FROM share_links WHERE fileId = :fileId ORDER BY createdAtMs DESC")
    fun observeLinksForFile(fileId: String): Flow<List<ShareLinkEntity>>

    @Query("SELECT * FROM share_links WHERE token = :token LIMIT 1")
    suspend fun getByToken(token: String): ShareLinkEntity?

    @Query("SELECT * FROM share_links WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ShareLinkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(link: ShareLinkEntity)

    @Query("UPDATE share_links SET isRevoked = 1 WHERE id = :id")
    suspend fun revokeById(id: String)

    @Query("UPDATE share_links SET isRevoked = 1 WHERE fileId = :fileId")
    suspend fun revokeAllForFile(fileId: String)

    @Query("UPDATE share_links SET fileName = :newName WHERE fileId = :fileId")
    suspend fun updateFileNameForFile(fileId: String, newName: String)

    @Query("UPDATE share_links SET downloadCount = downloadCount + 1 WHERE id = :id")
    suspend fun incrementDownloadCount(id: String)

    @Query("DELETE FROM share_links WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface PartManifestDao {
    @Query("SELECT * FROM part_manifests ORDER BY updatedAtMs DESC")
    fun observeAllManifests(): Flow<List<PartManifestEntity>>

    @Query("SELECT * FROM part_manifests WHERE id = :manifestId LIMIT 1")
    suspend fun getManifestById(manifestId: String): PartManifestEntity?

    @Query("SELECT * FROM part_manifests WHERE fileId = :fileId LIMIT 1")
    suspend fun getManifestByFileId(fileId: String): PartManifestEntity?

    @Query("SELECT * FROM part_manifests WHERE wholeFileSha256 = :sha256 AND status = 'VERIFIED' LIMIT 1")
    suspend fun findVerifiedBySha256(sha256: String): PartManifestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertManifest(manifest: PartManifestEntity)

    @Query("DELETE FROM part_manifests WHERE id = :manifestId")
    suspend fun deleteManifest(manifestId: String)

    @Query("SELECT * FROM part_records WHERE manifestId = :manifestId ORDER BY partIndex ASC")
    suspend fun getPartsForManifest(manifestId: String): List<PartRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPart(part: PartRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertParts(parts: List<PartRecordEntity>)

    @Query("DELETE FROM part_records WHERE manifestId = :manifestId")
    suspend fun deletePartsForManifest(manifestId: String)
}

