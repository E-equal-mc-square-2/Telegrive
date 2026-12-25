package com.example.ui.screens

@file:Suppress("UnsafeOptInUsageError")

import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.local.CloudFileEntity
import com.example.domain.model.FileCategory
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.components.LocalPerformanceMode
import com.example.ui.components.isFlatCleanMode
import com.example.ui.components.formatDurationShort
import com.example.ui.theme.StatusCoral
import com.example.ui.util.Formatters
import kotlinx.coroutines.delay
import java.io.File
import java.util.Calendar

enum class MediaFeedFilter(val label: String) {
    ALL("All"),
    VIDEOS("Videos"),
    PHOTOS("Photos"),
    FAVORITES("Favs"),
    ON_THIS_DAY("On Day")
}

@Suppress("UnsafeOptInUsageError")
@OptIn(ExperimentalFoundationApi::class, UnstableApi::class)
@Composable
fun TikTokMediaFeedScreen(
    initialFile: CloudFileEntity,
    allMediaItems: List<CloudFileEntity>,
    onResolveLocalFile: suspend (CloudFileEntity) -> File?,
    onClose: () -> Unit,
    onToggleFavorite: (CloudFileEntity) -> Unit,
    onShareLink: (CloudFileEntity) -> Unit,
    onDownload: (CloudFileEntity) -> Unit,
    onShowDetails: (CloudFileEntity) -> Unit,
    onMoveToTrash: (CloudFileEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onClose() }

    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf(MediaFeedFilter.ALL) }
    var shuffleSeed by remember { mutableIntStateOf(0) }
    var isMuted by remember { mutableStateOf(false) }
    var loopEnabled by remember { mutableStateOf(true) }
    var autoplayNext by remember { mutableStateOf(false) }
    var wifiOnlyStreaming by remember { mutableStateOf(false) }
    var streamQuality by remember { mutableStateOf("Original") }
    var baseSpeed by remember { mutableFloatStateOf(1f) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    val feedItems = remember(allMediaItems, filter, shuffleSeed, initialFile.id) {
        val todayCal = Calendar.getInstance()
        val todayMonth = todayCal.get(Calendar.MONTH)
        val todayDay = todayCal.get(Calendar.DAY_OF_MONTH)
        val filtered = allMediaItems
            .filter { !it.isTrashed && (it.category == FileCategory.VIDEO.name || it.category == FileCategory.IMAGE.name) }
            .filter { item ->
                when (filter) {
                    MediaFeedFilter.ALL -> true
                    MediaFeedFilter.VIDEOS -> item.category == FileCategory.VIDEO.name
                    MediaFeedFilter.PHOTOS -> item.category == FileCategory.IMAGE.name
                    MediaFeedFilter.FAVORITES -> item.isFavorite
                    MediaFeedFilter.ON_THIS_DAY -> {
                        val c = Calendar.getInstance().apply { timeInMillis = item.sortTimestampMs() }
                        c.get(Calendar.MONTH) == todayMonth && c.get(Calendar.DAY_OF_MONTH) == todayDay
                    }
                }
            }
            .sortedByDescending { it.sortTimestampMs() }
        val ordered = if (shuffleSeed != 0 && filtered.size > 1) {
            filtered.shuffled(kotlin.random.Random(shuffleSeed))
        } else {
            filtered
        }
        ordered.ifEmpty { listOf(initialFile) }
    }

    val initialIndex = remember(feedItems, initialFile.id) {
        feedItems.indexOfFirst { it.id == initialFile.id }.coerceAtLeast(0)
    }

    val pagerState = rememberPagerState(
        initialPage = initialIndex,
        pageCount = { feedItems.size }
    )

    // Preload cache for active + adjacent pages only to avoid memory spikes on Redmi-class phones
    val resolvedCache = remember { androidx.compose.runtime.mutableStateMapOf<String, File?>() }
    LaunchedEffect(pagerState.currentPage, feedItems) {
        val active = pagerState.currentPage
        val keepRange = (active - 1).coerceAtLeast(0)..(active + 1).coerceAtMost(feedItems.lastIndex)
        for (idx in keepRange) {
            val item = feedItems[idx]
            if (!resolvedCache.containsKey(item.id)) {
                resolvedCache[item.id] = onResolveLocalFile(item)
            }
        }
        val keepIds = keepRange.map { feedItems[it].id }.toSet()
        resolvedCache.keys.toList().forEach { key ->
            if (key !in keepIds) resolvedCache.remove(key)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0614))
            .testTag("tiktok_media_feed")
    ) {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(pagerState.currentPage) {
                    var dragTotal = 0f
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (pagerState.currentPage == 0 && dragTotal > 180f) {
                                onClose()
                            }
                            dragTotal = 0f
                        },
                        onVerticalDrag = { _, dragAmount ->
                            if (pagerState.currentPage == 0 && dragAmount > 0f) {
                                dragTotal += dragAmount
                            }
                        }
                    )
                }
        ) { page ->
            val item = feedItems[page]
            val isCurrentPage = page == pagerState.currentPage
            val localFile = resolvedCache[item.id]
            val isVideo = item.category == FileCategory.VIDEO.name ||
                item.mimeType.startsWith("video/", ignoreCase = true)

            TikTokFeedPage(
                item = item,
                localFile = localFile,
                isVideo = isVideo,
                isActive = isCurrentPage,
                isMuted = isMuted,
                loopEnabled = loopEnabled,
                baseSpeed = baseSpeed,
                onToggleMute = { isMuted = !isMuted },
                onToggleFavorite = { onToggleFavorite(item) },
                onShareLink = { onShareLink(item) },
                onDownload = { onDownload(item) },
                onShowDetails = { onShowDetails(item) },
                onMoveToTrash = { onMoveToTrash(item) },
                canGoPrev = page > 0,
                canGoNext = page < feedItems.lastIndex,
                onPrevClick = {
                    if (page > 0) {
                        scope.launch { pagerState.animateScrollToPage(page - 1) }
                    }
                },
                onNextClick = {
                    if (page < feedItems.lastIndex) {
                        scope.launch { pagerState.animateScrollToPage(page + 1) }
                    }
                },
                onShuffleClick = {
                    shuffleSeed = if (shuffleSeed == 0) System.currentTimeMillis().toInt() else shuffleSeed + 1
                    scope.launch { pagerState.scrollToPage(0) }
                },
                onVideoEnded = {
                    if (autoplayNext && !loopEnabled && page < feedItems.lastIndex) {
                        scope.launch { pagerState.animateScrollToPage(page + 1) }
                    }
                }
            )
        }

        // Top violet frosted overlay with Back, filter chips (All/Videos/Photos), and Settings gear
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xCC0D071B), Color.Transparent)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("feed_back_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaFeedFilter.entries.forEach { mode ->
                    val selected = filter == mode
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                else Color.White.copy(alpha = 0.14f)
                            )
                            .border(
                                0.8.dp,
                                if (selected) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.2f),
                                CircleShape
                            )
                            .clickable { filter = mode }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("feed_filter_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White
                        )
                    }
                }
            }

            IconButton(
                onClick = { showSettingsDialog = true },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("feed_settings_button")
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = "Player settings", tint = Color.White)
            }
        }
    }

    if (showSettingsDialog) {
        LiquidGlassDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Player Settings", style = MaterialTheme.typography.titleLarge) },
            confirmButton = {
                LiquidPrimaryButton(onClick = { showSettingsDialog = false }) { Text("Done") }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Stream Quality", style = MaterialTheme.typography.labelMedium)
                LiquidSegmentedControl(
                    options = listOf("Original", "Compressed"),
                    selectedOption = streamQuality,
                    labelProvider = { it },
                    onSelect = { streamQuality = it }
                )
                Text("Playback Speed", style = MaterialTheme.typography.labelMedium)
                LiquidSegmentedControl(
                    options = listOf(1f, 1.5f, 2f),
                    selectedOption = baseSpeed,
                    labelProvider = { "${it}x" },
                    onSelect = { baseSpeed = it }
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Loop videos", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = loopEnabled, onCheckedChange = { loopEnabled = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Autoplay next", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = autoplayNext, onCheckedChange = { autoplayNext = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Wi-Fi-only streaming", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = wifiOnlyStreaming, onCheckedChange = { wifiOnlyStreaming = it })
                }
            }
        }
    }
}

