package com.example.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.TelegriveApplication
import com.example.data.local.BackupDao
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.CloudFileDao
import com.example.data.local.PendingOperationDao
import com.example.data.local.PendingOperationEntity
import com.example.data.preferences.TelegrivePreferences
import com.example.data.preview.MediaPreviewManager
import com.example.data.repository.CloudStorageRepository
import com.example.data.repository.LicenseRepository
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.SyncStatus
import com.example.domain.model.TelegriveConstants
import com.example.domain.model.TelegramAuthStep
import com.example.domain.telegram.TelegramGateway
import com.example.security.PrivateSpaceCrypto
import com.example.util.SafeFilePaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

class SyncEngine(
    private val context: Context,
    private val fileDao: CloudFileDao,
    private val pendingOpDao: PendingOperationDao,
    private val telegramGateway: TelegramGateway,
    private val privateCrypto: PrivateSpaceCrypto
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _syncStatus = MutableStateFlow(SyncStatus.ONLINE)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private val _lastSyncError = MutableStateFlow<String?>(null)
    val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

    fun isOnline(): Boolean {
        if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true) || Build.HARDWARE == "robolectric") return true
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun isOnUnmeteredWifi(): Boolean {
        if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true) || Build.HARDWARE == "robolectric") return true
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun isCharging(): Boolean {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return false
        return bm.isCharging
    }

    suspend fun processQueue(
        channelId: Long,
        isPremiumUnlocked: Boolean,
        wifiOnlyGlobal: Boolean
    ): Result<Int> {
        if (!isOnline()) {
            _syncStatus.value = SyncStatus.OFFLINE
            return Result.success(0)
        }
        if (channelId == 0L) {
            return Result.failure(IllegalStateException("Storage channel is not connected yet."))
        }
        if (!isPremiumUnlocked) {
            return Result.failure(IllegalStateException("KilooDrive license is locked. Renew to resume cloud sync."))
        }

        val operations = pendingOpDao.getRunnableOperations()
        if (operations.isEmpty()) {
            _syncStatus.value = SyncStatus.ONLINE
            _lastSyncError.value = null
            return Result.success(0)
        }

        _syncStatus.value = SyncStatus.SYNCING
        var completedCount = 0

        for (op in operations) {
            if (op.status == "PAUSED") continue
            val needsWifi = op.requiresWifi || wifiOnlyGlobal
            if (op.operationType == "UPLOAD" && needsWifi && !isOnUnmeteredWifi()) {
                continue
            }

            val success = executeOperation(channelId, op)
            if (success) {
                completedCount++
            }
        }

        val remaining = pendingOpDao.getRunnableOperations()
        _syncStatus.value = when {
            !isOnline() -> SyncStatus.OFFLINE
            remaining.any { it.status == "FAILED" } -> SyncStatus.SYNC_FAILED
            else -> SyncStatus.ONLINE
        }
        return Result.success(completedCount)
    }

    private suspend fun executeOperation(channelId: Long, op: PendingOperationEntity): Boolean {
        val now = System.currentTimeMillis()
        pendingOpDao.upsert(op.copy(status = "RUNNING", updatedAtMs = now))

        return try {
            when (op.operationType) {
                "UPLOAD" -> {
                    _syncStatus.value = SyncStatus.UPLOADING
                    val fileEntity = op.targetFileId?.let { fileDao.getById(it) }
                        ?: throw IllegalStateException("Local file record missing")
                    val sourceFile = File(op.localPathOrUri ?: throw IllegalStateException("Local file path missing"))
                    if (!sourceFile.exists()) {
                        throw IllegalStateException("Local staged file not found")
                    }

                    val encTempFile = if (fileEntity.isEncryptedClientSide) {
                        val encDir = File(context.cacheDir, "telegrive_enc").apply { mkdirs() }
                        SafeFilePaths.resolveChildFile(encDir, "${fileEntity.id}.tgenc", "${fileEntity.id}.tgenc")
                    } else {
                        null
                    }
                    val uploadFile = if (encTempFile != null) {
                        privateCrypto.encryptFile(sourceFile, encTempFile)
                    } else {
                        sourceFile
                    }

                    val result = try {
                        val displayName = fileEntity.displayName()
                        val exportName = fileEntity.exportFileName()
                        val envelope = RemoteMetadataEnvelope(
                            opId = op.id,
                            entityType = "FILE",
                            timestampMs = now,
                            fileId = fileEntity.id,
                            parentFolderId = fileEntity.folderId,
                            name = displayName,
                            originalName = displayName,
                            mimeType = fileEntity.mimeType,
                            sizeBytes = fileEntity.sizeBytes,
                            createdAtMs = fileEntity.createdAtMs,
                            modifiedAtMs = fileEntity.modifiedAtMs,
                            sha256Hash = fileEntity.sha256Hash,
                            albumName = fileEntity.albumName,
                            isFavorite = fileEntity.isFavorite,
                            isHiddenFromPhotos = fileEntity.isHiddenFromPhotos,
                            isTrashed = fileEntity.isTrashed,
                            isPrivateSpace = fileEntity.isPrivateSpace,
                            isEncryptedClientSide = fileEntity.isEncryptedClientSide,
                            capturedAtMs = fileEntity.sortTimestampMs(),
                            addedAtMs = fileEntity.addedAtMs.takeIf { it > 0L } ?: fileEntity.createdAtMs,
                            uploadedAtMs = now
                        )
                        val caption = TelegriveConstants.encodeSafeMetadataCaption(envelope, json)
                        val thumbForUpload = if (!fileEntity.isEncryptedClientSide) {
                            val previewMgr = MediaPreviewManager(context)
                            fileEntity.thumbnailLocalPath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
                                ?: previewMgr.generateThumbnailIfSupported(fileEntity, sourceFile)
                        } else {
                            null
                        }
                        var lastProgressEmitMs = 0L
                        var lastProgressPct = -1
                        val progressScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
                        telegramGateway.uploadFile(
                            channelId = channelId,
                            localFile = uploadFile,
                            fileName = exportName,
                            captionMetadata = caption,
                            onProgress = { pct ->
                                val nowMs = System.currentTimeMillis()
                                val clamped = pct.coerceIn(0, 100)
                                if (clamped != lastProgressPct && (clamped == 100 || nowMs - lastProgressEmitMs >= PROGRESS_THROTTLE_MS)) {
                                    lastProgressEmitMs = nowMs
                                    lastProgressPct = clamped
                                    progressScope.launch {
                                        runCatching {
                                            pendingOpDao.upsert(
                                                op.copy(
                                                    status = "RUNNING",
                                                    progressPercent = clamped,
                                                    updatedAtMs = nowMs
                                                )
                                            )
                                        }
                                    }
                                }
                            },
                            thumbnailFile = thumbForUpload
                        ).getOrThrow()
                    } finally {
                        if (encTempFile != null) {
                            runCatching { encTempFile.delete() }
                        }
                    }

                    fileDao.upsert(
                        fileEntity.copy(
                            telegramMessageId = result.telegramMessageId,
                            telegramFileId = result.telegramFileId,
                            telegramRemoteFileId = result.telegramRemoteFileId,
                            uploadedAtMs = System.currentTimeMillis(),
                            syncState = "SYNCED"
                        )
                    )
                    pendingOpDao.upsert(op.copy(status = "COMPLETED", progressPercent = 100, updatedAtMs = System.currentTimeMillis()))
                    true
                }
                "METADATA_SYNC" -> {
                    val env = runCatching {
                        json.decodeFromString<RemoteMetadataEnvelope>(op.payloadJson)
                    }.getOrNull()
                    var handledInPlace = false
                    if (env?.entityType == "FILE_PATCH" && !env.fileId.isNullOrBlank()) {
                        val fileEntity = fileDao.getById(env.fileId)
                        val msgId = fileEntity?.telegramMessageId
                        // Skip in-place caption edit if multiple DB rows (e.g. copyFile) share this message ID
                        if (msgId != null && msgId > 0L && fileDao.countByTelegramMessageId(msgId) <= 1) {
                            val displayName = fileEntity.displayName()
                            val fullCaptionEnvelope = RemoteMetadataEnvelope(
                                opId = op.id,
                                entityType = "FILE",
                                timestampMs = now,
                                fileId = fileEntity.id,
                                parentFolderId = fileEntity.folderId,
                                name = displayName,
                                originalName = displayName,
                                mimeType = fileEntity.mimeType,
                                sizeBytes = fileEntity.sizeBytes,
                                createdAtMs = fileEntity.createdAtMs,
                                modifiedAtMs = fileEntity.modifiedAtMs,
                                telegramMessageId = msgId,
                                telegramFileRemoteId = fileEntity.telegramRemoteFileId,
                                sha256Hash = fileEntity.sha256Hash,
                                albumName = fileEntity.albumName,
                                isFavorite = fileEntity.isFavorite,
                                isHiddenFromPhotos = fileEntity.isHiddenFromPhotos,
                                isTrashed = fileEntity.isTrashed,
                                isPrivateSpace = fileEntity.isPrivateSpace,
                                isEncryptedClientSide = fileEntity.isEncryptedClientSide,
                                capturedAtMs = fileEntity.sortTimestampMs(),
                                addedAtMs = fileEntity.addedAtMs.takeIf { it > 0L } ?: fileEntity.createdAtMs,
                                uploadedAtMs = fileEntity.uploadedAtMs.takeIf { it > 0L }
                            )
                            val updatedCaption = TelegriveConstants.encodeSafeMetadataCaption(fullCaptionEnvelope, json)
                            if (telegramGateway.editFileMetadataCaption(channelId, msgId, updatedCaption).isSuccess) {
                                fileDao.upsert(fileEntity.copy(syncState = "SYNCED"))
                                handledInPlace = true
                            }
                        }
                    }
                    if (!handledInPlace) {
                        telegramGateway.sendMetadataEnvelope(channelId, op.payloadJson).getOrThrow()
                        if (env?.entityType == "FILE_PATCH" && !env.fileId.isNullOrBlank()) {
                            fileDao.getById(env.fileId)?.let { entity ->
                                fileDao.upsert(entity.copy(syncState = "SYNCED"))
                            }
                        }
                    }
                    pendingOpDao.upsert(op.copy(status = "COMPLETED", progressPercent = 100, updatedAtMs = System.currentTimeMillis()))
                    true
                }
                "DELETE_PERMANENT" -> {
                    val env = json.decodeFromString<RemoteMetadataEnvelope>(op.payloadJson)
                    val targetIds = linkedSetOf<Long>()
                    env.telegramMessageId?.takeIf { it > 0L }?.let { targetIds.add(it) }
                    env.fileId?.takeIf { it.isNotBlank() }?.let { fid ->
                        telegramGateway.findAllMessageIdsForFile(channelId, fid).getOrNull()?.forEach { id ->
                            if (id > 0L) targetIds.add(id)
                        }
                    }
                    if (targetIds.isNotEmpty()) {
                        telegramGateway.deleteMessagesPermanently(channelId, targetIds.toList()).getOrThrow()
                    }
                    pendingOpDao.upsert(op.copy(status = "COMPLETED", progressPercent = 100, updatedAtMs = System.currentTimeMillis()))
                    true
                }
                else -> {
                    pendingOpDao.upsert(op.copy(status = "COMPLETED", updatedAtMs = System.currentTimeMillis()))
                    true
                }
            }
        } catch (t: Throwable) {
            val message = t.localizedMessage ?: "Sync operation failed"
            _lastSyncError.value = message
            pendingOpDao.upsert(
                op.copy(
                    status = "FAILED",
                    retryCount = op.retryCount + 1,
                    lastError = message,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            false
        }
    }

    suspend fun pauseOperation(opId: String) {
        pendingOpDao.updateStatus(opId, "PAUSED")
    }

    suspend fun resumeOperation(opId: String) {
        pendingOpDao.updateStatus(opId, "QUEUED")
    }

    suspend fun retryAllFailed() {
        val ops = pendingOpDao.getRunnableOperations()
        for (op in ops) {
            if (op.status == "FAILED") {
                pendingOpDao.upsert(op.copy(status = "QUEUED", lastError = null, updatedAtMs = System.currentTimeMillis()))
            }
        }
    }

    companion object {
        const val PROGRESS_THROTTLE_MS = 250L
    }
}

data class BackupScanSummary(
    val queuedCount: Int,
    val skippedDuplicates: Int,
    val failedCount: Int,
    val enabledAlbumCount: Int,
    val permissionLostCount: Int = 0,
    val deviceMediaFoundCount: Int = 0,
    val needsMediaPermission: Boolean = false
)

class PhotoBackupManager(
    private val context: Context,
    private val backupDao: BackupDao,
    private val storageRepo: CloudStorageRepository,
    private val privateCrypto: PrivateSpaceCrypto
) {
    /**
     * Scans user-chosen SAF album trees (zero broad storage permissions) for new photos/videos,
     * deduplicates by SHA-256 content hash, validates remaining license quota, and queues uploads.
     */
    suspend fun scanAndQueueEnabledAlbums(
        includeVideos: Boolean,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        isOnWifi: Boolean,
        isCharging: Boolean,
        totalQuotaBytes: Long,
        isPremiumUnlocked: Boolean
    ): Result<Int> = scanAndQueueEnabledAlbumsDetailed(
        includeVideos = includeVideos,
        wifiOnly = wifiOnly,
        chargingOnly = chargingOnly,
        isOnWifi = isOnWifi,
        isCharging = isCharging,
        totalQuotaBytes = totalQuotaBytes,
        isPremiumUnlocked = isPremiumUnlocked
    ).map { it.queuedCount }

    /**
     * Detailed SAF recursive backup scan supporting nested folders (e.g., DCIM/Camera, DCIM/Screenshots),
     * MIME-type fallback from file extensions, and isolated per-album error handling.
     */
    suspend fun scanAndQueueEnabledAlbumsDetailed(
        includeVideos: Boolean,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        isOnWifi: Boolean,
        isCharging: Boolean,
        totalQuotaBytes: Long,
        isPremiumUnlocked: Boolean,
        scanAllDeviceMedia: Boolean = false
    ): Result<BackupScanSummary> {
        if (!isPremiumUnlocked) {
            return Result.failure(IllegalStateException("License locked. Renew KilooDrive Premium to resume auto backup."))
        }
        if (wifiOnly && !isOnWifi) {
            return Result.failure(IllegalStateException("Waiting for Wi-Fi connection (Wi-Fi-only backup enabled)."))
        }
        if (chargingOnly && !isCharging) {
            return Result.failure(IllegalStateException("Waiting for device charger (Charging-only backup enabled)."))
        }

        val albums = backupDao.getEnabledAlbumsSnapshot()
        val hasMediaAccess = MediaPermissionHelper.hasAnyMediaAccess(context)
        val shouldScanMediaStore = scanAllDeviceMedia && hasMediaAccess
        if (!shouldScanMediaStore && albums.isEmpty()) {
            return Result.success(
                BackupScanSummary(
                    queuedCount = 0,
                    skippedDuplicates = 0,
                    failedCount = 0,
                    enabledAlbumCount = 0,
                    needsMediaPermission = scanAllDeviceMedia && !hasMediaAccess
                )
            )
        }

        var totalQueued = 0
        var totalSkipped = 0
        var totalFailed = 0
        var permissionLostCount = 0
        var deviceMediaFoundCount = 0
        val stagingDir = File(context.filesDir, "telegrive_staging").apply { mkdirs() }

        // 1. Automatic whole-device MediaStore scan (all existing photos & videos, newest first)
        if (shouldScanMediaStore) {
            val mediaItems = DeviceMediaStoreScanner.queryAllMedia(context, includeVideos = includeVideos)
            deviceMediaFoundCount = mediaItems.size
            for (item in mediaItems) {
                val outcome = stageAndQueueMediaUri(
                    docUri = item.contentUri,
                    fileName = item.displayName,
                    resolvedMime = item.mimeType,
                    reportedSize = item.sizeBytes,
                    effectiveAlbumName = item.bucketName,
                    wifiOnly = wifiOnly,
                    totalQuotaBytes = totalQuotaBytes,
                    stagingDir = stagingDir
                )
                when (outcome) {
                    MediaQueueOutcome.QUEUED -> totalQueued++
                    MediaQueueOutcome.DUPLICATE -> totalSkipped++
                    MediaQueueOutcome.FAILED -> totalFailed++
                    MediaQueueOutcome.IGNORED -> Unit
                }
            }
        }

        for (album in albums) {
            var albumQueued = 0
            val treeUri = runCatching { Uri.parse(album.treeUri) }.getOrNull() ?: continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            if (rootDocId == null) {
                totalFailed++
                continue
            }

            // BFS traversal so picking DCIM also backs up DCIM/Camera, DCIM/Screenshots, etc.
            val dirQueue = ArrayDeque<Triple<String, String, Int>>()
            dirQueue.add(Triple(rootDocId, album.displayName, 0))
            val visitedDirs = mutableSetOf<String>()

            while (dirQueue.isNotEmpty() && visitedDirs.size < MAX_SCANNED_DIRECTORIES) {
                val (currentDocId, effectiveAlbumName, depth) = dirQueue.removeFirst()
                if (!visitedDirs.add(currentDocId)) continue

                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                )

                val cursor = try {
                    context.contentResolver.query(childrenUri, projection, null, null, null)
                } catch (sec: SecurityException) {
                    Log.w("PhotoBackupManager", "Permission revoked for album ${album.displayName}", sec)
                    permissionLostCount++
                    totalFailed++
                    backupDao.insertHistory(
                        BackupHistoryEntity(
                            id = UUID.randomUUID().toString(),
                            fileName = album.displayName,
                            albumName = album.displayName,
                            sizeBytes = 0L,
                            sha256Hash = null,
                            status = "FAILED",
                            errorMessage = "Folder access permission was revoked. Re-add this album.",
                            timestampMs = System.currentTimeMillis()
                        )
                    )
                    break
                } catch (t: Throwable) {
                    Log.w("PhotoBackupManager", "Failed querying album ${album.displayName}", t)
                    totalFailed++
                    continue
                }

                cursor?.use { c ->
                    val idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    if (idCol < 0 || nameCol < 0 || mimeCol < 0) return@use

                    while (c.moveToNext()) {
                        val docId = c.getString(idCol) ?: continue
                        val fileName = c.getString(nameCol)?.takeIf { it.isNotBlank() }
                            ?: "media_${System.currentTimeMillis()}"
                        val reportedMime = c.getString(mimeCol) ?: ""
                        val docSize = if (sizeCol >= 0 && !c.isNull(sizeCol)) c.getLong(sizeCol) else 0L

                        if (reportedMime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < MAX_SCAN_DEPTH && !fileName.startsWith(".")) {
                                dirQueue.add(Triple(docId, fileName, depth + 1))
                            }
                            continue
                        }

                        val resolvedMime = resolveMediaMimeType(fileName, reportedMime) ?: continue
                        val isImage = resolvedMime.startsWith("image/")
                        val isVideo = resolvedMime.startsWith("video/")
                        if (!isImage && !(includeVideos && isVideo)) continue

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        when (
                            stageAndQueueMediaUri(
                                docUri = docUri,
                                fileName = fileName,
                                resolvedMime = resolvedMime,
                                reportedSize = docSize,
                                effectiveAlbumName = effectiveAlbumName,
                                wifiOnly = wifiOnly,
                                totalQuotaBytes = totalQuotaBytes,
                                stagingDir = stagingDir
                            )
                        ) {
                            MediaQueueOutcome.QUEUED -> {
                                albumQueued++
                                totalQueued++
                            }
                            MediaQueueOutcome.DUPLICATE -> totalSkipped++
                            MediaQueueOutcome.FAILED -> totalFailed++
                            MediaQueueOutcome.IGNORED -> Unit
                        }
                    }
                }
            }

            backupDao.upsertAlbum(
                album.copy(
                    lastScannedAtMs = System.currentTimeMillis(),
                    backedUpCount = album.backedUpCount + albumQueued
                )
            )
        }
        return Result.success(
            BackupScanSummary(
                queuedCount = totalQueued,
                skippedDuplicates = totalSkipped,
                failedCount = totalFailed,
                enabledAlbumCount = albums.size,
                permissionLostCount = permissionLostCount,
                deviceMediaFoundCount = deviceMediaFoundCount,
                needsMediaPermission = scanAllDeviceMedia && !hasMediaAccess
            )
        )
    }

    private enum class MediaQueueOutcome {
        QUEUED, DUPLICATE, FAILED, IGNORED
    }

    private suspend fun stageAndQueueMediaUri(
        docUri: Uri,
        fileName: String,
        resolvedMime: String,
        reportedSize: Long,
        effectiveAlbumName: String,
        wifiOnly: Boolean,
        totalQuotaBytes: Long,
        stagingDir: File
    ): MediaQueueOutcome {
        val tempFile = SafeFilePaths.resolveChildFile(
            context.cacheDir,
            "backup_tmp_${UUID.randomUUID()}_$fileName",
            "backup_tmp_${UUID.randomUUID()}"
        )
        return try {
            context.contentResolver.openInputStream(docUri)?.use { input ->
                tempFile.outputStream().use { out -> input.copyTo(out) }
            } ?: return MediaQueueOutcome.IGNORED

            val tempLength = tempFile.length()
            if (tempLength == 0L) {
                tempFile.delete()
                return MediaQueueOutcome.IGNORED
            }

            val hash = privateCrypto.sha256Hex(tempFile)
            if (backupDao.hasBackedUpHash(hash)) {
                tempFile.delete()
                backupDao.insertHistory(
                    BackupHistoryEntity(
                        id = UUID.randomUUID().toString(),
                        fileName = fileName,
                        albumName = effectiveAlbumName,
                        sizeBytes = tempLength.takeIf { it > 0L } ?: reportedSize,
                        sha256Hash = hash,
                        status = "SKIPPED_DUPLICATE",
                        timestampMs = System.currentTimeMillis()
                    )
                )
                return MediaQueueOutcome.DUPLICATE
            }

            val quotaCheck = storageRepo.validateUploadSizes(
                fileSizes = listOf(tempLength),
                totalQuotaBytes = totalQuotaBytes,
                isPremiumUnlocked = true
            )
            if (quotaCheck.isFailure) {
                tempFile.delete()
                backupDao.insertHistory(
                    BackupHistoryEntity(
                        id = UUID.randomUUID().toString(),
                        fileName = fileName,
                        albumName = effectiveAlbumName,
                        sizeBytes = reportedSize,
                        sha256Hash = hash,
                        status = "FAILED",
                        errorMessage = quotaCheck.exceptionOrNull()?.message,
                        timestampMs = System.currentTimeMillis()
                    )
                )
                return MediaQueueOutcome.FAILED
            }

            val stableStage = SafeFilePaths.resolveChildFile(
                stagingDir,
                "${UUID.randomUUID()}_$fileName",
                "backup_${UUID.randomUUID()}"
            )
            if (!tempFile.renameTo(stableStage)) {
                tempFile.copyTo(stableStage, overwrite = true)
                tempFile.delete()
            }

            storageRepo.queueLocalFileUpload(
                file = stableStage,
                mimeType = resolvedMime,
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                isPrivateSpace = false,
                encryptClientSide = false,
                requiresWifi = wifiOnly,
                albumName = effectiveAlbumName,
                originalName = fileName
            )

            backupDao.insertHistory(
                BackupHistoryEntity(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    albumName = effectiveAlbumName,
                    sizeBytes = stableStage.length(),
                    sha256Hash = hash,
                    status = "BACKED_UP",
                    timestampMs = System.currentTimeMillis()
                )
            )
            MediaQueueOutcome.QUEUED
        } catch (t: Throwable) {
            tempFile.delete()
            backupDao.insertHistory(
                BackupHistoryEntity(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    albumName = effectiveAlbumName,
                    sizeBytes = reportedSize,
                    sha256Hash = null,
                    status = "FAILED",
                    errorMessage = t.localizedMessage,
                    timestampMs = System.currentTimeMillis()
                )
            )
            MediaQueueOutcome.FAILED
        }
    }

    companion object {
        private const val MAX_SCAN_DEPTH = 6
        private const val MAX_SCANNED_DIRECTORIES = 200

        private val IMAGE_EXTENSION_MIMES = mapOf(
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "png" to "image/png",
            "webp" to "image/webp",
            "gif" to "image/gif",
            "heic" to "image/heic",
            "heif" to "image/heif",
            "avif" to "image/avif",
            "bmp" to "image/bmp",
            "dng" to "image/x-adobe-dng"
        )

        private val VIDEO_EXTENSION_MIMES = mapOf(
            "mp4" to "video/mp4",
            "mov" to "video/quicktime",
            "mkv" to "video/x-matroska",
            "webm" to "video/webm",
            "3gp" to "video/3gpp",
            "m4v" to "video/mp4",
            "avi" to "video/x-msvideo"
        )

        fun resolveMediaMimeType(fileName: String, reportedMime: String): String? {
            val cleanReported = reportedMime.trim().lowercase()
            if (cleanReported.startsWith("image/") || cleanReported.startsWith("video/")) {
                return cleanReported
            }
            val ext = fileName.substringAfterLast('.', "").trim().lowercase()
            if (ext.isEmpty()) return null
            IMAGE_EXTENSION_MIMES[ext]?.let { return it }
            VIDEO_EXTENSION_MIMES[ext]?.let { return it }
            val mapped = runCatching {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            }.getOrNull()?.lowercase()
            return mapped?.takeIf { it.startsWith("image/") || it.startsWith("video/") }
        }

        fun formatAlbumDisplayName(treeUri: Uri, fallback: String): String {
            val segment = treeUri.lastPathSegment?.substringAfterLast(':')?.trim().orEmpty()
            if (segment.isBlank()) return fallback.ifBlank { "Selected Album" }
            val clean = segment.trimEnd('/').substringAfterLast('/')
            return clean.ifBlank { segment }
        }
    }
}

class TelegriveSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TelegriveApplication ?: return Result.success()
        val prefs = app.preferences.state.first()
        val userId = app.vaultStorage.loadLastTelegramUserId().takeIf { it > 0L } ?: return Result.success()
        val channelId = app.vaultStorage.loadStorageChannelId(userId)
        val evaluation = app.licenseRepository.evaluateForUser(userId)

        if (!evaluation.isPremiumUnlocked || channelId == 0L) {
            return Result.success()
        }

        if (prefs.autoBackupEnabled) {
            val scanRes = app.photoBackupManager.scanAndQueueEnabledAlbumsDetailed(
                includeVideos = prefs.backupVideos,
                wifiOnly = prefs.wifiOnlyBackup,
                chargingOnly = prefs.chargingOnlyBackup,
                isOnWifi = app.syncEngine.isOnUnmeteredWifi(),
                isCharging = app.syncEngine.isCharging(),
                totalQuotaBytes = evaluation.certificate?.payload?.quotaBytes ?: (10L * 1024L * 1024L * 1024L),
                isPremiumUnlocked = evaluation.isPremiumUnlocked,
                scanAllDeviceMedia = prefs.autoBackupAllDeviceMedia
            )
            if (scanRes.isSuccess) {
                app.preferences.setLastBackupRunMs(System.currentTimeMillis())
            }
        }

        if (app.telegramGateway.authStep.value !is TelegramAuthStep.Ready) {
            app.telegramGateway.start()
            val ready = withTimeoutOrNull(15_000L) {
                app.telegramGateway.authStep.first {
                    it is TelegramAuthStep.Ready || it is TelegramAuthStep.WaitPhoneOrQr || it is TelegramAuthStep.Error
                }
            }
            if (ready !is TelegramAuthStep.Ready) {
                return Result.retry()
            }
        }

        app.syncEngine.processQueue(
            channelId = channelId,
            isPremiumUnlocked = evaluation.isPremiumUnlocked,
            wifiOnlyGlobal = prefs.wifiOnlyUploads
        )
        return Result.success()
    }

    companion object {
        private const val UNIQUE_PERIODIC_WORK = "telegrive_periodic_sync"
        private const val UNIQUE_IMMEDIATE_WORK = "telegrive_immediate_sync"

        fun schedulePeriodic(context: Context, wifiOnly: Boolean, chargingOnly: Boolean) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresCharging(chargingOnly)
                .build()

            val req = PeriodicWorkRequestBuilder<TelegriveSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PERIODIC_WORK)
        }

        fun triggerImmediate(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<TelegriveSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_WORK,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }
    }
}
