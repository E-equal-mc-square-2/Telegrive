package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.local.CloudFileEntity
import com.example.data.preview.ArchiveEntryPreview
import com.example.data.preview.MediaPreviewManager
import com.example.domain.model.FileCategory
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.categoryIcon
import com.example.ui.components.formatDurationShort
import com.example.ui.components.isDarkGlassTheme
import com.example.ui.theme.AlabasterLavender
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.VoidSurface
import com.example.ui.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    file: CloudFileEntity,
    localFile: File?,
    isLoading: Boolean,
    errorMessage: String? = null,
    onRetry: () -> Unit = {},
    onClose: () -> Unit,
    onShare: (File, String) -> Unit,
    onOpenExternal: (File, String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onClose() }

    var showInfoSheet by remember { mutableStateOf(false) }
    val dark = isDarkGlassTheme()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (dark) VoidSurface.copy(alpha = 0.78f) else AlabasterLavender.copy(alpha = 0.88f),
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Text(
                            text = file.displayName(),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("viewer_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (localFile != null) {
                            IconButton(
                                onClick = { onShare(localFile, file.mimeType) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = "Share")
                            }
                            IconButton(
                                onClick = { onOpenExternal(localFile, file.mimeType) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open with external app")
                            }
                        }
                        IconButton(
                            onClick = { showInfoSheet = true },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Rounded.Info, contentDescription = "File details")
                        }
                    }
                )
                HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> {
                    GlassCard(shape = RoundedCornerShape(22.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp)
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = if (file.isEncryptedClientSide) "Downloading & decrypting…" else "Loading preview…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                errorMessage != null || localFile == null -> {
                    GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.padding(24.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Preview failed",
                                tint = StatusCoral,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "Preview unavailable",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = errorMessage ?: "Could not load file from cloud cache.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                LiquidSecondaryButton(onClick = onClose) {
                                    Text("Close")
                                }
                                LiquidPrimaryButton(
                                    onClick = onRetry,
                                    modifier = Modifier.testTag("viewer_retry_button")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }

                else -> {
                    val displayName = file.displayName()
                    val ext = displayName.substringAfterLast('.', "").lowercase()
                    when {
                        file.category == FileCategory.IMAGE.name ||
                            file.mimeType.startsWith("image/", ignoreCase = true) -> {
                            ZoomableImageViewer(
                                file = localFile,
                                onOpenExternal = { onOpenExternal(localFile, file.mimeType) }
                            )
                        }
                        file.category == FileCategory.VIDEO.name ||
                            file.mimeType.startsWith("video/", ignoreCase = true) -> {
                            ExoVideoViewer(
                                file = localFile,
                                onOpenExternal = { onOpenExternal(localFile, file.mimeType) }
                            )
                        }
                        file.category == FileCategory.AUDIO.name ||
                            file.mimeType.startsWith("audio/", ignoreCase = true) -> {
                            ExoAudioPlayer(displayName, localFile)
                        }
                        ext == "pdf" || file.mimeType.equals("application/pdf", ignoreCase = true) -> {
                            PdfPageViewer(
                                file = localFile,
                                onOpenExternal = { onOpenExternal(localFile, file.mimeType) }
                            )
                        }
                        MediaPreviewManager.isTextPreviewable(displayName, file.mimeType) -> {
                            TextDocumentViewer(localFile)
                        }
                        MediaPreviewManager.isArchivePreviewable(displayName, file.mimeType) -> {
                            ArchivePreviewViewer(
                                file = localFile,
                                fileMeta = file,
                                onOpenExternal = { onOpenExternal(localFile, file.mimeType) },
                                onShare = { onShare(localFile, file.mimeType) }
                            )
                        }
                        else -> {
                            GenericBinaryPreview(
                                file = localFile,
                                fileMeta = file,
                                onOpenExternal = { onOpenExternal(localFile, file.mimeType) },
                                onShare = { onShare(localFile, file.mimeType) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showInfoSheet) {
        LiquidGlassDialog(
            onDismissRequest = { showInfoSheet = false },
            title = { Text("File Details", style = MaterialTheme.typography.titleLarge) },
            confirmButton = {
                LiquidPrimaryButton(onClick = { showInfoSheet = false }) { Text("Close") }
            }
        ) {
            LiquidSectionContainer {
                DetailRow("Name", file.displayName())
                LiquidDivider()
                DetailRow("Storage ID", file.id, isMono = true)
                LiquidDivider()
                DetailRow("Type", file.mimeType)
                LiquidDivider()
                DetailRow("Size", Formatters.formatBytes(file.sizeBytes))
                LiquidDivider()
                DetailRow("Created", Formatters.formatDateTime(file.createdAtMs))
                LiquidDivider()
                DetailRow("Modified", Formatters.formatDateTime(file.modifiedAtMs))
                LiquidDivider()
                DetailRow("Album", file.albumName ?: "—")
                LiquidDivider()
                DetailRow("Offline", if (file.isDownloadedOffline) "Downloaded locally" else "Cloud-indexed only")
                LiquidDivider()
                DetailRow("Encryption", if (file.isEncryptedClientSide) "AES-256-GCM Client-Side" else "Telegram MTProto Cloud")
                LiquidDivider()
                DetailRow("Cloud Msg ID", file.telegramMessageId?.toString() ?: "Pending sync", isMono = true)
                LiquidDivider()
                DetailRow("SHA-256", file.sha256Hash?.take(16)?.plus("…") ?: "—", isMono = true)
            }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    isMono: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = if (isMono) MonoCodeStyle else MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ZoomableImageViewer(
    file: File,
    onOpenExternal: () -> Unit
) {
    val decodeResult by produceState<Pair<Boolean, Bitmap?>>(
        initialValue = false to null,
        file.absolutePath
    ) {
        val bmp = withContext(Dispatchers.IO) {
            MediaPreviewManager.decodeSampledOrientedBitmap(file, maxDimensionPx = 2400)
        }
        value = true to bmp
    }

    val decodedFinished = decodeResult.first
    val bitmap = decodeResult.second
    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }

    if (!decodedFinished) {
        CircularProgressIndicator(strokeWidth = 2.5.dp)
        return
    }

    if (bitmap == null) {
        GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.padding(24.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Could not decode image preview.", color = StatusCoral, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                LiquidSecondaryButton(onClick = onOpenExternal) {
                    Text("Open With External App")
                }
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(file.absolutePath) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(file.absolutePath) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = nextScale
                    offset = if (nextScale <= 1.01f) Offset.Zero else offset + pan
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = file.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .testTag("viewer_image_content")
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black.copy(alpha = 0.58f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (scale > 1.05f) {
                    String.format(Locale.US, "%.1fx • Double-tap to reset", scale)
                } else {
                    "${bitmap.width}×${bitmap.height} • Pinch or double-tap to zoom"
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.88f)
            )
        }
    }
}

@Composable
private fun ExoVideoViewer(
    file: File,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    var playbackError by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var isBuffering by remember(file.absolutePath) { mutableStateOf(true) }

    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = error.localizedMessage ?: "Unsupported video codec"
                isBuffering = false
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    if (playbackError != null) {
        GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.padding(24.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Video codec not supported inline", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = playbackError ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                LiquidPrimaryButton(onClick = onOpenExternal) {
                    Text("Open With External Video Player")
                }
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("viewer_video_player")
        )
        if (isBuffering) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
        }
    }
}

@Composable
private fun ExoAudioPlayer(title: String, file: File) {
    val context = LocalContext.current
    val albumArt by produceState<Bitmap?>(initialValue = null, file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            MediaPreviewManager.extractAudioAlbumArtBitmap(file, 480)
        }
    }

    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
        }
    }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }
    var playbackError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it > 0L } ?: 1L
            delay(300)
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                playbackError = error.localizedMessage ?: "Unable to play this audio file."
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    GlassCard(
        highlighted = true,
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier
            .padding(24.dp)
            .fillMaxWidth()
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .border(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                val art = albumArt
                if (art != null) {
                    Image(
                        bitmap = art.asImageBitmap(),
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = title,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(52.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            playbackError?.let { err ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusCoral
                )
            }
            Spacer(Modifier.height(16.dp))
            Slider(
                value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                onValueChange = { frac ->
                    player.seekTo((frac * durationMs).toLong())
                }
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDurationShort(positionMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDurationShort(durationMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            FilledIconButton(
                onClick = {
                    playbackError = null
                    if (player.isPlaying) player.pause() else player.play()
                },
                shape = CircleShape,
                modifier = Modifier.size(56.dp)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play"
                )
            }
        }
    }
}

@Composable
private fun PdfPageViewer(
    file: File,
    onOpenExternal: () -> Unit
) {
    var pageIndex by remember(file.absolutePath) { mutableIntStateOf(0) }
    var scale by remember(file.absolutePath, pageIndex) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath, pageIndex) { mutableStateOf(Offset.Zero) }

    val renderState by produceState<Triple<Boolean, Int, Bitmap?>>(
        initialValue = Triple(false, 0, null),
        file.absolutePath,
        pageIndex
    ) {
        value = withContext(Dispatchers.IO) {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val count = renderer.pageCount
                if (count > 0) {
                    val safeIndex = pageIndex.coerceIn(0, count - 1)
                    val bmp = renderer.openPage(safeIndex).use { page ->
                        val bitmap = Bitmap.createBitmap(
                            (page.width * 2).coerceAtMost(2000),
                            (page.height * 2).coerceAtMost(2800),
                            Bitmap.Config.ARGB_8888
                        )
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    }
                    Triple(true, count, bmp)
                } else {
                    Triple(true, 0, null)
                }
            } catch (_: Throwable) {
                Triple(true, 0, null)
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
        }
    }

    val done = renderState.first
    val pageCount = renderState.second
    val pageBitmap = renderState.third

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(14.dp)
                .pointerInput(file.absolutePath, pageIndex) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale <= 1.01f) Offset.Zero else offset + pan
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                !done -> CircularProgressIndicator(strokeWidth = 2.5.dp)
                pageBitmap != null -> {
                    Image(
                        bitmap = pageBitmap.asImageBitmap(),
                        contentDescription = "PDF Page ${pageIndex + 1}",
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            ),
                        contentScale = ContentScale.Fit
                    )
                }
                else -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Unable to render PDF document.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        LiquidSecondaryButton(onClick = onOpenExternal) {
                            Text("Open With External PDF Reader")
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidSecondaryButton(
                onClick = { if (pageIndex > 0) pageIndex-- },
                enabled = pageIndex > 0
            ) {
                Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = null)
                Text("Prev")
            }
            Text(
                text = "Page ${pageIndex + 1} / ${pageCount.coerceAtLeast(1)}",
                style = MaterialTheme.typography.labelLarge
            )
            LiquidSecondaryButton(
                onClick = { if (pageIndex < pageCount - 1) pageIndex++ },
                enabled = pageIndex < pageCount - 1
            ) {
                Text("Next")
                Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = null)
            }
        }
    }
}

