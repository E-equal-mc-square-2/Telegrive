package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CloudFileEntity
import com.example.data.local.PendingOperationEntity
import com.example.data.preferences.UserPreferencesState
import com.example.domain.model.FileCategory
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.LicenseStatus
import com.example.domain.model.StorageBreakdown
import com.example.domain.model.SyncStatus
import com.example.domain.model.TelegramUser
import com.example.ui.components.CloudFilePreviewThumbnail
import com.example.ui.components.CloudFileRowItem
import com.example.ui.components.EmptyCloudState
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.PriceAnnouncementCard
import com.example.ui.components.StorageQuotaCard
import com.example.ui.components.isDarkGlassTheme
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters
import com.example.ui.viewmodel.TelegriveDestination

@Composable
fun HomeScreen(
    user: TelegramUser?,
    syncStatus: SyncStatus,
    licenseEvaluation: LicenseEvaluation,
    storageBreakdown: StorageBreakdown,
    publicFiles: List<CloudFileEntity>,
    pendingOps: List<PendingOperationEntity>,
    prefs: UserPreferencesState,
    onNavigate: (TelegriveDestination) -> Unit,
    onUploadUris: (List<Uri>) -> Unit,
    onOpenFile: (CloudFileEntity) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSyncNow: () -> Unit,
    onPauseOp: (String) -> Unit,
    onResumeOp: (String) -> Unit,
    onRetryFailed: () -> Unit,
    onRunBackupNow: () -> Unit,
    onDismissAnnouncement: (String) -> Unit = {},
    onRequestPreview: (CloudFileEntity) -> Unit = {},
    onOpenFileActions: (CloudFileEntity) -> Unit = {},
    backupAlbumCount: Int = 0,
    mediaAccessGranted: Boolean = false,
    deviceMediaCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onUploadUris(uris)
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onUploadUris(uris)
    }

    val recentPhotos = publicFiles
        .filter {
            !it.isHiddenFromPhotos &&
                (it.category == FileCategory.IMAGE.name || it.category == FileCategory.VIDEO.name)
        }
        .take(10)
    val recentFiles = publicFiles.take(8)
    val dark = isDarkGlassTheme()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = user?.let { "Hi, ${it.firstName}" } ?: "KilooDrive Cloud",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = user?.let { "Account #${it.userId} • ${syncStatus.label}" } ?: "Connect Telegram to sync",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onSyncNow,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.72f))
                            .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                            .testTag("home_sync_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = "Sync now",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        com.example.ui.components.LiquidPillBadge(
                            text = "MTProto Cloud",
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    item {
                        com.example.ui.components.LiquidPillBadge(
                            text = if (prefs.privateSpaceClientEncryption) "AES-256-GCM Ready" else "Private Vault",
                            color = StatusEmerald
                        )
                    }
                    item {
                        val badgeColor = when (licenseEvaluation.status) {
                            LicenseStatus.ACTIVE -> StatusEmerald
                            LicenseStatus.EXPIRING_SOON, LicenseStatus.UNLICENSED -> StatusAmber
                            LicenseStatus.EXPIRED,
                            LicenseStatus.REVOKED,
                            LicenseStatus.INVALID_SIGNATURE,
                            LicenseStatus.DEVICE_MISMATCH,
                            LicenseStatus.ACCOUNT_MISMATCH,
                            LicenseStatus.INVALID -> StatusCoral
                        }
                        com.example.ui.components.LiquidPillBadge(
                            text = licenseEvaluation.certificate?.payload?.planName ?: "Kiddo 10 GB",
                            color = badgeColor
                        )
                    }
                }
            }
        }

        if (licenseEvaluation.status == LicenseStatus.EXPIRING_SOON && licenseEvaluation.warningBannerMessage != null) {
            item {
                GlassCard(
                    highlighted = true,
                    shape = RoundedCornerShape(18.dp),
                    onClick = { onNavigate(TelegriveDestination.PREMIUM) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = StatusAmber)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = licenseEvaluation.warningBannerMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusAmber
                        )
                    }
                }
            }
        }

        val activeAnnouncement = prefs.latestPriceAnnouncement
        if (activeAnnouncement != null &&
            activeAnnouncement.title.isNotBlank() &&
            activeAnnouncement.id != prefs.dismissedAnnouncementId
        ) {
            item {
                PriceAnnouncementCard(
                    announcement = activeAnnouncement,
                    onDismiss = { onDismissAnnouncement(activeAnnouncement.id) },
                    onViewPlans = { onNavigate(TelegriveDestination.PREMIUM) }
                )
            }
        }

        item {
            val planTitle = licenseEvaluation.certificate?.payload?.planName ?: "Kiddo (10 GB) • Free Forever"
            StorageQuotaCard(
                planLabel = planTitle,
                breakdown = storageBreakdown,
                onUpgradeClick = { onNavigate(TelegriveDestination.PREMIUM) }
            )
        }

        item {
            LiquidSectionHeader(title = "Quick Actions")
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickActionTile(
                    icon = Icons.Rounded.CloudUpload,
                    label = "Upload Files",
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_upload_files")
                )
                QuickActionTile(
                    icon = Icons.Rounded.PhotoLibrary,
                    label = "Pick Photos",
                    onClick = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_pick_photos")
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickActionTile(
                    icon = Icons.Rounded.CreateNewFolder,
                    label = "Browse Files",
                    onClick = { onNavigate(TelegriveDestination.FILES) },
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    icon = Icons.Rounded.Lock,
                    label = "Private Space",
                    onClick = { onNavigate(TelegriveDestination.PRIVATE_SPACE) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (pendingOps.isNotEmpty()) {
            item {
                LiquidSectionHeader(
                    title = "Transfer Queue (${pendingOps.size})",
                    trailing = if (pendingOps.any { it.status == "FAILED" }) {
                        {
                            TextButton(onClick = onRetryFailed) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Retry Failed")
                            }
                        }
                    } else null
                )
                Spacer(modifier = Modifier.height(8.dp))
                LiquidSectionContainer {
                    val visibleOps = pendingOps.take(4)
                    visibleOps.forEachIndexed { index, op ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = op.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = op.lastError ?: "${op.operationType} • ${op.status}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (op.status == "FAILED") StatusCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (op.status == "PAUSED") {
                                IconButton(
                                    onClick = { onResumeOp(op.id) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume")
                                }
                            } else if (op.status == "QUEUED" || op.status == "RUNNING") {
                                IconButton(
                                    onClick = { onPauseOp(op.id) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.Pause, contentDescription = "Pause")
                                }
                            }
                        }
                        if (index < visibleOps.lastIndex) {
                            LiquidDivider()
                        }
                    }
                }
            }
        }

        item {
            GlassCard(
                onClick = { onNavigate(TelegriveDestination.ALBUMS) },
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_auto_backup_card")
            ) {
                val hasSource = (prefs.autoBackupAllDeviceMedia && mediaAccessGranted) || backupAlbumCount > 0
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto Backup Images & Videos",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(2.dp))
                        val modeLabel = if (prefs.backupVideos) "Images & Videos" else "Images only"
                        val statusText = when {
                            !hasSource -> "Tap to allow access & back up all existing files"
                            prefs.autoBackupEnabled -> buildString {
                                append("Active • $modeLabel")
                                if (deviceMediaCount > 0) append(" • $deviceMediaCount found")
                                else if (backupAlbumCount > 0) append(" • $backupAlbumCount folder(s)")
                                append(" • ")
                                append(if (prefs.wifiOnlyBackup) "Wi-Fi" else "Any net")
                                if (prefs.lastBackupRunMs > 0L) {
                                    append(" • ")
                                    append(Formatters.formatDateTime(prefs.lastBackupRunMs))
                                }
                            }
                            else -> buildString {
                                append("Paused • $modeLabel")
                                if (deviceMediaCount > 0) append(" • $deviceMediaCount found")
                            }
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (prefs.autoBackupEnabled && hasSource) {
                                StatusEmerald
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    LiquidSecondaryButton(
                        onClick = {
                            if (!hasSource) {
                                onNavigate(TelegriveDestination.ALBUMS)
                            } else {
                                onRunBackupNow()
                            }
                        },
                        modifier = Modifier.testTag("home_backup_action_button")
                    ) {
                        Text(if (!hasSource) "Allow" else "Back Up")
                    }
                }
            }
        }

        if (recentPhotos.isNotEmpty()) {
            item {
                LiquidSectionHeader(
                    title = "Recent Photos & Videos",
                    trailing = {
                        TextButton(onClick = { onNavigate(TelegriveDestination.PHOTOS) }) {
                            Text("See all")
                        }
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(recentPhotos, key = { it.id }) { photo ->
                        GlassCard(
                            onClick = { onOpenFile(photo) },
                            shape = RoundedCornerShape(18.dp),
                            contentPadding = PaddingValues(8.dp),
                            modifier = Modifier.width(152.dp)
                        ) {
                            CloudFilePreviewThumbnail(
                                file = photo,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(104.dp),
                                shape = RoundedCornerShape(13.dp),
                                compact = false,
                                onRequestPreview = onRequestPreview
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = photo.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = Formatters.formatBytes(photo.sizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            LiquidSectionHeader(
                title = "Recent Files",
                trailing = {
                    TextButton(onClick = { onNavigate(TelegriveDestination.RECENT) }) {
                        Text("View all")
                    }
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (recentFiles.isEmpty()) {
                EmptyCloudState(
                    title = "Your private cloud drive is ready",
                    subtitle = "Upload files or photos to store them securely in your private cloud."
                )
            } else {
                LiquidSectionContainer {
                    recentFiles.forEachIndexed { index, file ->
                        CloudFileRowItem(
                            file = file,
                            isSelected = false,
                            selectionMode = false,
                            onClick = { onOpenFile(file) },
                            onToggleSelect = { onNavigate(TelegriveDestination.FILES) },
                            onToggleFavorite = { onToggleFavorite(file.id) },
                            onRequestPreview = onRequestPreview,
                            trailingAction = {
                                IconButton(
                                    onClick = { onOpenFileActions(file) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "File options",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        )
                        if (index < recentFiles.lastIndex) {
                            LiquidDivider(insetStart = 78.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .border(0.7.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
