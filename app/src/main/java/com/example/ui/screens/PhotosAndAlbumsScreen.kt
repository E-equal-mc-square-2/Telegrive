package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PhotoAlbum
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.BackupAlbumEntity
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.CloudFileEntity
import com.example.data.preferences.UserPreferencesState
import com.example.data.sync.DeviceMediaBucketSummary
import com.example.data.sync.MediaAccessLevel
import com.example.data.sync.MediaPermissionHelper
import com.example.domain.model.FileCategory
import com.example.ui.components.CloudFilePreviewThumbnail
import com.example.ui.components.EmptyCloudState
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters
import com.example.util.DateGroupUtils

@Composable
fun PhotosScreen(
    files: List<CloudFileEntity>,
    onUploadPhotos: (List<Uri>) -> Unit,
    onOpenFile: (CloudFileEntity) -> Unit,
    onRequestPreview: (CloudFileEntity) -> Unit = {},
    onOpenFileActions: (CloudFileEntity) -> Unit = {},
    autoBackupEnabled: Boolean = false,
    backupVideos: Boolean = true,
    monitoredAlbumCount: Int = 0,
    lastBackupRunMs: Long = 0L,
    mediaAccessLevel: MediaAccessLevel = MediaAccessLevel.DENIED,
    deviceMediaCount: Int = 0,
    onOpenBackupSettings: () -> Unit = {},
    onRunBackupNow: () -> Unit = {},
    onMediaPermissionResult: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { onMediaPermissionResult() }
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris -> if (uris.isNotEmpty()) onUploadPhotos(uris) }

    var mediaFilter by remember { mutableIntStateOf(0) } // 0 = All, 1 = Photos, 2 = Videos
    val photos = remember(files, mediaFilter) {
        files.filter { file ->
            !file.isHiddenFromPhotos && when (mediaFilter) {
                1 -> file.category == FileCategory.IMAGE.name
                2 -> file.category == FileCategory.VIDEO.name
                else -> file.category == FileCategory.IMAGE.name || file.category == FileCategory.VIDEO.name
            }
        }.sortedByDescending { it.sortTimestampMs() }
    }
    val groupedPhotos = remember(photos) {
        val map = LinkedHashMap<String, MutableList<CloudFileEntity>>()
        for (item in photos) {
            val header = DateGroupUtils.dateHeaderFor(item.sortTimestampMs())
            map.getOrPut(header) { mutableListOf() }.add(item)
        }
        map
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
        Spacer(Modifier.height(10.dp))
        GlassCard(
            onClick = onOpenBackupSettings,
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("photos_auto_backup_banner")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val hasAccess = mediaAccessLevel != MediaAccessLevel.DENIED || monitoredAlbumCount > 0
                Icon(
                    imageVector = Icons.Rounded.Backup,
                    contentDescription = null,
                    tint = if (autoBackupEnabled && hasAccess) StatusEmerald else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto Backup Images & Videos",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val detailText = when {
                        !hasAccess -> "Tap Allow to back up all existing photos & videos"
                        autoBackupEnabled -> buildString {
                            append(if (backupVideos) "Images & Videos ON" else "Images ON")
                            if (deviceMediaCount > 0) append(" • $deviceMediaCount found")
                            if (lastBackupRunMs > 0L) append(" • ${Formatters.formatDateTime(lastBackupRunMs)}")
                        }
                        else -> if (deviceMediaCount > 0) {
                            "Paused • $deviceMediaCount device item(s) ready"
                        } else {
                            "Paused • Tap to manage"
                        }
                    }
                    Text(
                        text = detailText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (autoBackupEnabled && hasAccess) {
                            StatusEmerald
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                LiquidSecondaryButton(
                    onClick = {
                        when {
                            mediaAccessLevel == MediaAccessLevel.DENIED && monitoredAlbumCount == 0 ->
                                permissionLauncher.launch(MediaPermissionHelper.requiredPermissionsForDevice())
                            !autoBackupEnabled -> onOpenBackupSettings()
                            else -> onRunBackupNow()
                        }
                    },
                    modifier = Modifier.testTag("photos_backup_action_button")
                ) {
                    Text(
                        when {
                            mediaAccessLevel == MediaAccessLevel.DENIED && monitoredAlbumCount == 0 -> "Allow"
                            !autoBackupEnabled -> "Manage"
                            else -> "Scan"
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        LiquidSegmentedControl(
            options = listOf(0, 1, 2),
            selectedOption = mediaFilter,
            labelProvider = { idx ->
                when (idx) {
                    1 -> "Photos"
                    2 -> "Videos"
                    else -> "All Media"
                }
            },
            onSelect = { mediaFilter = it }
        )
        Spacer(Modifier.height(12.dp))

        if (photos.isEmpty()) {
            EmptyCloudState(
                title = "No media backed up yet",
                subtitle = "Import photos or videos via Android Photo Picker or configure album backup in Albums."
            )
        } else {
            val photosGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
            val pausePhotoPreviews by remember {
                androidx.compose.runtime.derivedStateOf { photosGridState.isScrollInProgress }
            }
            androidx.compose.runtime.CompositionLocalProvider(
                com.example.ui.components.LocalPausePreviewRequests provides pausePhotoPreviews
            ) {
                LazyVerticalGrid(
                    state = photosGridState,
                    columns = GridCells.Adaptive(minSize = 136.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.testTag("photos_media_grid")
                ) {
                    groupedPhotos.forEach { (header, sectionItems) ->
                        item(
                            key = "hdr_$header",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = { "header" }
                        ) {
                            Text(
                                text = header,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, bottom = 2.dp, start = 2.dp)
                            )
                        }
                        items(sectionItems, key = { it.id }, contentType = { "media" }) { item ->
                        GlassCard(
                            onClick = { onOpenFile(item) },
                            shape = RoundedCornerShape(18.dp),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                CloudFilePreviewThumbnail(
                                    file = item,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1.12f),
                                    shape = RoundedCornerShape(13.dp),
                                    compact = false,
                                    onRequestPreview = onRequestPreview
                                )
                                if (item.isDownloadedOffline) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.45f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DownloadDone,
                                            contentDescription = "Available offline",
                                            tint = StatusEmerald,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onOpenFileActions(item) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.42f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = "File options",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = item.displayName(),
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
    onRequestPreview: (CloudFileEntity) -> Unit = {},
    mediaAccessLevel: MediaAccessLevel = MediaAccessLevel.DENIED,
    deviceMediaBuckets: List<DeviceMediaBucketSummary> = emptyList(),
    onMediaPermissionResult: () -> Unit = {},
    onToggleAutoBackupAllDeviceMedia: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { onMediaPermissionResult() }

    val treePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast(':') ?: "Selected Album"
            onAddAlbumFolder(uri, name)
        }
    }

    val openAppSettings = {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    val virtualAlbums = files.filter { !it.albumName.isNullOrBlank() }.groupBy { it.albumName!! }
    val totalDeviceItems = deviceMediaBuckets.sumOf { it.totalCount }
    val hasMediaAccess = mediaAccessLevel != MediaAccessLevel.DENIED
    val enabledAlbumCount = albums.count { it.isEnabled }
    val hasActiveSource = (prefs.autoBackupAllDeviceMedia && hasMediaAccess) || enabledAlbumCount > 0

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Albums & Auto Backup",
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
                        Text("Auto Backup Images & Videos", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = buildString {
                                append(
                                    when {
                                        prefs.autoBackupEnabled && hasActiveSource -> "Active"
                                        prefs.autoBackupEnabled -> "Needs Photos & Videos access"
                                        else -> "Paused"
                                    }
                                )
                                append(" • ")
                                append(if (prefs.backupVideos) "Images & Videos" else "Images only")
                                if (totalDeviceItems > 0) append(" • $totalDeviceItems found")
                                if (prefs.lastBackupRunMs > 0L) {
                                    append(" • Last: ${Formatters.formatDateTime(prefs.lastBackupRunMs)}")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (prefs.autoBackupEnabled && hasActiveSource) {
                                StatusEmerald
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = prefs.autoBackupEnabled,
                        onCheckedChange = { enabled ->
                            onToggleAutoBackup(enabled)
                            if (enabled && prefs.autoBackupAllDeviceMedia && mediaAccessLevel == MediaAccessLevel.DENIED) {
                                mediaPermissionLauncher.launch(MediaPermissionHelper.requiredPermissionsForDevice())
                            }
                        },
                        modifier = Modifier.testTag("auto_backup_switch")
                    )
                }

                Spacer(Modifier.height(12.dp))
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Spacer(Modifier.height(4.dp))

                BackupToggleRow(
                    label = "Auto-select all device media",
                    checked = prefs.autoBackupAllDeviceMedia,
                    onCheckedChange = { enabled ->
                        onToggleAutoBackupAllDeviceMedia(enabled)
                        if (enabled && mediaAccessLevel == MediaAccessLevel.DENIED) {
                            mediaPermissionLauncher.launch(MediaPermissionHelper.requiredPermissionsForDevice())
                        }
                    }
                )
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                BackupToggleRow("Include Videos", prefs.backupVideos, onToggleBackupVideos)
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                BackupToggleRow("Wi-Fi-only backup", prefs.wifiOnlyBackup, onToggleWifiOnly)
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                BackupToggleRow("Charging-only backup", prefs.chargingOnlyBackup, onToggleChargingOnly)

                Spacer(Modifier.height(12.dp))
                val bannerColor = when (mediaAccessLevel) {
                    MediaAccessLevel.FULL -> StatusEmerald
                    MediaAccessLevel.PARTIAL -> StatusAmber
                    MediaAccessLevel.DENIED -> MaterialTheme.colorScheme.primary
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(bannerColor.copy(alpha = 0.1f))
                        .border(0.75.dp, bannerColor.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = when (mediaAccessLevel) {
                                MediaAccessLevel.FULL ->
                                    "All existing and new photos & videos are detected automatically — no folder picking needed. Originals are kept safe in full quality and checked every 15 minutes."
                                MediaAccessLevel.PARTIAL ->
                                    "Limited photo access is active. Allow all photos & videos in system settings so KilooDrive can back up everything automatically."
                                MediaAccessLevel.DENIED ->
                                    "Grant Photos & Videos access once and KilooDrive automatically finds and backs up all existing images and videos — no manual folder picking."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = bannerColor
                        )
                        if (mediaAccessLevel != MediaAccessLevel.FULL) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiquidPrimaryButton(
                                    onClick = {
                                        mediaPermissionLauncher.launch(MediaPermissionHelper.requiredPermissionsForDevice())
                                    },
                                    modifier = Modifier.testTag("grant_media_access_button")
                                ) {
                                    Text(if (mediaAccessLevel == MediaAccessLevel.PARTIAL) "Allow All" else "Allow Access")
                                }
                                LiquidSecondaryButton(onClick = { openAppSettings() }) {
                                    Text("Settings")
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidSecondaryButton(
                        onClick = { treePicker.launch(null) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_backup_album_button")
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Extra Folder")
                    }
                    LiquidPrimaryButton(
                        onClick = {
                            if (prefs.autoBackupAllDeviceMedia && mediaAccessLevel == MediaAccessLevel.DENIED && enabledAlbumCount == 0) {
                                mediaPermissionLauncher.launch(MediaPermissionHelper.requiredPermissionsForDevice())
                            } else {
                                onRunBackupNow()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("run_backup_now_button")
                    ) {
                        Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (prefs.autoBackupAllDeviceMedia && mediaAccessLevel == MediaAccessLevel.DENIED && enabledAlbumCount == 0) {
                                "Allow & Scan"
                            } else {
                                "Back Up Now"
                            }
                        )
                    }
                }
            }
        }

        if (deviceMediaBuckets.isNotEmpty()) {
            item {
                LiquidSectionHeader(title = "Detected Gallery Folders ($totalDeviceItems items)")
                Spacer(Modifier.height(6.dp))
                LiquidSectionContainer {
                    deviceMediaBuckets.forEachIndexed { index, bucket ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Rounded.PhotoAlbum, contentDescription = null, tint = StatusEmerald)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bucket.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = buildString {
                                        append("${bucket.imageCount} photo(s)")
                                        if (bucket.videoCount > 0) append(" • ${bucket.videoCount} video(s)")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Included automatically",
                                tint = StatusEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (index < deviceMediaBuckets.lastIndex) {
                            LiquidDivider(insetStart = 50.dp)
                        }
                    }
                }
            }
        }

        if (albums.isNotEmpty()) {
            item {
                LiquidSectionHeader(title = "Extra Custom Folders")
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
                                Icon(Icons.Rounded.Delete, contentDescription = "Remove folder")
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
                        val coverFile = albumFiles.firstOrNull()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { coverFile?.let(onOpenFile) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (coverFile != null) {
                                CloudFilePreviewThumbnail(
                                    file = coverFile,
                                    modifier = Modifier.size(44.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    compact = true,
                                    onRequestPreview = onRequestPreview
                                )
                            }
                            Text(
                                text = albumName,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${albumFiles.size} items",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (index < albumList.lastIndex) {
                            LiquidDivider(insetStart = 72.dp)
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
