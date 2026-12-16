package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.local.CloudFileEntity
import com.example.domain.model.FileCategory
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.isDarkGlassTheme
import com.example.ui.theme.AlabasterLavender
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.VoidSurface
import com.example.ui.util.Formatters
import kotlinx.coroutines.delay
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    file: CloudFileEntity,
    localFile: File?,
    isLoading: Boolean,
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
                            text = file.name,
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
            if (isLoading || localFile == null) {
                GlassCard(shape = RoundedCornerShape(22.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = if (file.isEncryptedClientSide) "Downloading & decrypting…" else "Loading from cloud…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            } else {
                val ext = file.name.substringAfterLast('.', "").lowercase()
                when {
                    file.category == FileCategory.IMAGE.name -> ZoomableImageViewer(localFile)
                    file.category == FileCategory.VIDEO.name -> ExoVideoViewer(localFile)
                    file.category == FileCategory.AUDIO.name -> ExoAudioPlayer(file.name, localFile)
                    ext == "pdf" || file.mimeType.equals("application/pdf", ignoreCase = true) -> PdfPageViewer(localFile)
                    file.mimeType.startsWith("text/") || ext in setOf("txt", "md", "json", "csv", "log") -> TextDocumentViewer(localFile)
                    else -> {
                        GlassCard(shape = RoundedCornerShape(24.dp), modifier = Modifier.padding(24.dp)) {
                            Text(
                                text = "Preview not built-in for .${ext.ifBlank { "bin" }}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Use Open With External App or Share to view this file in a dedicated viewer.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(14.dp))
                            LiquidSecondaryButton(onClick = { onOpenExternal(localFile, file.mimeType) }) {
                                Text("Open With External App")
                            }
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
                DetailRow("Name", file.name)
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
private fun ZoomableImageViewer(file: File) {
    val bitmap = remember(file.absolutePath) {
        BitmapFactory.decodeFile(file.absolutePath)
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    if (bitmap == null) {
        Text("Could not decode image.", color = StatusCoral)
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = nextScale
                    offset = if (nextScale == 1f) Offset.Zero else offset + pan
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
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )
    }
}

@Composable
private fun ExoVideoViewer(file: File) {
    val context = LocalContext.current
    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun ExoAudioPlayer(title: String, file: File) {
    val context = LocalContext.current
    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
        }
    }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it > 0L } ?: 1L
            delay(300)
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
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
                    .size(72.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .border(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AudioFile,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(38.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(16.dp))
            Slider(
                value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                onValueChange = { frac ->
                    player.seekTo((frac * durationMs).toLong())
                }
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${positionMs / 1000}s", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${durationMs / 1000}s", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            FilledIconButton(
                onClick = { if (player.isPlaying) player.pause() else player.play() },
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
private fun PdfPageViewer(file: File) {
    var pageIndex by remember { mutableIntStateOf(0) }
    var pageCount by remember { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }

    DisposableEffect(file.absolutePath, pageIndex) {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            pageCount = renderer.pageCount
            if (pageCount > 0) {
                val safeIndex = pageIndex.coerceIn(0, pageCount - 1)
                renderer.openPage(safeIndex).use { page ->
                    val bmp = Bitmap.createBitmap(
                        (page.width * 2).coerceAtMost(2000),
                        (page.height * 2).coerceAtMost(2800),
                        Bitmap.Config.ARGB_8888
                    )
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageBitmap = bmp
                }
            }
        } catch (_: Throwable) {
            pageBitmap = null
        }
        onDispose {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            pageBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "PDF Page ${pageIndex + 1}",
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Fit
                )
            } ?: Text("Unable to render PDF document.", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val textContent = remember(file.absolutePath) {
        runCatching { file.readText().take(200_000) }.getOrElse { "Unable to read text file." }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                text = textContent,
                style = MonoCodeStyle,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
