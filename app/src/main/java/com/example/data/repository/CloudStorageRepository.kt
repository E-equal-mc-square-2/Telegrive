package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.BackupAlbumEntity
import com.example.data.local.BackupDao
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.CloudFileDao
import com.example.data.local.CloudFileEntity
import com.example.data.local.CloudFolderDao
import com.example.data.local.CloudFolderEntity
import com.example.data.local.PendingOperationDao
import com.example.data.local.PendingOperationEntity
import com.example.domain.model.FileCategory
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.StorageBreakdown
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.TelegramGateway
import com.example.security.PrivateSpaceCrypto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class CloudStorageRepository(
    private val context: Context,
    private val folderDao: CloudFolderDao,
    private val fileDao: CloudFileDao,
    private val pendingOpDao: PendingOperationDao,
    private val backupDao: BackupDao,
    private val telegramGateway: TelegramGateway,
    private val privateCrypto: PrivateSpaceCrypto
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val allFolders: Flow<List<CloudFolderEntity>> = folderDao.observeAllFolders()
    val activePublicFiles: Flow<List<CloudFileEntity>> = fileDao.observeActivePublicFiles()
    val privateSpaceFiles: Flow<List<CloudFileEntity>> = fileDao.observePrivateSpaceFiles()
    val trashedFiles: Flow<List<CloudFileEntity>> = fileDao.observeTrashedFiles()
    val favoriteFiles: Flow<List<CloudFileEntity>> = fileDao.observeFavoriteFiles()
    val pendingOperations: Flow<List<PendingOperationEntity>> = pendingOpDao.observeActiveOperations()
    val backupAlbums: Flow<List<BackupAlbumEntity>> = backupDao.observeAlbums()
    val backupHistory: Flow<List<BackupHistoryEntity>> = backupDao.observeHistory()

    suspend fun ensureDefaultFolders() {
        val now = System.currentTimeMillis()
        if (folderDao.getById(TelegriveConstants.ROOT_FOLDER_ID) == null) {
            folderDao.upsert(
                CloudFolderEntity(
                    id = TelegriveConstants.ROOT_FOLDER_ID,
                    parentId = "",
                    name = "My Cloud Drive",
                    createdAtMs = now,
                    modifiedAtMs = now
                )
            )
        }
        if (folderDao.getById(TelegriveConstants.PRIVATE_SPACE_FOLDER_ID) == null) {
            folderDao.upsert(
                CloudFolderEntity(
                    id = TelegriveConstants.PRIVATE_SPACE_FOLDER_ID,
                    parentId = TelegriveConstants.ROOT_FOLDER_ID,
                    name = "Private Space",
                    isHidden = true,
                    isPrivateSpace = true,
                    createdAtMs = now,
                    modifiedAtMs = now
                )
            )
        }
    }

    fun observeStorageBreakdown(totalQuotaBytes: Long): Flow<StorageBreakdown> {
        return combine(fileDao.observeAllFiles(), folderDao.observeAllFolders()) { files, folders ->
            val active = files.filter { !it.isTrashed }
            // Duplicate-aware accounting: group identical non-null SHA-256 hashes if uploaded multiple times
            val seenHashes = HashSet<String>()
            var uniqueUsedBytes = 0L
            var dedupSavedBytes = 0L
            val byCategory = mutableMapOf<FileCategory, Long>()
            val byFolder = mutableMapOf<String, Long>()
            val folderNames = folders.associate { it.id to it.name }

            for (file in active) {
                val category = runCatching { FileCategory.valueOf(file.category) }
                    .getOrDefault(FileCategory.OTHER)
                val hash = file.sha256Hash
                val countedSize = if (!hash.isNullOrBlank() && !seenHashes.add(hash)) {
                    dedupSavedBytes += file.sizeBytes
                    0L
                } else {
                    file.sizeBytes
                }
                uniqueUsedBytes += countedSize
                byCategory[category] = (byCategory[category] ?: 0L) + file.sizeBytes
                val fName = folderNames[file.folderId] ?: "My Cloud Drive"
                byFolder[fName] = (byFolder[fName] ?: 0L) + file.sizeBytes
            }

            StorageBreakdown(
                totalQuotaBytes = totalQuotaBytes,
                usedBytes = uniqueUsedBytes,
                byCategoryBytes = byCategory,
                byFolderBytes = byFolder,
                deduplicatedSavedBytes = dedupSavedBytes
            )
        }
    }

    suspend fun currentUsedBytesSnapshot(): Long {
        val active = fileDao.getAllActiveSnapshot()
        val seenHashes = HashSet<String>()
        var total = 0L
        for (file in active) {
            val hash = file.sha256Hash
            if (hash.isNullOrBlank() || seenHashes.add(hash)) {
                total += file.sizeBytes
            }
        }
        return total
    }

    /**
     * Validates single or batch upload sizes against remaining license storage quota
     * and Telegram's technical single-file limit.
     */
    suspend fun validateUploadSizes(
        fileSizes: List<Long>,
        totalQuotaBytes: Long,
        isPremiumUnlocked: Boolean
    ): Result<Unit> {
        if (!isPremiumUnlocked) {
            return Result.failure(
                IllegalStateException("Telegrive Premium is locked. Activate or renew a license to upload files.")
            )
        }
        if (fileSizes.any { it > TelegriveConstants.TELEGRAM_STANDARD_MAX_FILE_BYTES }) {
            return Result.failure(
                IllegalArgumentException("One or more files exceed Telegram's 2 GB standard file size limit.")
            )
        }
        val used = currentUsedBytesSnapshot()
        val batchTotal = fileSizes.sum()
        if (used + batchTotal > totalQuotaBytes) {
            val remaining = (totalQuotaBytes - used).coerceAtLeast(0L)
            return Result.failure(
                IllegalStateException("Insufficient storage quota. Batch requires $batchTotal bytes, but only $remaining bytes remain.")
            )
        }
        return Result.success(Unit)
    }

    suspend fun createFolder(name: String, parentId: String, isPrivateSpace: Boolean = false): CloudFolderEntity {
        val now = System.currentTimeMillis()
        val folder = CloudFolderEntity(
            id = "fld_${UUID.randomUUID()}",
            parentId = parentId,
            name = name.trim(),
            isPrivateSpace = isPrivateSpace,
            isHidden = isPrivateSpace,
            createdAtMs = now,
            modifiedAtMs = now,
            syncState = "PENDING_SYNC"
        )
        folderDao.upsert(folder)
        enqueueMetadataSync(
            RemoteMetadataEnvelope(
                opId = UUID.randomUUID().toString(),
                entityType = "FOLDER",
                timestampMs = now,
                folderId = folder.id,
                parentFolderId = folder.parentId,
                name = folder.name,
                createdAtMs = now,
                modifiedAtMs = now,
                isPrivateSpace = isPrivateSpace
            ),
            displayName = "Sync folder '${folder.name}'"
        )
        return folder
    }

    suspend fun queueUploadFromUri(
        uri: Uri,
        folderId: String,
        isPrivateSpace: Boolean,
        encryptClientSide: Boolean,
        requiresWifi: Boolean,
        albumName: String? = null
    ): Result<CloudFileEntity> {
        val resolver = context.contentResolver
        var displayName = "file_${System.currentTimeMillis()}"
        var sizeBytes = 0L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) displayName = cursor.getString(nameIdx)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
            }
        }
        val mimeType = resolver.getType(uri) ?: "application/octet-stream"

        val stagingDir = File(context.filesDir, "telegrive_staging").apply { mkdirs() }
        val fileId = "fil_${UUID.randomUUID()}"
        val stagedFile = File(stagingDir, "${fileId}_$displayName")
        resolver.openInputStream(uri)?.use { input ->
            stagedFile.outputStream().use { output -> input.copyTo(output) }
        } ?: return Result.failure(IllegalStateException("Could not read selected file."))

        val actualSize = if (sizeBytes > 0L) sizeBytes else stagedFile.length()
        val sha256 = privateCrypto.sha256Hex(stagedFile)
        val now = System.currentTimeMillis()
        val category = FileCategory.fromMimeAndName(mimeType, displayName)

        val entity = CloudFileEntity(
            id = fileId,
            folderId = folderId,
            name = displayName,
            mimeType = mimeType,
            category = category.name,
            sizeBytes = actualSize,
            createdAtMs = now,
            modifiedAtMs = now,
            localCachedPath = stagedFile.absolutePath,
            isDownloadedOffline = true,
            isPrivateSpace = isPrivateSpace,
            isEncryptedClientSide = isPrivateSpace && encryptClientSide,
            albumName = albumName,
            sha256Hash = sha256,
            syncState = "PENDING_UPLOAD"
        )
        fileDao.upsert(entity)

        pendingOpDao.upsert(
            PendingOperationEntity(
                id = "op_${UUID.randomUUID()}",
                operationType = "UPLOAD",
                targetFileId = entity.id,
                targetFolderId = folderId,
                displayName = displayName,
                localPathOrUri = stagedFile.absolutePath,
                mimeType = mimeType,
                sizeBytes = actualSize,
                requiresWifi = requiresWifi,
                createdAtMs = now,
                updatedAtMs = now
            )
        )
        return Result.success(entity)
    }

    suspend fun queueLocalFileUpload(
        file: File,
        mimeType: String,
        folderId: String,
        isPrivateSpace: Boolean,
        encryptClientSide: Boolean,
        requiresWifi: Boolean,
        albumName: String? = null
    ): CloudFileEntity {
        val now = System.currentTimeMillis()
        val sha256 = privateCrypto.sha256Hex(file)
        val entity = CloudFileEntity(
            id = "fil_${UUID.randomUUID()}",
            folderId = folderId,
            name = file.name,
            mimeType = mimeType,
            category = FileCategory.fromMimeAndName(mimeType, file.name).name,
            sizeBytes = file.length(),
            createdAtMs = file.lastModified().takeIf { it > 0L } ?: now,
            modifiedAtMs = now,
            localCachedPath = file.absolutePath,
            isDownloadedOffline = true,
            isPrivateSpace = isPrivateSpace,
            isEncryptedClientSide = isPrivateSpace && encryptClientSide,
            albumName = albumName,
            sha256Hash = sha256,
            syncState = "PENDING_UPLOAD"
        )
        fileDao.upsert(entity)
        pendingOpDao.upsert(
            PendingOperationEntity(
                id = "op_${UUID.randomUUID()}",
                operationType = "UPLOAD",
                targetFileId = entity.id,
                targetFolderId = folderId,
                displayName = file.name,
                localPathOrUri = file.absolutePath,
                mimeType = mimeType,
                sizeBytes = file.length(),
                requiresWifi = requiresWifi,
                createdAtMs = now,
                updatedAtMs = now
            )
        )
        return entity
    }

    suspend fun renameFile(fileId: String, newName: String) {
        val existing = fileDao.getById(fileId) ?: return
        val now = System.currentTimeMillis()
        val updated = existing.copy(
            name = newName.trim(),
            category = FileCategory.fromMimeAndName(existing.mimeType, newName.trim()).name,
            modifiedAtMs = now,
            syncState = "PENDING_META"
        )
        fileDao.upsert(updated)
        enqueueFilePatch(updated)
    }

    suspend fun moveFile(fileId: String, targetFolderId: String, markPrivate: Boolean? = null) {
        val existing = fileDao.getById(fileId) ?: return
        val now = System.currentTimeMillis()
        val updated = existing.copy(
            folderId = targetFolderId,
            isPrivateSpace = markPrivate ?: (targetFolderId == TelegriveConstants.PRIVATE_SPACE_FOLDER_ID || existing.isPrivateSpace),
            modifiedAtMs = now,
            syncState = "PENDING_META"
        )
        fileDao.upsert(updated)
        enqueueFilePatch(updated)
    }

    suspend fun copyFile(fileId: String, targetFolderId: String) {
        val existing = fileDao.getById(fileId) ?: return
        val now = System.currentTimeMillis()
        val copy = existing.copy(
            id = "fil_${UUID.randomUUID()}",
            folderId = targetFolderId,
            name = "Copy of ${existing.name}",
            createdAtMs = now,
            modifiedAtMs = now,
            syncState = "PENDING_META"
        )
        fileDao.upsert(copy)
        enqueueFilePatch(copy)
    }

    suspend fun toggleFavorite(fileId: String) {
        val existing = fileDao.getById(fileId) ?: return
        val updated = existing.copy(
            isFavorite = !existing.isFavorite,
            modifiedAtMs = System.currentTimeMillis(),
            syncState = "PENDING_META"
        )
        fileDao.upsert(updated)
        enqueueFilePatch(updated)
    }

    suspend fun markOpened(fileId: String) {
        val existing = fileDao.getById(fileId) ?: return
        fileDao.upsert(existing.copy(lastOpenedAtMs = System.currentTimeMillis()))
    }

    /**
     * Moves item to Trash without destroying the remote Telegram message.
     */
    suspend fun moveToTrash(fileId: String) {
        val existing = fileDao.getById(fileId) ?: return
        val now = System.currentTimeMillis()
        val trashed = existing.copy(
            isTrashed = true,
            trashedAtMs = now,
            modifiedAtMs = now,
            syncState = "PENDING_META"
        )
        fileDao.upsert(trashed)
        enqueueFilePatch(trashed)
    }

    suspend fun restoreFromTrash(fileId: String) {
        val existing = fileDao.getById(fileId) ?: return
        val now = System.currentTimeMillis()
        val restored = existing.copy(
            isTrashed = false,
            trashedAtMs = null,
            modifiedAtMs = now,
            syncState = "PENDING_META"
        )
        fileDao.upsert(restored)
        enqueueFilePatch(restored)
    }

    /**
     * Explicit user permanent deletion: deletes local record, local cache, and queues remote Telegram message deletion.
     */
    suspend fun deletePermanently(fileId: String) {
        val existing = fileDao.getById(fileId) ?: return
        existing.localCachedPath?.let { path ->
            runCatching { File(path).delete() }
        }
        fileDao.deleteById(fileId)

        val now = System.currentTimeMillis()
        val envelope = RemoteMetadataEnvelope(
            opId = UUID.randomUUID().toString(),
            entityType = "DELETE",
            timestampMs = now,
            fileId = existing.id,
            telegramMessageId = existing.telegramMessageId
        )
        pendingOpDao.upsert(
            PendingOperationEntity(
                id = "op_${UUID.randomUUID()}",
                operationType = "DELETE_PERMANENT",
                targetFileId = existing.id,
                displayName = "Delete '${existing.name}' permanently",
                payloadJson = json.encodeToString(envelope),
                createdAtMs = now,
                updatedAtMs = now
            )
        )
    }

    suspend fun downloadForOffline(file: CloudFileEntity, onProgress: (Int) -> Unit): Result<File> {
        val downloadsDir = File(context.filesDir, "telegrive_downloads").apply { mkdirs() }
        val destination = File(downloadsDir, "${file.id}_${file.name}")

        // If already cached and non-empty
        file.localCachedPath?.let { existingPath ->
            val cached = File(existingPath)
            if (cached.exists() && cached.length() > 0L) {
                if (file.isEncryptedClientSide) {
                    val decryptedFile = File(context.cacheDir, "telegrive_previews/dec_${file.id}_${file.name}")
                    privateCrypto.decryptFile(cached, decryptedFile)
                    return Result.success(decryptedFile)
                }
                return Result.success(cached)
            }
        }

        val rawTarget = if (file.isEncryptedClientSide) {
            File(downloadsDir, "${file.id}_enc.bin")
        } else {
            destination
        }

        val dlResult = telegramGateway.downloadFile(
            telegramFileId = file.telegramFileId,
            telegramRemoteFileId = file.telegramRemoteFileId,
            destinationFile = rawTarget,
            onProgress = onProgress
        )

        return dlResult.mapCatching { downloaded ->
            fileDao.upsert(
                file.copy(
                    localCachedPath = downloaded.absolutePath,
                    isDownloadedOffline = true
                )
            )
            if (file.isEncryptedClientSide) {
                val decryptedFile = File(context.cacheDir, "telegrive_previews/dec_${file.id}_${file.name}")
                privateCrypto.decryptFile(downloaded, decryptedFile)
            } else {
                downloaded
            }
        }
    }

    suspend fun clearLocalDownloadCache(): Long {
        var reclaimed = 0L
        val dirs = listOf(
            File(context.filesDir, "telegrive_downloads"),
            File(context.cacheDir, "telegrive_previews"),
            File(context.filesDir, "telegrive_staging")
        )
        for (dir in dirs) {
            dir.listFiles()?.forEach { f ->
                reclaimed += f.length()
                f.delete()
            }
        }
        val active = fileDao.getAllActiveSnapshot()
        for (item in active) {
            if (item.isDownloadedOffline && item.syncState == "SYNCED") {
                fileDao.upsert(item.copy(isDownloadedOffline = false, localCachedPath = null))
            }
        }
        return reclaimed
    }

    suspend fun addBackupAlbum(treeUri: String, displayName: String) {
        backupDao.upsertAlbum(
            BackupAlbumEntity(
                treeUri = treeUri,
                displayName = displayName,
                isEnabled = true
            )
        )
    }

    suspend fun toggleBackupAlbum(album: BackupAlbumEntity) {
        backupDao.upsertAlbum(album.copy(isEnabled = !album.isEnabled))
    }

    suspend fun removeBackupAlbum(treeUri: String) {
        backupDao.deleteAlbum(treeUri)
    }

    suspend fun reconcileRemoteSnapshot(
        channelId: Long
    ): Result<Int> {
        val snapshot = telegramGateway.fetchChannelHistory(channelId).getOrElse {
            return Result.failure(it)
        }
        ensureDefaultFolders()

        // 1. Apply folder metadata envelopes in chronological order
        for (env in snapshot.metadataEnvelopes) {
            when (env.entityType) {
                "FOLDER" -> {
                    val fid = env.folderId ?: continue
                    val existing = folderDao.getById(fid)
                    if (existing == null || env.timestampMs >= existing.modifiedAtMs) {
                        folderDao.upsert(
                            CloudFolderEntity(
                                id = fid,
                                parentId = env.parentFolderId ?: TelegriveConstants.ROOT_FOLDER_ID,
                                name = env.name ?: "Folder",
                                isPrivateSpace = env.isPrivateSpace ?: false,
                                isHidden = env.isPrivateSpace ?: false,
                                createdAtMs = env.createdAtMs ?: env.timestampMs,
                                modifiedAtMs = env.modifiedAtMs ?: env.timestampMs,
                                syncState = "SYNCED"
                            )
                        )
                    }
                }
                "DELETE" -> {
                    val fid = env.fileId ?: continue
                    fileDao.deleteById(fid)
                }
            }
        }

        // 2. Reconcile remote document messages
        for (remote in snapshot.files) {
            val env = remote.captionEnvelope
            val fileId = env?.fileId ?: "tg_${remote.telegramMessageId}"
            val existing = fileDao.getById(fileId) ?: fileDao.getByTelegramMessageId(remote.telegramMessageId)
            val resolvedName = env?.name ?: remote.fileName
            val resolvedMime = env?.mimeType ?: remote.mimeType
            val merged = CloudFileEntity(
                id = existing?.id ?: fileId,
                folderId = env?.parentFolderId ?: existing?.folderId ?: TelegriveConstants.ROOT_FOLDER_ID,
                name = resolvedName,
                mimeType = resolvedMime,
                category = FileCategory.fromMimeAndName(resolvedMime, resolvedName).name,
                sizeBytes = env?.sizeBytes ?: remote.sizeBytes,
                createdAtMs = env?.createdAtMs ?: remote.createdAtMs,
                modifiedAtMs = env?.modifiedAtMs ?: remote.createdAtMs,
                lastOpenedAtMs = existing?.lastOpenedAtMs ?: 0L,
                telegramMessageId = remote.telegramMessageId,
                telegramFileId = remote.telegramFileId,
                telegramRemoteFileId = remote.telegramRemoteFileId,
                localCachedPath = existing?.localCachedPath,
                isDownloadedOffline = existing?.isDownloadedOffline ?: false,
                isFavorite = env?.isFavorite ?: existing?.isFavorite ?: false,
                isTrashed = env?.isTrashed ?: existing?.isTrashed ?: false,
                isPrivateSpace = env?.isPrivateSpace ?: existing?.isPrivateSpace ?: false,
                isEncryptedClientSide = env?.isEncryptedClientSide ?: existing?.isEncryptedClientSide ?: false,
                albumName = env?.albumName ?: existing?.albumName,
                sha256Hash = env?.sha256Hash ?: existing?.sha256Hash,
                syncState = "SYNCED"
            )
            fileDao.upsert(merged)
        }

        // 3. Apply FILE_PATCH envelopes after file discovery
        for (env in snapshot.metadataEnvelopes) {
            if (env.entityType == "FILE_PATCH") {
                val fid = env.fileId ?: continue
                val target = fileDao.getById(fid) ?: continue
                if (env.timestampMs >= target.modifiedAtMs) {
                    val newName = env.name ?: target.name
                    fileDao.upsert(
                        target.copy(
                            folderId = env.parentFolderId ?: target.folderId,
                            name = newName,
                            category = FileCategory.fromMimeAndName(target.mimeType, newName).name,
                            modifiedAtMs = env.modifiedAtMs ?: env.timestampMs,
                            isFavorite = env.isFavorite ?: target.isFavorite,
                            isTrashed = env.isTrashed ?: target.isTrashed,
                            isPrivateSpace = env.isPrivateSpace ?: target.isPrivateSpace,
                            syncState = "SYNCED"
                        )
                    )
                }
            }
        }

        return Result.success(snapshot.files.size)
    }

    private suspend fun enqueueFilePatch(file: CloudFileEntity) {
        val now = System.currentTimeMillis()
        val envelope = RemoteMetadataEnvelope(
            opId = UUID.randomUUID().toString(),
            entityType = "FILE_PATCH",
            timestampMs = now,
            fileId = file.id,
            parentFolderId = file.folderId,
            name = file.name,
            modifiedAtMs = file.modifiedAtMs,
            isFavorite = file.isFavorite,
            isTrashed = file.isTrashed,
            isPrivateSpace = file.isPrivateSpace
        )
        enqueueMetadataSync(envelope, "Sync metadata for '${file.name}'")
    }

    private suspend fun enqueueMetadataSync(envelope: RemoteMetadataEnvelope, displayName: String) {
        val now = System.currentTimeMillis()
        pendingOpDao.upsert(
            PendingOperationEntity(
                id = "op_${UUID.randomUUID()}",
                operationType = "METADATA_SYNC",
                targetFileId = envelope.fileId,
                targetFolderId = envelope.folderId,
                displayName = displayName,
                payloadJson = json.encodeToString(envelope),
                createdAtMs = now,
                updatedAtMs = now
            )
        )
    }
}
