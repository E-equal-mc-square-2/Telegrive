package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.TelegriveApplication
import com.example.data.local.BackupAlbumEntity
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.CloudFileEntity
import com.example.data.local.CloudFolderEntity
import com.example.data.local.PendingOperationEntity
import com.example.data.preferences.UserPreferencesState
import com.example.data.remote.GoogleSignInOutcome
import com.example.data.remote.authStateFlow
import com.example.data.remote.attemptAutoSignIn
import com.example.data.remote.onGoogleSignInClicked
import com.example.data.remote.signOutGoogleAndFirebase
import com.example.data.sync.TelegriveSyncWorker
import com.example.domain.model.FileCategory
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.LicenseStatus
import com.example.domain.model.PricingTier
import com.example.domain.model.SignedLicenseCertificate
import com.example.domain.model.SortDirection
import com.example.domain.model.SortField
import com.example.domain.model.SortOption
import com.example.domain.model.StorageBreakdown
import com.example.domain.model.StorageChannelState
import com.example.domain.model.SyncStatus
import com.example.domain.model.TelegramAuthStep
import com.example.domain.model.TelegramUser
import com.example.domain.model.TelegriveConstants
import com.example.domain.model.ViewLayoutMode
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class TelegriveDestination(val label: String) {
    HOME("Home"),
    FILES("Files"),
    PHOTOS("Photos"),
    ALBUMS("Albums"),
    FAVORITES("Favorites"),
    RECENT("Recent"),
    PRIVATE_SPACE("Private Space"),
    TRASH("Trash"),
    PREMIUM("Premium"),
    SETTINGS("Settings"),
    OWNER_PANEL("Owner Panel")
}

class TelegriveViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TelegriveApplication
    private val telegram = app.telegramGateway
    private val storageRepo = app.cloudStorageRepository
    private val licenseRepo = app.licenseRepository
    private val pricingRepo = app.pricingRepository
    private val syncEngine = app.syncEngine
    private val backupManager = app.photoBackupManager
    val ownerRepo = app.ownerRepository
    val prefs = app.preferences
    val vault = app.vaultStorage
    val privateCrypto = app.privateSpaceCrypto
    val firebaseAuth = app.firebaseAuth
    val firestoreDb = app.firestoreDb

    val firebaseUser: StateFlow<FirebaseUser?> = (
        firebaseAuth?.authStateFlow() ?: flowOf(null)
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), firebaseAuth?.currentUser)

    val updateManager = com.example.data.update.UpdateManager(
        context = app,
        preferences = prefs,
        backendClient = app.backendFunctionsClient
    )
    val updateState: StateFlow<com.example.data.update.UpdateState> = updateManager.updateState
    val currentVersionName: String get() = updateManager.currentVersionName
    val currentVersionCode: Int get() = updateManager.currentVersionCode

    val authStep: StateFlow<TelegramAuthStep> = telegram.authStep
    val isTelegramConnected: StateFlow<Boolean> = telegram.isConnected
    val syncStatus: StateFlow<SyncStatus> = syncEngine.syncStatus

    val preferencesState: StateFlow<UserPreferencesState> = prefs.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferencesState())

    private val _currentDestination = MutableStateFlow(TelegriveDestination.HOME)
    val currentDestination: StateFlow<TelegriveDestination> = _currentDestination.asStateFlow()

    private val _currentFolderId = MutableStateFlow(TelegriveConstants.ROOT_FOLDER_ID)
    val currentFolderId: StateFlow<String> = _currentFolderId.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedCategory = MutableStateFlow<FileCategory?>(null)
    val selectedCategory: StateFlow<FileCategory?> = _selectedCategory.asStateFlow()

    private val _sortOption = MutableStateFlow(SortOption())
    val sortOption: StateFlow<SortOption> = _sortOption.asStateFlow()

    private val _selectedFileIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedFileIds: StateFlow<Set<String>> = _selectedFileIds.asStateFlow()

    private val _channelState = MutableStateFlow(StorageChannelState.UNKNOWN)
    val channelState: StateFlow<StorageChannelState> = _channelState.asStateFlow()

    private val _channelId = MutableStateFlow(0L)
    val channelId: StateFlow<Long> = _channelId.asStateFlow()

    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private var lastBackgroundedAtMs: Long = 0L

    private val _activeViewerFile = MutableStateFlow<CloudFileEntity?>(null)
    val activeViewerFile: StateFlow<CloudFileEntity?> = _activeViewerFile.asStateFlow()

    private val _viewerLocalFile = MutableStateFlow<File?>(null)
    val viewerLocalFile: StateFlow<File?> = _viewerLocalFile.asStateFlow()

    private val _viewerLoading = MutableStateFlow(false)
    val viewerLoading: StateFlow<Boolean> = _viewerLoading.asStateFlow()

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    val folders: StateFlow<List<CloudFolderEntity>> = storageRepo.allFolders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val publicFiles: StateFlow<List<CloudFileEntity>> = storageRepo.activePublicFiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val privateSpaceFiles: StateFlow<List<CloudFileEntity>> = storageRepo.privateSpaceFiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trashedFiles: StateFlow<List<CloudFileEntity>> = storageRepo.trashedFiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteFiles: StateFlow<List<CloudFileEntity>> = storageRepo.favoriteFiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingOperations: StateFlow<List<PendingOperationEntity>> = storageRepo.pendingOperations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backupAlbums: StateFlow<List<BackupAlbumEntity>> = storageRepo.backupAlbums
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backupHistory: StateFlow<List<BackupHistoryEntity>> = storageRepo.backupHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pricingTiers: StateFlow<List<PricingTier>> = pricingRepo.tiers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val licenseHistory: StateFlow<List<SignedLicenseCertificate>> = licenseRepo.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val licenseEvaluation: StateFlow<LicenseEvaluation> = combine(
        authStep,
        licenseRepo.currentCertificate,
        licenseRepo.revokedIds
    ) { step, _, _ ->
        val uid = (step as? TelegramAuthStep.Ready)?.user?.userId
            ?: vault.loadLastTelegramUserId().takeIf { it > 0L }
        licenseRepo.evaluateForUser(uid)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        LicenseEvaluation(LicenseStatus.UNLICENSED, null, null, null, null)
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val storageBreakdown: StateFlow<StorageBreakdown> = licenseEvaluation
        .flatMapLatest { eval ->
            val quota = eval.certificate?.payload?.quotaBytes ?: (10L * 1024L * 1024L * 1024L)
            storageRepo.observeStorageBreakdown(quota)
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            StorageBreakdown(0L, 0L, emptyMap(), emptyMap())
        )

    init {
        viewModelScope.launch {
            storageRepo.ensureDefaultFolders()
            pricingRepo.ensureSeeded()
            telegram.start()
            updateManager.checkForUpdatesIfDue()
            syncRemoteLicenseStatus()
        }

        viewModelScope.launch {
            preferencesState.collect { pref ->
                app.updateCachedBackendBaseUrl(pref.backendBaseUrl)
            }
        }

        // Observe Telegram auth completion to discover/connect private storage channel
        viewModelScope.launch {
            authStep.collect { step ->
                if (step is TelegramAuthStep.Ready) {
                    vault.saveLastTelegramUserId(step.user.userId)
                    discoverStorageChannel(step.user)
                }
            }
        }

        // Observe real-time metadata updates from other devices
        viewModelScope.launch {
            telegram.observeIncomingMetadataUpdates().collect {
                val cid = _channelId.value
                if (cid != 0L) {
                    storageRepo.reconcileRemoteSnapshot(cid)
                }
            }
        }

        // Initial app-lock check if enabled
        viewModelScope.launch {
            val prefsNow = preferencesState.value
            if (prefsNow.appLockEnabled && vault.hasPinConfigured()) {
                _isAppLocked.value = true
            }
        }
    }

    fun onAppBackgrounded() {
        lastBackgroundedAtMs = System.currentTimeMillis()
    }

    fun onAppForegrounded() {
        val p = preferencesState.value
        if (!p.appLockEnabled) return
        val elapsedSec = (System.currentTimeMillis() - lastBackgroundedAtMs) / 1000L
        if (lastBackgroundedAtMs > 0L && elapsedSec >= p.autoLockTimeoutSeconds) {
            _isAppLocked.value = true
        }
    }

    fun unlockWithBiometric() {
        _isAppLocked.value = false
    }

    fun unlockWithPin(pin: String): Boolean {
        return if (vault.verifyPin(pin)) {
            _isAppLocked.value = false
            true
        } else {
            false
        }
    }

    fun lockNow() {
        _isAppLocked.value = true
    }

    fun navigate(destination: TelegriveDestination) {
        _currentDestination.value = destination
        _selectedFileIds.value = emptySet()
        if (destination == TelegriveDestination.PRIVATE_SPACE) {
            _currentFolderId.value = TelegriveConstants.PRIVATE_SPACE_FOLDER_ID
        } else if (destination == TelegriveDestination.FILES && _currentFolderId.value == TelegriveConstants.PRIVATE_SPACE_FOLDER_ID) {
            _currentFolderId.value = TelegriveConstants.ROOT_FOLDER_ID
        }
    }

    fun openFolder(folderId: String) {
        _currentFolderId.value = folderId
        _selectedFileIds.value = emptySet()
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setCategoryFilter(category: FileCategory?) {
        _selectedCategory.value = category
    }

    fun setSortOption(field: SortField) {
        val current = _sortOption.value
        val nextDir = if (current.field == field && current.direction == SortDirection.ASC) {
            SortDirection.DESC
        } else {
            SortDirection.ASC
        }
        _sortOption.value = SortOption(field, nextDir)
    }

    fun toggleViewMode() {
        viewModelScope.launch {
            val next = if (preferencesState.value.viewLayoutMode == ViewLayoutMode.LIST) {
                ViewLayoutMode.GRID
            } else {
                ViewLayoutMode.LIST
            }
            prefs.setViewLayoutMode(next)
        }
    }

    fun toggleFileSelection(fileId: String) {
        val current = _selectedFileIds.value.toMutableSet()
        if (!current.add(fileId)) current.remove(fileId)
        _selectedFileIds.value = current
    }

    fun clearSelection() {
        _selectedFileIds.value = emptySet()
    }

    fun clearMessage() {
        _uiMessage.value = null
    }

    // --- Telegram Authentication Actions ---

    fun submitPhoneNumber(phone: String) {
        viewModelScope.launch {
            _isBusy.value = true
            telegram.submitPhoneNumber(phone).onFailure {
                _uiMessage.value = it.localizedMessage ?: "Failed to send phone number"
            }
            _isBusy.value = false
        }
    }

    fun requestQrLogin() {
        viewModelScope.launch {
            _isBusy.value = true
            telegram.requestQrCodeLogin().onFailure {
                _uiMessage.value = it.localizedMessage ?: "QR code login failed"
            }
            _isBusy.value = false
        }
    }

    fun submitVerificationCode(code: String) {
        viewModelScope.launch {
            _isBusy.value = true
            telegram.submitVerificationCode(code).onFailure {
                _uiMessage.value = it.localizedMessage ?: "Invalid verification code"
            }
            _isBusy.value = false
        }
    }

    fun submitEmailAddress(email: String) {
        viewModelScope.launch {
            _isBusy.value = true
            telegram.submitEmailAddress(email).onFailure {
                _uiMessage.value = it.localizedMessage ?: "Email submission failed"
            }
            _isBusy.value = false
        }
    }

    fun submitEmailCode(code: String) {
        viewModelScope.launch {
            _isBusy.value = true
            telegram.submitEmailCode(code).onFailure {
                _uiMessage.value = it.localizedMessage ?: "Invalid email verification code"
            }
            _isBusy.value = false
        }
    }

    fun submitPassword(password: String) {
        viewModelScope.launch {
            _isBusy.value = true
            telegram.submitPassword(password).onFailure {
                _uiMessage.value = it.localizedMessage ?: "Incorrect 2FA password"
            }
            _isBusy.value = false
        }
    }

    fun resendCode() {
        viewModelScope.launch {
            telegram.resendCode().onSuccess {
                _uiMessage.value = "Verification code resent."
            }.onFailure {
                _uiMessage.value = it.localizedMessage ?: "Could not resend code"
            }
        }
    }

    fun logoutTelegram() {
        viewModelScope.launch {
            _isBusy.value = true
            telegram.logout().onSuccess {
                vault.clearSessionBindings()
                _channelId.value = 0L
                _channelState.value = StorageChannelState.UNKNOWN
            }.onFailure {
                _uiMessage.value = it.localizedMessage ?: "Logout failed"
            }
            _isBusy.value = false
        }
    }

    private fun discoverStorageChannel(user: TelegramUser) {
        viewModelScope.launch {
            _channelState.value = StorageChannelState.CHECKING
            val savedId = vault.loadStorageChannelId(user.userId)
            val found = telegram.findExistingStorageChannel(savedId)
            found.onSuccess { existingId ->
                if (existingId != null && existingId != 0L) {
                    _channelId.value = existingId
                    vault.saveStorageChannelId(user.userId, existingId)
                    _channelState.value = StorageChannelState.CONNECTED
                    storageRepo.reconcileRemoteSnapshot(existingId)
                } else {
                    _channelState.value = StorageChannelState.NEEDS_CREATION_CONSENT
                }
            }.onFailure { err ->
                _channelState.value = StorageChannelState.NEEDS_CREATION_CONSENT
                _uiMessage.value = err.localizedMessage
            }
        }
    }

    fun approveStorageChannelCreation() {
        viewModelScope.launch {
            val uid = (authStep.value as? TelegramAuthStep.Ready)?.user?.userId ?: return@launch
            _isBusy.value = true
            // Double-check one more time to never create duplicate channels
            val existing = telegram.findExistingStorageChannel(vault.loadStorageChannelId(uid)).getOrNull()
            val targetId = if (existing != null && existing != 0L) {
                existing
            } else {
                telegram.createStorageChannel().getOrElse { err ->
                    _isBusy.value = false
                    _uiMessage.value = err.localizedMessage ?: "Failed to create private storage channel"
                    return@launch
                }
            }
            _channelId.value = targetId
            vault.saveStorageChannelId(uid, targetId)
            _channelState.value = StorageChannelState.CONNECTED
            storageRepo.reconcileRemoteSnapshot(targetId)
            _isBusy.value = false
        }
    }

    // --- File & Folder Operations (Gated by Locked Expiration Policy) ---

    private fun requirePremiumActive(): Boolean {
        val eval = licenseEvaluation.value
        if (!eval.isPremiumUnlocked) {
            _uiMessage.value = when (eval.status) {
                LicenseStatus.EXPIRED -> "License expired (LOCKED). Renew with ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} to unlock file operations."
                LicenseStatus.REVOKED -> "License revoked. Contact ${TelegriveConstants.OWNER_TELEGRAM_HANDLE}."
                else -> "Activate a Telegrive Premium license to upload, download, and manage cloud files."
            }
            _currentDestination.value = TelegriveDestination.PREMIUM
            return false
        }
        return true
    }

    fun createFolder(name: String, isPrivateSpace: Boolean = false) {
        if (name.isBlank() || !requirePremiumActive()) return
        viewModelScope.launch {
            val parent = if (isPrivateSpace) TelegriveConstants.PRIVATE_SPACE_FOLDER_ID else _currentFolderId.value
            storageRepo.createFolder(name, parent, isPrivateSpace)
            syncNow()
        }
    }

    fun uploadUris(uris: List<Uri>, isPrivateSpace: Boolean = false) {
        if (uris.isEmpty() || !requirePremiumActive()) return
        viewModelScope.launch {
            _isBusy.value = true
            val sizes = withContext(Dispatchers.IO) {
                uris.map { uri -> queryUriSize(uri) }
            }
            val eval = licenseEvaluation.value
            val quota = eval.certificate?.payload?.quotaBytes ?: (10L * 1024L * 1024L * 1024L)
            val validation = storageRepo.validateUploadSizes(sizes, quota, eval.isPremiumUnlocked)
            if (validation.isFailure) {
                _uiMessage.value = validation.exceptionOrNull()?.message
                _isBusy.value = false
                return@launch
            }

            val prefsNow = preferencesState.value
            val targetFolder = if (isPrivateSpace) {
                TelegriveConstants.PRIVATE_SPACE_FOLDER_ID
            } else {
                _currentFolderId.value
            }

            var queued = 0
            for (uri in uris) {
                val res = storageRepo.queueUploadFromUri(
                    uri = uri,
                    folderId = targetFolder,
                    isPrivateSpace = isPrivateSpace,
                    encryptClientSide = prefsNow.privateSpaceClientEncryption,
                    requiresWifi = prefsNow.wifiOnlyUploads
                )
                if (res.isSuccess) queued++
            }
            _uiMessage.value = "Queued $queued file(s) for upload."
            _isBusy.value = false
            syncNow()
        }
    }

    private fun queryUriSize(uri: Uri): Long {
        return try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx)
                }
            }
            0L
        } catch (_: Throwable) {
            0L
        }
    }

    fun renameFile(fileId: String, newName: String) {
        if (newName.isBlank() || !requirePremiumActive()) return
        viewModelScope.launch {
            storageRepo.renameFile(fileId, newName)
            syncNow()
        }
    }

    fun moveSelectedFiles(targetFolderId: String) {
        if (!requirePremiumActive()) return
        val ids = _selectedFileIds.value.toList()
        viewModelScope.launch {
            for (id in ids) {
                storageRepo.moveFile(id, targetFolderId)
            }
            _selectedFileIds.value = emptySet()
            syncNow()
        }
    }

    fun copySelectedFiles(targetFolderId: String) {
        if (!requirePremiumActive()) return
        val ids = _selectedFileIds.value.toList()
        viewModelScope.launch {
            for (id in ids) {
                storageRepo.copyFile(id, targetFolderId)
            }
            _selectedFileIds.value = emptySet()
            syncNow()
        }
    }

    fun toggleFavorite(fileId: String) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            storageRepo.toggleFavorite(fileId)
            syncNow()
        }
    }

    fun moveToTrash(fileIds: List<String>) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            for (id in fileIds) {
                storageRepo.moveToTrash(id)
            }
            _selectedFileIds.value = emptySet()
            _uiMessage.value = "${fileIds.size} item(s) moved to Trash."
            syncNow()
        }
    }

    fun restoreFromTrash(fileId: String) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            storageRepo.restoreFromTrash(fileId)
            _uiMessage.value = "Restored from Trash."
            syncNow()
        }
    }

    fun deletePermanently(fileId: String) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            storageRepo.deletePermanently(fileId)
            _uiMessage.value = "Permanently deleted."
            syncNow()
        }
    }

    fun openFileViewer(file: CloudFileEntity) {
        if (!requirePremiumActive()) return
        _activeViewerFile.value = file
        _viewerLocalFile.value = null
        _viewerLoading.value = true
        viewModelScope.launch {
            storageRepo.markOpened(file.id)
            val result = storageRepo.downloadForOffline(file) { /* progress */ }
            result.onSuccess { local ->
                _viewerLocalFile.value = local
            }.onFailure { err ->
                _uiMessage.value = err.localizedMessage ?: "Failed to load file preview"
            }
            _viewerLoading.value = false
        }
    }

    fun closeViewer() {
        _activeViewerFile.value = null
        _viewerLocalFile.value = null
        _viewerLoading.value = false
    }

    fun downloadFileOffline(file: CloudFileEntity) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            _isBusy.value = true
            storageRepo.downloadForOffline(file) { }
                .onSuccess { _uiMessage.value = "'${file.name}' saved for offline viewing." }
                .onFailure { _uiMessage.value = it.localizedMessage ?: "Download failed" }
            _isBusy.value = false
        }
    }

    fun shareOrOpenExternal(file: File, mimeType: String, openExternal: Boolean) {
        try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            val intent = if (openExternal) {
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    },
                    "Share via"
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            }
            app.startActivity(intent)
        } catch (t: Throwable) {
            _uiMessage.value = "No external app available to open this file type."
        }
    }

    // --- Sync & Backup ---

    fun syncNow() {
        viewModelScope.launch {
            val cid = _channelId.value
            val eval = licenseEvaluation.value
            if (cid != 0L && eval.isPremiumUnlocked) {
                syncEngine.processQueue(
                    channelId = cid,
                    isPremiumUnlocked = true,
                    wifiOnlyGlobal = preferencesState.value.wifiOnlyUploads
                )
                storageRepo.reconcileRemoteSnapshot(cid)
            }
            TelegriveSyncWorker.triggerImmediate(app)
        }
    }

    fun pauseOperation(opId: String) {
        viewModelScope.launch { syncEngine.pauseOperation(opId) }
    }

    fun resumeOperation(opId: String) {
        viewModelScope.launch {
            syncEngine.resumeOperation(opId)
            syncNow()
        }
    }

    fun retryFailedOperations() {
        viewModelScope.launch {
            syncEngine.retryAllFailed()
            syncNow()
        }
    }

    fun addBackupAlbum(treeUri: Uri, name: String) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            storageRepo.addBackupAlbum(treeUri.toString(), name)
        }
    }

    fun toggleBackupAlbum(album: BackupAlbumEntity) {
        viewModelScope.launch { storageRepo.toggleBackupAlbum(album) }
    }

    fun removeBackupAlbum(treeUri: String) {
        viewModelScope.launch { storageRepo.removeBackupAlbum(treeUri) }
    }

    fun runPhotoBackupNow() {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            _isBusy.value = true
            val p = preferencesState.value
            val eval = licenseEvaluation.value
            val res = backupManager.scanAndQueueEnabledAlbums(
                includeVideos = p.backupVideos,
                wifiOnly = p.wifiOnlyBackup,
                chargingOnly = p.chargingOnlyBackup,
                isOnWifi = syncEngine.isOnUnmeteredWifi(),
                isCharging = syncEngine.isCharging(),
                totalQuotaBytes = eval.certificate?.payload?.quotaBytes ?: (10L * 1024L * 1024L * 1024L),
                isPremiumUnlocked = eval.isPremiumUnlocked
            )
            res.onSuccess { count ->
                _uiMessage.value = if (count > 0) "Queued $count new media item(s) for backup." else "All enabled albums are up to date."
                syncNow()
            }.onFailure { err ->
                _uiMessage.value = err.localizedMessage
            }
            _isBusy.value = false
        }
    }

    fun clearLocalCache() {
        viewModelScope.launch {
            val reclaimed = storageRepo.clearLocalDownloadCache()
            _uiMessage.value = "Cleared ${com.example.ui.util.Formatters.formatBytes(reclaimed)} from local cache."
        }
    }

    // --- License & Pricing + Cloud Authentication ---

    fun signInFirebaseWithGoogle(activityContext: Context, onComplete: ((Boolean) -> Unit)? = null) {
        val auth = firebaseAuth ?: run {
            _uiMessage.value = "Firebase Authentication is not initialized."
            onComplete?.invoke(false)
            return
        }
        val webClientId = runCatching { app.getString(R.string.default_web_client_id) }.getOrDefault("")
        viewModelScope.launch {
            _isBusy.value = true
            when (val outcome = onGoogleSignInClicked(activityContext, auth, webClientId)) {
                is GoogleSignInOutcome.Success -> {
                    _uiMessage.value = "Signed in as ${outcome.user.email ?: outcome.user.uid}"
                    syncRemoteLicenseStatus()
                    onComplete?.invoke(true)
                }
                is GoogleSignInOutcome.Canceled -> onComplete?.invoke(false)
                is GoogleSignInOutcome.NoSavedAccount -> {
                    _uiMessage.value = outcome.message
                    onComplete?.invoke(false)
                }
                is GoogleSignInOutcome.Error -> {
                    _uiMessage.value = outcome.message
                    onComplete?.invoke(false)
                }
            }
            _isBusy.value = false
        }
    }

    fun trySilentFirebaseGoogleSignIn(activityContext: Context) {
        val auth = firebaseAuth ?: return
        if (auth.currentUser != null) return
        val webClientId = runCatching { app.getString(R.string.default_web_client_id) }.getOrDefault("")
        if (webClientId.isBlank()) return
        viewModelScope.launch {
            attemptAutoSignIn(activityContext, auth, webClientId)
        }
    }

    fun signOutFirebase(context: Context) {
        val auth = firebaseAuth ?: return
        viewModelScope.launch {
            signOutGoogleAndFirebase(context, auth)
            _uiMessage.value = "Signed out of Google / Owner account."
        }
    }

    fun sendPasswordResetEmail(email: String) {
        val trimmed = email.trim()
        val auth = firebaseAuth ?: run {
            _uiMessage.value = "Firebase Authentication is not initialized."
            return
        }
        if (trimmed.isBlank()) {
            _uiMessage.value = "Enter an email address first."
            return
        }
        auth.sendPasswordResetEmail(trimmed)
            .addOnSuccessListener {
                _uiMessage.value = "Password reset email sent to $trimmed."
            }
            .addOnFailureListener { err ->
                _uiMessage.value = err.localizedMessage ?: "Failed to send password reset email."
            }
    }

    fun syncRemoteLicenseStatus() {
        val cert = licenseRepo.currentCertificate.value ?: return
        if (firebaseAuth?.currentUser == null) return
        viewModelScope.launch {
            ownerRepo.validateCloudLicense(cert.payload.licenseId).onSuccess { remote ->
                when (remote.status.lowercase()) {
                    "revoked", "locked" -> {
                        licenseRepo.markLicenseRevokedRemotely(cert.payload.licenseId)
                    }
                    "active" -> {
                        licenseRepo.unmarkLicenseRevokedRemotely(cert.payload.licenseId)
                        val refreshedToken = remote.certificateToken
                        if (!refreshedToken.isNullOrBlank() &&
                            remote.expiresAtEpochMs > cert.payload.expiresAtEpochMs
                        ) {
                            val uid = (authStep.value as? TelegramAuthStep.Ready)?.user?.userId
                                ?: vault.loadLastTelegramUserId().takeIf { it > 0L }
                            licenseRepo.activateLicense(refreshedToken, uid)
                        }
                    }
                }
            }
        }
    }

    fun activateLicense(rawTokenOrJson: String) {
        val trimmed = rawTokenOrJson.trim()
        if (trimmed.isBlank()) return
        val normalizedUpper = trimmed.uppercase().replace(" ", "")
        viewModelScope.launch {
            val tgUser = (authStep.value as? TelegramAuthStep.Ready)?.user
            val uid = tgUser?.userId ?: vault.loadLastTelegramUserId().takeIf { it > 0L }

            if (normalizedUpper.startsWith("TG-PREM-")) {
                if (firebaseAuth?.currentUser == null) {
                    _uiMessage.value = "Please sign in with Google in the License Card first to redeem your TG-PREM key."
                    return@launch
                }
                if (uid == null || uid <= 0L) {
                    _uiMessage.value = "Connect your Telegram account first so the key can bind to your Telegram ID."
                    return@launch
                }
                _isBusy.value = true
                val installationId = vault.getOrCreateInstallationId()
                ownerRepo.activateCloudLicenseKey(
                    rawKey = normalizedUpper,
                    telegramUserId = uid,
                    telegramUsername = tgUser?.username,
                    displayName = tgUser?.displayName,
                    installationId = installationId
                ).onSuccess { activated ->
                    licenseRepo.unmarkLicenseRevokedRemotely(activated.issuedCertificateId)
                    licenseRepo.activateLicense(activated.certificateToken, uid).onSuccess { eval ->
                        _uiMessage.value = "Cloud license activated: ${eval.certificate?.payload?.planName ?: activated.planName}"
                        tgUser?.let { discoverStorageChannel(it) }
                    }.onFailure { err ->
                        _uiMessage.value = err.localizedMessage ?: "Certificate signature check failed."
                    }
                }.onFailure { err ->
                    _uiMessage.value = err.localizedMessage ?: "Cloud license activation failed."
                }
                _isBusy.value = false
                return@launch
            }

            val result = licenseRepo.activateLicense(trimmed, uid)
            result.onSuccess { eval ->
                when (eval.status) {
                    LicenseStatus.ACTIVE, LicenseStatus.EXPIRING_SOON -> {
                        _uiMessage.value = "License activated: ${eval.certificate?.payload?.planName}"
                        // Restore channel & indexing on renewal
                        tgUser?.let { discoverStorageChannel(it) }
                    }
                    LicenseStatus.EXPIRED -> {
                        _uiMessage.value = "This license certificate is already expired."
                    }
                    else -> Unit
                }
            }.onFailure { err ->
                _uiMessage.value = err.localizedMessage ?: "License activation failed"
            }
        }
    }

    fun restoreLicenseFromHistory(licenseId: String) {
        viewModelScope.launch {
            val uid = (authStep.value as? TelegramAuthStep.Ready)?.user?.userId
                ?: vault.loadLastTelegramUserId().takeIf { it > 0L }
            licenseRepo.restoreFromHistory(licenseId, uid)
                .onSuccess { _uiMessage.value = "License restored." }
                .onFailure { _uiMessage.value = it.localizedMessage ?: "Could not restore license" }
        }
    }

    fun importRevocationList(rawJson: String) {
        viewModelScope.launch {
            licenseRepo.importSignedRevocationList(rawJson)
                .onSuccess { count -> _uiMessage.value = "Applied signed revocation list ($count entry/entries)." }
                .onFailure { _uiMessage.value = it.localizedMessage ?: "Invalid revocation list" }
        }
    }

    fun savePricingTier(tier: PricingTier) {
        viewModelScope.launch {
            pricingRepo.saveTier(tier)
            _uiMessage.value = "Updated '${tier.label}' pricing tier."
        }
    }

    fun resetPricingCatalog() {
        viewModelScope.launch {
            pricingRepo.resetDefaults()
            _uiMessage.value = "Restored default pricing catalog."
        }
    }

    // --- Preferences & Security ---

    fun setDarkTheme(enabled: Boolean) = viewModelScope.launch { prefs.setDarkTheme(enabled) }
    fun setWifiOnlyUploads(enabled: Boolean) = viewModelScope.launch { prefs.setWifiOnlyUploads(enabled) }
    fun setWifiOnlyBackup(enabled: Boolean) = viewModelScope.launch {
        prefs.setWifiOnlyBackup(enabled)
        TelegriveSyncWorker.schedulePeriodic(app, enabled, preferencesState.value.chargingOnlyBackup)
    }
    fun setChargingOnlyBackup(enabled: Boolean) = viewModelScope.launch {
        prefs.setChargingOnlyBackup(enabled)
        TelegriveSyncWorker.schedulePeriodic(app, preferencesState.value.wifiOnlyBackup, enabled)
    }
    fun setAutoBackupEnabled(enabled: Boolean) = viewModelScope.launch {
        prefs.setAutoBackupEnabled(enabled)
        if (enabled) {
            TelegriveSyncWorker.schedulePeriodic(
                app,
                preferencesState.value.wifiOnlyBackup,
                preferencesState.value.chargingOnlyBackup
            )
        }
    }
    fun setBackupVideos(enabled: Boolean) = viewModelScope.launch { prefs.setBackupVideos(enabled) }
    fun setBiometricEnabled(enabled: Boolean) = viewModelScope.launch { prefs.setBiometricEnabled(enabled) }
    fun setAutoLockTimeoutSeconds(sec: Int) = viewModelScope.launch { prefs.setAutoLockTimeoutSeconds(sec) }
    fun setPrivateSpaceClientEncryption(enabled: Boolean) = viewModelScope.launch { prefs.setPrivateSpaceClientEncryption(enabled) }
    fun setAutoDownloadPreviews(enabled: Boolean) = viewModelScope.launch { prefs.setAutoDownloadPreviews(enabled) }
    fun setAutoCheckUpdates(enabled: Boolean) = viewModelScope.launch { prefs.setAutoCheckUpdates(enabled) }

    fun saveBackendBaseUrl(url: String) = viewModelScope.launch {
        val clean = url.trim().trimEnd('/')
        if (clean.isNotBlank()) {
            prefs.setBackendBaseUrl(clean)
            app.updateCachedBackendBaseUrl(clean)
            _uiMessage.value = "Updated backend URL."
        }
    }

    fun notifyMessage(message: String) {
        _uiMessage.value = message
    }

    fun checkForUpdates() = updateManager.checkForUpdates(true)
    fun startUpdateDownload() = updateManager.startDownload()
    fun cancelUpdateDownload() = updateManager.cancelDownload()
    fun installUpdate() = updateManager.installUpdate()
    fun dismissUpdate() = updateManager.dismissUpdate()

    fun configureAppLockPin(pin: String) {
        viewModelScope.launch {
            vault.setPin(pin)
            prefs.setAppLockEnabled(true)
            _uiMessage.value = "App Lock PIN enabled."
        }
    }

    fun disableAppLock() {
        viewModelScope.launch {
            prefs.setAppLockEnabled(false)
            vault.clearPin()
            _isAppLocked.value = false
            _uiMessage.value = "App Lock disabled."
        }
    }
}
