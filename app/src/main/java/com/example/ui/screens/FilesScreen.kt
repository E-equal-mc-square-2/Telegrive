package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.ui.components.CloudFilePreviewThumbnail
import com.example.ui.components.CloudFileRowItem
import com.example.ui.components.EmptyCloudState
import com.example.ui.components.FolderRowCard
import com.example.ui.components.FolderRowItem
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSearchBar
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidTextField
import com.example.ui.components.LocalPausePreviewRequests
import com.example.ui.components.isDarkGlassTheme
import com.example.ui.theme.StatusCoral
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
    onRequestPreview: (CloudFileEntity) -> Unit = {},
    onOpenFileActions: (CloudFileEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val currentFolder = folders.firstOrNull { it.id == currentFolderId }

    if (currentFolder != null && currentFolderId != TelegriveConstants.ROOT_FOLDER_ID) {
        BackHandler {
            onOpenFolder(currentFolder.parentId.ifBlank { TelegriveConstants.ROOT_FOLDER_ID })
        }
    }

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showUploadMenu by remember { mutableStateOf(false) }
    var fileToRename by remember { mutableStateOf<CloudFileEntity?>(null) }
    var folderPickerMode by remember { mutableStateOf<String?>(null) }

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

    var pageLimit by remember(currentFolderId, searchQuery, selectedCategory, sortOption) {
        mutableIntStateOf(120)
    }
    val visibleFiles = remember(files, currentFolderId, searchQuery, selectedCategory, sortOption) {
        val base = if (searchQuery.isNotBlank() || selectedCategory != null) {
            files
        } else {
            files.filter { it.folderId == currentFolderId }
        }
        val filtered = base.filter { f ->
            (searchQuery.isBlank() || f.displayName().contains(searchQuery, ignoreCase = true)) &&
                (selectedCategory == null || f.category == selectedCategory.name)
        }
        val comparator = when (sortOption.field) {
            SortField.CAPTURED_AT -> compareBy<CloudFileEntity> { it.sortTimestampMs() }
            SortField.NAME -> compareBy<CloudFileEntity> { it.displayName().lowercase() }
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
    val pagedFiles = remember(visibleFiles, pageLimit) {
        if (visibleFiles.size > pageLimit) visibleFiles.take(pageLimit) else visibleFiles
    }
    val hasMoreFiles = visibleFiles.size > pagedFiles.size
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val pauseListPreviews by remember { derivedStateOf { listState.isScrollInProgress } }
    val pauseGridPreviews by remember { derivedStateOf { gridState.isScrollInProgress } }

    val dark = isDarkGlassTheme()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        floatingActionButton = {
            Box {
                FloatingActionButton(
                    onClick = { showUploadMenu = true },
                    shape = RoundedCornerShape(18.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
                    modifier = Modifier.testTag("files_add_fab")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Upload or New Folder")
                }
                DropdownMenu(
                    expanded = showUploadMenu,
                    onDismissRequest = { showUploadMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Upload Files") },
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        onClick = {
                            showUploadMenu = false
                            docPicker.launch(arrayOf("*/*"))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Upload Photos / Videos") },
                        leadingIcon = { Icon(Icons.Rounded.GridView, contentDescription = null) },
                        onClick = {
                            showUploadMenu = false
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Create Folder") },
                        leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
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
            Spacer(Modifier.height(8.dp))

            if (selectedFileIds.isNotEmpty()) {
                GlassCard(
                    highlighted = true,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onClearSelection,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear selection")
                            }
                            Text("${selectedFileIds.size} selected", style = MaterialTheme.typography.titleMedium)
                        }
                        Row {
                            IconButton(
                                onClick = { folderPickerMode = "MOVE" },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "Move selected")
                            }
                            IconButton(
                                onClick = { folderPickerMode = "COPY" },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy selected")
                            }
                            IconButton(
                                onClick = { onTrashFiles(selectedFileIds.toList()) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Move to Trash",
                                    tint = StatusCoral
                                )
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
                    if (currentFolder != null && currentFolderId != TelegriveConstants.ROOT_FOLDER_ID) {
                        IconButton(
                            onClick = {
                                onOpenFolder(currentFolder.parentId.ifBlank { TelegriveConstants.ROOT_FOLDER_ID })
                            },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Parent folder")
                        }
                    }
                    Text(
                        text = currentFolder?.name ?: "My Cloud Drive",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box {
                        IconButton(
                            onClick = { showSortMenu = true },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort files")
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            SortField.entries.forEach { field ->
                                val label = when (field) {
                                    SortField.CAPTURED_AT -> "Newest (Capture Date)"
                                    SortField.CREATED_AT -> "Date Added"
                                    SortField.MODIFIED_AT -> "Date Modified"
                                    SortField.NAME -> "Name A–Z"
                                    SortField.SIZE -> "Size"
                                    SortField.TYPE -> "Type"
                                }
                                val isSelected = sortOption.field == field
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (isSelected) {
                                                "$label (${if (sortOption.direction == SortDirection.DESC) "↓" else "↑"})"
                                            } else {
                                                label
                                            }
                                        )
                                    },
                                    onClick = {
                                        onSortChange(field)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onToggleLayoutMode,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (layoutMode == ViewLayoutMode.LIST) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                            contentDescription = "Toggle Grid or List"
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            LiquidSearchBar(
                query = searchQuery,
                onQueryChange = onSearchChange,
                inputTestTag = "files_search_input",
                placeholder = "Search files & folders…",
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LiquidCategoryPill(
                    label = "All",
                    selected = selectedCategory == null,
                    dark = dark,
                    onClick = { onCategoryChange(null) }
                )
                FileCategory.entries.forEach { cat ->
                    LiquidCategoryPill(
                        label = cat.label,
                        selected = selectedCategory == cat,
                        dark = dark,
                        onClick = { onCategoryChange(if (selectedCategory == cat) null else cat) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (visibleFolders.isEmpty() && visibleFiles.isEmpty()) {
                EmptyCloudState(
                    title = "No files here yet",
                    subtitle = "Tap + to upload files, pick photos, or create nested folders."
                )
            } else if (layoutMode == ViewLayoutMode.GRID) {
                CompositionLocalProvider(LocalPausePreviewRequests provides pauseGridPreviews) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 136.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 92.dp)
                    ) {
                        items(visibleFolders, key = { it.id }, contentType = { "folder" }) { folder ->
                            FolderRowCard(folder = folder, onClick = { onOpenFolder(folder.id) })
                        }
                        items(pagedFiles, key = { it.id }, contentType = { "file" }) { file ->
                            val selected = selectedFileIds.contains(file.id)
                            GlassCard(
                                highlighted = selected,
                                shape = RoundedCornerShape(18.dp),
                                contentPadding = PaddingValues(8.dp),
                                onClick = {
                                    if (selectedFileIds.isNotEmpty()) onToggleSelection(file.id) else onOpenFile(file)
                                }
                            ) {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    CloudFilePreviewThumbnail(
                                        file = file,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(114.dp),
                                        shape = RoundedCornerShape(13.dp),
                                        compact = false,
                                        onRequestPreview = onRequestPreview
                                    )
                                    IconButton(
                                        onClick = { onOpenFileActions(file) },
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = "More options",
                                            tint = Color.White
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = file.displayName(),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = Formatters.formatBytes(file.sizeBytes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (hasMoreFiles) {
                            item(key = "load_more_grid") {
                                LiquidSecondaryButton(
                                    onClick = { pageLimit += 120 },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Show more (${visibleFiles.size - pagedFiles.size})")
                                }
                            }
                        }
                    }
                }
            } else {
                CompositionLocalProvider(LocalPausePreviewRequests provides pauseListPreviews) {
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 92.dp)
                    ) {
                        if (visibleFolders.isNotEmpty()) {
                            item(key = "folders_header", contentType = "header") {
                                LiquidSectionHeader(title = "Folders")
                            }
                            itemsIndexed(
                                items = visibleFolders,
                                key = { _, folder -> "fld_${folder.id}" },
                                contentType = { _, _ -> "folder" }
                            ) { _, folder ->
                                FolderRowCard(
                                    folder = folder,
                                    onClick = { onOpenFolder(folder.id) }
                                )
                            }
                        }
                        if (pagedFiles.isNotEmpty()) {
                            if (visibleFolders.isNotEmpty()) {
                                item(key = "files_header", contentType = "header") {
                                    Spacer(Modifier.height(6.dp))
                                    LiquidSectionHeader(title = "Files (${visibleFiles.size})")
                                }
                            }
                            itemsIndexed(
                                items = pagedFiles,
                                key = { _, file -> file.id },
                                contentType = { _, _ -> "file" }
                            ) { _, file ->
                                val selected = selectedFileIds.contains(file.id)
                                GlassCard(
                                    highlighted = selected,
                                    shape = RoundedCornerShape(16.dp),
                                    contentPadding = PaddingValues(0.dp)
                                ) {
                                    CloudFileRowItem(
                                        file = file,
                                        isSelected = selected,
                                        selectionMode = selectedFileIds.isNotEmpty(),
                                        onClick = { onOpenFile(file) },
                                        onToggleSelect = { onToggleSelection(file.id) },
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
                                }
                            }
                            if (hasMoreFiles) {
                                item(key = "load_more_list", contentType = "footer") {
                                    LiquidSecondaryButton(
                                        onClick = { pageLimit += 120 },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Load more files (${visibleFiles.size - pagedFiles.size} remaining)")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        LiquidGlassDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("New Folder", style = MaterialTheme.typography.titleLarge) },
            dismissButton = {
                LiquidSecondaryButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            },
            confirmButton = {
                LiquidPrimaryButton(
                    onClick = {
                        onCreateFolder(folderName)
                        showNewFolderDialog = false
                    },
                    enabled = folderName.isNotBlank()
                ) { Text("Create") }
            }
        ) {
            LiquidTextField(
                value = folderName,
                onValueChange = { folderName = it },
                inputTestTag = "new_folder_name_input",
                label = "Folder name",
                placeholder = "e.g. Work Archive",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    fileToRename?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        LiquidGlassDialog(
            onDismissRequest = { fileToRename = null },
            title = { Text("Rename File", style = MaterialTheme.typography.titleLarge) },
            dismissButton = {
                LiquidSecondaryButton(onClick = { fileToRename = null }) { Text("Cancel") }
            },
            confirmButton = {
                LiquidPrimaryButton(
                    onClick = {
                        onRenameFile(target.id, newName)
                        fileToRename = null
                    },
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

    folderPickerMode?.let { mode ->
        LiquidGlassDialog(
            onDismissRequest = { folderPickerMode = null },
            title = {
                Text(
                    text = if (mode == "MOVE") "Move to Folder" else "Copy to Folder",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            confirmButton = {
                LiquidSecondaryButton(onClick = { folderPickerMode = null }) { Text("Cancel") }
            }
        ) {
            val destinations = folders.filter { !it.isPrivateSpace }
            LiquidSectionContainer {
                destinations.forEachIndexed { index, folder ->
                    FolderRowItem(
                        folder = folder,
                        onClick = {
                            if (mode == "MOVE") onMoveSelected(folder.id) else onCopySelected(folder.id)
                            folderPickerMode = null
                        }
                    )
                    if (index < destinations.lastIndex) {
                        LiquidDivider(insetStart = 72.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiquidCategoryPill(
    label: String,
    selected: Boolean,
    dark: Boolean,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
            dark -> Color.White.copy(alpha = 0.05f)
            else -> Color.White.copy(alpha = 0.72f)
        },
        animationSpec = tween(160),
        label = "chip_bg"
    )
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(0.8.dp, borderColor, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}
