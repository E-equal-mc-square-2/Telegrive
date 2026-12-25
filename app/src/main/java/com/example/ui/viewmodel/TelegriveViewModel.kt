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
import com.example.data.remote.SupabasePrices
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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import kotlin.math.roundToLong

import com.example.data.ai.OwnerPricingAiService
import com.example.data.ai.PricingAiUiState
import com.example.data.remote.ParsedApkMetadata
import com.example.domain.model.PriceAnnouncement
import com.example.domain.model.TelegramAppUpdateEnvelope
import com.example.domain.telegram.TelegramChannelAppUpdate
import com.example.domain.telegram.TelegramChannelOption
import com.example.security.KeyCheckReport
import com.example.security.OfflineIssuedKeyRecord
import com.example.security.OfflineKeyIssueRequest
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.example.ui.util.DeviceFileActions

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
    OWNER_PANEL("Owner Panel"),
    OFFLINE_KEY_STUDIO("Key Studio"),
    CHARLOTTE_DIRECT("Charlotte Direct"),
    SHARED_LINKS("Shared Links"),
    AI_ASSISTANT("De Vanta AI")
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
    val charlotteManager = app.charlotteDirectManager
    val shareLinkManager = app.shareLinkManager
    val firebaseAuth = app.firebaseAuth
    val firestoreDb = app.firestoreDb
    private val pricingAiService = OwnerPricingAiService()

    private fun googleWebClientId(): String {
        val resourceId = app.resources.getIdentifier("default_web_client_id", "string", app.packageName)
        return if (resourceId == 0) "" else runCatching { app.getString(resourceId) }.getOrDefault("")
    }

    val charlotteEnabled = charlotteManager.isEnabled
    val charlottePairedDeviceLabel = charlotteManager.pairedDeviceLabel
    val charlottePendingApprovals = charlotteManager.pendingApprovals
    val charlotteOfflineQueue = charlotteManager.offlineQueue
    val charlotteActionLog = charlotteManager.actionLog
    val shareLinks: StateFlow<List<com.example.data.local.ShareLinkEntity>> = shareLinkManager.allLinks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val isLowRamDevice: Boolean = runCatching {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        am?.isLowRamDevice == true
    }.getOrDefault(false)

    private val deVantaJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val deVantaClient = app.deVantaAiClient
    private val deVantaBackend = object : com.example.data.devanta.DriveConnectorBackend {
        override suspend fun searchFiles(query: String, limit: Int): List<Pair<String, String>> {
            val q = query.lowercase()
            return publicFiles.value
                .filter { q.isBlank() || it.displayName().lowercase().contains(q) }
                .take(limit)
                .map { it.id to it.displayName() }
        }

        override suspend fun listRecentFiles(limit: Int): List<Pair<String, String>> =
            publicFiles.value
                .sortedByDescending { it.addedAtMs.takeIf { ts -> ts > 0L } ?: it.modifiedAtMs }
                .take(limit)
                .map { it.id to it.displayName() }

        override suspend fun getFileInfo(fileIdOrName: String): String? {
            val target = publicFiles.value.firstOrNull {
                it.id == fileIdOrName || it.displayName().equals(fileIdOrName, ignoreCase = true)
            } ?: return null
            return "${target.displayName()} • ${target.sizeBytes} bytes • ${target.category}"
        }

        override suspend fun getStorageStatsSummary(): String {
            val files = publicFiles.value
            val totalBytes = files.sumOf { it.sizeBytes }
            val mb = totalBytes / (1024L * 1024L)
            return "${files.size} active file(s) (~$mb MB) in your private Telegram channel. No KilooDrive storage limit."
        }

        override suspend fun findDuplicates(): List<String> {
            val files = publicFiles.value
            val byNameSize = files.groupBy { "${it.displayName().lowercase()}_${it.sizeBytes}" }
                .filterValues { it.size > 1 }
            return byNameSize.values.map { group ->
                "${group.first().displayName()} (${group.size} copies)"
            }
        }

        override suspend fun organizeSuggestions(): List<String> {
            val rootCount = publicFiles.value.count { it.folderId == TelegriveConstants.ROOT_FOLDER_ID }
            val videoCount = publicFiles.value.count { it.category == FileCategory.VIDEO.name }
            val docCount = publicFiles.value.count { it.category == FileCategory.DOCUMENT.name }
            return buildList {
                if (rootCount > 10) add("Move $rootCount root files into topic folders.")
                if (videoCount > 5) add("Group $videoCount videos into a Videos folder or album.")
                if (docCount > 5) add("Archive $docCount documents into a Docs folder.")
            }
        }

        override suspend fun renameFile(fileId: String, newName: String): Result<String> = runCatching {
            storageRepo.renameFile(fileId, newName)
            shareLinkManager.syncRenamedFile(fileId, newName)
            "Renamed file to $newName."
        }

        override suspend fun moveFile(fileId: String, targetFolderId: String): Result<String> = runCatching {
            storageRepo.moveFile(fileId, targetFolderId)
            "Moved file to folder."
        }

        override suspend fun createShareLink(fileId: String): Result<String> {
            val f = publicFiles.value.firstOrNull { it.id == fileId }
                ?: return Result.failure(IllegalArgumentException("Public file not found."))
            val p = preferencesState.value
            return shareLinkManager.createShareLink(
                file = f,
                expiryPreset = com.example.data.share.ShareExpiryPreset.SEVEN_DAYS,
                botUsername = p.shareBotUsername,
                webShareBaseUrl = p.shareWebBaseUrl
            ).map { shareLinkManager.formatShareUrl(it) }
        }

        override suspend fun revokeShareLink(linkId: String): Result<String> = runCatching {
            shareLinkManager.revokeLink(linkId)
            "Revoked share link."
        }

        override suspend fun retryFailedTransfers(): Result<String> = runCatching {
            syncEngine.retryAllFailed()
            syncNow()
            "Queued retry for failed transfers."
        }

        override suspend fun startBackupNow(): Result<String> = runCatching {
            runPhotoBackupNow()
            "Started incremental photo/video backup."
        }

        override suspend fun resolveFileNames(fileIds: List<String>): List<String> =
            fileIds.map { id -> publicFiles.value.firstOrNull { it.id == id }?.displayName() ?: id }

        override suspend fun moveToTrash(fileIds: List<String>): Result<String> = runCatching {
            fileIds.forEach { storageRepo.moveToTrash(it) }
            "Moved ${fileIds.size} file(s) to Trash."
        }
    }
    private val deVantaConnector = com.example.data.devanta.DriveConnectorImpl(
        backend = deVantaBackend,
        logStore = com.example.data.devanta.VaultActionLogStore(vault)
    )
    val deVantaActionLog: StateFlow<List<com.example.data.devanta.AiActionLogEntry>> = deVantaConnector.actionLog

    private val _deVantaModels = MutableStateFlow(loadCachedDeVantaModels())
    val deVantaModels: StateFlow<List<com.example.data.devanta.AiModelInfo>> = _deVantaModels.asStateFlow()

    private val _deVantaMessages = MutableStateFlow<List<com.example.data.devanta.AiChatMessage>>(emptyList())
    val deVantaMessages: StateFlow<List<com.example.data.devanta.AiChatMessage>> = _deVantaMessages.asStateFlow()

    private val _deVantaBusy = MutableStateFlow(false)
    val deVantaBusy: StateFlow<Boolean> = _deVantaBusy.asStateFlow()

    private val _deVantaError = MutableStateFlow<String?>(null)
    val deVantaError: StateFlow<String?> = _deVantaError.asStateFlow()

    private val _deVantaHasKey = MutableStateFlow(vault.hasDeVantaApiKey())
    val deVantaHasKey: StateFlow<Boolean> = _deVantaHasKey.asStateFlow()

    private val _pendingAiDestructive = MutableStateFlow<com.example.data.devanta.PendingDestructiveAction?>(null)
    val pendingAiDestructive: StateFlow<com.example.data.devanta.PendingDestructiveAction?> = _pendingAiDestructive.asStateFlow()

    private var deVantaCancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    private var deVantaStreamJob: kotlinx.coroutines.Job? = null

    val firebaseUser: StateFlow<FirebaseUser?> = (
        firebaseAuth?.authStateFlow() ?: flowOf(null)
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), firebaseAuth?.currentUser)

    private val _pricingAiState = MutableStateFlow<PricingAiUiState>(PricingAiUiState.Idle)
    val pricingAiState: StateFlow<PricingAiUiState> = _pricingAiState.asStateFlow()

    val updateManager = com.example.data.update.UpdateManager(
        context = app,
        preferences = prefs,
        backendClient = app.backendFunctionsClient,
        telegramGateway = telegram
    )
    val updateState: StateFlow<com.example.data.update.UpdateState> = updateManager.updateState
    val currentVersionName: String get() = updateManager.currentVersionName
    val currentVersionCode: Int get() = updateManager.currentVersionCode

    val authStep: StateFlow<TelegramAuthStep> = telegram.authStep
    val isOwner: StateFlow<Boolean> = authStep
        .map { step -> TelegriveConstants.isOwnerUser((step as? TelegramAuthStep.Ready)?.user) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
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

    private val _viewerError = MutableStateFlow<String?>(null)
    val viewerError: StateFlow<String?> = _viewerError.asStateFlow()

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

    private val _mediaAccessLevel = MutableStateFlow(
        com.example.data.sync.MediaPermissionHelper.getAccessLevel(app)
    )
    val mediaAccessLevel: StateFlow<com.example.data.sync.MediaAccessLevel> = _mediaAccessLevel.asStateFlow()

    private val _deviceMediaBuckets = MutableStateFlow<List<com.example.data.sync.DeviceMediaBucketSummary>>(emptyList())
    val deviceMediaBuckets: StateFlow<List<com.example.data.sync.DeviceMediaBucketSummary>> = _deviceMediaBuckets.asStateFlow()

    val pricingTiers: StateFlow<List<PricingTier>> = pricingRepo.tiers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val licenseHistory: StateFlow<List<SignedLicenseCertificate>> = licenseRepo.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlineIssuedKeys: StateFlow<List<OfflineIssuedKeyRecord>> = licenseRepo.offlineIssuedKeys
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val ownerOfflinePublicKeySpki: StateFlow<String?> = licenseRepo.ownerOfflinePublicKeySpki
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _latestIssuedOfflineKey = MutableStateFlow<OfflineIssuedKeyRecord?>(null)
    val latestIssuedOfflineKey: StateFlow<OfflineIssuedKeyRecord?> = _latestIssuedOfflineKey.asStateFlow()

    private val _availableTelegramChannels = MutableStateFlow<List<TelegramChannelOption>>(emptyList())
    val availableTelegramChannels: StateFlow<List<TelegramChannelOption>> = _availableTelegramChannels.asStateFlow()

    private val _channelAppUpdates = MutableStateFlow<List<TelegramChannelAppUpdate>>(emptyList())
    val channelAppUpdates: StateFlow<List<TelegramChannelAppUpdate>> = _channelAppUpdates.asStateFlow()

    private val _selectedUpdateChannelId = MutableStateFlow(0L)
    val selectedUpdateChannelId: StateFlow<Long> = _selectedUpdateChannelId.asStateFlow()

    private val _ownerParsedApk = MutableStateFlow<ParsedApkMetadata?>(null)
    val ownerParsedApk: StateFlow<ParsedApkMetadata?> = _ownerParsedApk.asStateFlow()

    private val _ownerPickedApkUri = MutableStateFlow<Uri?>(null)
    val ownerPickedApkUri: StateFlow<Uri?> = _ownerPickedApkUri.asStateFlow()

    private val _channelApkUploadProgress = MutableStateFlow<Float?>(null)
    val channelApkUploadProgress: StateFlow<Float?> = _channelApkUploadProgress.asStateFlow()

    val licenseEvaluation: StateFlow<LicenseEvaluation> = combine(
        authStep,
        licenseRepo.currentCertificate,
        licenseRepo.revokedIds,
        ownerOfflinePublicKeySpki
    ) { step, _, _, _ ->
        val readyUser = (step as? TelegramAuthStep.Ready)?.user
        val uid = readyUser?.userId ?: vault.loadLastTelegramUserId().takeIf { it > 0L }
        val phone = readyUser?.phoneNumber?.takeIf { it.isNotBlank() } ?: vault.loadLastTelegramPhone()
        licenseRepo.evaluateForUser(uid, authenticatedPhoneNumber = phone)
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
            refreshGlobalSupabasePrices()
            telegram.start()
            updateManager.checkForUpdatesIfDue()
        }

        viewModelScope.launch {
            val savedPrefs = prefs.state.first()
            val savedField = runCatching { SortField.valueOf(savedPrefs.filesSortField) }
                .getOrDefault(SortField.CAPTURED_AT)
            val savedDir = if (savedPrefs.filesSortDirection == "ASC") SortDirection.ASC else SortDirection.DESC
            _sortOption.value = SortOption(savedField, savedDir)
            if (!savedPrefs.libraryResortedNoticeShown) {
                val updatedCount = runCatching { storageRepo.recomputeCapturedDatesAndResort() }.getOrDefault(0)
                if (updatedCount > 0) {
                    _uiMessage.value = "Library re-sorted by real capture date."
                }
                prefs.setLibraryResortedNoticeShown(true)
            }
        }

        viewModelScope.launch {
            preferencesState.collect { pref ->
                app.updateCachedBackendBaseUrl(pref.backendBaseUrl)
                if (pref.updateChannelId != 0L) {
                    _selectedUpdateChannelId.value = pref.updateChannelId
                }
            }
        }

        // Observe Telegram auth completion to discover/connect private storage channel & lock owner features
        viewModelScope.launch {
            authStep.collect { step ->
                val readyUser = (step as? TelegramAuthStep.Ready)?.user
                val ownerNow = TelegriveConstants.isOwnerUser(readyUser)
                licenseRepo.allowLocalVaultPublicKey = ownerNow
                if (step is TelegramAuthStep.Ready) {
                    vault.saveLastTelegramUserId(step.user.userId)
                    vault.saveLastTelegramPhone(step.user.phoneNumber)
                    discoverStorageChannel(step.user)
                    discoverAppUpdateChannel(ownerNow)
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

        // Backfill missing preview thumbnails for locally cached or cloud media
        viewModelScope.launch(Dispatchers.IO) {
            combine(publicFiles, preferencesState) { files, pref -> files to pref.autoDownloadPreviews }
                .collect { (files, allowNet) ->
                    val candidates = files
                        .filter { !it.isEncryptedClientSide }
                        .filter {
                            val t = it.thumbnailLocalPath
                            t.isNullOrBlank() || !File(t).exists()
                        }
                        .take(24)
                    for (file in candidates) {
                        storageRepo.ensureThumbnailForFile(file, allowNetworkDownload = allowNet)
                    }
                }
        }

        // Observe global pricing catalog & AI announcements from Firestore when Google-authenticated
        @OptIn(ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            firebaseUser
                .flatMapLatest { user ->
                    if (user != null && firestoreDb != null) {
                        ownerRepo.observePricingCatalog()
                            .catch { err ->
                                if (err is CancellationException) throw err
                                if (err is FirebaseFirestoreException) {
                                    android.util.Log.w("TelegriveViewModel", "Pricing catalog listener warning: ${err.code}", err)
                                } else {
                                    android.util.Log.e("TelegriveViewModel", "Pricing catalog listener failed", err)
                                }
                                emit(null)
                            }
                    } else {
                        flowOf(null)
                    }
                }
                .collect { remoteCatalog ->
                    if (remoteCatalog != null && remoteCatalog.tiers.isNotEmpty()) {
                        pricingRepo.applyRemoteCatalog(remoteCatalog.tiers.map { it.toDomain() })
                        remoteCatalog.toAnnouncement()?.let { ann ->
                            prefs.setLatestPriceAnnouncement(ann)
                        }
                    }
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
        if ((destination == TelegriveDestination.OWNER_PANEL ||
                destination == TelegriveDestination.OFFLINE_KEY_STUDIO ||
                destination == TelegriveDestination.CHARLOTTE_DIRECT) &&
            !isOwner.value
        ) {
            _uiMessage.value = "Owner access only (Telegram ID ${TelegriveConstants.OWNER_TELEGRAM_USER_ID})."
            return
        }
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
        val nextDir = if (current.field == field) {
            if (current.direction == SortDirection.DESC) SortDirection.ASC else SortDirection.DESC
        } else {
            if (field == SortField.NAME || field == SortField.TYPE) SortDirection.ASC else SortDirection.DESC
        }
        _sortOption.value = SortOption(field, nextDir)
        viewModelScope.launch {
            prefs.setFilesSort(field.name, nextDir.name)
        }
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
                LicenseStatus.INVALID_SIGNATURE -> "Invalid license signature. Activate a genuine KDV1 certificate."
                LicenseStatus.DEVICE_MISMATCH -> "Device mismatch: this license is bound to a different installation."
                LicenseStatus.ACCOUNT_MISMATCH -> "Account mismatch: switch to the bound Telegram account or phone number."
                LicenseStatus.INVALID -> eval.errorDetail ?: "License validation failed."
                else -> "Activate a KilooDrive Premium license to upload, download, and manage cloud files."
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
        val cleanName = newName.trim()
        viewModelScope.launch {
            storageRepo.renameFile(fileId, cleanName)
            shareLinkManager.syncRenamedFile(fileId, cleanName)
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

    fun toggleHiddenFromPhotos(fileId: String) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            storageRepo.toggleHiddenFromPhotos(fileId)
            syncNow()
        }
    }

    fun moveToPrivateOrPublic(file: CloudFileEntity) {
        if (!requirePremiumActive()) return
        val movingToPrivate = !file.isPrivateSpace
        val targetFolder = if (movingToPrivate) {
            TelegriveConstants.PRIVATE_SPACE_FOLDER_ID
        } else {
            TelegriveConstants.ROOT_FOLDER_ID
        }
        viewModelScope.launch {
            storageRepo.moveFile(file.id, targetFolder, markPrivate = movingToPrivate)
            _uiMessage.value = if (movingToPrivate) {
                "Moved '${file.displayName()}' to Private Space."
            } else {
                "Removed '${file.displayName()}' from Private Space."
            }
            syncNow()
        }
    }

    fun moveSingleFile(fileId: String, targetFolderId: String) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            val isPrivate = targetFolderId == TelegriveConstants.PRIVATE_SPACE_FOLDER_ID
            storageRepo.moveFile(fileId, targetFolderId, markPrivate = isPrivate)
            _selectedFileIds.value = emptySet()
            _uiMessage.value = "File moved."
            syncNow()
        }
    }

    fun copySingleFile(fileId: String, targetFolderId: String) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            storageRepo.copyFile(fileId, targetFolderId)
            _selectedFileIds.value = emptySet()
            _uiMessage.value = "Copy created."
            syncNow()
        }
    }

    fun showInFolder(file: CloudFileEntity) {
        if (file.isPrivateSpace) {
            navigate(TelegriveDestination.PRIVATE_SPACE)
        } else {
            _currentDestination.value = TelegriveDestination.FILES
            _currentFolderId.value = file.folderId.ifBlank { TelegriveConstants.ROOT_FOLDER_ID }
            _selectedFileIds.value = emptySet()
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
            val cid = _channelId.value
            val eval = licenseEvaluation.value
            if (cid != 0L && eval.isPremiumUnlocked) {
                syncEngine.processQueue(
                    channelId = cid,
                    isPremiumUnlocked = true,
                    wifiOnlyGlobal = preferencesState.value.wifiOnlyUploads
                )
                storageRepo.reconcileRemoteSnapshot(cid)
            } else {
                TelegriveSyncWorker.triggerImmediate(app)
            }
            _uiMessage.value = "Permanently deleted from cloud."
        }
    }

    fun requestPreviewThumbnail(file: CloudFileEntity) {
        if (file.isEncryptedClientSide) return
        val existingPath = file.thumbnailLocalPath
        if (!existingPath.isNullOrBlank() && File(existingPath).exists()) return
        viewModelScope.launch(Dispatchers.IO) {
            storageRepo.ensureThumbnailForFile(
                file = file,
                allowNetworkDownload = preferencesState.value.autoDownloadPreviews
            )
        }
    }

    fun openFileViewer(file: CloudFileEntity) {
        if (!requirePremiumActive()) return
        _activeViewerFile.value = file
        _viewerLocalFile.value = null
        _viewerError.value = null
        _viewerLoading.value = true
        viewModelScope.launch {
            storageRepo.markOpened(file.id)
            val result = storageRepo.downloadForOffline(file) { /* progress */ }
            result.onSuccess { local ->
                _viewerLocalFile.value = local
                _viewerError.value = null
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Failed to load file preview"
                _viewerError.value = msg
                _uiMessage.value = msg
            }
            _viewerLoading.value = false
        }
    }

    fun retryViewer() {
        _activeViewerFile.value?.let { openFileViewer(it) }
    }

    fun closeViewer() {
        _activeViewerFile.value = null
        _viewerLocalFile.value = null
        _viewerError.value = null
        _viewerLoading.value = false
    }

    fun downloadFileOffline(file: CloudFileEntity) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            _isBusy.value = true
            storageRepo.downloadForOffline(file) { }
                .onSuccess { _uiMessage.value = "'${file.displayName()}' saved for offline viewing." }
                .onFailure { _uiMessage.value = it.localizedMessage ?: "Download failed" }
            _isBusy.value = false
        }
    }

    fun toggleOfflineAvailability(file: CloudFileEntity) {
        if (!requirePremiumActive()) return
        if (file.isDownloadedOffline && file.syncState == "SYNCED") {
            viewModelScope.launch {
                val removed = storageRepo.removeOfflineCopy(file.id)
                _uiMessage.value = if (removed) {
                    "Removed offline copy of '${file.displayName()}'."
                } else {
                    "File is still syncing and cannot be cleared yet."
                }
            }
        } else {
            downloadFileOffline(file)
        }
    }

    fun downloadToPhone(
        file: CloudFileEntity,
        onNeedsSafPicker: ((CloudFileEntity, File) -> Unit)? = null
    ) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val localResult = storageRepo.downloadForOffline(file) { }
                val localFile = localResult.getOrElse { err ->
                    _uiMessage.value = err.localizedMessage ?: "Could not fetch file."
                    return@launch
                }
                val savedRes = withContext(Dispatchers.IO) {
                    DeviceFileActions.saveToPublicDownloads(
                        context = app,
                        sourceFile = localFile,
                        displayName = file.exportFileName(),
                        mimeType = file.mimeType
                    )
                }
                savedRes.onSuccess { location ->
                    _uiMessage.value = "Saved to $location"
                }.onFailure { err ->
                    if (err.message == "SAF_REQUIRED" && onNeedsSafPicker != null) {
                        onNeedsSafPicker(file, localFile)
                    } else {
                        _uiMessage.value = err.localizedMessage ?: "Failed to save file to phone."
                    }
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportLocalFileToUri(sourceFile: File, targetUri: Uri, displayName: String) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = withContext(Dispatchers.IO) {
                    DeviceFileActions.copyToSafUri(app, sourceFile, targetUri)
                }
                res.onSuccess {
                    _uiMessage.value = "Saved '$displayName' to phone."
                }.onFailure { err ->
                    _uiMessage.value = err.localizedMessage ?: "Failed to save file."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun sendFileInTelegram(file: CloudFileEntity) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val localFile = storageRepo.downloadForOffline(file) { }.getOrElse { err ->
                    _uiMessage.value = err.localizedMessage ?: "Could not prepare file for Telegram."
                    return@launch
                }
                val (intent, foundTelegram) = withContext(Dispatchers.IO) {
                    DeviceFileActions.buildSendInTelegramIntent(app, localFile, file.exportFileName(), file.mimeType)
                }
                runCatching { app.startActivity(intent) }.onSuccess {
                    if (!foundTelegram) {
                        _uiMessage.value = "Telegram app not found; opened share sheet."
                    }
                }.onFailure {
                    _uiMessage.value = "Unable to share file to Telegram."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun shareCloudFile(file: CloudFileEntity) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val localFile = storageRepo.downloadForOffline(file) { }.getOrElse { err ->
                    _uiMessage.value = err.localizedMessage ?: "Could not prepare file to share."
                    return@launch
                }
                shareOrOpenExternal(localFile, file.mimeType, openExternal = false, displayName = file.exportFileName())
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun shareOrOpenExternal(
        file: File,
        mimeType: String,
        openExternal: Boolean,
        displayName: String = file.name
    ) {
        try {
            val uri = DeviceFileActions.buildShareUri(app, file, displayName)
            val resolvedMime = mimeType.ifBlank { "*/*" }
            val intent = if (openExternal) {
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, resolvedMime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = resolvedMime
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
            val persisted = runCatching {
                app.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }.isSuccess
            val cleanName = com.example.data.sync.PhotoBackupManager.formatAlbumDisplayName(treeUri, name)
            storageRepo.addBackupAlbum(treeUri.toString(), cleanName)
            if (!persisted) {
                _uiMessage.value = "Added '$cleanName' (temporary folder access; re-select if Android revokes it)."
            } else {
                _uiMessage.value = "Added '$cleanName' for auto backup."
            }
            if (preferencesState.value.autoBackupEnabled) {
                TelegriveSyncWorker.schedulePeriodic(
                    app,
                    preferencesState.value.wifiOnlyBackup,
                    preferencesState.value.chargingOnlyBackup
                )
                runPhotoBackupNow(silentIfNoAlbums = true)
            }
        }
    }

    fun toggleBackupAlbum(album: BackupAlbumEntity) {
        viewModelScope.launch {
            storageRepo.toggleBackupAlbum(album)
            if (!album.isEnabled && preferencesState.value.autoBackupEnabled) {
                runPhotoBackupNow(silentIfNoAlbums = true)
            }
        }
    }

    fun removeBackupAlbum(treeUri: String) {
        viewModelScope.launch { storageRepo.removeBackupAlbum(treeUri) }
    }

    fun refreshDeviceMediaBuckets() {
        viewModelScope.launch(Dispatchers.IO) {
            val access = com.example.data.sync.MediaPermissionHelper.getAccessLevel(app)
            _mediaAccessLevel.value = access
            if (access != com.example.data.sync.MediaAccessLevel.DENIED) {
                val buckets = com.example.data.sync.DeviceMediaStoreScanner.summarizeBuckets(
                    context = app,
                    includeVideos = preferencesState.value.backupVideos
                )
                _deviceMediaBuckets.value = buckets
            } else {
                _deviceMediaBuckets.value = emptyList()
            }
        }
    }

    fun onMediaPermissionResult() {
        val access = com.example.data.sync.MediaPermissionHelper.getAccessLevel(app)
        _mediaAccessLevel.value = access
        refreshDeviceMediaBuckets()
        when (access) {
            com.example.data.sync.MediaAccessLevel.FULL -> {
                if (preferencesState.value.autoBackupEnabled) {
                    TelegriveSyncWorker.schedulePeriodic(
                        app,
                        preferencesState.value.wifiOnlyBackup,
                        preferencesState.value.chargingOnlyBackup
                    )
                    runPhotoBackupNow(silentIfNoAlbums = true)
                } else {
                    _uiMessage.value = "Photos & Videos access granted. Tap Back Up Now to start!"
                }
            }
            com.example.data.sync.MediaAccessLevel.PARTIAL -> {
                if (preferencesState.value.autoBackupEnabled) {
                    runPhotoBackupNow(silentIfNoAlbums = true)
                } else {
                    _uiMessage.value = "Limited access granted. Only selected photos & videos will be backed up."
                }
            }
            com.example.data.sync.MediaAccessLevel.DENIED -> {
                _uiMessage.value = "Allow Photos & Videos permission to automatically back up all existing files."
            }
        }
    }

    fun runPhotoBackupNow(silentIfNoAlbums: Boolean = false) {
        if (!requirePremiumActive()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val p = preferencesState.value
                val eval = licenseEvaluation.value
                val res = backupManager.scanAndQueueEnabledAlbumsDetailed(
                    includeVideos = p.backupVideos,
                    wifiOnly = p.wifiOnlyBackup,
                    chargingOnly = p.chargingOnlyBackup,
                    isOnWifi = syncEngine.isOnUnmeteredWifi(),
                    isCharging = syncEngine.isCharging(),
                    totalQuotaBytes = eval.certificate?.payload?.quotaBytes ?: (10L * 1024L * 1024L * 1024L),
                    isPremiumUnlocked = eval.isPremiumUnlocked,
                    scanAllDeviceMedia = p.autoBackupAllDeviceMedia
                )
                res.onSuccess { summary ->
                    refreshDeviceMediaBuckets()
                    if (summary.needsMediaPermission && summary.enabledAlbumCount == 0) {
                        if (!silentIfNoAlbums) {
                            _uiMessage.value = "Allow Photos & Videos access to automatically back up all existing files."
                        }
                        return@onSuccess
                    }
                    if (!p.autoBackupAllDeviceMedia && summary.enabledAlbumCount == 0) {
                        if (!silentIfNoAlbums) {
                            _uiMessage.value = "Turn on 'Auto-select all device media' or add an extra folder first."
                        }
                        return@onSuccess
                    }
                    prefs.setLastBackupRunMs(System.currentTimeMillis())
                    val mediaLabel = if (p.backupVideos) "images & videos" else "images"
                    _uiMessage.value = when {
                        summary.queuedCount > 0 -> {
                            buildString {
                                if (summary.deviceMediaFoundCount > 0) {
                                    append("Found ${summary.deviceMediaFoundCount} • ")
                                }
                                append("Queued ${summary.queuedCount} new item(s) for backup")
                                if (summary.skippedDuplicates > 0) append(" • ${summary.skippedDuplicates} skipped")
                                if (summary.permissionLostCount > 0) append(" • ${summary.permissionLostCount} folder(s) need access")
                            }
                        }
                        summary.permissionLostCount > 0 ->
                            "Folder access was revoked for ${summary.permissionLostCount} extra folder(s)."
                        summary.failedCount > 0 ->
                            "Backup finished with ${summary.failedCount} issue(s). Check Backup History in Albums."
                        summary.skippedDuplicates > 0 ->
                            "All $mediaLabel are up to date (${summary.skippedDuplicates} already backed up)."
                        summary.deviceMediaFoundCount == 0 && p.autoBackupAllDeviceMedia ->
                            "No $mediaLabel found on this device yet."
                        else -> "All $mediaLabel are up to date."
                    }
                    if (summary.queuedCount > 0) {
                        syncNow()
                    }
                }.onFailure { err ->
                    _uiMessage.value = err.localizedMessage ?: "Auto backup could not start."
                }
            } finally {
                _isBusy.value = false
            }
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
        val webClientId = googleWebClientId()
        viewModelScope.launch {
            _isBusy.value = true
            when (val outcome = onGoogleSignInClicked(activityContext, auth, webClientId)) {
                is GoogleSignInOutcome.Success -> {
                    _uiMessage.value = "Signed in as ${outcome.user.email ?: outcome.user.uid}"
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

    fun signInFirebaseWithEmail(email: String, pass: String, onComplete: ((Boolean) -> Unit)? = null) {
        val auth = firebaseAuth ?: run {
            _uiMessage.value = "Firebase Authentication is not initialized."
            onComplete?.invoke(false)
            return
        }
        val trimmed = email.trim()
        if (trimmed.isBlank() || pass.isEmpty()) {
            _uiMessage.value = "Enter email and password."
            onComplete?.invoke(false)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            auth.signInWithEmailAndPassword(trimmed, pass)
                .addOnSuccessListener { res ->
                    _uiMessage.value = "Signed in as ${res.user?.email ?: res.user?.uid}"
                    _isBusy.value = false
                    onComplete?.invoke(true)
                }
                .addOnFailureListener { err ->
                    _uiMessage.value = err.localizedMessage ?: "Sign-in failed."
                    _isBusy.value = false
                    onComplete?.invoke(false)
                }
        }
    }

    fun trySilentFirebaseGoogleSignIn(activityContext: Context) {
        val auth = firebaseAuth ?: return
        if (auth.currentUser != null) return
        val webClientId = googleWebClientId()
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

    fun activateLicense(rawTokenOrJson: String) {
        val trimmed = rawTokenOrJson.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val tgUser = (authStep.value as? TelegramAuthStep.Ready)?.user
            val uid = tgUser?.userId ?: vault.loadLastTelegramUserId().takeIf { it > 0L }
            val phone = tgUser?.phoneNumber?.takeIf { it.isNotBlank() } ?: vault.loadLastTelegramPhone()

            val result = licenseRepo.activateLicense(trimmed, uid, authenticatedPhoneNumber = phone)
            result.onSuccess { eval ->
                when (eval.status) {
                    LicenseStatus.ACTIVE, LicenseStatus.EXPIRING_SOON -> {
                        _uiMessage.value = "Offline license verified & activated: ${eval.certificate?.payload?.planName}"
                        tgUser?.let { discoverStorageChannel(it) }
                    }
                    LicenseStatus.EXPIRED -> {
                        _uiMessage.value = "Expired license: renew with ${TelegriveConstants.OWNER_TELEGRAM_HANDLE}."
                    }
                    else -> {
                        _uiMessage.value = eval.errorDetail ?: eval.status.label
                    }
                }
            }.onFailure { err ->
                _uiMessage.value = err.localizedMessage ?: "Offline license verification failed."
            }
        }
    }

    fun restoreLicenseFromHistory(licenseId: String) {
        viewModelScope.launch {
            val tgUser = (authStep.value as? TelegramAuthStep.Ready)?.user
            val uid = tgUser?.userId ?: vault.loadLastTelegramUserId().takeIf { it > 0L }
            val phone = tgUser?.phoneNumber?.takeIf { it.isNotBlank() } ?: vault.loadLastTelegramPhone()
            licenseRepo.restoreFromHistory(licenseId, uid, authenticatedPhoneNumber = phone)
                .onSuccess { _uiMessage.value = "License restored and re-verified." }
                .onFailure { _uiMessage.value = it.localizedMessage ?: "Could not restore license." }
        }
    }

    fun importRevocationList(rawJson: String) {
        viewModelScope.launch {
            licenseRepo.importSignedRevocationList(rawJson)
                .onSuccess { count -> _uiMessage.value = "Applied signed revocation list ($count entry/entries)." }
                .onFailure { _uiMessage.value = it.localizedMessage ?: "Invalid revocation list." }
        }
    }

    // --- In-App Offline Key Studio (Locked to Owner Telegram ID 2140020900) ---

    private fun requireOwnerAccess(): Long? {
        val readyUser = (authStep.value as? TelegramAuthStep.Ready)?.user
        if (!TelegriveConstants.isOwnerUser(readyUser)) {
            _uiMessage.value = "Owner access only (Telegram ID ${TelegriveConstants.OWNER_TELEGRAM_USER_ID})."
            return null
        }
        return readyUser?.userId
    }

    fun hasOwnerOfflinePrivateKey(): Boolean = isOwner.value && licenseRepo.hasOwnerOfflinePrivateKey()

    fun isOwnerKeystoreProtected(): Boolean = licenseRepo.isKeystoreProtected()

    fun exportableOwnerPublicKeySpki(): String = licenseRepo.activeExportablePublicKeySpki()

    fun generateOwnerOfflineKeypair() {
        val uid = requireOwnerAccess() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = withContext(Dispatchers.Default) {
                    runCatching { licenseRepo.generateOwnerOfflineKeypair(uid) }
                }
                res.onSuccess { bundle ->
                    vault.copySensitiveToClipboard("KilooDrive Public Key", bundle.publicKeySpkiBase64)
                    _uiMessage.value = "Generated new Keystore-sealed Ed25519 signing keypair and copied public key."
                }.onFailure { err ->
                    _uiMessage.value = err.localizedMessage ?: "Failed to generate Ed25519 keypair."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun importOwnerOfflinePrivateKey(pkcs8Base64: String) {
        val uid = requireOwnerAccess() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = withContext(Dispatchers.Default) {
                    licenseRepo.importOwnerOfflinePrivateKey(pkcs8Base64, uid)
                }
                res.onSuccess {
                    _uiMessage.value = "Imported Owner Ed25519 private signing key into Keystore vault."
                }.onFailure { err ->
                    _uiMessage.value = err.localizedMessage ?: "Invalid Ed25519 PKCS#8 private key."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportEncryptedOwnerKeyBackup(passphrase: String): Result<String> {
        val uid = requireOwnerAccess()
            ?: return Result.failure(SecurityException("Owner authentication required."))
        return licenseRepo.exportEncryptedOwnerKeyBackup(passphrase, uid)
    }

    fun importEncryptedOwnerKeyBackup(backupToken: String, passphrase: String) {
        val uid = requireOwnerAccess() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = withContext(Dispatchers.Default) {
                    licenseRepo.importEncryptedOwnerKeyBackup(backupToken, passphrase, uid)
                }
                res.onSuccess {
                    _uiMessage.value = "Restored encrypted Ed25519 signing key into Keystore vault."
                }.onFailure { err ->
                    _uiMessage.value = err.localizedMessage ?: "Could not decrypt private key backup."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun issueOfflinePhoneBoundKey(request: OfflineKeyIssueRequest) {
        val uid = requireOwnerAccess() ?: return
        licenseRepo.issueOfflinePhoneBoundKey(request, ownerUserId = uid)
            .onSuccess { record ->
                _latestIssuedOfflineKey.value = record
                _uiMessage.value = "Signed Ed25519 license ${record.licenseId}."
            }
            .onFailure { err ->
                _uiMessage.value = err.localizedMessage ?: "Could not sign offline license."
            }
    }

    fun inspectOfflineKey(
        rawInput: String,
        testPhone: String?,
        testTelegramUserId: Long? = null
    ): KeyCheckReport {
        return licenseRepo.inspectKeyForOwner(rawInput, testPhone, testTelegramUserId)
    }

    fun clearLatestIssuedOfflineKey() {
        _latestIssuedOfflineKey.value = null
    }

    fun toggleOfflineIssuedRevocation(licenseId: String, revoke: Boolean) {
        if (requireOwnerAccess() == null) return
        licenseRepo.toggleOfflineIssuedRevocation(licenseId, revoke)
        _uiMessage.value = if (revoke) "Revoked offline key $licenseId locally." else "Restored offline key $licenseId."
    }

    fun savePricingTier(tier: PricingTier) {
        if (requireOwnerAccess() == null) return
        viewModelScope.launch {
            pricingRepo.saveTier(tier)
            _uiMessage.value = "Updated '${tier.label}' pricing tier."
        }
    }

    fun resetPricingCatalog() {
        if (requireOwnerAccess() == null) return
        viewModelScope.launch {
            pricingRepo.resetDefaults()
            _uiMessage.value = "Restored default pricing catalog."
        }
    }

    fun calculatePricingWithAi(instruction: String) {
        if (requireOwnerAccess() == null) return
        val current = pricingTiers.value
        if (current.isEmpty()) {
            _pricingAiState.value = PricingAiUiState.Error("Pricing catalog is not loaded yet.")
            return
        }
        viewModelScope.launch {
            _pricingAiState.value = PricingAiUiState.Loading
            val res = pricingAiService.calculatePricingAndAnnouncement(
                currentTiers = current,
                ownerInstruction = instruction,
                onStreamProgress = { msg ->
                    _pricingAiState.value = PricingAiUiState.Streaming(msg)
                }
            )
            res.onSuccess { proposal ->
                _pricingAiState.value = PricingAiUiState.ProposalReady(proposal)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _pricingAiState.value = PricingAiUiState.Error(
                    err.localizedMessage ?: "AI pricing calculation failed."
                )
            }
        }
    }

    fun clearPricingAiProposal() {
        _pricingAiState.value = PricingAiUiState.Idle
    }

    private suspend fun refreshGlobalSupabasePrices() {
        val remoteResult = SupabasePrices.fetchPricesResult()
        val remoteItems = remoteResult.getOrNull() ?: return
        if (remoteItems.isEmpty()) return

        val byName = remoteItems.associateBy { SupabasePrices.normalizeName(it.name) }
        val localTiers = pricingTiers.value.ifEmpty { return }
        var changedAny = false
        val merged = localTiers.map { tier ->
            val match = byName[SupabasePrices.normalizeName(tier.label)]
                ?: byName[SupabasePrices.normalizeName(tier.id)]
            if (match == null || tier.id == "tier_kiddo") {
                tier
            } else {
                val remoteMmk = match.price.roundToLong().coerceAtLeast(0L)
                if (remoteMmk != tier.effectiveMonthlyPriceMmk()) {
                    changedAny = true
                    tier.copy(
                        monthlyPriceMmk = remoteMmk,
                        promoDiscountPercent = 0,
                        promoLabel = null
                    )
                } else {
                    tier
                }
            }
        }
        if (changedAny) {
            pricingRepo.applyRemoteCatalog(merged)
        }
    }

    fun publishPricingAndAnnouncement(
        updatedTiers: List<PricingTier>,
        announcement: PriceAnnouncement
    ) {
        val ownerId = requireOwnerAccess() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val finalAnnouncement = announcement.copy(
                    id = announcement.id.ifBlank { "ann_${System.currentTimeMillis()}" },
                    publishedAtEpochMs = System.currentTimeMillis(),
                    publishedByUid = "tg_$ownerId"
                )
                pricingRepo.applyRemoteCatalog(updatedTiers)
                prefs.setLatestPriceAnnouncement(finalAnnouncement)

                val syncItems = updatedTiers.map { tier ->
                    tier.label to tier.effectiveMonthlyPriceMmk().toDouble()
                }
                val syncResult = SupabasePrices.upsertPrices(syncItems)

                _pricingAiState.value = PricingAiUiState.Idle
                _uiMessage.value = when {
                    syncResult.allSucceeded ->
                        "Prices updated & synced to Supabase (${syncResult.syncedCount} plans)."
                    syncResult.syncedCount > 0 && syncResult.failedCount > 0 ->
                        "Saved locally. Supabase synced ${syncResult.syncedCount}/${syncItems.size} plans (${syncResult.errorMessage ?: "partial failure"})."
                    else ->
                        "Saved locally, but global Supabase sync failed: ${syncResult.errorMessage ?: "check connection or Supabase RLS policy."}"
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _pricingAiState.value = PricingAiUiState.Idle
                _uiMessage.value = "Saved locally, Supabase sync error: ${e.localizedMessage ?: "unknown error"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun dismissHomeAnnouncement(announcementId: String) {
        viewModelScope.launch {
            prefs.dismissPriceAnnouncement(announcementId)
        }
    }

    // --- Private Telegram Update Channel Management ---

    private fun discoverAppUpdateChannel(loadReleases: Boolean) {
        viewModelScope.launch {
            val saved = preferencesState.value.updateChannelId
            val found = telegram.findAppUpdateChannel(saved).getOrNull()
            if (found != null && found != 0L) {
                _selectedUpdateChannelId.value = found
                if (saved != found) {
                    prefs.setUpdateChannelId(found)
                }
                if (loadReleases) {
                    refreshChannelUpdates(found)
                }
            }
            if (loadReleases) {
                telegram.listAvailableChannels().onSuccess { list ->
                    _availableTelegramChannels.value = list
                }
            }
        }
    }

    fun refreshUpdateChannels() {
        viewModelScope.launch {
            _isBusy.value = true
            telegram.listAvailableChannels().onSuccess { list ->
                _availableTelegramChannels.value = list
            }.onFailure { err ->
                _uiMessage.value = err.localizedMessage ?: "Could not load Telegram channels."
            }
            val currentCid = _selectedUpdateChannelId.value
            val resolvedCid = if (currentCid != 0L) {
                currentCid
            } else {
                telegram.findAppUpdateChannel(preferencesState.value.updateChannelId).getOrNull() ?: 0L
            }
            if (resolvedCid != 0L) {
                _selectedUpdateChannelId.value = resolvedCid
                prefs.setUpdateChannelId(resolvedCid)
                refreshChannelUpdates(resolvedCid)
            }
            _isBusy.value = false
        }
    }

    private suspend fun refreshChannelUpdates(channelId: Long) {
        if (channelId == 0L) return
        telegram.fetchChannelAppUpdates(channelId).onSuccess { list ->
            _channelAppUpdates.value = list
        }
    }

    fun selectUpdateChannel(channelId: Long) {
        viewModelScope.launch {
            _selectedUpdateChannelId.value = channelId
            prefs.setUpdateChannelId(channelId)
            refreshChannelUpdates(channelId)
            _uiMessage.value = "Selected Telegram Update Channel."
        }
    }

    fun createUpdateChannel() {
        if (requireOwnerAccess() == null) return
        viewModelScope.launch {
            _isBusy.value = true
            telegram.createAppUpdateChannel().onSuccess { newCid ->
                _selectedUpdateChannelId.value = newCid
                prefs.setUpdateChannelId(newCid)
                telegram.listAvailableChannels().onSuccess { _availableTelegramChannels.value = it }
                refreshChannelUpdates(newCid)
                _uiMessage.value = "Private Update Channel created cleanly."
            }.onFailure { err ->
                _uiMessage.value = err.localizedMessage ?: "Failed to create private update channel."
            }
            _isBusy.value = false
        }
    }

    fun inspectApkUriForChannel(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            _ownerPickedApkUri.value = uri
            ownerRepo.inspectAndValidateApk(uri).onSuccess { meta ->
                _ownerParsedApk.value = meta
                _uiMessage.value = "Verified APK v${meta.versionName} (${meta.versionCode})."
            }.onFailure { err ->
                _ownerParsedApk.value = null
                _ownerPickedApkUri.value = null
                _uiMessage.value = err.localizedMessage ?: "Invalid APK file."
            }
            _isBusy.value = false
        }
    }

    fun clearInspectedApk() {
        _ownerParsedApk.value = null
        _ownerPickedApkUri.value = null
        _channelApkUploadProgress.value = null
    }

    fun publishApkToTelegramChannel(
        releaseName: String,
        releaseNotes: String,
        mandatoryUpdate: Boolean,
        minSupportedVersionCode: Int,
        channelTrack: String = "production"
    ) {
        if (requireOwnerAccess() == null) return
        val uri = _ownerPickedApkUri.value ?: run {
            _uiMessage.value = "Pick an APK file first."
            return
        }
        val meta = _ownerParsedApk.value ?: run {
            _uiMessage.value = "Wait for APK verification to finish."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _channelApkUploadProgress.value = 0.02f
            val targetChannelId = _selectedUpdateChannelId.value.takeIf { it != 0L }
                ?: telegram.findAppUpdateChannel(preferencesState.value.updateChannelId).getOrNull()
                ?: telegram.createAppUpdateChannel().getOrElse { err ->
                    _isBusy.value = false
                    _channelApkUploadProgress.value = null
                    _uiMessage.value = err.localizedMessage ?: "Could not access private Telegram update channel."
                    return@launch
                }
            _selectedUpdateChannelId.value = targetChannelId
            prefs.setUpdateChannelId(targetChannelId)

            val stagedFile = withContext(Dispatchers.IO) {
                val dir = File(app.cacheDir, "owner_channel_releases").apply { mkdirs() }
                val outFile = File(dir, "KilooDrive-v${meta.versionName}.apk")
                app.contentResolver.openInputStream(uri)?.use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Unable to read selected APK.")
                outFile
            }

            val envelope = TelegramAppUpdateEnvelope(
                version = meta.versionName,
                versionCode = meta.versionCode,
                releaseName = releaseName.trim().ifBlank { "KilooDrive v${meta.versionName}" },
                releaseNotes = releaseNotes.trim(),
                sha256 = meta.sha256,
                apkSizeBytes = meta.sizeBytes,
                mandatoryUpdate = mandatoryUpdate,
                minimumSupportedVersionCode = minSupportedVersionCode.coerceAtLeast(1),
                publishedAtEpochMs = System.currentTimeMillis(),
                channel = channelTrack,
                updatesEnabled = true,
                packageName = meta.packageName
            )

            telegram.publishAppUpdateToChannel(
                channelId = targetChannelId,
                apkFile = stagedFile,
                envelope = envelope,
                onProgress = { pct -> _channelApkUploadProgress.value = (pct.coerceIn(0, 100)) / 100f }
            ).onSuccess {
                refreshChannelUpdates(targetChannelId)
                clearInspectedApk()
                _uiMessage.value = "Published KilooDrive v${meta.versionName} to your Private Telegram Update Channel."
            }.onFailure { err ->
                _uiMessage.value = err.localizedMessage ?: "Failed to publish APK to Telegram channel."
                _channelApkUploadProgress.value = null
            }
            runCatching { stagedFile.delete() }
            _isBusy.value = false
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
            val hasMediaAccess = com.example.data.sync.MediaPermissionHelper.hasAnyMediaAccess(app)
            val hasEnabledAlbums = backupAlbums.value.any { it.isEnabled }
            if (hasMediaAccess || hasEnabledAlbums) {
                runPhotoBackupNow(silentIfNoAlbums = true)
            } else {
                _uiMessage.value = "Allow Photos & Videos access to automatically back up all existing files."
            }
        } else {
            TelegriveSyncWorker.cancelPeriodic(app)
            _uiMessage.value = "Auto backup paused."
        }
    }
    fun setAutoBackupAllDeviceMedia(enabled: Boolean) = viewModelScope.launch {
        prefs.setAutoBackupAllDeviceMedia(enabled)
        if (enabled && preferencesState.value.autoBackupEnabled &&
            com.example.data.sync.MediaPermissionHelper.hasAnyMediaAccess(app)
        ) {
            runPhotoBackupNow(silentIfNoAlbums = true)
        }
    }
    fun setBackupVideos(enabled: Boolean) = viewModelScope.launch {
        prefs.setBackupVideos(enabled)
        refreshDeviceMediaBuckets()
        val hasMediaAccess = com.example.data.sync.MediaPermissionHelper.hasAnyMediaAccess(app)
        if (enabled && preferencesState.value.autoBackupEnabled &&
            (hasMediaAccess || backupAlbums.value.any { it.isEnabled })
        ) {
            runPhotoBackupNow(silentIfNoAlbums = true)
        }
    }
    fun setBiometricEnabled(enabled: Boolean) = viewModelScope.launch { prefs.setBiometricEnabled(enabled) }
    fun setAutoLockTimeoutSeconds(sec: Int) = viewModelScope.launch { prefs.setAutoLockTimeoutSeconds(sec) }
    fun setPrivateSpaceClientEncryption(enabled: Boolean) = viewModelScope.launch { prefs.setPrivateSpaceClientEncryption(enabled) }
    fun setAutoDownloadPreviews(enabled: Boolean) = viewModelScope.launch { prefs.setAutoDownloadPreviews(enabled) }
    fun setAutoCheckUpdates(enabled: Boolean) = viewModelScope.launch { prefs.setAutoCheckUpdates(enabled) }

    fun saveBackendBaseUrl(url: String) = viewModelScope.launch {
        val clean = url.trim().trimEnd('/')
        val parsed = clean.toHttpUrlOrNull()
        if (parsed == null || (parsed.scheme != "https" && parsed.scheme != "http")) {
            _uiMessage.value = "Enter a valid http:// or https:// backend URL."
            return@launch
        }
        prefs.setBackendBaseUrl(clean)
        app.updateCachedBackendBaseUrl(clean)
        _uiMessage.value = "Updated backend URL."
    }

    fun notifyMessage(message: String) {
        _uiMessage.value = message
    }

    val whatsNewNotes: StateFlow<String?> = updateManager.whatsNewNotes

    fun setPerformanceMode(enabled: Boolean) = viewModelScope.launch { prefs.setPerformanceMode(enabled) }
    fun setAppThemeStyle(style: String) = viewModelScope.launch { prefs.setAppThemeStyle(style) }
    fun setUpdateChannel(channel: String) = viewModelScope.launch { prefs.setUpdateChannel(channel) }
    fun setWifiOnlyUpdates(enabled: Boolean) = viewModelScope.launch { prefs.setWifiOnlyUpdates(enabled) }
    fun setCustomUpdateManifestUrl(channel: String, url: String) = viewModelScope.launch {
        val clean = url.trim()
        if (clean.isNotBlank() && !clean.startsWith("https://", ignoreCase = true)) {
            _uiMessage.value = "Update manifest URL must start with https://"
            return@launch
        }
        if (channel.equals("BETA", ignoreCase = true)) {
            prefs.setUpdateManifestUrlBeta(clean)
        } else {
            prefs.setUpdateManifestUrlStable(clean)
        }
        _uiMessage.value = "Saved ${channel.uppercase()} manifest URL."
    }

    fun checkForUpdates() = updateManager.checkForUpdates(true)
    fun startUpdateDownload() = updateManager.startDownload()
    fun pauseUpdateDownload() = updateManager.pauseDownload()
    fun resumeUpdateDownload() = updateManager.resumeDownload()
    fun cancelUpdateDownload() = updateManager.cancelDownload()
    fun openInstallUnknownAppsSettings() = updateManager.openInstallUnknownAppsSettings()
    fun recheckInstallPermission() = updateManager.recheckInstallPermission()
    fun installUpdate() = updateManager.installUpdate()
    fun dismissUpdate() = updateManager.dismissUpdate()
    fun dismissWhatsNew() = updateManager.dismissWhatsNew()

    suspend fun resolveLocalFileForFeed(file: CloudFileEntity): File? {
        val cached = file.localCachedPath?.takeIf { it.isNotBlank() }?.let { File(it) }
        if (cached != null && cached.exists() && cached.length() > 0L) {
            return cached
        }
        return storageRepo.downloadForOffline(file) { }.getOrNull()
    }

    fun formatShareUrl(link: com.example.data.local.ShareLinkEntity): String {
        return shareLinkManager.formatShareUrl(link)
    }

    fun saveShareEndpoints(botUsername: String, webBaseUrl: String) {
        val cleanWeb = webBaseUrl.trim().trimEnd('/')
        if (cleanWeb.isNotBlank() && !cleanWeb.startsWith("https://", ignoreCase = true)) {
            _uiMessage.value = "Web share domain must use HTTPS."
            return
        }
        viewModelScope.launch {
            prefs.setShareEndpoints(botUsername, cleanWeb)
            _uiMessage.value = "Share link settings saved."
        }
    }

    fun createShareLink(
        file: CloudFileEntity,
        expiry: com.example.data.share.ShareExpiryPreset,
        password: String,
        maxDownloads: Int,
        viewOnly: Boolean
    ) {
        val p = preferencesState.value
        viewModelScope.launch {
            shareLinkManager.createShareLink(
                file = file,
                expiryPreset = expiry,
                password = password,
                maxDownloads = maxDownloads,
                viewOnly = viewOnly,
                botUsername = p.shareBotUsername,
                webShareBaseUrl = p.shareWebBaseUrl
            ).onSuccess { link ->
                val url = shareLinkManager.formatShareUrl(link)
                vault.copySensitiveToClipboard("KilooDrive Share URL", url)
                _uiMessage.value = "Share link created & copied."
            }.onFailure { err ->
                _uiMessage.value = err.localizedMessage ?: "Could not create share link."
            }
        }
    }

    fun revokeShareLink(linkId: String) {
        viewModelScope.launch {
            shareLinkManager.revokeLink(linkId)
            _uiMessage.value = "Share link revoked."
        }
    }

    fun deleteShareLink(linkId: String) {
        viewModelScope.launch {
            shareLinkManager.deleteLink(linkId)
            _uiMessage.value = "Share link removed."
        }
    }

    private val charlotteExecutor = object : com.example.data.charlotte.CharlotteCommandExecutor {
        override suspend fun executeReadOnly(
            request: com.example.data.charlotte.CharlotteDirectRequest
        ): com.example.data.charlotte.CharlotteDirectResult {
            val files = publicFiles.value
            return when (request.action) {
                "storage_stats" -> {
                    val b = storageBreakdown.value
                    com.example.data.charlotte.CharlotteDirectResult(
                        requestId = request.id,
                        ok = true,
                        status = com.example.data.charlotte.CharlotteCommandStatus.EXECUTED.name,
                        message = "Storage stats fetched",
                        data = mapOf(
                            "usedBytes" to b.usedBytes.toString(),
                            "totalQuotaBytes" to b.totalQuotaBytes.toString(),
                            "fileCount" to files.size.toString()
                        )
                    )
                }
                "list_files" -> {
                    val limit = request.arguments["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 20
                    val summary = files.take(limit).joinToString("\n") { "${it.displayName()} (${it.sizeBytes}B)" }
                    com.example.data.charlotte.CharlotteDirectResult(
                        request.id,
                        true,
                        com.example.data.charlotte.CharlotteCommandStatus.EXECUTED.name,
                        "Listed ${files.take(limit).size} files",
                        mapOf("files" to summary)
                    )
                }
                "search_files" -> {
                    val q = request.arguments["query"].orEmpty()
                    val hits = files.filter { it.displayName().contains(q, ignoreCase = true) }.take(25)
                    com.example.data.charlotte.CharlotteDirectResult(
                        request.id,
                        true,
                        com.example.data.charlotte.CharlotteCommandStatus.EXECUTED.name,
                        "Found ${hits.size} matches",
                        mapOf("matches" to hits.joinToString("\n") { it.displayName() })
                    )
                }
                "transfer_status" -> {
                    val ops = pendingOperations.value
                    com.example.data.charlotte.CharlotteDirectResult(
                        request.id,
                        true,
                        com.example.data.charlotte.CharlotteCommandStatus.EXECUTED.name,
                        "${ops.size} active transfers",
                        mapOf("count" to ops.size.toString(), "syncStatus" to syncStatus.value.name)
                    )
                }
                "backup_status" -> {
                    val p = preferencesState.value
                    com.example.data.charlotte.CharlotteDirectResult(
                        request.id,
                        true,
                        com.example.data.charlotte.CharlotteCommandStatus.EXECUTED.name,
                        if (p.autoBackupEnabled) "Auto backup enabled" else "Auto backup paused",
                        mapOf("enabled" to p.autoBackupEnabled.toString(), "videos" to p.backupVideos.toString())
                    )
                }
                "get_file_info" -> {
                    val fid = request.arguments["fileId"].orEmpty()
                    val f = files.firstOrNull { it.id == fid }
                        ?: return com.example.data.charlotte.CharlotteDirectResult(
                            request.id,
                            false,
                            com.example.data.charlotte.CharlotteCommandStatus.EXECUTED.name,
                            "File not found"
                        )
                    com.example.data.charlotte.CharlotteDirectResult(
                        request.id,
                        true,
                        com.example.data.charlotte.CharlotteCommandStatus.EXECUTED.name,
                        "File info ready",
                        mapOf("name" to f.displayName(), "sizeBytes" to f.sizeBytes.toString(), "category" to f.category)
                    )
                }
                else -> com.example.data.charlotte.CharlotteDirectResult(
                    request.id,
                    false,
                    com.example.data.charlotte.CharlotteCommandStatus.BLOCKED.name,
                    "Unsupported read-only action"
                )
            }
        }

        override suspend fun executeApproved(
            request: com.example.data.charlotte.CharlotteDirectRequest
        ): com.example.data.charlotte.CharlotteDirectResult {
            val statusOk = com.example.data.charlotte.CharlotteCommandStatus.APPROVED.name
            return when (request.action) {
                "rename_file" -> {
                    val fid = request.arguments["fileId"].orEmpty()
                    val newName = request.arguments["name"].orEmpty().trim()
                    if (fid.isBlank() || newName.isBlank()) {
                        com.example.data.charlotte.CharlotteDirectResult(request.id, false, statusOk, "Missing fileId or name")
                    } else {
                        storageRepo.renameFile(fid, newName)
                        shareLinkManager.syncRenamedFile(fid, newName)
                        com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, "Renamed file to $newName")
                    }
                }
                "move_file" -> {
                    val fid = request.arguments["fileId"].orEmpty()
                    val targetFolder = request.arguments["folderId"].orEmpty()
                    if (fid.isBlank() || targetFolder.isBlank()) {
                        com.example.data.charlotte.CharlotteDirectResult(request.id, false, statusOk, "Missing fileId or folderId")
                    } else {
                        storageRepo.moveFile(fid, targetFolder)
                        com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, "Moved file")
                    }
                }
                "fix_names_sorting" -> {
                    val fixedNames = storageRepo.repairLegacyUuidFileNames()
                    val fixedDates = storageRepo.recomputeCapturedDatesAndResort()
                    com.example.data.charlotte.CharlotteDirectResult(
                        request.id,
                        true,
                        statusOk,
                        "Repaired $fixedNames filename(s) and $fixedDates capture date(s)."
                    )
                }
                "set_backup_enabled" -> {
                    val on = request.arguments["enabled"].equals("true", ignoreCase = true)
                    setAutoBackupEnabled(on)
                    com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, if (on) "Backup enabled" else "Backup paused")
                }
                "retry_transfers" -> {
                    syncEngine.retryAllFailed()
                    syncNow()
                    com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, "Retried failed transfers")
                }
                "pause_transfers" -> {
                    pendingOperations.value.forEach { syncEngine.pauseOperation(it.id) }
                    com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, "Paused active transfers")
                }
                "create_share_link" -> {
                    val fid = request.arguments["fileId"].orEmpty()
                    val f = publicFiles.value.firstOrNull { it.id == fid }
                        ?: return com.example.data.charlotte.CharlotteDirectResult(request.id, false, statusOk, "Public file not found")
                    val p = preferencesState.value
                    val res = shareLinkManager.createShareLink(
                        file = f,
                        expiryPreset = com.example.data.share.ShareExpiryPreset.SEVEN_DAYS,
                        botUsername = p.shareBotUsername,
                        webShareBaseUrl = p.shareWebBaseUrl
                    )
                    res.fold(
                        onSuccess = { link ->
                            com.example.data.charlotte.CharlotteDirectResult(
                                request.id,
                                true,
                                statusOk,
                                "Share link created",
                                mapOf("url" to shareLinkManager.formatShareUrl(link))
                            )
                        },
                        onFailure = { err ->
                            com.example.data.charlotte.CharlotteDirectResult(request.id, false, statusOk, err.localizedMessage ?: "Failed")
                        }
                    )
                }
                "revoke_share_link" -> {
                    val linkId = request.arguments["linkId"].orEmpty()
                    if (linkId.isBlank()) {
                        com.example.data.charlotte.CharlotteDirectResult(request.id, false, statusOk, "Missing linkId")
                    } else {
                        shareLinkManager.revokeLink(linkId)
                        com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, "Revoked share link")
                    }
                }
                "trash_file" -> {
                    val fid = request.arguments["fileId"].orEmpty()
                    if (fid.isBlank()) {
                        com.example.data.charlotte.CharlotteDirectResult(request.id, false, statusOk, "Missing fileId")
                    } else {
                        storageRepo.moveToTrash(fid)
                        com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, "Moved file to Trash")
                    }
                }
                "empty_trash" -> {
                    val items = trashedFiles.value
                    items.forEach { storageRepo.deletePermanently(it.id) }
                    com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, "Emptied ${items.size} item(s) from Trash")
                }
                "disconnect_devices" -> {
                    logoutTelegram()
                    com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, "Disconnected Telegram session")
                }
                else -> com.example.data.charlotte.CharlotteDirectResult(request.id, true, statusOk, "Approved action '${request.action}' logged.")
            }
        }
    }

    fun generateCharlottePairToken(): String = charlotteManager.generatePairToken()

    fun saveCharlottePairing(deviceId: String, deviceLabel: String, token: String, enabled: Boolean) {
        val uid = (authStep.value as? TelegramAuthStep.Ready)?.user?.userId
        charlotteManager.pairDevice(uid, deviceId, deviceLabel, token, enabled)
            .onSuccess { _uiMessage.value = if (enabled) "Charlotte Direct paired & enabled." else "Charlotte Direct paused." }
            .onFailure { _uiMessage.value = it.localizedMessage ?: "Unable to save pairing." }
    }

    fun triggerCharlotteKillSwitch() {
        val uid = (authStep.value as? TelegramAuthStep.Ready)?.user?.userId
        charlotteManager.disconnectKillSwitch(uid, clearPairing = true)
            .onSuccess { _uiMessage.value = "Charlotte disconnected immediately." }
            .onFailure { _uiMessage.value = it.localizedMessage ?: "Kill switch denied." }
    }

    fun flushCharlotteOfflineQueue() {
        val uid = (authStep.value as? TelegramAuthStep.Ready)?.user?.userId
        viewModelScope.launch {
            val results = charlotteManager.flushOfflineQueue(uid, charlotteExecutor)
            _uiMessage.value = if (results.isEmpty()) {
                "No queued offline requests."
            } else {
                "Processed ${results.size} queued request(s)."
            }
        }
    }

    fun approveCharlotteRequest(requestId: String, typedConfirmation: String) {
        val uid = (authStep.value as? TelegramAuthStep.Ready)?.user?.userId
        viewModelScope.launch {
            charlotteManager.approvePending(uid, requestId, typedConfirmation, charlotteExecutor)
                .onSuccess { res -> _uiMessage.value = res.message }
                .onFailure { err -> _uiMessage.value = err.localizedMessage ?: "Approval failed." }
        }
    }

    fun rejectCharlotteRequest(requestId: String) {
        val uid = (authStep.value as? TelegramAuthStep.Ready)?.user?.userId
        charlotteManager.rejectPending(uid, requestId)
        _uiMessage.value = "Request denied."
    }

    fun configureAppLockPin(pin: String) {
        viewModelScope.launch {
            withContext(Dispatchers.Default) {
                vault.setPin(pin)
            }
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

    // --- De Vanta AI Connector & Chat (user-facing, separate from owner-only Charlotte Direct) ---

    private fun loadCachedDeVantaModels(): List<com.example.data.devanta.AiModelInfo> {
        val raw = vault.loadDeVantaModelsCacheJson().orEmpty()
        if (raw.isBlank()) return com.example.data.devanta.DeVantaDefaults.fallbackModels
        return runCatching {
            deVantaJson.decodeFromString<List<com.example.data.devanta.AiModelInfo>>(raw)
        }.getOrDefault(com.example.data.devanta.DeVantaDefaults.fallbackModels)
            .ifEmpty { com.example.data.devanta.DeVantaDefaults.fallbackModels }
    }

    fun selectDeVantaModel(modelId: String) {
        viewModelScope.launch { prefs.setDeVantaModel(modelId) }
    }

    fun selectDeVantaScope(scope: com.example.data.devanta.AiPermissionScope) {
        viewModelScope.launch {
            prefs.setDeVantaScope(scope.wireValue)
            _uiMessage.value = "AI scope set to ${scope.label}."
        }
    }

    fun saveDeVantaSettings(
        baseUrl: String,
        apiKeyInput: String,
        scope: com.example.data.devanta.AiPermissionScope,
        enabled: Boolean
    ) {
        val cleanUrl = baseUrl.trim().trimEnd('/').ifBlank { com.example.data.devanta.DeVantaDefaults.BASE_URL }
        if (!cleanUrl.startsWith("https://", ignoreCase = true) && !cleanUrl.startsWith("http://", ignoreCase = true)) {
            _deVantaError.value = "Base URL must start with https:// (or http:// for local testing)."
            return
        }
        viewModelScope.launch {
            if (apiKeyInput.isNotBlank()) {
                vault.saveDeVantaApiKey(apiKeyInput)
                _deVantaHasKey.value = true
            }
            prefs.setDeVantaConfig(
                baseUrl = cleanUrl,
                selectedModel = preferencesState.value.deVantaSelectedModel,
                scope = scope.wireValue,
                enabled = enabled
            )
            _deVantaError.value = null
            _uiMessage.value = "De Vanta AI settings saved."
            if (vault.hasDeVantaApiKey()) {
                refreshDeVantaModels()
            }
        }
    }

    fun refreshDeVantaModels() {
        val key = vault.loadDeVantaApiKey().orEmpty()
        val url = preferencesState.value.deVantaApiBaseUrl
        viewModelScope.launch {
            _deVantaError.value = null
            when (val res = deVantaClient.fetchModels(url, key)) {
                is com.example.data.devanta.DeVantaResult.Success -> {
                    _deVantaModels.value = res.data
                    runCatching {
                        vault.saveDeVantaModelsCacheJson(
                            kotlinx.serialization.json.Json.encodeToString(
                                kotlinx.serialization.builtins.ListSerializer(com.example.data.devanta.AiModelInfo.serializer()),
                                res.data
                            )
                        )
                    }
                    _uiMessage.value = "Loaded ${res.data.size} AI model(s)."
                }
                is com.example.data.devanta.DeVantaResult.Error -> {
                    _deVantaError.value = "${res.message} Using cached/fallback model list."
                }
            }
        }
    }

    fun deleteDeVantaKey() {
        vault.deleteDeVantaApiKey()
        _deVantaHasKey.value = false
        _uiMessage.value = "De Vanta API key deleted from encrypted storage."
    }

    fun disconnectDeVantaKillSwitch() {
        stopDeVantaStream()
        vault.deleteDeVantaApiKey()
        _deVantaHasKey.value = false
        _pendingAiDestructive.value = null
        _deVantaError.value = null
        viewModelScope.launch {
            prefs.setDeVantaEnabled(false)
            prefs.setDeVantaScope(com.example.data.devanta.AiPermissionScope.OFF.wireValue)
            _uiMessage.value = "AI disconnected and API key wiped."
        }
    }

    fun clearDeVantaLog() {
        deVantaConnector.clearActionLog()
        _uiMessage.value = "AI action log cleared."
    }

    fun clearDeVantaChat() {
        _deVantaMessages.value = emptyList()
        _deVantaError.value = null
    }

    fun stopDeVantaStream() {
        deVantaCancelFlag.set(true)
        deVantaStreamJob?.cancel()
        deVantaStreamJob = null
        _deVantaBusy.value = false
    }

    fun sendDeVantaPrompt(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty()) return
        val userMsg = com.example.data.devanta.AiChatMessage(
            id = "u_${System.currentTimeMillis()}",
            role = "user",
            content = prompt
        )
        _deVantaMessages.value = _deVantaMessages.value + userMsg
        _deVantaError.value = null

        val lower = prompt.lowercase()
        val scope = com.example.data.devanta.AiPermissionScope.fromWire(preferencesState.value.deVantaPermissionScope)
        val localTool: Pair<String, Map<String, String>>? = when {
            lower.contains("duplicate") -> "find_duplicates" to emptyMap()
            lower.contains("storage stat") || lower.contains("how many file") -> "storage_stats" to emptyMap()
            lower.contains("recent file") || lower.contains("what did i backup") -> "list_recent" to mapOf("limit" to "10")
            lower.contains("retry failed") -> "retry_transfers" to emptyMap()
            lower.contains("backup now") -> "backup_now" to emptyMap()
            else -> null
        }

        if (localTool != null) {
            viewModelScope.launch {
                val res = deVantaConnector.executeTool(localTool.first, localTool.second, scope)
                if (res.needsConfirmation && res.pendingAction != null) {
                    _pendingAiDestructive.value = res.pendingAction
                }
                _deVantaMessages.value = _deVantaMessages.value + com.example.data.devanta.AiChatMessage(
                    id = "a_${System.currentTimeMillis()}",
                    role = "assistant",
                    content = res.summary,
                    modelId = "drive-connector",
                    isError = !res.ok
                )
            }
            return
        }

        val apiKey = vault.loadDeVantaApiKey().orEmpty()
        if (!preferencesState.value.deVantaEnabled || apiKey.isBlank()) {
            val msg = if (apiKey.isBlank()) {
                "No API key configured. Open Connector Settings to add your De Vanta AI key."
            } else {
                "De Vanta AI connector is turned Off. Save & Enable in Connector Settings."
            }
            _deVantaError.value = msg
            return
        }

        val modelId = preferencesState.value.deVantaSelectedModel.ifBlank {
            com.example.data.devanta.DeVantaDefaults.DEFAULT_MODEL_ID
        }
        val baseUrl = preferencesState.value.deVantaApiBaseUrl
        val assistantMsgId = "a_${System.currentTimeMillis()}"
        _deVantaMessages.value = _deVantaMessages.value + com.example.data.devanta.AiChatMessage(
            id = assistantMsgId,
            role = "assistant",
            content = "",
            modelId = modelId
        )

        deVantaCancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
        _deVantaBusy.value = true
        deVantaStreamJob = viewModelScope.launch {
            val systemPrompt = "You are De Vanta AI inside KilooDrive. Respond concisely in the user's language (English or Burmese). " +
                "Be honest: KilooDrive stores files in the user's own private Telegram channel with no KilooDrive GB/TB limit."
            val result = deVantaClient.streamChatCompletion(
                baseUrl = baseUrl,
                apiKey = apiKey,
                modelId = modelId,
                messages = _deVantaMessages.value.dropLast(1),
                systemPrompt = systemPrompt,
                cancelFlag = deVantaCancelFlag,
                onDelta = { partial ->
                    val (clean, mood) = com.example.data.devanta.EmotionTagParser.parse(partial)
                    _deVantaMessages.value = _deVantaMessages.value.map { msg ->
                        if (msg.id == assistantMsgId) msg.copy(content = clean, emotionTag = mood) else msg
                    }
                }
            )
            _deVantaBusy.value = false
            when (result) {
                is com.example.data.devanta.DeVantaResult.Success -> {
                    if (result.data.isNotBlank()) {
                        val (clean, mood) = com.example.data.devanta.EmotionTagParser.parse(result.data)
                        _deVantaMessages.value = _deVantaMessages.value.map { msg ->
                            if (msg.id == assistantMsgId) msg.copy(content = clean, emotionTag = mood) else msg
                        }
                    } else if (deVantaCancelFlag.get()) {
                        _deVantaMessages.value = _deVantaMessages.value.map { msg ->
                            if (msg.id == assistantMsgId && msg.content.isBlank()) msg.copy(content = "[Stopped]") else msg
                        }
                    }
                }
                is com.example.data.devanta.DeVantaResult.Error -> {
                    _deVantaError.value = result.message
                    _deVantaMessages.value = _deVantaMessages.value.map { msg ->
                        if (msg.id == assistantMsgId) msg.copy(content = result.message, isError = true) else msg
                    }
                }
            }
        }
    }

    fun confirmPendingAiAction() {
        val pending = _pendingAiDestructive.value ?: return
        _pendingAiDestructive.value = null
        val scope = com.example.data.devanta.AiPermissionScope.fromWire(preferencesState.value.deVantaPermissionScope)
        viewModelScope.launch {
            val res = deVantaConnector.executeTool(
                toolName = pending.toolName,
                args = pending.args,
                scope = scope,
                confirmedDestructive = true
            )
            _uiMessage.value = res.summary
            _deVantaMessages.value = _deVantaMessages.value + com.example.data.devanta.AiChatMessage(
                id = "a_${System.currentTimeMillis()}",
                role = "assistant",
                content = res.summary,
                modelId = "drive-connector",
                isError = !res.ok
            )
        }
    }

    fun dismissPendingAiAction() {
        val pending = _pendingAiDestructive.value ?: return
        _pendingAiDestructive.value = null
        deVantaConnector.recordUserCancellation(pending.toolName, pending.args)
        _uiMessage.value = "Action cancelled."
    }
}
