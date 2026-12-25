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
import com.example.data.preview.MediaPreviewManager
import com.example.domain.model.FileCategory
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.StorageBreakdown
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.TelegramGateway
import com.example.security.PrivateSpaceCrypto
import com.example.util.FileNameUtils
import com.example.util.SafeFilePaths
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class CloudStorageRepository(
    private val context: Context,
    private val folderDao: CloudFolderDao,
    private val fileDao: CloudFileDao,
    private val pendingOpDao: PendingOperationDao,
    private val backupDao: BackupDao,
    private val telegramGateway: TelegramGateway,
    private val privateCrypto: PrivateSpaceCrypto,
    private val previewManager: MediaPreviewManager = MediaPreviewManager(context)
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val remoteThumbHints = ConcurrentHashMap<String, Pair<Int?, String?>>()
    private val inFlightThumbIds = ConcurrentHashMap.newKeySet<String>()
    private val thumbPrefetchSemaphore = Semaphore(2)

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
                IllegalStateException("KilooDrive Premium is locked. Activate or renew a license to upload files.")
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
        var rawDisplayName: String? = null
        var sizeBytes = 0L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) rawDisplayName = cursor.getString(nameIdx)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
            }
        }
        val mimeType = resolver.getType(uri) ?: "application/octet-stream"
        val now = System.currentTimeMillis()
        val displayName = FileNameUtils.resolveDisplayName(
            originalName = rawDisplayName,
            fallbackName = uri.lastPathSegment,
            mimeType = mimeType,
            createdAtMs = now
        )

        val stagingDir = File(context.filesDir, "telegrive_staging").apply { mkdirs() }
        val fileId = "fil_${UUID.randomUUID()}"
        val stagedFile = SafeFilePaths.resolveChildFile(stagingDir, "${fileId}_$displayName", fileId)
        resolver.openInputStream(uri)?.use { input ->
            stagedFile.outputStream().use { output -> input.copyTo(output) }
        } ?: return Result.failure(IllegalStateException("Could not read selected file."))

        val actualSize = if (sizeBytes > 0L) sizeBytes else stagedFile.length()
        val capturedAt = com.example.util.DateGroupUtils.extractCapturedAtMs(
            context = context,
            uri = uri,
            localFile = stagedFile,
            mimeType = mimeType
        ).takeIf { it > 0L } ?: now
        val sha256 = privateCrypto.sha256Hex(stagedFile)
        val category = FileCategory.fromMimeAndName(mimeType, displayName)

        val initialEntity = CloudFileEntity(
            id = fileId,
            folderId = folderId,
            name = displayName,
            originalName = displayName,
            mimeType = mimeType,
            category = category.name,
            sizeBytes = actualSize,
            createdAtMs = capturedAt,
            modifiedAtMs = now,
            localCachedPath = stagedFile.absolutePath,
            isDownloadedOffline = true,
            isPrivateSpace = isPrivateSpace,
            isEncryptedClientSide = isPrivateSpace && encryptClientSide,
            albumName = albumName,
            sha256Hash = sha256,
            syncState = "PENDING_UPLOAD",
            capturedAtMs = capturedAt,
            addedAtMs = now,
            uploadedAtMs = 0L
        )
        val thumbFile = previewManager.generateThumbnailIfSupported(initialEntity, stagedFile)
        val entity = initialEntity.copy(thumbnailLocalPath = thumbFile?.absolutePath)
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
        albumName: String? = null,
        originalName: String? = null
    ): CloudFileEntity {
        val now = System.currentTimeMillis()
        val capturedAtMs = com.example.util.DateGroupUtils.extractCapturedAtMs(
            context = context,
            uri = null,
            localFile = file,
            mimeType = mimeType
        ).takeIf { it > 0L } ?: file.lastModified().takeIf { it > 0L } ?: now
        val resolvedName = FileNameUtils.resolveDisplayName(
            originalName = originalName,
            fallbackName = file.name,
            mimeType = mimeType,
            createdAtMs = capturedAtMs
        )
        val sha256 = privateCrypto.sha256Hex(file)
        val initialEntity = CloudFileEntity(
            id = "fil_${UUID.randomUUID()}",
            folderId = folderId,
            name = resolvedName,
            originalName = resolvedName,
            mimeType = mimeType,
            category = FileCategory.fromMimeAndName(mimeType, resolvedName).name,
            sizeBytes = file.length(),
            createdAtMs = capturedAtMs,
            modifiedAtMs = now,
            localCachedPath = file.absolutePath,
            isDownloadedOffline = true,
            isPrivateSpace = isPrivateSpace,
            isEncryptedClientSide = isPrivateSpace && encryptClientSide,
            albumName = albumName,
            sha256Hash = sha256,
            syncState = "PENDING_UPLOAD",
            capturedAtMs = capturedAtMs,
            addedAtMs = now,
            uploadedAtMs = 0L
        )
        val thumbFile = previewManager.generateThumbnailIfSupported(initialEntity, file)
        val entity = initialEntity.copy(thumbnailLocalPath = thumbFile?.absolutePath)
        fileDao.upsert(entity)
        pendingOpDao.upsert(
            PendingOperationEntity(
                id = "op_${UUID.randomUUID()}",
                operationType = "UPLOAD",
                targetFileId = entity.id,
                targetFolderId = folderId,
                displayName = resolvedName,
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
        val cleanName = FileNameUtils.sanitizeOriginalName(newName, existing.displayName())
        val updated = existing.copy(
            name = cleanName,
            originalName = cleanName,
            category = FileCategory.fromMimeAndName(existing.mimeType, cleanName).name,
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
        val copyName = "Copy of ${existing.displayName()}"
        val copy = existing.copy(
            id = "fil_${UUID.randomUUID()}",
            folderId = targetFolderId,
            name = copyName,
            originalName = copyName,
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

    suspend fun toggleHiddenFromPhotos(fileId: String) {
        val existing = fileDao.getById(fileId) ?: return
        val updated = existing.copy(
            isHiddenFromPhotos = !existing.isHiddenFromPhotos,
            modifiedAtMs = System.currentTimeMillis(),
            syncState = "PENDING_META"
        )
        fileDao.upsert(updated)
        enqueueFilePatch(updated)
    }

    suspend fun removeOfflineCopy(fileId: String): Boolean {
        val existing = fileDao.getById(fileId) ?: return false
        if (existing.syncState != "SYNCED") return false
        existing.localCachedPath?.takeIf { it.isNotBlank() }?.let { path ->
            runCatching { File(path).delete() }
        }
        fileDao.upsert(
            existing.copy(
                localCachedPath = null,
                isDownloadedOffline = false
            )
        )
        return true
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
        val existing = fileDao.getById(fileId)
        pendingOpDao.deletePendingForFileExceptDelete(fileId)
        existing?.localCachedPath?.let { path ->
            runCatching { File(path).delete() }
        }
        previewManager.deleteThumbnail(fileId, existing?.thumbnailLocalPath)
        remoteThumbHints.remove(fileId)
        fileDao.deleteById(fileId)

        val now = System.currentTimeMillis()
        val envelope = RemoteMetadataEnvelope(
            opId = UUID.randomUUID().toString(),
            entityType = "DELETE",
            timestampMs = now,
            fileId = fileId,
            telegramMessageId = existing?.telegramMessageId
        )
        pendingOpDao.upsert(
            PendingOperationEntity(
                id = "op_${UUID.randomUUID()}",
                operationType = "DELETE_PERMANENT",
                targetFileId = fileId,
                displayName = "Delete '${existing?.displayName() ?: fileId}' permanently",
                payloadJson = json.encodeToString(envelope),
                createdAtMs = now,
                updatedAtMs = now
            )
        )
    }

    suspend fun downloadForOffline(file: CloudFileEntity, onProgress: (Int) -> Unit): Result<File> {
        val downloadsDir = File(context.filesDir, "telegrive_downloads").apply { mkdirs() }
        val previewDir = File(context.cacheDir, "telegrive_previews").apply { mkdirs() }
        val exportName = file.exportFileName()
        val destination = SafeFilePaths.resolveChildFile(downloadsDir, "${file.id}_$exportName", file.id)

        // If already cached and non-empty
        file.localCachedPath?.let { existingPath ->
            val cached = File(existingPath)
            if (cached.exists() && cached.length() > 0L) {
                if (file.isEncryptedClientSide) {
                    val decryptedFile = SafeFilePaths.resolveChildFile(previewDir, "dec_${file.id}_$exportName", "dec_${file.id}")
                    privateCrypto.decryptFile(cached, decryptedFile)
                    return Result.success(decryptedFile)
                }
                return Result.success(cached)
            }
        }

        val rawTarget = if (file.isEncryptedClientSide) {
            SafeFilePaths.resolveChildFile(downloadsDir, "${file.id}_enc.bin", "${file.id}_enc.bin")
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
                val decryptedFile = SafeFilePaths.resolveChildFile(previewDir, "dec_${file.id}_$exportName", "dec_${file.id}")
                privateCrypto.decryptFile(downloaded, decryptedFile)
            } else {
                val thumb = previewManager.generateThumbnailIfSupported(file, downloaded)
                if (thumb != null && file.thumbnailLocalPath != thumb.absolutePath) {
                    val latest = fileDao.getById(file.id) ?: file
                    fileDao.upsert(
                        latest.copy(
                            localCachedPath = downloaded.absolutePath,
                            isDownloadedOffline = true,
                            thumbnailLocalPath = thumb.absolutePath
                        )
                    )
                }
                downloaded
            }
        }
    }

    suspend fun ensureThumbnailForFile(
        file: CloudFileEntity,
        allowNetworkDownload: Boolean
    ): File? {
        if (file.isEncryptedClientSide) return null
        previewManager.existingThumbnailFor(file)?.let { existing ->
            if (file.thumbnailLocalPath != existing.absolutePath) {
                fileDao.getById(file.id)?.let { current ->
                    fileDao.upsert(current.copy(thumbnailLocalPath = existing.absolutePath))
                }
            }
            return existing
        }

        if (!inFlightThumbIds.add(file.id)) return null
        return try {
            // 1. Check already cached local file first (instant offline thumbnail generation)
            val localFile = file.localCachedPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            if (localFile != null) {
                val generated = previewManager.generateThumbnailIfSupported(file, localFile)
                if (generated != null) {
                    fileDao.getById(file.id)?.let { current ->
                        fileDao.upsert(current.copy(thumbnailLocalPath = generated.absolutePath))
                    }
                    return generated
                }
            }

            if (!allowNetworkDownload) return null

            thumbPrefetchSemaphore.withPermit {
                // Re-check after acquiring permit
                previewManager.existingThumbnailFor(file)?.let { return it }

                // 2. Try lightweight Telegram thumbnail (if available on TDLib record)
                val hint = remoteThumbHints[file.id]
                if (hint != null && ((hint.first ?: 0) > 0 || !hint.second.isNullOrBlank())) {
                    val thumbDest = previewManager.targetThumbnailFile(file.id)
                    val thumbRes = telegramGateway.downloadFile(
                        telegramFileId = hint.first,
                        telegramRemoteFileId = hint.second,
                        destinationFile = thumbDest,
                        onProgress = {}
                    )
                    val thumbFile = thumbRes.getOrNull()?.takeIf { it.exists() && it.length() > 0L }
                    if (thumbFile != null) {
                        fileDao.getById(file.id)?.let { current ->
                            fileDao.upsert(current.copy(thumbnailLocalPath = thumbFile.absolutePath))
                        }
                        return thumbFile
                    }
                }

                // 3. Fallback for cloud media without separate Telegram thumbnail: auto-fetch reasonable media sizes
                val ext = file.name.substringAfterLast('.', "").lowercase()
                val supportsThumb = file.category == FileCategory.IMAGE.name ||
                    file.category == FileCategory.VIDEO.name ||
                    file.category == FileCategory.AUDIO.name ||
                    ext == "pdf" ||
                    file.mimeType.equals("application/pdf", ignoreCase = true)
                val maxAutoDownloadBytes = when (file.category) {
                    FileCategory.IMAGE.name -> 25L * 1024L * 1024L
                    FileCategory.VIDEO.name -> 20L * 1024L * 1024L
                    else -> 15L * 1024L * 1024L
                }
                val hasRemoteRef = (file.telegramFileId ?: 0) > 0 || !file.telegramRemoteFileId.isNullOrBlank()
                if (supportsThumb && hasRemoteRef && file.sizeBytes in 1L..maxAutoDownloadBytes) {
                    downloadForOffline(file) {}.getOrNull()
                    return previewManager.existingThumbnailFor(file)
                }
                null
            }
        } finally {
            inFlightThumbIds.remove(file.id)
        }
    }

    suspend fun clearLocalDownloadCache(): Long {
        var reclaimed = 0L
        val active = fileDao.getAllActiveSnapshot()
        val protectedPaths = mutableSetOf<String>()
        pendingOpDao.getActiveOperationsSnapshot().forEach { op ->
            op.localPathOrUri?.takeIf { it.isNotBlank() }?.let { raw ->
                protectedPaths.add(runCatching { File(raw).canonicalPath }.getOrDefault(raw))
            }
        }
        active.filter { it.syncState != "SYNCED" }.forEach { item ->
            item.localCachedPath?.takeIf { it.isNotBlank() }?.let { raw ->
                protectedPaths.add(runCatching { File(raw).canonicalPath }.getOrDefault(raw))
            }
        }

        val dirs = listOf(
            File(context.filesDir, "telegrive_downloads"),
            File(context.cacheDir, "telegrive_previews"),
            File(context.filesDir, "telegrive_staging")
        )
        for (dir in dirs) {
            dir.listFiles()?.forEach { f ->
                val canon = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
                if (canon !in protectedPaths) {
                    reclaimed += f.length()
                    f.delete()
                }
            }
        }
        reclaimed += previewManager.clearAllThumbnails()
        for (item in active) {
            if ((item.isDownloadedOffline || item.thumbnailLocalPath != null) && item.syncState == "SYNCED") {
                val cachedPath = item.localCachedPath?.let { raw ->
                    runCatching { File(raw).canonicalPath }.getOrDefault(raw)
                }
                val stillProtected = cachedPath != null && cachedPath in protectedPaths
                fileDao.upsert(
                    item.copy(
                        isDownloadedOffline = stillProtected,
                        localCachedPath = if (stillProtected) item.localCachedPath else null,
                        thumbnailLocalPath = null
                    )
                )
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
            if ((remote.telegramThumbFileId ?: 0) > 0 || !remote.telegramThumbRemoteFileId.isNullOrBlank()) {
                remoteThumbHints[fileId] = remote.telegramThumbFileId to remote.telegramThumbRemoteFileId
            }
            val existing = fileDao.getById(fileId) ?: fileDao.getByTelegramMessageId(remote.telegramMessageId)
            val remoteModifiedAtMs = env?.modifiedAtMs ?: remote.createdAtMs
            val hasPendingLocalEdits = existing != null && (
                existing.syncState == "PENDING_META" ||
                    existing.syncState == "PENDING_UPLOAD" ||
                    (existing.syncState != "SYNCED" && existing.modifiedAtMs > remoteModifiedAtMs)
                )
            if (hasPendingLocalEdits) {
                // Keep local pending state intact while refreshing remote Telegram file handles if missing
                val needsRemoteHandle = existing.telegramMessageId == null || existing.telegramFileId == null
                if (needsRemoteHandle) {
                    fileDao.upsert(
                        existing.copy(
                            telegramMessageId = existing.telegramMessageId ?: remote.telegramMessageId,
                            telegramFileId = existing.telegramFileId ?: remote.telegramFileId,
                            telegramRemoteFileId = existing.telegramRemoteFileId ?: remote.telegramRemoteFileId
                        )
                    )
                }
                continue
            }

            val resolvedMime = env?.mimeType ?: remote.mimeType
            val resolvedCapturedAt = env?.capturedAtMs?.takeIf { it > 0L }
                ?: existing?.capturedAtMs?.takeIf { it > 0L }
                ?: env?.createdAtMs?.takeIf { it > 0L }
                ?: remote.createdAtMs
            val resolvedAddedAt = env?.addedAtMs?.takeIf { it > 0L }
                ?: existing?.addedAtMs?.takeIf { it > 0L }
                ?: resolvedCapturedAt
            val resolvedUploadedAt = env?.uploadedAtMs?.takeIf { it > 0L }
                ?: remote.createdAtMs.takeIf { it > 0L }
                ?: existing?.uploadedAtMs
                ?: 0L
            val resolvedName = FileNameUtils.resolveDisplayName(
                originalName = env?.originalName ?: env?.name ?: existing?.originalName,
                fallbackName = remote.fileName,
                mimeType = resolvedMime,
                createdAtMs = resolvedCapturedAt
            )
            val merged = CloudFileEntity(
                id = existing?.id ?: fileId,
                folderId = env?.parentFolderId ?: existing?.folderId ?: TelegriveConstants.ROOT_FOLDER_ID,
                name = resolvedName,
                originalName = resolvedName,
                mimeType = resolvedMime,
                category = FileCategory.fromMimeAndName(resolvedMime, resolvedName).name,
                sizeBytes = env?.sizeBytes ?: remote.sizeBytes,
                createdAtMs = resolvedCapturedAt,
                modifiedAtMs = remoteModifiedAtMs,
                lastOpenedAtMs = existing?.lastOpenedAtMs ?: 0L,
                telegramMessageId = remote.telegramMessageId,
                telegramFileId = remote.telegramFileId,
                telegramRemoteFileId = remote.telegramRemoteFileId,
                thumbnailLocalPath = existing?.thumbnailLocalPath
                    ?: previewManager.existingThumbnailFor(
                        CloudFileEntity(
                            id = existing?.id ?: fileId,
                            folderId = "",
                            name = resolvedName,
                            originalName = resolvedName,
                            mimeType = resolvedMime,
                            sizeBytes = 0L,
                            createdAtMs = 0L,
                            modifiedAtMs = 0L,
                            isEncryptedClientSide = env?.isEncryptedClientSide ?: existing?.isEncryptedClientSide ?: false
                        )
                    )?.absolutePath,
                localCachedPath = existing?.localCachedPath,
                isDownloadedOffline = existing?.isDownloadedOffline ?: false,
                isFavorite = env?.isFavorite ?: existing?.isFavorite ?: false,
                isHiddenFromPhotos = env?.isHiddenFromPhotos ?: existing?.isHiddenFromPhotos ?: false,
                isTrashed = env?.isTrashed ?: existing?.isTrashed ?: false,
                isPrivateSpace = env?.isPrivateSpace ?: existing?.isPrivateSpace ?: false,
                isEncryptedClientSide = env?.isEncryptedClientSide ?: existing?.isEncryptedClientSide ?: false,
                albumName = env?.albumName ?: existing?.albumName,
                sha256Hash = env?.sha256Hash ?: existing?.sha256Hash,
                syncState = "SYNCED",
                capturedAtMs = resolvedCapturedAt,
                addedAtMs = resolvedAddedAt,
                uploadedAtMs = resolvedUploadedAt
            )
            fileDao.upsert(merged)
        }

        // 3. Apply FILE_PATCH envelopes after file discovery
        for (env in snapshot.metadataEnvelopes) {
            if (env.entityType == "FILE_PATCH") {
                val fid = env.fileId ?: continue
                val target = fileDao.getById(fid) ?: continue
                val isLocallyPending = target.syncState == "PENDING_META" || target.syncState == "PENDING_UPLOAD"
                if (!isLocallyPending && env.timestampMs >= target.modifiedAtMs) {
                    val newName = FileNameUtils.resolveDisplayName(
                        originalName = env.originalName ?: env.name,
                        fallbackName = target.displayName(),
                        mimeType = target.mimeType,
                        createdAtMs = target.createdAtMs
                    )
                    fileDao.upsert(
                        target.copy(
                            folderId = env.parentFolderId ?: target.folderId,
                            name = newName,
                            originalName = newName,
                            category = FileCategory.fromMimeAndName(target.mimeType, newName).name,
                            modifiedAtMs = env.modifiedAtMs ?: env.timestampMs,
                            isFavorite = env.isFavorite ?: target.isFavorite,
                            isHiddenFromPhotos = env.isHiddenFromPhotos ?: target.isHiddenFromPhotos,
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

    /**
     * One-time safe recovery for pre-existing rows whose `name` was saved with a UUID staging prefix
     * or bare UUID. Never deletes files; only restores human-readable `originalName`/`name`.
     */
    suspend fun repairLegacyUuidFileNames(): Int {
        val active = fileDao.getAllActiveSnapshot()
        var repairedCount = 0
        for (file in active) {
            val clean = FileNameUtils.resolveDisplayName(
                originalName = file.originalName,
                fallbackName = file.name,
                mimeType = file.mimeType,
                createdAtMs = file.createdAtMs
            )
            if (clean != file.name || file.originalName.isBlank() || file.originalName != clean) {
                fileDao.upsert(
                    file.copy(
                        name = clean,
                        originalName = clean,
                        category = FileCategory.fromMimeAndName(file.mimeType, clean).name
                    )
                )
                repairedCount++
            }
        }
        return repairedCount
    }

    /**
     * Recomputes missing capturedAtMs/addedAtMs/uploadedAtMs from local EXIF/video metadata
     * or createdAtMs without moving or deleting any files.
     */
    suspend fun recomputeCapturedDatesAndResort(): Int {
        val active = fileDao.getAllActiveSnapshot()
        var updatedCount = 0
        for (file in active) {
            val localFile = file.localCachedPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            val extractedCaptured = if (file.capturedAtMs <= 0L && localFile != null) {
                com.example.util.DateGroupUtils.extractCapturedAtMs(
                    context = context,
                    uri = null,
                    localFile = localFile,
                    mimeType = file.mimeType
                )
            } else {
                0L
            }
            val nextCaptured = when {
                file.capturedAtMs > 0L -> file.capturedAtMs
                extractedCaptured > 0L -> extractedCaptured
                file.createdAtMs > 0L -> file.createdAtMs
                else -> file.modifiedAtMs
            }
            val nextAdded = file.addedAtMs.takeIf { it > 0L } ?: file.createdAtMs.takeIf { it > 0L } ?: nextCaptured
            val nextUploaded = if (file.uploadedAtMs <= 0L && file.syncState == "SYNCED") file.modifiedAtMs else file.uploadedAtMs
            if (nextCaptured != file.capturedAtMs || nextAdded != file.addedAtMs || nextUploaded != file.uploadedAtMs) {
                fileDao.upsert(
                    file.copy(
                        capturedAtMs = nextCaptured,
                        addedAtMs = nextAdded,
                        uploadedAtMs = nextUploaded
                    )
                )
                updatedCount++
            }
        }
        return updatedCount
    }

    private suspend fun enqueueFilePatch(file: CloudFileEntity) {
        val now = System.currentTimeMillis()
        val display = file.displayName()
        val envelope = RemoteMetadataEnvelope(
            opId = UUID.randomUUID().toString(),
            entityType = "FILE_PATCH",
            timestampMs = now,
            fileId = file.id,
            parentFolderId = file.folderId,
            name = display,
            originalName = display,
            modifiedAtMs = file.modifiedAtMs,
            isFavorite = file.isFavorite,
            isHiddenFromPhotos = file.isHiddenFromPhotos,
            isTrashed = file.isTrashed,
            isPrivateSpace = file.isPrivateSpace
        )
        enqueueMetadataSync(envelope, "Sync metadata for '$display'")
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
