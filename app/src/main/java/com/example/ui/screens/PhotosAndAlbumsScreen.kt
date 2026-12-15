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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Photos & Videos", style = MaterialTheme.typography.headlineMedium)
            Button(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                },
                modifier = Modifier.testTag("photos_import_button")
            ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import")
            }
        }
        Spacer(Modifier.height(12.dp))

        if (photos.isEmpty()) {
            EmptyCloudState(
                title = "No photos backed up yet",
                subtitle = "Import photos via Android Photo Picker or configure album backup in Albums."
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 144.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(photos, key = { it.id }) { item ->
                    GlassCard(onClick = { onOpenFile(item) }) {
                        Icon(
                            imageVector = Icons.Filled.Photo,
                            contentDescription = item.name,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "${Formatters.formatBytes(item.sizeBytes)} • ${item.albumName ?: "Cloud"}",
                            style = MaterialTheme.typography.labelSmall,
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
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Albums & Photo Backup", style = MaterialTheme.typography.headlineMedium)
        }

        item {
            GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Automatic Photo Backup", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Preserves original file quality and never deletes gallery originals.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.autoBackupEnabled,
                        onCheckedChange = onToggleAutoBackup,
                        modifier = Modifier.testTag("auto_backup_switch")
                    )
                }

                Spacer(Modifier.height(10.dp))
                BackupToggleRow("Backup Videos", prefs.backupVideos, onToggleBackupVideos)
                BackupToggleRow("Wi-Fi-only backup", prefs.wifiOnlyBackup, onToggleWifiOnly)
                BackupToggleRow("Charging-only backup", prefs.chargingOnlyBackup, onToggleChargingOnly)

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "OS Background Limitation: Android WorkManager batches background backups under Doze and battery saver restrictions. Keep Telegrive exempt from aggressive battery limits or tap Back Up Now for immediate runs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusAmber
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { treePicker.launch(null) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Album")
                    }
                    Button(
                        onClick = onRunBackupNow,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("run_backup_now_button")
                    ) {
                        Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Back Up Now")
                    }
                }
            }
        }

        if (albums.isNotEmpty()) {
            item {
                Text("Monitored Device Albums", style = MaterialTheme.typography.titleMedium)
            }
            items(albums, key = { it.treeUri }) { album ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PhotoAlbum, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(album.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Backed up: ${album.backedUpCount} • Last scan: ${Formatters.formatDateTime(album.lastScannedAtMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = album.isEnabled, onCheckedChange = { onToggleAlbum(album) })
                        IconButton(onClick = { onRemoveAlbum(album.treeUri) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove album")
                        }
                    }
                }
            }
        }

        if (virtualAlbums.isNotEmpty()) {
            item {
                Text("Cloud Albums", style = MaterialTheme.typography.titleMedium)
            }
            virtualAlbums.forEach { (albumName, albumFiles) ->
                item {
                    GlassCard(
                        onClick = { albumFiles.firstOrNull()?.let(onOpenFile) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(albumName, style = MaterialTheme.typography.titleSmall)
                            Text("${albumFiles.size} items", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item {
                Text("Backup History", style = MaterialTheme.typography.titleMedium)
            }
            items(history.take(20), key = { it.id }) { entry ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (entry.status == "FAILED") Icons.Filled.ErrorOutline else Icons.Filled.CheckCircle,
                            contentDescription = entry.status,
                            tint = when (entry.status) {
                                "BACKED_UP" -> StatusEmerald
                                "SKIPPED_DUPLICATE" -> StatusAmber
                                else -> StatusCoral
                            }
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.fileName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${entry.albumName} • ${entry.status.replace('_', ' ')} • ${Formatters.formatDateTime(entry.timestampMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