@Composable
private fun TextDocumentViewer(file: File) {
    val textContent by produceState<String?>(initialValue = null, file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching { file.readText().take(200_000) }.getOrElse { "Unable to read text file." }
        }
    }
    if (textContent == null) {
        CircularProgressIndicator(strokeWidth = 2.5.dp)
        return
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                text = textContent!!,
                style = MonoCodeStyle,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("viewer_text_content")
            )
        }
    }
}

@Composable
private fun ArchivePreviewViewer(
    file: File,
    fileMeta: CloudFileEntity,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit
) {
    val entries by produceState<List<ArchiveEntryPreview>?>(initialValue = null, file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            MediaPreviewManager.readArchiveEntries(file)
        }
    }

    if (entries == null) {
        CircularProgressIndicator(strokeWidth = 2.5.dp)
        return
    }

    val list = entries!!
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("viewer_archive_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard(highlighted = true, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Archive,
                        contentDescription = null,
                        tint = StatusEmerald,
                        modifier = Modifier.size(32.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(fileMeta.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "${list.size} entries shown • ${Formatters.formatBytes(fileMeta.sizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidSecondaryButton(onClick = onShare, modifier = Modifier.weight(1f)) { Text("Share") }
                    LiquidPrimaryButton(onClick = onOpenExternal, modifier = Modifier.weight(1f)) { Text("Open External") }
                }
            }
        }

        if (list.isEmpty()) {
            item {
                GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Archive structure could not be listed (encrypted or compressed format).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            item {
                LiquidSectionContainer {
                    list.forEachIndexed { idx, entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile,
                                contentDescription = null,
                                tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (!entry.isDirectory && entry.uncompressedSize > 0L) {
                                Text(
                                    text = Formatters.formatBytes(entry.uncompressedSize),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (idx < list.lastIndex) {
                            LiquidDivider(insetStart = 42.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GenericBinaryPreview(
    file: File,
    fileMeta: CloudFileEntity,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit
) {
    val ext = fileMeta.name.substringAfterLast('.', "").uppercase(Locale.US).ifBlank { "BIN" }
    val hexPreview by produceState(initialValue = "", file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            MediaPreviewManager.readBinaryHexPreview(file)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GlassCard(highlighted = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon(fileMeta.category),
                        contentDescription = fileMeta.name,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    LiquidPillBadge(text = ".$ext File", color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = fileMeta.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${fileMeta.mimeType} • ${Formatters.formatBytes(fileMeta.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidSecondaryButton(onClick = onShare, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share")
                }
                LiquidPrimaryButton(onClick = onOpenExternal, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open External")
                }
            }
        }

        if (hexPreview.isNotBlank()) {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Header Preview (First Bytes)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = hexPreview,
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("viewer_binary_hex_preview")
                )
            }
        }
    }
}
