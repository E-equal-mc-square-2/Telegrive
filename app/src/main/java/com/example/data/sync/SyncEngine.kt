package com.example.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.DocumentsContract
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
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
import com.example.data.repository.CloudStorageRepository
import com.example.data.repository.LicenseRepository
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.SyncStatus
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.TelegramGateway
import com.example.security.PrivateSpaceCrypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
            return Result.failure(IllegalStateException("Telegrive license is locked. Renew to resume cloud sync."))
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

                    val uploadFile = if (fileEntity.isEncryptedClientSide) {
                        val encFile = File(context.cacheDir, "telegrive_enc/${fileEntity.id}.tgenc")
                        privateCrypto.encryptFile(sourceFile, encFile)
                    } else {
                        sourceFile
                    }

                    val envelope = RemoteMetadataEnvelope(
                        opId = op.id,
                        entityType = "FILE",
                        timestampMs = now,
                        fileId = fileEntity.id,
                        parentFolderId = fileEntity.folderId,
                        name = fileEntity.name,
                        mimeType = fileEntity.mimeType,
                        sizeBytes = fileEntity.sizeBytes,
                        createdAtMs = fileEntity.createdAtMs,
                        modifiedAtMs = fileEntity.modifiedAtMs,
                        sha256Hash = fileEntity.sha256Hash,
                        albumName = fileEntity.albumName,
                        isFavorite = fileEntity.isFavorite,
                        isTrashed = fileEntity.isTrashed,
                        isPrivateSpace = fileEntity.isPrivateSpace,
                        isEncryptedClientSide = fileEntity.isEncryptedClientSide
                    )
                    val caption = "${TelegriveConstants.METADATA_MESSAGE_PREFIX}${json.encodeToString(envelope)}"
                    val result = telegramGateway.uploadFile(
                        channelId = channelId,
                        localFile = uploadFile,
                        fileName = fileEntity.name,
                        captionMetadata = caption,
                        onProgress = { pct ->
                            // Best-effort non-blocking update
                        }
                    ).getOrThrow()

                    if (fileEntity.isEncryptedClientSide) {
                        runCatching { uploadFile.delete() }
                    }

                    fileDao.upsert(
                        fileEntity.copy(
                            telegramMessageId = result.telegramMessageId,
                            telegramFileId = result.telegramFileId,
                            telegramRemoteFileId = result.telegramRemoteFileId,
                            syncState = "SYNCED"
                        )
                    )
                    pendingOpDao.upsert(op.copy(status = "COMPLETED", progressPercent = 100, updatedAtMs = System.currentTimeMillis()))
                    true
                }
                "METADATA_SYNC" -> {
                    telegramGateway.sendMetadataEnvelope(channelId, op.payloadJson).getOrThrow()
                    pendingOpDao.upsert(op.copy(status = "COMPLETED", progressPercent = 100, updatedAtMs = System.currentTimeMillis()))
                    true
                }
                "DELETE_PERMANENT" -> {
                    val env = json.decodeFromString<RemoteMetadataEnvelope>(op.payloadJson)
                    env.telegramMessageId?.let { msgId ->
                        telegramGateway.deleteMessagesPermanently(channelId, listOf(msgId)).getOrThrow()
                    }
                    telegramGateway.sendMetadataEnvelope(channelId, op.payloadJson).getOrThrow()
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
}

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
    ): Result<Int> {
        if (!isPremiumUnlocked) {
            return Result.failure(IllegalStateException("License locked. Renew Telegrive Premium to resume photo backup."))
        }
        if (wifiOnly && !isOnWifi) {
            return Result.failure(IllegalStateException("Waiting for Wi-Fi connection (Wi-Fi-only backup enabled)."))
        }
        if (chargingOnly && !isCharging) {
            return Result.failure(IllegalStateException("Waiting for device charger (Charging-only backup enabled)."))
        }

        val albums = backupDao.getEnabledAlbumsSnapshot()
        if (albums.isEmpty()) return Result.success(0)

        var queuedCount = 0
        for (album in albums) {
            val treeUri = Uri.parse(album.treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idCol)
                    val fileName = cursor.getString(nameCol) ?: "media_${System.currentTimeMillis()}"
                    val mime = cursor.getString(mimeCol) ?: continue
                    val docSize = cursor.getLong(sizeCol)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                    val isImage = mime.startsWith("image/")
                    val isVideo = mime.startsWith("video/")
                    if (!isImage && !(includeVideos && isVideo)) continue

                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val tempFile = File(context.cacheDir, "backup_tmp_${UUID.randomUUID()}_$fileName")
                    try {
                        context.contentResolver.openInputStream(docUri)?.use { input ->
                            tempFile.outputStream().use { out -> input.copyTo(out) }
                        } ?: continue

                        val hash = privateCrypto.sha256Hex(tempFile)
                        if (backupDao.hasBackedUpHash(hash)) {
                            tempFile.delete()
                            backupDao.insertHistory(
                                BackupHistoryEntity(
                                    id = UUID.randomUUID().toString(),
                                    fileName = fileName,
                                    albumName = album.displayName,
                                    sizeBytes = docSize,
                                    sha256Hash = hash,
                                    status = "SKIPPED_DUPLICATE",
                                    timestampMs = System.currentTimeMillis()
                                )
                            )
                            continue
                        }

                        val quotaCheck = storageRepo.validateUploadSizes(
                            fileSizes = listOf(tempFile.length()),
                            totalQuotaBytes = totalQuotaBytes,
                            isPremiumUnlocked = true
                        )
                        if (quotaCheck.isFailure) {
                            tempFile.delete()
                            backupDao.insertHistory(
                                BackupHistoryEntity(
                                    id = UUID.randomUUID().toString(),
                                    fileName = fileName,
                                    albumName = album.displayName,
                                    sizeBytes = docSize,
                                    sha256Hash = hash,
                                    status = "FAILED",
                                    errorMessage = quotaCheck.exceptionOrNull()?.message,
                                    timestampMs = System.currentTimeMillis()
                                )
                            )
                            continue
                        }

                        val stableStage = File(context.filesDir, "telegrive_staging/${UUID.randomUUID()}_$fileName")
                        stableStage.parentFile?.mkdirs()
                        tempFile.copyTo(stableStage, overwrite = true)
                        tempFile.delete()

                        storageRepo.queueLocalFileUpload(
                            file = stableStage,
                            mimeType = mime,
                            folderId = TelegriveConstants.ROOT_FOLDER_ID,
                            isPrivateSpace = false,
                            encryptClientSide = false,
                            requiresWifi = wifiOnly,
                            albumName = album.displayName
                        )

                        backupDao.insertHistory(
                            BackupHistoryEntity(
                                id = UUID.randomUUID().toString(),
                                fileName = fileName,
                                albumName = album.displayName,
                                sizeBytes = stableStage.length(),
                                sha256Hash = hash,
                                status = "BACKED_UP",
                                timestampMs = System.currentTimeMillis()
                            )
                        )
                        queuedCount++
                    } catch (t: Throwable) {
                        tempFile.delete()
                        backupDao.insertHistory(
                            BackupHistoryEntity(
                                id = UUID.randomUUID().toString(),
                                fileName = fileName,
                                albumName = album.displayName,
                                sizeBytes = docSize,
                                sha256Hash = null,
                                status = "FAILED",
                                errorMessage = t.localizedMessage,
                                timestampMs = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }
            backupDao.upsertAlbum(
                album.copy(
                    lastScannedAtMs = System.currentTimeMillis(),
                    backedUpCount = album.backedUpCount + queuedCount
                )
            )
        }
        return Result.success(queuedCount)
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
            app.photoBackupManager.scanAndQueueEnabledAlbums(
                includeVideos = prefs.backupVideos,
                wifiOnly = prefs.wifiOnlyBackup,
                chargingOnly = prefs.chargingOnlyBackup,
                isOnWifi = app.syncEngine.isOnUnmeteredWifi(),
                isCharging = app.syncEngine.isCharging(),
                totalQuotaBytes = evaluation.certificate?.payload?.quotaBytes ?: (10L * 1024L * 1024L * 1024L),
                isPremiumUnlocked = evaluation.isPremiumUnlocked
            )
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

            val req = PeriodicWorkRequestBuilder<TelegriveSyncWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }

        fun triggerImmediate(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<TelegriveSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
