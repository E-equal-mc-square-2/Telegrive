package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CloudFileEntity
import com.example.data.local.CloudFolderEntity
import com.example.domain.model.FileCategory
import com.example.domain.model.SortDirection
import com.example.domain.model.SortField
import com.example.domain.model.SortOption
import com.example.domain.model.TelegriveConstants
import com.example.domain.model.ViewLayoutMode
import com.example.ui.components.CloudFileRow
import com.example.ui.components.EmptyCloudState
import com.example.ui.components.FolderRowCard
import com.example.ui.components.GlassCard
import com.example.ui.components.categoryIcon
import com.example.ui.util.Formatters

@Composable
fun FilesScreen(
    currentFolderId: String,
    folders: List<CloudFolderEntity>,
    files: List<CloudFileEntity>,
    searchQuery: String,
    selectedCategory: FileCategory?,
    sortOption: SortOption,
    layoutMode: ViewLayoutMode,
    selectedFileIds: Set<String>,
    onSearchChange: (String) -> Unit,
    onCategoryChange: (FileCategory?) -> Unit,
    onSortChange: (SortField) -> Unit,
    onToggleLayoutMode: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onUploadUris: (List<Uri>) -> Unit,
    onOpenFile: (CloudFileEntity) -> Unit,
    onDownloadOffline: (CloudFileEntity) -> Unit,
    onToggleSelection: (String) -> Unit,
    onClearSelection: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRenameFile: (String, String) -> Unit,
    onMoveSelected: (String) -> Unit,
    onCopySelected: (String) -> Unit,
    onTrashFiles: (List<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentFolder = folders.firstOrNull { it.id == currentFolderId }
    val isInSubfolder = currentFolderId != TelegriveConstants.ROOT_FOLDER_ID && currentFolder != null

    if (isInSubfolder) {
        BackHandler {
            onOpenFolder(currentFolder!!.parentId.ifBlank { TelegriveConstants.ROOT_FOLDER_ID })
        }
    }

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showUploadMenu by remember { mutableStateOf(false) }
    var fileForOptions by remember { mutableStateOf<CloudFileEntity?>(null) }
    var fileToRename by remember { mutableStateOf<CloudFileEntity?>(null) }
    var folderPickerMode by remember { mutableStateOf<String?>(null) } // "MOVE" or "COPY"

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) onUploadUris(uris) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris -> if (uris.isNotEmpty()) onUploadUris(uris) }

    val visibleFolders = remember(folders, currentFolderId, searchQuery) {
        folders.filter { !it.isPrivateSpace && it.parentId == currentFolderId }
            .filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
    }

    val visibleFiles = remember(files, currentFolderId, searchQuery, selectedCategory, sortOption) {
        val base = if (searchQuery.isNotBlank() || selectedCategory != null) {
            files
        } else {
            files.filter { it.folderId == currentFolderId }
        }
        val filtered = base.filter { f ->
            (searchQuery.isBlank() || f.name.contains(searchQuery, ignoreCase = true)) &&
                (selectedCategory == null || f.category == selectedCategory.name)
        }
        val comparator = when (sortOption.field) {
            SortField.NAME -> compareBy<CloudFileEntity> { it.name.lowercase() }
            SortField.SIZE -> compareBy { it.sizeBytes }
            SortField.CREATED_AT -> compareBy { it.createdAtMs }
            SortField.MODIFIED_AT -> compareBy { it.modifiedAtMs }
            SortField.TYPE -> compareBy { it.category }
        }
        if (sortOption.direction == SortDirection.ASC) {
            filtered.sortedWith(comparator)
        } else {
            filtered.sortedWith(comparator.reversed())
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        floatingActionButton = {
            Box {
                FloatingActionButton(
                    onClick = { showUploadMenu = true },
                    modifier = Modifier.testTag("files_add_fab")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Upload or New Folder")
                }
                DropdownMenu(
                    expanded = showUploadMenu,
                    onDismissRequest = { showUploadMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Upload Files") },
                        leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        onClick = {
                            showUploadMenu = false
                            docPicker.launch(arrayOf("*/*"))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Upload Photos / Videos") },
                        leadingIcon = { Icon(Icons.Filled.GridView, contentDescription = null) },
                        onClick = {
                            showUploadMenu = false
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Create Folder") },
                        leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) },
                        onClick = {
                            showUploadMenu = false
                            showNewFolderDialog = true
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            // Folder Header or Multi-Select Batch Bar
            if (selectedFileIds.isNotEmpty()) {
                GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onClearSelection) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear selection")
                            }
                            Text("${selectedFileIds.size} selected", style = MaterialTheme.typography.titleMedium)
                        }
                        Row {
                            IconButton(onClick = { folderPickerMode = "MOVE" }) {
                                Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = "Move selected")
                            }
                            IconButton(onClick = { folderPickerMode = "COPY" }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy selected")
                            }
                            IconButton(onClick = { onTrashFiles(selectedFileIds.toList()) }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Move to Trash")
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isInSubfolder) {
                        IconButton(onClick = {
                            onOpenFolder(currentFolder!!.parentId.ifBlank { TelegriveConstants.ROOT_FOLDER_ID })
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Parent folder")
                        }
                    }
                    Text(
                        text = currentFolder?.name ?: "My Cloud Drive",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort files")
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            SortField.entries.forEach { field ->
                                DropdownMenuItem(
                                    text = { Text(field.name.replace('_', ' ')) },
                                    onClick = {
                                        onSortChange(field)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = onToggleLayoutMode) {
                        Icon(
                            imageVector = if (layoutMode == ViewLayoutMode.LIST) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList,
                            contentDescription = "Toggle Grid or List"
                        )
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search files & folders…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("files_search_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { onCategoryChange(null) },
                    label = { Text("All") }
                )
                FileCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { onCategoryChange(if (selectedCategory == cat) null else cat) },
                        label = { Text(cat.label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (visibleFolders.isEmpty() && visibleFiles.isEmpty()) {
                EmptyCloudState(
                    title = "No files here yet",
                    subtitle = "Tap + to upload files, pick photos, or create nested folders."
                )
            } else if (layoutMode == ViewLayoutMode.GRID) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 84.dp)
                ) {
                    items(visibleFolders, key = { it.id }) { folder ->
                        FolderRowCard(folder = folder, onClick = { onOpenFolder(folder.id) })
                    }
                    items(visibleFiles, key = { it.id }) { file ->
                        val selected = selectedFileIds.contains(file.id)
                        GlassCard(
                            highlighted = selected,
                            onClick = {
                                if (selectedFileIds.isNotEmpty()) onToggleSelection(file.id) else onOpenFile(file)
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = categoryIcon(file.category),
                                    contentDescription = file.name,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                IconButton(onClick = { fileForOptions = file }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = Formatters.formatBytes(file.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 84.dp)
                ) {
                    items(visibleFolders, key = { it.id }) { folder ->
                        FolderRowCard(folder = folder, onClick = { onOpenFolder(folder.id) })
                    }
                    items(visibleFiles, key = { it.id }) { file ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CloudFileRow(
                                file = file,
                                isSelected = selectedFileIds.contains(file.id),
                                selectionMode = selectedFileIds.isNotEmpty(),
                                onClick = { onOpenFile(file) },
                                onToggleSelect = { onToggleSelection(file.id) },
                                onToggleFavorite = { onToggleFavorite(file.id) },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { fileForOptions = file }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "File options")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("New Folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.testTag("new_folder_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCreateFolder(folderName)
                        showNewFolderDialog = false
                    },
                    enabled = folderName.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    fileForOptions?.let { target ->
        AlertDialog(
            onDismissRequest = { fileForOptions = null },
            title = { Text(target.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        fileForOptions = null
                        onOpenFile(target)
                    }) {
                        Icon(Icons.Filled.Info, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Open & Details")
                    }
                    TextButton(onClick = {
                        fileForOptions = null
                        onDownloadOffline(target)
                    }) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Download Offline")
                    }
                    TextButton(onClick = {
                        fileToRename = target
                        fileForOptions = null
                    }) {
                        Icon(Icons.Filled.Edit, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Rename")
                    }
                    TextButton(onClick = {
                        onToggleSelection(target.id)
                        folderPickerMode = "MOVE"
                        fileForOptions = null
                    }) {
                        Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Move to Folder")
                    }
                    TextButton(onClick = {
                        onToggleSelection(target.id)
                        folderPickerMode = "COPY"
                        fileForOptions = null
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Duplicate / Copy")
                    }
                    TextButton(onClick = {
                        onToggleFavorite(target.id)
                        fileForOptions = null
                    }) {
                        Icon(Icons.Filled.Star, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (target.isFavorite) "Remove Favorite" else "Add to Favorites")
                    }
                    TextButton(onClick = {
                        onTrashFiles(listOf(target.id))
                        fileForOptions = null
                    }) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Move to Trash")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { fileForOptions = null }) { Text("Close") }
            }
        )
    }

    fileToRename?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { fileToRename = null },
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameFile(target.id, newName)
                        fileToRename = null
                    },
                    enabled = newName.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { fileToRename = null }) { Text("Cancel") }
            }
        )
    }

    folderPickerMode?.let { mode ->
        AlertDialog(
            onDismissRequest = { folderPickerMode = null },
            title = { Text(if (mode == "MOVE") "Move to Folder" else "Copy to Folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    folders.filter { !it.isPrivateSpace }.forEach { folder ->
                        OutlinedButton(
                            onClick = {
                                if (mode == "MOVE") onMoveSelected(folder.id) else onCopySelected(folder.id)
                                folderPickerMode = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(folder.name)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { folderPickerMode = null }) { Text("Cancel") }
            }
        )
    }
}
