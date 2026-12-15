package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CloudFileEntity
import com.example.ui.components.CloudFileRow
import com.example.ui.components.EmptyCloudState
import com.example.ui.components.GlassCard
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun FavoritesScreen(
    files: List<CloudFileEntity>,
    onOpenFile: (CloudFileEntity) -> Unit,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Favorites", style = MaterialTheme.typography.headlineMedium)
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
            items(files, key = { it.id }) { file ->
                CloudFileRow(
                    file = file,
                    isSelected = false,
                    selectionMode = false,
                    onClick = { onOpenFile(file) },
                    onToggleSelect = {},
                    onToggleFavorite = { onToggleFavorite(file.id) }
                )
            }
        }
    }
}

@Composable
fun RecentScreen(
    files: List<CloudFileEntity>,
    onOpenFile: (CloudFileEntity) -> Unit,
    onToggleFavorite: (String) -> Unit,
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

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "Recent Activity",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Recently Opened") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Recently Uploaded") })
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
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
                items(activeList, key = { it.id }) { file ->
                    CloudFileRow(
                        file = file,
                        isSelected = false,
                        selectionMode = false,
                        onClick = { onOpenFile(file) },
                        onToggleSelect = {},
                        onToggleFavorite = { onToggleFavorite(file.id) }
                    )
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
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Private Space", style = MaterialTheme.typography.headlineMedium)
                Button(
                    onClick = { docPicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.testTag("private_space_upload_button")
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add File")
                }
            }
        }

        item {
            GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Security Layers Explained", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "• App Lock (Biometric / PIN) protects local access to Telegrive on this device.\n" +
                        "• Standard files use Telegram MTProto transport & private channel storage.\n" +
                        "• Client-Side AES-256-GCM Encryption encrypts Private Space files on your device BEFORE uploading to Telegram. Losing your recovery key means encrypted files cannot be decrypted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.EnhancedEncryption, contentDescription = null, tint = StatusEmerald, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("AES-256-GCM before upload", style = MaterialTheme.typography.titleSmall)
                    }
                    Switch(
                        checked = clientEncryptionEnabled,
                        onCheckedChange = onToggleClientEncryption,
                        modifier = Modifier.testTag("private_space_encrypt_switch")
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showRecoveryDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("private_space_recovery_key_button")
                ) {
                    Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Manage Encryption Recovery Key")
                }
            }
        }

        if (files.isEmpty()) {
            item {
                EmptyCloudState(
                    title = "Private Space is empty",
                    subtitle = "Hidden files stored here can be encrypted with AES-256-GCM on your device before reaching Telegram."
                )
            }
        } else {
            items(files, key = { it.id }) { file ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CloudFileRow(
                        file = file,
                        isSelected = false,
                        selectionMode = false,
                        onClick = { onOpenFile(file) },
                        onToggleSelect = {},
                        onToggleFavorite = {},
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onTrashFile(file.id) }) {
                        Icon(Icons.Filled.DeleteForever, contentDescription = "Move to Trash")
                    }
                }
            }
        }
    }

    if (showRecoveryDialog) {
        AlertDialog(
            onDismissRequest = { showRecoveryDialog = false },
            title = { Text("Private Space Recovery Key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Store this key offline safely. If you reinstall or switch devices, import it to decrypt AES-256-GCM Private Space files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusAmber
                    )
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = recoveryKeyHex,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { onCopyRecoveryKey(recoveryKeyHex) }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Securely")
                        }
                    }
                    OutlinedTextField(
                        value = importInput,
                        onValueChange = {
                            importInput = it
                            importFeedback = null
                        },
                        label = { Text("Import Recovery Key (64 hex chars)") },
                        singleLine = true
                    )
                    importFeedback?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        importFeedback = if (onImportRecoveryKey(importInput)) {
                            "Recovery key imported."
                        } else {
                            "Invalid 256-bit hex key."
                        }
                    },
                    enabled = importInput.isNotBlank()
                ) { Text("Import Key") }
            },
            dismissButton = {
                TextButton(onClick = { showRecoveryDialog = false }) { Text("Close") }
            }
        )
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
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Trash & Recovery", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Files in Trash keep their original Telegram channel message intact until you confirm permanent deletion.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
        }

        if (trashedFiles.isEmpty()) {
            item {
                EmptyCloudState(
                    title = "Trash is empty",
                    subtitle = "Deleted items appear here so you can restore them anytime."
                )
            }
        } else {
            items(trashedFiles, key = { it.id }) { file ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${Formatters.formatBytes(file.sizeBytes)} • Trashed ${Formatters.formatDateTime(file.trashedAtMs ?: 0L)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onRestoreFile(file.id) },
                            modifier = Modifier.testTag("restore_trash_${file.id}")
                        ) {
                            Icon(Icons.Filled.RestoreFromTrash, contentDescription = "Restore file", tint = StatusEmerald)
                        }
                        IconButton(
                            onClick = { pendingPermanentDelete = file },
                            modifier = Modifier.testTag("delete_perm_${file.id}")
                        ) {
                            Icon(Icons.Filled.DeleteForever, contentDescription = "Delete permanently", tint = StatusCoral)
                        }
                    }
                }
            }
        }
    }

    pendingPermanentDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingPermanentDelete = null },
            title = { Text("Delete Permanently?") },
            text = {
                Text(
                    "This will remove '${target.name}' from Telegrive and delete the underlying message from your private Telegram channel. This action cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePermanently(target.id)
                        pendingPermanentDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusCoral),
                    modifier = Modifier.testTag("confirm_permanent_delete_button")
                ) {
                    Text("Delete Forever")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPermanentDelete = null }) { Text("Cancel") }
            }
        )
    }
}
