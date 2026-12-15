package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.example.ui.components.CloudFileRow
import com.example.ui.components.EmptyCloudState
import com.example.ui.components.GlassCard
import com.example.ui.components.StorageQuotaCard
import com.example.ui.components.SyncStatusBadge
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

    val recentPhotos = publicFiles.filter { it.category == FileCategory.IMAGE.name }.take(8)
    val recentFiles = publicFiles.take(8)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user?.let { "Hi, ${it.firstName}" } ?: "Telegrive Cloud",
                        style = MaterialTheme.typography.headlineLarge
                    )
                    Text(
                        text = user?.let { "ID ${it.userId}" } ?: "Connect Telegram to sync",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SyncStatusBadge(status = syncStatus)
                    IconButton(onClick = onSyncNow, modifier = Modifier.testTag("home_sync_button")) {
                        Icon(Icons.Filled.Sync, contentDescription = "Sync now")
                    }
                }
            }
        }

        if (licenseEvaluation.status == LicenseStatus.EXPIRING_SOON && licenseEvaluation.warningBannerMessage != null) {
            item {
                GlassCard(highlighted = true, onClick = { onNavigate(TelegriveDestination.PREMIUM) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = StatusAmber)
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

        item {
            val planTitle = licenseEvaluation.certificate?.payload?.planName ?: "No Active Plan (View Plans)"
            StorageQuotaCard(
                planLabel = planTitle,
                breakdown = storageBreakdown,
                onUpgradeClick = { onNavigate(TelegriveDestination.PREMIUM) }
            )
        }

        item {
            Text("Quick Actions", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickActionTile(
                    icon = Icons.Filled.CloudUpload,
                    label = "Upload Files",
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_upload_files")
                )
                QuickActionTile(
                    icon = Icons.Filled.PhotoLibrary,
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
                    icon = Icons.Filled.CreateNewFolder,
                    label = "Browse Files",
                    onClick = { onNavigate(TelegriveDestination.FILES) },
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    icon = Icons.Filled.Lock,
                    label = "Private Space",
                    onClick = { onNavigate(TelegriveDestination.PRIVATE_SPACE) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (pendingOps.isNotEmpty()) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Upload & Sync Queue (${pendingOps.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (pendingOps.any { it.status == "FAILED" }) {
                            TextButton(onClick = onRetryFailed) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Retry Failed")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    pendingOps.take(4).forEach { op ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = op.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = op.lastError ?: "${op.operationType} • ${op.status}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (op.status == "FAILED") StatusCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (op.status == "PAUSED") {
                                IconButton(onClick = { onResumeOp(op.id) }) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = "Resume")
                                }
                            } else if (op.status == "QUEUED" || op.status == "RUNNING") {
                                IconButton(onClick = { onPauseOp(op.id) }) {
                                    Icon(Icons.Filled.Pause, contentDescription = "Pause")
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Automatic Photo Backup", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (prefs.autoBackupEnabled) {
                                "Active • ${if (prefs.wifiOnlyBackup) "Wi-Fi only" else "Any network"}"
                            } else {
                                "Paused • Configure albums in Albums tab"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (prefs.autoBackupEnabled) StatusEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = onRunBackupNow) {
                        Text("Backup Now")
                    }
                }
            }
        }

        if (recentPhotos.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Recent Photos", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { onNavigate(TelegriveDestination.PHOTOS) }) {
                        Text("See all")
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(recentPhotos, key = { it.id }) { photo ->
                        GlassCard(
                            onClick = { onOpenFile(photo) },
                            modifier = Modifier.width(132.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PhotoLibrary,
                                contentDescription = photo.name,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = photo.name,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = Formatters.formatBytes(photo.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recent Files", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { onNavigate(TelegriveDestination.RECENT) }) {
                    Text("View all")
                }
            }
        }

        if (recentFiles.isEmpty()) {
            item {
                EmptyCloudState(
                    title = "Your private Telegram drive is ready",
                    subtitle = "Upload files or photos to store them directly in your private Telegram storage channel."
                )
            }
        } else {
            items(recentFiles, key = { it.id }) { file ->
                CloudFileRow(
                    file = file,
                    isSelected = false,
                    selectionMode = false,
                    onClick = { onOpenFile(file) },
                    onToggleSelect = { onNavigate(TelegriveDestination.FILES) },
                    onToggleFavorite = { onToggleFavorite(file.id) }
                )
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
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.height(54.dp),
        shape = MaterialTheme.shapes.small
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
