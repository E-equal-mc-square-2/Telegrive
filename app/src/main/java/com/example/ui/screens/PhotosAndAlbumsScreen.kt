package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PhotoAlbum
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.BackupAlbumEntity
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.CloudFileEntity
import com.example.data.preferences.UserPreferencesState
import com.example.domain.model.FileCategory
import com.example.ui.components.EmptyCloudState
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun PhotosScreen(
    files: List<CloudFileEntity>,
    onUploadPhotos: (List<Uri>) -> Unit,
    onOpenFile: (CloudFileEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris -> if (uris.isNotEmpty()) onUploadPhotos(uris) }

    val photos = files.filter {
        it.category == FileCategory.IMAGE.name || it.category == FileCategory.VIDEO.name
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Photos & Videos",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            LiquidPrimaryButton(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                },
                modifier = Modifier.testTag("photos_import_button")
            ) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import")
            }
        }
        Spacer(Modifier.height(14.dp))

        if (photos.isEmpty()) {
            EmptyCloudState(
                title = "No photos backed up yet",
                subtitle = "Import photos via Android Photo Picker or configure album backup in Albums."
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 148.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(photos, key = { it.id }) { item ->
                    GlassCard(
                        onClick = { onOpenFile(item) },
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Photo,
                                contentDescription = item.name,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${Formatters.formatBytes(item.sizeBytes)} • ${item.albumName ?: "Cloud"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumsAndBackupScreen(
    files: List<CloudFileEntity>,
    albums: List<BackupAlbumEntity>,
    history: List<BackupHistoryEntity>,
    prefs: UserPreferencesState,
    onToggleAutoBackup: (Boolean) -> Unit,
    onToggleBackupVideos: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleChargingOnly: (Boolean) -> Unit,
    onAddAlbumFolder: (Uri, String) -> Unit,
    onToggleAlbum: (BackupAlbumEntity) -> Unit,
    onRemoveAlbum: (String) -> Unit,
    onRunBackupNow: () -> Unit,
    onOpenFile: (CloudFileEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val treePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast(':') ?: "Selected Album"
            onAddAlbumFolder(uri, name)
        }
    }

    val virtualAlbums = files.filter { !it.albumName.isNullOrBlank() }.groupBy { it.albumName!! }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Albums & Photo Backup",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        item {
            GlassCard(
                highlighted = true,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Automatic Photo Backup", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Preserves original file quality and never deletes gallery originals.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = prefs.autoBackupEnabled,
                        onCheckedChange = onToggleAutoBackup,
                        modifier = Modifier.testTag("auto_backup_switch")
                    )
                }

                Spacer(Modifier.height(12.dp))
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Spacer(Modifier.height(4.dp))

                BackupToggleRow("Backup Videos", prefs.backupVideos, onToggleBackupVideos)
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                BackupToggleRow("Wi-Fi-only backup", prefs.wifiOnlyBackup, onToggleWifiOnly)
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                BackupToggleRow("Charging-only backup", prefs.chargingOnlyBackup, onToggleChargingOnly)

                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StatusAmber.copy(alpha = 0.1f))
                        .border(0.75.dp, StatusAmber.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Android WorkManager batches background backups under Doze and battery saver restrictions. Exempt Telegrive or tap Back Up Now for immediate runs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusAmber
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidSecondaryButton(
                        onClick = { treePicker.launch(null) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Album")
                    }
                    LiquidPrimaryButton(
                        onClick = onRunBackupNow,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("run_backup_now_button")
                    ) {
                        Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Back Up Now")
                    }
                }
            }
        }

        if (albums.isNotEmpty()) {
            item {
                LiquidSectionHeader(title = "Monitored Device Albums")
                Spacer(Modifier.height(6.dp))
                LiquidSectionContainer {
                    albums.forEachIndexed { index, album ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Rounded.PhotoAlbum, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(album.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Backed up: ${album.backedUpCount} • Last scan: ${Formatters.formatDateTime(album.lastScannedAtMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = album.isEnabled, onCheckedChange = { onToggleAlbum(album) })
                            IconButton(
                                onClick = { onRemoveAlbum(album.treeUri) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Remove album")
                            }
                        }
                        if (index < albums.lastIndex) {
                            LiquidDivider(insetStart = 50.dp)
                        }
                    }
                }
            }
        }

        if (virtualAlbums.isNotEmpty()) {
            item {
                LiquidSectionHeader(title = "Cloud Albums")
                Spacer(Modifier.height(6.dp))
                val albumList = virtualAlbums.entries.toList()
                LiquidSectionContainer {
                    albumList.forEachIndexed { index, (albumName, albumFiles) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { albumFiles.firstOrNull()?.let(onOpenFile) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(albumName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${albumFiles.size} items",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (index < albumList.lastIndex) {
                            LiquidDivider()
                        }
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item {
                LiquidSectionHeader(title = "Backup History")
                Spacer(Modifier.height(6.dp))
                val entries = history.take(20)
                LiquidSectionContainer {
                    entries.forEachIndexed { index, entry ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = if (entry.status == "FAILED") Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                contentDescription = entry.status,
                                tint = when (entry.status) {
                                    "BACKED_UP" -> StatusEmerald
                                    "SKIPPED_DUPLICATE" -> StatusAmber
                                    else -> StatusCoral
                                }
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.fileName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.albumName} • ${entry.status.replace('_', ' ')} • ${Formatters.formatDateTime(entry.timestampMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (index < entries.lastIndex) {
                            LiquidDivider(insetStart = 52.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