@Composable
private fun TikTokFeedPage(
    item: CloudFileEntity,
    localFile: File?,
    isVideo: Boolean,
    isActive: Boolean,
    isMuted: Boolean,
    loopEnabled: Boolean,
    baseSpeed: Float,
    onToggleMute: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShareLink: () -> Unit,
    onDownload: () -> Unit,
    onShowDetails: () -> Unit,
    onMoveToTrash: () -> Unit,
    canGoPrev: Boolean = false,
    canGoNext: Boolean = false,
    onPrevClick: () -> Unit = {},
    onNextClick: () -> Unit = {},
    onShuffleClick: () -> Unit = {},
    onVideoEnded: () -> Unit
) {
    val context = LocalContext.current
    val performanceMode = isFlatCleanMode()
    var fillMode by remember(item.id) { mutableStateOf(true) }
    var imageScale by remember(item.id) { mutableFloatStateOf(1f) }
    var imageOffset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var showHeartAnim by remember(item.id) { mutableStateOf(false) }
    var seekRippleText by remember(item.id) { mutableStateOf<String?>(null) }
    var userPaused by remember(item.id) { mutableStateOf(false) }
    var isLongPressFast by remember(item.id) { mutableStateOf(false) }
    var positionMs by remember(item.id) { mutableLongStateOf(0L) }
    var durationMs by remember(item.id) { mutableLongStateOf(1L) }
    var isBuffering by remember(item.id) { mutableStateOf(false) }
    var pageWidth by remember { mutableIntStateOf(1) }

    val exoPlayer = if (isVideo && localFile != null) {
        remember(localFile.absolutePath) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(localFile)))
                repeatMode = if (loopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                prepare()
            }
        }
    } else null

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED) onVideoEnded()
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, isActive, userPaused, isMuted, loopEnabled, baseSpeed, isLongPressFast) {
        if (exoPlayer == null) return@LaunchedEffect
        exoPlayer.volume = if (isMuted) 0f else 1f
        exoPlayer.repeatMode = if (loopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        exoPlayer.playbackParameters = PlaybackParameters(if (isLongPressFast) 2f else baseSpeed)
        exoPlayer.playWhenReady = isActive && !userPaused
    }

    LaunchedEffect(exoPlayer, isActive) {
        if (exoPlayer == null || !isActive) return@LaunchedEffect
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.takeIf { it > 0L } ?: 1L
            delay(250L)
        }
    }

    LaunchedEffect(showHeartAnim) {
        if (showHeartAnim) {
            delay(700L)
            showHeartAnim = false
        }
    }
    LaunchedEffect(seekRippleText) {
        if (seekRippleText != null) {
            delay(650L)
            seekRippleText = null
        }
    }

    val heartScale by animateFloatAsState(
        targetValue = if (showHeartAnim) 1.35f else 0.7f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "feed_heart_scale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.id, isVideo, exoPlayer) {
                detectTapGestures(
                    onTap = {
                        if (isVideo) {
                            userPaused = !userPaused
                        }
                    },
                    onDoubleTap = { tapOffset ->
                        pageWidth = size.width.coerceAtLeast(1)
                        val relX = tapOffset.x / pageWidth.toFloat()
                        when {
                            isVideo && exoPlayer != null && relX < 0.33f -> {
                                exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                                seekRippleText = "-10s"
                            }
                            isVideo && exoPlayer != null && relX > 0.67f -> {
                                exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(durationMs))
                                seekRippleText = "+10s"
                            }
                            else -> {
                                showHeartAnim = true
                                if (!item.isFavorite) onToggleFavorite()
                            }
                        }
                    },
                    onLongPress = {
                        if (isVideo) isLongPressFast = true
                    },
                    onPress = {
                        tryAwaitRelease()
                        isLongPressFast = false
                    }
                )
            }
            .pointerInput(item.id, isVideo) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (isVideo) {
                        if (zoom > 1.08f) fillMode = true
                        else if (zoom < 0.92f) fillMode = false
                    } else {
                        val next = (imageScale * zoom).coerceIn(1f, 4.5f)
                        imageScale = next
                        imageOffset = if (next <= 1.02f) Offset.Zero else imageOffset + pan
                    }
                }
            }
    ) {
        // Blurred poster/violet atmospheric background fill (no plain black bars)
        val thumbSource = item.thumbnailLocalPath?.let(::File)?.takeIf { it.exists() } ?: localFile
        if (thumbSource != null && !performanceMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AsyncImage(
                model = thumbSource,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(26.dp, BlurredEdgeTreatment.Rectangle)
            )
            Box(Modifier.fillMaxSize().background(Color(0x55120826)))
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF1D1038), Color(0xFF0A0614), Color(0xFF170D2E))
                        )
                    )
            )
        }

        // Main media layer
        if (isVideo && exoPlayer != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        player = exoPlayer
                        resizeMode = if (fillMode) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                update = { view ->
                    view.player = exoPlayer
                    view.resizeMode = if (fillMode) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                modifier = Modifier.fillMaxSize()
            )
        } else if (!isVideo && localFile != null) {
            AsyncImage(
                model = localFile,
                contentDescription = item.displayName(),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = imageScale,
                        scaleY = imageScale,
                        translationX = imageOffset.x,
                        translationY = imageOffset.y
                    )
            )
        } else if (thumbSource != null) {
            AsyncImage(
                model = thumbSource,
                contentDescription = item.displayName(),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isBuffering || localFile == null) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Center play/pause or 2x badge feedback
        AnimatedVisibility(
            visible = isVideo && userPaused,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color(0x88140B29))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Paused", tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }

        if (isLongPressFast) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 60.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text("2x Speed", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
            }
        }

        AnimatedVisibility(
            visible = showHeartAnim,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = Color(0xFFDF9DFF),
                modifier = Modifier
                    .size(96.dp)
                    .scale(heartScale)
            )
        }

        seekRippleText?.let { txt ->
            Box(
                modifier = Modifier
                    .align(if (txt.startsWith("-")) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 32.dp)
                    .clip(CircleShape)
                    .background(Color(0xAA1F123B))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(txt, style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
        }

        // Bottom gradient scrim + caption + scrubber + right frosted action rail
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xCC0A0614))
                    )
                )
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 12.dp, bottom = 14.dp, top = 36.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = item.displayName(),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${Formatters.formatDateTime(item.sortTimestampMs())} • ${Formatters.formatBytes(item.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isVideo && !item.partManifestId.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = com.example.data.parts.PartFileEngine.HONEST_PART_VIDEO_NOTE,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFFD580),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isVideo && exoPlayer != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(formatDurationShort(positionMs), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                            Slider(
                                value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                                onValueChange = { frac ->
                                    exoPlayer.seekTo((frac * durationMs).toLong())
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color(0xFFD2A8FF),
                                    activeTrackColor = Color(0xFFA76BFF),
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                            )
                            Text(formatDurationShort(durationMs), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                        }
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (canGoPrev) {
                        RailGlassButton(
                            icon = Icons.Rounded.KeyboardArrowUp,
                            label = "Prev",
                            testTag = "feed_prev_button",
                            onClick = onPrevClick
                        )
                    }
                    if (canGoNext) {
                        RailGlassButton(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            label = "Next",
                            testTag = "feed_next_button",
                            onClick = onNextClick
                        )
                    }
                    RailGlassButton(
                        icon = Icons.Rounded.Shuffle,
                        label = "Shuffle",
                        testTag = "feed_shuffle_button",
                        onClick = onShuffleClick
                    )
                    if (isVideo) {
                        RailGlassButton(
                            icon = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            label = if (isMuted) "Muted" else "Sound",
                            onClick = onToggleMute
                        )
                    }
                    RailGlassButton(
                        icon = if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        label = "Like",
                        tint = if (item.isFavorite) Color(0xFFFF7EB6) else Color.White,
                        onClick = onToggleFavorite
                    )
                    RailGlassButton(
                        icon = Icons.Rounded.Share,
                        label = "Share",
                        onClick = onShareLink
                    )
                    RailGlassButton(
                        icon = Icons.Rounded.Download,
                        label = "Save",
                        onClick = onDownload
                    )
                    RailGlassButton(
                        icon = Icons.Rounded.Info,
                        label = "Info",
                        onClick = onShowDetails
                    )
                    RailGlassButton(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "Trash",
                        tint = StatusCoral,
                        onClick = onMoveToTrash
                    )
                }
            }
        }
    }
}

@Composable
private fun RailGlassButton(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    testTag: String? = null,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .let { m -> if (testTag != null) m.testTag(testTag) else m }
                .clip(CircleShape)
                .background(Color(0x552A184A))
                .border(0.75.dp, Color.White.copy(alpha = 0.24f), CircleShape)
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
    }
}
