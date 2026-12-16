package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PhotoAlbum
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.LicenseStatus
import com.example.domain.model.StorageChannelState
import com.example.domain.model.TelegramAuthStep
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.SyncStatusBadge
import com.example.ui.components.UpdateDialog
import com.example.ui.components.isDarkGlassTheme
import com.example.ui.screens.AlbumsAndBackupScreen
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.FavoritesScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MediaViewerScreen
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.ui.platform.LocalContext
import com.example.ui.screens.OwnerControlScreen
import com.example.ui.screens.PhotosScreen
import com.example.ui.screens.PremiumScreen
import com.example.ui.screens.PrivateSpaceScreen
import com.example.ui.screens.RecentScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TrashScreen
import com.example.ui.theme.AlabasterLavender
import com.example.ui.theme.DarkVioletSurface
import com.example.ui.theme.TelegriveTheme
import com.example.ui.theme.VoidSurface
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
    val firebaseUser by viewModel.firebaseUser.collectAsStateWithLifecycle()
    val context = LocalContext.current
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
    LaunchedEffect(Unit) {
        viewModel.trySilentFirebaseGoogleSignIn(context)
    }

    TelegriveTheme(darkTheme = prefs.darkTheme) {
        LiquidGlassBackdrop {
            if (showUpdateDialog) {
                UpdateDialog(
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
                return@LiquidGlassBackdrop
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
                return@LiquidGlassBackdrop
            }

            val isReadyAndConnected = authStep is TelegramAuthStep.Ready &&
                channelState == StorageChannelState.CONNECTED

            if (!isReadyAndConnected && !bypassAuthForPreviewCatalog) {
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = { LiquidSnackbarHost(snackbarHostState) },
                    contentWindowInsets = WindowInsets.safeDrawing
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
                return@LiquidGlassBackdrop
            }

            if (currentDest != TelegriveDestination.HOME) {
                BackHandler {
                    if (currentDest == TelegriveDestination.OWNER_PANEL) {
                        viewModel.navigate(TelegriveDestination.SETTINGS)
                    } else {
                        viewModel.navigate(TelegriveDestination.HOME)
                    }
                }
            }

            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            val currentUser = (authStep as? TelegramAuthStep.Ready)?.user
            val dark = isDarkGlassTheme()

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
                    ModalDrawerSheet(
                        drawerContainerColor = if (dark) VoidSurface.copy(alpha = 0.96f) else AlabasterLavender.copy(alpha = 0.98f),
                        drawerTonalElevation = 0.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 18.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                        .border(
                                            0.8.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                            RoundedCornerShape(11.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Cloud,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "Telegrive",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Private Liquid Cloud",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            HorizontalDivider(
                                thickness = 0.6.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            TelegriveDestination.entries.forEach { dest ->
                                NavigationDrawerItem(
                                    label = {
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    },
                                    icon = { Icon(destinationIcon(dest), contentDescription = null) },
                                    selected = currentDest == dest,
                                    onClick = {
                                        viewModel.navigate(dest)
                                        scope.launch { drawerState.close() }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = NavigationDrawerItemDefaults.colors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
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
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets.safeDrawing,
                        snackbarHost = { LiquidSnackbarHost(snackbarHostState) },
                        topBar = {
                            Column {
                                TopAppBar(
                                    colors = TopAppBarDefaults.topAppBarColors(
                                        containerColor = if (dark) VoidSurface.copy(alpha = 0.72f) else AlabasterLavender.copy(alpha = 0.85f),
                                        scrolledContainerColor = if (dark) VoidSurface.copy(alpha = 0.88f) else AlabasterLavender.copy(alpha = 0.94f),
                                        titleContentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    title = {
                                        Text(
                                            text = currentDest.label,
                                            style = MaterialTheme.typography.titleLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    navigationIcon = {
                                        IconButton(
                                            onClick = { scope.launch { drawerState.open() } },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("open_drawer_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Menu,
                                                contentDescription = "Open navigation menu"
                                            )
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
                                HorizontalDivider(
                                    thickness = 0.6.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                            }
                        },
                        bottomBar = {
                            if (!useRail) {
                                LiquidFloatingBottomBar(
                                    destinations = primaryDestinations,
                                    currentDestination = currentDest,
                                    onSelect = viewModel::navigate
                                )
                            }
                        }
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (useRail) {
                                NavigationRail(
                                    containerColor = if (dark) VoidSurface.copy(alpha = 0.72f) else AlabasterLavender.copy(alpha = 0.86f)
                                ) {
                                    primaryDestinations.forEach { dest ->
                                        NavigationRailItem(
                                            selected = currentDest == dest,
                                            onClick = { viewModel.navigate(dest) },
                                            icon = { Icon(destinationIcon(dest), contentDescription = dest.label) },
                                            label = {
                                                Text(
                                                    text = dest.label,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            },
                                            colors = NavigationRailItemDefaults.colors(
                                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        )
                                    }
                                }
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                // If license is EXPIRED or REVOKED, lock cloud management routes to Premium Screen
                                val effectiveDest = if (
                                    (licenseEvaluation.status == LicenseStatus.EXPIRED ||
                                        licenseEvaluation.status == LicenseStatus.REVOKED) &&
                                    currentDest != TelegriveDestination.SETTINGS &&
                                    currentDest != TelegriveDestination.OWNER_PANEL
                                ) {
                                    TelegriveDestination.PREMIUM
                                } else {
                                    currentDest
                                }

                                AnimatedContent(
                                    targetState = effectiveDest,
                                    transitionSpec = {
                                        fadeIn(tween(180)) togetherWith fadeOut(tween(130))
                                    },
                                    label = "destination_transition"
                                ) { dest ->
                                    when (dest) {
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
                                            onImportRevocationList = viewModel::importRevocationList,
                                            firebaseUserEmail = firebaseUser?.email,
                                            onGoogleSignIn = { viewModel.signInFirebaseWithGoogle(context) },
                                            onSyncLicenseStatus = { viewModel.syncRemoteLicenseStatus() }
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
                                            onToggleDarkTheme = viewModel::setDarkTheme,
                                            onToggleWifiOnlyUploads = viewModel::setWifiOnlyUploads,
                                            onToggleAutoDownloadPreviews = viewModel::setAutoDownloadPreviews,
                                            onToggleAutoCheckUpdates = viewModel::setAutoCheckUpdates,
                                            onCheckForUpdates = { viewModel.checkForUpdates() },
                                            onOpenUpdateDialog = { showUpdateDialogExplicitly = true },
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

                                        TelegriveDestination.OWNER_PANEL -> OwnerControlScreen(
                                            firebaseUser = firebaseUser,
                                            ownerRepository = viewModel.ownerRepo,
                                            pricingTiers = pricingTiers,
                                            backendBaseUrl = prefs.backendBaseUrl,
                                            onSaveBackendBaseUrl = viewModel::saveBackendBaseUrl,
                                            onGoogleSignIn = { viewModel.signInFirebaseWithGoogle(context) },
                                            onSignOut = { viewModel.signOutFirebase(context) },
                                            onSendPasswordReset = viewModel::sendPasswordResetEmail,
                                            onCopySensitive = { label, text ->
                                                viewModel.vault.copySensitiveToClipboard(label, text)
                                            },
                                            onNotify = viewModel::notifyMessage
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiquidFloatingBottomBar(
    destinations: List<TelegriveDestination>,
    currentDestination: TelegriveDestination,
    onSelect: (TelegriveDestination) -> Unit
) {
    val dark = isDarkGlassTheme()
    val pillShape = RoundedCornerShape(28.dp)
    val fillBrush = if (dark) {
        Brush.verticalGradient(
            listOf(
                DarkVioletSurface.copy(alpha = 0.90f),
                VoidSurface.copy(alpha = 0.94f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.94f),
                AlabasterLavender.copy(alpha = 0.96f)
            )
        )
    }
    val rimBrush = if (dark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.06f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White,
                MaterialTheme.colorScheme.outlineVariant
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (dark) 16.dp else 8.dp,
                    shape = pillShape,
                    ambientColor = Color.Black.copy(alpha = 0.45f),
                    spotColor = Color.Black.copy(alpha = 0.5f)
                )
                .clip(pillShape)
                .background(fillBrush, pillShape)
                .border(0.85.dp, rimBrush, pillShape)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            destinations.forEach { dest ->
                val selected = currentDestination == dest
                val indicatorBg by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = if (dark) 0.22f else 0.14f)
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(180),
                    label = "nav_pill_bg"
                )
                val itemColor by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(180),
                    label = "nav_item_color"
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(indicatorBg, CircleShape)
                        .then(
                            if (selected) {
                                Modifier.border(
                                    0.7.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.36f),
                                    CircleShape
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clickable(
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = androidx.compose.material3.ripple(),
                            onClick = { onSelect(dest) }
                        )
                        .testTag("bottom_nav_${dest.name.lowercase()}")
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                ) {
                    Icon(
                        imageVector = destinationIcon(dest),
                        contentDescription = dest.label,
                        tint = itemColor,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = dest.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = itemColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun LiquidSnackbarHost(hostState: SnackbarHostState) {
    val dark = isDarkGlassTheme()
    SnackbarHost(hostState = hostState) { data ->
        Snackbar(
            snackbarData = data,
            shape = RoundedCornerShape(16.dp),
            containerColor = if (dark) DarkVioletSurface.copy(alpha = 0.96f) else MaterialTheme.colorScheme.inverseSurface,
            contentColor = if (dark) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.inverseOnSurface,
            actionColor = MaterialTheme.colorScheme.primary
        )
    }
}

private fun destinationIcon(dest: TelegriveDestination): ImageVector = when (dest) {
    TelegriveDestination.HOME -> Icons.Rounded.Home
    TelegriveDestination.FILES -> Icons.Rounded.Folder
    TelegriveDestination.PHOTOS -> Icons.Rounded.PhotoLibrary
    TelegriveDestination.ALBUMS -> Icons.Rounded.PhotoAlbum
    TelegriveDestination.FAVORITES -> Icons.Rounded.Star
    TelegriveDestination.RECENT -> Icons.Rounded.History
    TelegriveDestination.PRIVATE_SPACE -> Icons.Rounded.Lock
    TelegriveDestination.TRASH -> Icons.Rounded.DeleteOutline
    TelegriveDestination.PREMIUM -> Icons.Rounded.WorkspacePremium
    TelegriveDestination.SETTINGS -> Icons.Rounded.Settings
    TelegriveDestination.OWNER_PANEL -> Icons.Rounded.AdminPanelSettings
}
