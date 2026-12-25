package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CloudFileEntity
import com.example.data.local.CloudFolderEntity
import com.example.domain.model.TelegriveConstants
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionsBottomSheet(
    file: CloudFileEntity,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onDownloadToPhone: () -> Unit,
    onSendInTelegram: () -> Unit,
    onToggleOffline: () -> Unit,
    onShare: () -> Unit,
    onToggleStarred: () -> Unit,
    onToggleHiddenFromPhotos: () -> Unit,
    onTogglePrivate: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onShowInFolder: () -> Unit,
    onShowDetails: () -> Unit,
    onMoveToTrash: () -> Unit,
    onCreateShareLink: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val canRemoveOffline = file.isDownloadedOffline && file.syncState == "SYNCED"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("file_actions_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 14.dp)
        ) {
            // Compact file summary header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CloudFilePreviewThumbnail(
                    file = file,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    compact = true
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.displayName(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(Formatters.formatBytes(file.sizeBytes))
                            append(" • ")
                            append(file.mimeType.ifBlank { file.category })
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
            Spacer(Modifier.height(4.dp))

            FileActionSheetRow(
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                label = "Open",
                testTag = "action_open",
                onClick = { onDismiss(); onOpen() }
            )
            FileActionSheetRow(
                icon = Icons.Rounded.Download,
                label = "Download to this phone",
                testTag = "action_download_phone",
                onClick = { onDismiss(); onDownloadToPhone() }
            )
            FileActionSheetRow(
                icon = Icons.AutoMirrored.Rounded.Send,
                label = "Send in Telegram",
                testTag = "action_send_telegram",
                onClick = { onDismiss(); onSendInTelegram() }
            )
            FileActionSheetRow(
                icon = Icons.Rounded.OfflinePin,
                label = if (canRemoveOffline) "Remove offline copy" else "Make available offline",
                iconTint = if (canRemoveOffline) StatusEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                testTag = "action_offline",
                onClick = { onDismiss(); onToggleOffline() }
            )
            FileActionSheetRow(
                icon = Icons.Rounded.Share,
                label = "Share",
                testTag = "action_share",
                onClick = { onDismiss(); onShare() }
            )
            if (onCreateShareLink != null && !file.isPrivateSpace && !file.isEncryptedClientSide) {
                FileActionSheetRow(
                    icon = Icons.Rounded.Link,
                    label = "Create Share URL",
                    iconTint = MaterialTheme.colorScheme.primary,
                    testTag = "action_create_share_link",
                    onClick = { onDismiss(); onCreateShareLink() }
                )
            }
            FileActionSheetRow(
                icon = if (file.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                label = if (file.isFavorite) "Remove from Starred" else "Add to Starred",
                iconTint = if (file.isFavorite) StatusAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                testTag = "action_starred",
                onClick = { onDismiss(); onToggleStarred() }
            )
            FileActionSheetRow(
                icon = if (file.isHiddenFromPhotos) Icons.Rounded.Image else Icons.Rounded.HideImage,
                label = if (file.isHiddenFromPhotos) "Show in Photos" else "Hide from Photos",
                testTag = "action_hide_photos",
                onClick = { onDismiss(); onToggleHiddenFromPhotos() }
            )
            FileActionSheetRow(
                icon = if (file.isPrivateSpace) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                label = if (file.isPrivateSpace) "Remove from Private" else "Move to Private",
                testTag = "action_private",
                onClick = { onDismiss(); onTogglePrivate() }
            )
            FileActionSheetRow(
                icon = Icons.Rounded.Edit,
                label = "Rename",
                testTag = "action_rename",
                onClick = { onDismiss(); onRename() }
            )
            FileActionSheetRow(
                icon = Icons.AutoMirrored.Rounded.DriveFileMove,
                label = "Move",
                testTag = "action_move",
                onClick = { onDismiss(); onMove() }
            )
            FileActionSheetRow(
                icon = Icons.Rounded.FolderOpen,
                label = "Show in folder",
                testTag = "action_show_in_folder",
                onClick = { onDismiss(); onShowInFolder() }
            )
            FileActionSheetRow(
                icon = Icons.Rounded.Info,
                label = "Details",
                testTag = "action_details",
                onClick = { onDismiss(); onShowDetails() }
            )

            Spacer(Modifier.height(4.dp))
            LiquidDivider(insetStart = 16.dp, insetEnd = 16.dp)
            Spacer(Modifier.height(4.dp))

            FileActionSheetRow(
                icon = Icons.Rounded.ContentCopy,
                label = "Duplicate / Copy",
                testTag = "action_copy",
                onClick = { onDismiss(); onCopy() }
            )
            FileActionSheetRow(
                icon = Icons.Rounded.DeleteOutline,
                label = "Move to Trash",
                iconTint = StatusCoral,
                labelColor = StatusCoral,
                testTag = "action_trash",
                onClick = { onDismiss(); onMoveToTrash() }
            )
        }
    }
}

@Composable
private fun FileActionSheetRow(
    icon: ImageVector,
    label: String,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(20.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun FileDetailsDialog(
    file: CloudFileEntity,
    folders: List<CloudFolderEntity>,
    onCopyHash: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val folderLabel = remember(file.folderId, file.isPrivateSpace, folders) {
        when {
            file.isPrivateSpace -> "Private Space"
            file.folderId == TelegriveConstants.ROOT_FOLDER_ID -> "My Cloud Drive"
            else -> folders.firstOrNull { it.id == file.folderId }?.name ?: "My Cloud Drive"
        }
    }
    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "File Details",
                style = MaterialTheme.typography.titleLarge
            )
        },
        confirmButton = {
            LiquidPrimaryButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DetailMetaRow("Name", file.displayName())
            DetailMetaRow("Storage ID", file.id)
            DetailMetaRow("Type", "${file.category} (${file.mimeType.ifBlank { "unknown" }})")
            DetailMetaRow("Size", Formatters.formatBytes(file.sizeBytes))
            DetailMetaRow("Location", folderLabel)
            DetailMetaRow("Created", Formatters.formatDateTime(file.createdAtMs))
            DetailMetaRow("Modified", Formatters.formatDateTime(file.modifiedAtMs))
            if (file.lastOpenedAtMs > 0L) {
                DetailMetaRow("Last opened", Formatters.formatDateTime(file.lastOpenedAtMs))
            }
            DetailMetaRow("Sync status", file.syncState)
            DetailMetaRow(
                "Offline cache",
                if (file.isDownloadedOffline) "Available offline" else "Cloud only"
            )
            val flags = buildList {
                if (file.isFavorite) add("Starred")
                if (file.isHiddenFromPhotos) add("Hidden from Photos")
                if (file.isPrivateSpace) add("Private Space")
                if (file.isEncryptedClientSide) add("AES-256-GCM")
            }
            if (flags.isNotEmpty()) {
                DetailMetaRow("Attributes", flags.joinToString(" • "))
            }
            file.telegramMessageId?.let { msgId ->
                DetailMetaRow("Telegram msg ID", msgId.toString())
            }
            file.sha256Hash?.takeIf { it.isNotBlank() }?.let { hash ->
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SHA-256 Checksum",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = hash,
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { onCopyHash(hash) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy SHA-256 hash",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMetaRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun RenameCloudFileDialog(
    file: CloudFileEntity,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var newName by remember(file.id) { mutableStateOf(file.displayName()) }
    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename File", style = MaterialTheme.typography.titleLarge) },
        dismissButton = {
            LiquidSecondaryButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            LiquidPrimaryButton(
                onClick = { onSave(newName) },
                enabled = newName.isNotBlank()
            ) { Text("Save") }
        }
    ) {
        LiquidTextField(
            value = newName,
            onValueChange = { newName = it },
            label = "File name",
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun FolderPickerDialog(
    title: String,
    folders: List<CloudFolderEntity>,
    includePrivateSpace: Boolean = false,
    onSelectFolder: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val destinations = remember(folders, includePrivateSpace) {
        if (includePrivateSpace) folders else folders.filter { !it.isPrivateSpace }
    }
    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        confirmButton = {
            LiquidSecondaryButton(onClick = onDismiss) { Text("Cancel") }
        }
    ) {
        LiquidSectionContainer {
            destinations.forEachIndexed { index, folder ->
                FolderRowItem(
                    folder = folder,
                    onClick = {
                        onSelectFolder(folder.id)
                        onDismiss()
                    }
                )
                if (index < destinations.lastIndex) {
                    LiquidDivider(insetStart = 72.dp)
                }
            }
        }
    }
}
