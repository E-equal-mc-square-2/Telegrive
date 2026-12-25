package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CloudFileEntity
import com.example.ui.components.CloudFilePreviewThumbnail
import com.example.ui.components.CloudFileRowItem
import com.example.ui.components.EmptyCloudState
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.components.LiquidTextField
import com.example.ui.components.isDarkGlassTheme
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun FavoritesScreen(
    files: List<CloudFileEntity>,
    onOpenFile: (CloudFileEntity) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRequestPreview: (CloudFileEntity) -> Unit = {},
    onOpenFileActions: (CloudFileEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Favorites",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
        }
        if (files.isEmpty()) {
            item {
                EmptyCloudState(
                    title = "No favorites yet",
                    subtitle = "Star any file in your drive for instant access here."
                )
            }
        } else {
            item {
                LiquidSectionContainer {
                    files.forEachIndexed { index, file ->
                        CloudFileRowItem(
                            file = file,
                            isSelected = false,
                            selectionMode = false,
                            onClick = { onOpenFile(file) },
                            onToggleSelect = {},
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
                        if (index < files.lastIndex) {
                            LiquidDivider(insetStart = 78.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RecentScreen(
    files: List<CloudFileEntity>,
    onOpenFile: (CloudFileEntity) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRequestPreview: (CloudFileEntity) -> Unit = {},
    onOpenFileActions: (CloudFileEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val recentlyOpened = remember(files) {
        files.filter { it.lastOpenedAtMs > 0L }.sortedByDescending { it.lastOpenedAtMs }
    }
    val recentlyUploaded = remember(files) {
        files.sortedByDescending { it.createdAtMs }
    }
    val activeList = if (selectedTab == 0) recentlyOpened else recentlyUploaded

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Recent Activity",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(12.dp))
        LiquidSegmentedControl(
            options = listOf(0, 1),
            selectedOption = selectedTab,
            labelProvider = { idx -> if (idx == 0) "Recently Opened" else "Recently Uploaded" },
            onSelect = { selectedTab = it }
        )

        Spacer(Modifier.height(14.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (activeList.isEmpty()) {
                item {
                    EmptyCloudState(
                        title = if (selectedTab == 0) "No recently opened files" else "No recent uploads",
                        subtitle = "Files you open or upload will appear here."
                    )
                }
            } else {
                item {
                    LiquidSectionContainer {
                        activeList.forEachIndexed { index, file ->
                            CloudFileRowItem(
                                file = file,
                                isSelected = false,
                                selectionMode = false,
                                onClick = { onOpenFile(file) },
                                onToggleSelect = {},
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
                            if (index < activeList.lastIndex) {
                                LiquidDivider(insetStart = 78.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PrivateSpaceScreen(
    files: List<CloudFileEntity>,
    clientEncryptionEnabled: Boolean,
    recoveryKeyHex: String,
    onToggleClientEncryption: (Boolean) -> Unit,
    onCopyRecoveryKey: (String) -> Unit,
    onImportRecoveryKey: (String) -> Boolean,
    onUploadPrivateUris: (List<Uri>) -> Unit,
    onOpenFile: (CloudFileEntity) -> Unit,
    onTrashFile: (String) -> Unit,
    onOpenFileActions: (CloudFileEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) onUploadPrivateUris(uris) }

    var showRecoveryDialog by remember { mutableStateOf(false) }
    var importInput by remember { mutableStateOf("") }
    var importFeedback by remember { mutableStateOf<String?>(null) }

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
                Text(
                    text = "Private Space",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                LiquidPrimaryButton(
                    onClick = { docPicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.testTag("private_space_upload_button")
                ) {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add File")
                }
            }
        }

        item {
            GlassCard(
                highlighted = true,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Security Layers", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "• App Lock (Biometric / PIN) protects local access on this device.\n" +
                        "• Standard Drive files & folders need NO recovery key—signing into Telegram on any phone restores everything automatically.\n" +
                        "• Client-Side AES-256-GCM (optional below) encrypts Private Space files locally BEFORE upload; only files uploaded while this is ON require your recovery key.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.EnhancedEncryption, contentDescription = null, tint = StatusEmerald, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("AES-256-GCM before upload", style = MaterialTheme.typography.titleSmall)
                    }
                    Switch(
                        checked = clientEncryptionEnabled,
                        onCheckedChange = onToggleClientEncryption,
                        modifier = Modifier.testTag("private_space_encrypt_switch")
                    )
                }
                Spacer(Modifier.height(12.dp))
                LiquidSecondaryButton(
                    onClick = { showRecoveryDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("private_space_recovery_key_button")
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Manage Encryption Recovery Key")
                }
            }
        }

        if (files.isEmpty()) {
            item {
                EmptyCloudState(
                    title = "Private Space is empty",
                    subtitle = "Hidden files stored here can be encrypted with AES-256-GCM on your device before upload."
                )
            }
        } else {
            item {
                LiquidSectionContainer {
                    files.forEachIndexed { index, file ->
                        CloudFileRowItem(
                            file = file,
                            isSelected = false,
                            selectionMode = false,
                            onClick = { onOpenFile(file) },
                            onToggleSelect = {},
                            onToggleFavorite = {},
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
                        if (index < files.lastIndex) {
                            LiquidDivider(insetStart = 74.dp)
                        }
                    }
                }
            }
        }
    }

    if (showRecoveryDialog) {
        val dark = isDarkGlassTheme()
        LiquidGlassDialog(
            onDismissRequest = { showRecoveryDialog = false },
            title = { Text("Private Space Recovery Key", style = MaterialTheme.typography.titleLarge) },
            dismissButton = {
                LiquidSecondaryButton(onClick = { showRecoveryDialog = false }) { Text("Close") }
            },
            confirmButton = {
                LiquidPrimaryButton(
                    onClick = {
                        importFeedback = if (onImportRecoveryKey(importInput)) {
                            "Recovery key imported."
                        } else {
                            "Invalid 256-bit hex key."
                        }
                    },
                    enabled = importInput.isNotBlank()
                ) { Text("Import Key") }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Store this key offline safely. If you reinstall or switch devices, import it to decrypt AES-256-GCM Private Space files.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusAmber
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (dark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant)
                        .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Column {
                        Text(
                            text = recoveryKeyHex,
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = { onCopyRecoveryKey(recoveryKeyHex) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Securely")
                        }
                    }
                }
                LiquidTextField(
                    value = importInput,
                    onValueChange = {
                        importInput = it
                        importFeedback = null
                    },
                    label = "Import Recovery Key (64 hex chars)",
                    placeholder = "Paste 64 hex characters",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                importFeedback?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun TrashScreen(
    trashedFiles: List<CloudFileEntity>,
    onRestoreFile: (String) -> Unit,
    onDeletePermanently: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingPermanentDelete by remember { mutableStateOf<CloudFileEntity?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Trash & Recovery",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Files in Trash remain recoverable until you confirm permanent deletion.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
        }

        if (trashedFiles.isEmpty()) {
            item {
                EmptyCloudState(
                    title = "Trash is empty",
                    subtitle = "Deleted items appear here so you can restore them anytime."
                )
            }
        } else {
            item {
                LiquidSectionContainer {
                    trashedFiles.forEachIndexed { index, file ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CloudFilePreviewThumbnail(
                                file = file,
                                modifier = Modifier.size(44.dp),
                                shape = RoundedCornerShape(10.dp),
                                compact = true
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.displayName(),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${Formatters.formatBytes(file.sizeBytes)} • Trashed ${Formatters.formatDateTime(file.trashedAtMs ?: 0L)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onRestoreFile(file.id) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("restore_trash_${file.id}")
                            ) {
                                Icon(Icons.Rounded.RestoreFromTrash, contentDescription = "Restore file", tint = StatusEmerald)
                            }
                            IconButton(
                                onClick = { pendingPermanentDelete = file },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("delete_perm_${file.id}")
                            ) {
                                Icon(Icons.Rounded.DeleteForever, contentDescription = "Delete permanently", tint = StatusCoral)
                            }
                        }
                        if (index < trashedFiles.lastIndex) {
                            LiquidDivider(insetStart = 72.dp)
                        }
                    }
                }
            }
        }
    }

    pendingPermanentDelete?.let { target ->
        LiquidGlassDialog(
            onDismissRequest = { pendingPermanentDelete = null },
            title = { Text("Delete Permanently?", style = MaterialTheme.typography.titleLarge) },
            dismissButton = {
                LiquidSecondaryButton(onClick = { pendingPermanentDelete = null }) { Text("Cancel") }
            },
            confirmButton = {
                LiquidPrimaryButton(
                    onClick = {
                        onDeletePermanently(target.id)
                        pendingPermanentDelete = null
                    },
                    containerColor = StatusCoral,
                    contentColor = Color(0xFF1F0606),
                    modifier = Modifier.testTag("confirm_permanent_delete_button")
                ) {
                    Text("Delete Forever")
                }
            }
        ) {
            Text(
                text = "This will remove '${target.name}' from KilooDrive and delete the underlying file from your private cloud. This action cannot be undone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
