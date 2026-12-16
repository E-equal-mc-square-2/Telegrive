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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.runtime.getValue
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
import com.example.ui.components.categoryIcon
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
    modifier: Modifier = Modifier
) {
    val currentFolder = folders.firstOrNull { it.id == currentFolderId }
    val isInSubfolder = currentFolderId != TelegriveConstants.ROOT_FOLDER_ID && currentFolder != null

    if (isInSubfolder && currentFolder != null) {
        BackHandler {
            onOpenFolder(currentFolder.parentId.ifBlank { TelegriveConstants.ROOT_FOLDER_ID })
        }
    }

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showUploadMenu by remember { mutableStateOf(false) }
    var fileForOptions by remember { mutableStateOf<CloudFileEntity?>(null) }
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
                    if (isInSubfolder && currentFolder != null) {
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
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 92.dp)
                ) {
                    items(visibleFolders, key = { it.id }) { folder ->
                        FolderRowCard(folder = folder, onClick = { onOpenFolder(folder.id) })
                    }
                    items(visibleFiles, key = { it.id }) { file ->
                        val selected = selectedFileIds.contains(file.id)
                        GlassCard(
                            highlighted = selected,
                            shape = RoundedCornerShape(20.dp),
                            onClick = {
                                if (selectedFileIds.isNotEmpty()) onToggleSelection(file.id) else onOpenFile(file)
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = categoryIcon(file.category),
                                        contentDescription = file.name,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { fileForOptions = file },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "More options")
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = Formatters.formatBytes(file.sizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 92.dp)
                ) {
                    if (visibleFolders.isNotEmpty()) {
                        item {
                            LiquidSectionHeader(title = "Folders")
                            Spacer(Modifier.height(6.dp))
                            LiquidSectionContainer {
                                visibleFolders.forEachIndexed { index, folder ->
                                    FolderRowItem(
                                        folder = folder,
                                        onClick = { onOpenFolder(folder.id) }
                                    )
                                    if (index < visibleFolders.lastIndex) {
                                        LiquidDivider(insetStart = 72.dp)
                                    }
                                }
                            }
                        }
                    }
                    if (visibleFiles.isNotEmpty()) {
                        item {
                            if (visibleFolders.isNotEmpty()) {
                                LiquidSectionHeader(title = "Files")
                                Spacer(Modifier.height(6.dp))
                            }
                            LiquidSectionContainer {
                                visibleFiles.forEachIndexed { index, file ->
                                    CloudFileRowItem(
                                        file = file,
                                        isSelected = selectedFileIds.contains(file.id),
                                        selectionMode = selectedFileIds.isNotEmpty(),
                                        onClick = { onOpenFile(file) },
                                        onToggleSelect = { onToggleSelection(file.id) },
                                        onToggleFavorite = { onToggleFavorite(file.id) },
                                        trailingAction = {
                                            IconButton(
                                                onClick = { fileForOptions = file },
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
                                    if (index < visibleFiles.lastIndex) {
                                        LiquidDivider(insetStart = 74.dp)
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

    fileForOptions?.let { target ->
        LiquidGlassDialog(
            onDismissRequest = { fileForOptions = null },
            title = {
                Text(
                    text = target.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            confirmButton = {
                LiquidSecondaryButton(onClick = { fileForOptions = null }) { Text("Close") }
            }
        ) {
            LiquidSectionContainer {
                DialogActionRow(Icons.Rounded.Info, "Open & Details") {
                    fileForOptions = null
                    onOpenFile(target)
                }
                LiquidDivider(insetStart = 48.dp)
                DialogActionRow(Icons.Rounded.Download, "Download Offline") {
                    fileForOptions = null
                    onDownloadOffline(target)
                }
                LiquidDivider(insetStart = 48.dp)
                DialogActionRow(Icons.Rounded.Edit, "Rename") {
                    fileToRename = target
                    fileForOptions = null
                }
                LiquidDivider(insetStart = 48.dp)
                DialogActionRow(Icons.AutoMirrored.Rounded.DriveFileMove, "Move to Folder") {
                    onToggleSelection(target.id)
                    folderPickerMode = "MOVE"
                    fileForOptions = null
                }
                LiquidDivider(insetStart = 48.dp)
                DialogActionRow(Icons.Rounded.ContentCopy, "Duplicate / Copy") {
                    onToggleSelection(target.id)
                    folderPickerMode = "COPY"
                    fileForOptions = null
                }
                LiquidDivider(insetStart = 48.dp)
                DialogActionRow(
                    Icons.Rounded.Star,
                    if (target.isFavorite) "Remove Favorite" else "Add to Favorites"
                ) {
                    onToggleFavorite(target.id)
                    fileForOptions = null
                }
                LiquidDivider(insetStart = 48.dp)
                DialogActionRow(
                    Icons.Rounded.DeleteOutline,
                    "Move to Trash",
                    tint = StatusCoral
                ) {
                    onTrashFiles(listOf(target.id))
                    fileForOptions = null
                }
            }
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

@Composable
private fun DialogActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (tint == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.primary else tint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = tint
        )
    }
}
