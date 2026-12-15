package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.LicenseStatus
import com.example.domain.model.StorageChannelState
import com.example.domain.model.TelegramAuthStep
import com.example.ui.components.SyncStatusBadge
import com.example.ui.screens.AlbumsAndBackupScreen
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.FavoritesScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MediaViewerScreen
import com.example.ui.screens.PhotosScreen
import com.example.ui.screens.PremiumScreen
import com.example.ui.screens.PrivateSpaceScreen
import com.example.ui.screens.RecentScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TrashScreen
import com.example.ui.theme.TelegriveTheme
import com.example.ui.viewmodel.TelegriveDestination
import com.example.ui.viewmodel.TelegriveViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelegriveApp(viewModel: TelegriveViewModel) {
    val prefs by viewModel.preferencesState.collectAsStateWithLifecycle()
    val authStep by viewModel.authStep.collectAsStateWithLifecycle()
    val isConnected by viewModel.isTelegramConnected.collectAsStateWithLifecycle()
    val channelState by viewModel.channelState.collectAsStateWithLifecycle()
    val channelId by viewModel.channelId.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
    val currentDest by viewModel.currentDestination.collectAsStateWithLifecycle()
    val currentFolderId by viewModel.currentFolderId.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val sortOption by viewModel.sortOption.collectAsStateWithLifecycle()
    val selectedFileIds by viewModel.selectedFileIds.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val publicFiles by viewModel.publicFiles.collectAsStateWithLifecycle()
    val privateSpaceFiles by viewModel.privateSpaceFiles.collectAsStateWithLifecycle()
    val trashedFiles by viewModel.trashedFiles.collectAsStateWithLifecycle()
    val favoriteFiles by viewModel.favoriteFiles.collectAsStateWithLifecycle()
    val pendingOps by viewModel.pendingOperations.collectAsStateWithLifecycle()
    val backupAlbums by viewModel.backupAlbums.collectAsStateWithLifecycle()
    val backupHistory by viewModel.backupHistory.collectAsStateWithLifecycle()
    val pricingTiers by viewModel.pricingTiers.collectAsStateWithLifecycle()
    val licenseHistory by viewModel.licenseHistory.collectAsStateWithLifecycle()
    val licenseEvaluation by viewModel.licenseEvaluation.collectAsStateWithLifecycle()
    val storageBreakdown by viewModel.storageBreakdown.collectAsStateWithLifecycle()
    val isAppLocked by viewModel.isAppLocked.collectAsStateWithLifecycle()
    val activeViewerFile by viewModel.activeViewerFile.collectAsStateWithLifecycle()
    val viewerLocalFile by viewModel.viewerLocalFile.collectAsStateWithLifecycle()
    val viewerLoading by viewModel.viewerLoading.collectAsStateWithLifecycle()
    val uiMessage by viewModel.uiMessage.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    var showUpdateDialogExplicitly by remember { mutableStateOf(false) }
    var bypassAuthForPreviewCatalog by remember { mutableStateOf(false) }

    val showUpdateDialog = showUpdateDialogExplicitly ||
        updateState is com.example.data.update.UpdateState.UpdateAvailable ||
        updateState is com.example.data.update.UpdateState.Downloading ||
        updateState is com.example.data.update.UpdateState.Verifying ||
        updateState is com.example.data.update.UpdateState.ReadyToInstall ||
        updateState is com.example.data.update.UpdateState.Failed

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiMessage) {
        uiMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    TelegriveTheme(darkTheme = prefs.darkTheme) {
        if (showUpdateDialog) {
            com.example.ui.components.UpdateDialog(
                updateState = updateState,
                currentVersionName = viewModel.currentVersionName,
                onStartDownload = { viewModel.startUpdateDownload() },
                onCancelDownload = { viewModel.cancelUpdateDownload() },
                onInstallUpdate = { viewModel.installUpdate() },
                onDismiss = {
                    showUpdateDialogExplicitly = false
                    viewModel.dismissUpdate()
                }
            )
        }
        if (isAppLocked) {
            AppLockScreen(
                biometricEnabled = prefs.biometricEnabled,
                onBiometricSuccess = { viewModel.unlockWithBiometric() },
                onVerifyPin = { pin -> viewModel.unlockWithPin(pin) }
            )
            return@TelegriveTheme
        }

        val viewerFile = activeViewerFile
        if (viewerFile != null) {
            MediaViewerScreen(
                file = viewerFile,
                localFile = viewerLocalFile,
                isLoading = viewerLoading,
                onClose = { viewModel.closeViewer() },
                onShare = { file, mime -> viewModel.shareOrOpenExternal(file, mime, openExternal = false) },
                onOpenExternal = { file, mime -> viewModel.shareOrOpenExternal(file, mime, openExternal = true) }
            )
            return@TelegriveTheme
        }

        val isReadyAndConnected = authStep is TelegramAuthStep.Ready &&
            channelState == StorageChannelState.CONNECTED

        if (!isReadyAndConnected && !bypassAuthForPreviewCatalog) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawingOrDefault()
            ) { innerPadding ->
                AuthScreen(
                    authStep = authStep,
                    channelState = channelState,
                    isBusy = isBusy,
                    onSubmitPhone = viewModel::submitPhoneNumber,
                    onRequestQr = viewModel::requestQrLogin,
                    onSubmitCode = viewModel::submitVerificationCode,
                    onResendCode = viewModel::resendCode,
                    onSubmitEmail = viewModel::submitEmailAddress,
                    onSubmitEmailCode = viewModel::submitEmailCode,
                    onSubmitPassword = viewModel::submitPassword,
                    onApproveChannelCreation = viewModel::approveStorageChannelCreation,
                    onOpenPremiumCatalog = {
                        bypassAuthForPreviewCatalog = true
                        viewModel.navigate(TelegriveDestination.PREMIUM)
                    },
                    modifier = Modifier.padding(innerPadding)
                )
            }
            return@TelegriveTheme
        }

        if (currentDest != TelegriveDestination.HOME) {
            BackHandler {
                viewModel.navigate(TelegriveDestination.HOME)
            }
        }

        val drawerState = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        val currentUser = (authStep as? TelegramAuthStep.Ready)?.user

        val primaryDestinations = listOf(
            TelegriveDestination.HOME,
            TelegriveDestination.FILES,
            TelegriveDestination.PHOTOS,
            TelegriveDestination.PREMIUM,
            TelegriveDestination.SETTINGS
        )

        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Telegrive",
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                        Text(
                            text = "Your Telegram. Your Private Cloud.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                        TelegriveDestination.entries.forEach { dest ->
                            NavigationDrawerItem(
                                label = { Text(dest.label) },
                                icon = { Icon(destinationIcon(dest), contentDescription = null) },
                                selected = currentDest == dest,
                                onClick = {
                                    viewModel.navigate(dest)
                                    scope.launch { drawerState.close() }
                                },
                                modifier = Modifier.testTag("drawer_nav_${dest.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            title = { Text(currentDest.label) },
                            navigationIcon = {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_drawer_button")
                                ) {
                                    Icon(Icons.Filled.Menu, contentDescription = "Open navigation menu")
                                }
                            },
                            actions = {
                                if (!isReadyAndConnected && bypassAuthForPreviewCatalog) {
                                    TextButton(onClick = { bypassAuthForPreviewCatalog = false }) {
                                        Text("Sign In")
                                    }
                                }
                                SyncStatusBadge(status = syncStatus)
                                Spacer(Modifier.width(12.dp))
                            }
                        )
                    },
                    bottomBar = {
                        if (!useRail) {
                            NavigationBar {
                                primaryDestinations.forEach { dest ->
                                    NavigationBarItem(
                                        selected = currentDest == dest,
                                        onClick = { viewModel.navigate(dest) },
                                        icon = { Icon(destinationIcon(dest), contentDescription = dest.label) },
                                        label = { Text(dest.label) },
                                        modifier = Modifier.testTag("bottom_nav_${dest.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useRail) {
                            NavigationRail {
                                primaryDestinations.forEach { dest ->
                                    NavigationRailItem(
                                        selected = currentDest == dest,
                                        onClick = { viewModel.navigate(dest) },
                                        icon = { Icon(destinationIcon(dest), contentDescription = dest.label) },
                                        label = { Text(dest.label) }
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            // If license is EXPIRED or REVOKED, lock cloud management routes to Premium Screen
                            val effectiveDest = if (
                                (licenseEvaluation.status == LicenseStatus.EXPIRED ||
                                    licenseEvaluation.status == LicenseStatus.REVOKED) &&
                                currentDest != TelegriveDestination.SETTINGS
                            ) {
                                TelegriveDestination.PREMIUM
                            } else {
                                currentDest
                            }

                            when (effectiveDest) {
                                TelegriveDestination.HOME -> HomeScreen(
                                    user = currentUser,
                                    syncStatus = syncStatus,
                                    licenseEvaluation = licenseEvaluation,
                                    storageBreakdown = storageBreakdown,
                                    publicFiles = publicFiles,
                                    pendingOps = pendingOps,
                                    prefs = prefs,
                                    onNavigate = viewModel::navigate,
                                    onUploadUris = { uris -> viewModel.uploadUris(uris, isPrivateSpace = false) },
                                    onOpenFile = viewModel::openFileViewer,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onSyncNow = viewModel::syncNow,
                                    onPauseOp = viewModel::pauseOperation,
                                    onResumeOp = viewModel::resumeOperation,
                                    onRetryFailed = viewModel::retryFailedOperations,
                                    onRunBackupNow = viewModel::runPhotoBackupNow
                                )

                                TelegriveDestination.FILES -> FilesScreen(
                                    currentFolderId = currentFolderId,
                                    folders = folders,
                                    files = publicFiles,
                                    searchQuery = searchQuery,
                                    selectedCategory = selectedCategory,
                                    sortOption = sortOption,
                                    layoutMode = prefs.viewLayoutMode,
                                    selectedFileIds = selectedFileIds,
                                    onSearchChange = viewModel::setSearchQuery,
                                    onCategoryChange = viewModel::setCategoryFilter,
                                    onSortChange = viewModel::setSortOption,
                                    onToggleLayoutMode = viewModel::toggleViewMode,
                                    onOpenFolder = viewModel::openFolder,
                                    onCreateFolder = { name -> viewModel.createFolder(name, isPrivateSpace = false) },
                                    onUploadUris = { uris -> viewModel.uploadUris(uris, isPrivateSpace = false) },
                                    onOpenFile = viewModel::openFileViewer,
                                    onDownloadOffline = viewModel::downloadFileOffline,
                                    onToggleSelection = viewModel::toggleFileSelection,
                                    onClearSelection = viewModel::clearSelection,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onRenameFile = viewModel::renameFile,
                                    onMoveSelected = viewModel::moveSelectedFiles,
                                    onCopySelected = viewModel::copySelectedFiles,
                                    onTrashFiles = viewModel::moveToTrash
                                )

                                TelegriveDestination.PHOTOS -> PhotosScreen(
                                    files = publicFiles,
                                    onUploadPhotos = { uris -> viewModel.uploadUris(uris, isPrivateSpace = false) },
                                    onOpenFile = viewModel::openFileViewer
                                )

                                TelegriveDestination.ALBUMS -> AlbumsAndBackupScreen(
                                    files = publicFiles,
                                    albums = backupAlbums,
                                    history = backupHistory,
                                    prefs = prefs,
                                    onToggleAutoBackup = viewModel::setAutoBackupEnabled,
                                    onToggleBackupVideos = viewModel::setBackupVideos,
                                    onToggleWifiOnly = viewModel::setWifiOnlyBackup,
                                    onToggleChargingOnly = viewModel::setChargingOnlyBackup,
                                    onAddAlbumFolder = viewModel::addBackupAlbum,
                                    onToggleAlbum = viewModel::toggleBackupAlbum,
                                    onRemoveAlbum = viewModel::removeBackupAlbum,
                                    onRunBackupNow = viewModel::runPhotoBackupNow,
                                    onOpenFile = viewModel::openFileViewer
                                )

                                TelegriveDestination.FAVORITES -> FavoritesScreen(
                                    files = favoriteFiles,
                                    onOpenFile = viewModel::openFileViewer,
                                    onToggleFavorite = viewModel::toggleFavorite
                                )

                                TelegriveDestination.RECENT -> RecentScreen(
                                    files = publicFiles,
                                    onOpenFile = viewModel::openFileViewer,
                                    onToggleFavorite = viewModel::toggleFavorite
                                )

                                TelegriveDestination.PRIVATE_SPACE -> PrivateSpaceScreen(
                                    files = privateSpaceFiles,
                                    clientEncryptionEnabled = prefs.privateSpaceClientEncryption,
                                    recoveryKeyHex = remember(prefs.privateSpaceClientEncryption) {
                                        viewModel.privateCrypto.exportRecoveryKeyHex()
                                    },
                                    onToggleClientEncryption = viewModel::setPrivateSpaceClientEncryption,
                                    onCopyRecoveryKey = { keyHex ->
                                        viewModel.vault.copySensitiveToClipboard("Telegrive Recovery Key", keyHex)
                                    },
                                    onImportRecoveryKey = { hex -> viewModel.privateCrypto.importRecoveryKeyHex(hex) },
                                    onUploadPrivateUris = { uris -> viewModel.uploadUris(uris, isPrivateSpace = true) },
                                    onOpenFile = viewModel::openFileViewer,
                                    onTrashFile = { id -> viewModel.moveToTrash(listOf(id)) }
                                )

                                TelegriveDestination.TRASH -> TrashScreen(
                                    trashedFiles = trashedFiles,
                                    onRestoreFile = viewModel::restoreFromTrash,
                                    onDeletePermanently = viewModel::deletePermanently
                                )

                                TelegriveDestination.PREMIUM -> PremiumScreen(
                                    user = currentUser,
                                    evaluation = licenseEvaluation,
                                    storageBreakdown = storageBreakdown,
                                    pricingTiers = pricingTiers,
                                    licenseHistory = licenseHistory,
                                    onActivateLicense = viewModel::activateLicense,
                                    onRestoreLicense = viewModel::restoreLicenseFromHistory,
                                    onImportRevocationList = viewModel::importRevocationList
                                )

                                TelegriveDestination.SETTINGS -> SettingsScreen(
                                    user = currentUser,
                                    channelId = channelId,
                                    isConnected = isConnected,
                                    prefs = prefs,
                                    hasPinConfigured = viewModel.vault.hasPinConfigured(),
                                    licenseEvaluation = licenseEvaluation,
                                    storageBreakdown = storageBreakdown,
                                    pricingTiers = pricingTiers,
                                    updateState = updateState,
                                    currentVersionName = viewModel.currentVersionName,
                                    currentVersionCode = viewModel.currentVersionCode,
                                    onToggleAutoCheckUpdates = viewModel::setAutoCheckUpdates,
                                    onCheckForUpdates = { viewModel.checkForUpdates() },
                                    onOpenUpdateDialog = { showUpdateDialogExplicitly = true },
                                    onToggleDarkTheme = viewModel::setDarkTheme,
                                    onToggleWifiOnlyUploads = viewModel::setWifiOnlyUploads,
                                    onToggleAutoDownloadPreviews = viewModel::setAutoDownloadPreviews,
                                    onClearCache = viewModel::clearLocalCache,
                                    onSyncNow = viewModel::syncNow,
                                    onConfigurePin = viewModel::configureAppLockPin,
                                    onDisableAppLock = viewModel::disableAppLock,
                                    onToggleBiometric = viewModel::setBiometricEnabled,
                                    onChangeLockTimeout = viewModel::setAutoLockTimeoutSeconds,
                                    onLogoutTelegram = viewModel::logoutTelegram,
                                    onSavePricingTier = viewModel::savePricingTier,
                                    onResetPricingDefaults = viewModel::resetPricingCatalog,
                                    onNavigate = viewModel::navigate
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowInsets.Companion.safeDrawingOrDefault() = WindowInsets(0, 0, 0, 0)

private fun destinationIcon(dest: TelegriveDestination): ImageVector = when (dest) {
    TelegriveDestination.HOME -> Icons.Filled.Home
    TelegriveDestination.FILES -> Icons.Filled.Folder
    TelegriveDestination.PHOTOS -> Icons.Filled.PhotoLibrary
    TelegriveDestination.ALBUMS -> Icons.Filled.PhotoAlbum
    TelegriveDestination.FAVORITES -> Icons.Filled.Star
    TelegriveDestination.RECENT -> Icons.Filled.History
    TelegriveDestination.PRIVATE_SPACE -> Icons.Filled.Lock
    TelegriveDestination.TRASH -> Icons.Filled.DeleteOutline
    TelegriveDestination.PREMIUM -> Icons.Filled.WorkspacePremium
    TelegriveDestination.SETTINGS -> Icons.Filled.Settings
}
