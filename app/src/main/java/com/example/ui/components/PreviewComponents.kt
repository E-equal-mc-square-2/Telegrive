package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.local.CloudFileEntity
import com.example.data.preview.MediaPreviewManager
import com.example.domain.model.FileCategory
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.StatusSky
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

val LocalPausePreviewRequests = androidx.compose.runtime.compositionLocalOf { false }

@Composable
fun CloudFilePreviewThumbnail(
    file: CloudFileEntity,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    iconSize: Dp = 22.dp,
    compact: Boolean = true,
    onRequestPreview: (CloudFileEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val dark = isDarkGlassTheme()
    val performanceMode = LocalPerformanceMode.current
    val pausePreviews = LocalPausePreviewRequests.current
    val displayName = file.displayName()
    val ext = displayName.substringAfterLast('.', "").uppercase(Locale.US)

    val displayThumbFile by produceState<File?>(
        initialValue = null,
        file.id,
        file.thumbnailLocalPath,
        file.localCachedPath,
        file.isEncryptedClientSide
    ) {
        value = withContext(Dispatchers.IO) {
            if (file.isEncryptedClientSide) return@withContext null
            val explicitThumb = file.thumbnailLocalPath
                ?.takeIf { it.isNotBlank() }
                ?.let(::File)
                ?.takeIf { it.exists() && it.length() > 0L }
            if (explicitThumb != null) return@withContext explicitThumb

            val deterministic = File(
                File(context.filesDir, "telegrive_thumbs"),
                "${file.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.jpg"
            ).takeIf { it.exists() && it.length() > 0L }
            if (deterministic != null) return@withContext deterministic

            if (file.category == FileCategory.IMAGE.name || file.mimeType.startsWith("image/", ignoreCase = true)) {
                file.localCachedPath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
            } else {
                null
            }
        }
    }

    val needsGeneration = !file.isEncryptedClientSide && displayThumbFile == null && !pausePreviews
    LaunchedEffect(file.id, needsGeneration) {
        if (needsGeneration) {
            onRequestPreview(file)
        }
    }

    val videoDurationLabel by produceState<String?>(
        initialValue = null,
        file.id,
        file.localCachedPath,
        file.category,
        compact
    ) {
        value = if (!compact &&
            !file.isEncryptedClientSide &&
            file.category == FileCategory.VIDEO.name &&
            !file.localCachedPath.isNullOrBlank()
        ) {
            withContext(Dispatchers.IO) {
                val ms = MediaPreviewManager.extractVideoDurationMs(File(file.localCachedPath))
                ms?.let { formatDurationShort(it) }
            }
        } else {
            null
        }
    }

    val textSnippet by produceState<String?>(
        initialValue = null,
        file.id,
        file.localCachedPath,
        compact
    ) {
        value = if (!compact &&
            !file.isEncryptedClientSide &&
            !file.localCachedPath.isNullOrBlank() &&
            MediaPreviewManager.isTextPreviewable(displayName, file.mimeType)
        ) {
            withContext(Dispatchers.IO) {
                MediaPreviewManager.readTextSnippet(File(file.localCachedPath), maxLines = 6, maxChars = 220)
            }
        } else {
            null
        }
    }

    val accentColor = when (runCatching { FileCategory.valueOf(file.category) }.getOrNull()) {
        FileCategory.IMAGE -> MaterialTheme.colorScheme.primary
        FileCategory.VIDEO -> StatusCoralAccent
        FileCategory.AUDIO -> StatusAmber
        FileCategory.DOCUMENT -> StatusSky
        FileCategory.ARCHIVE -> StatusEmerald
        else -> MaterialTheme.colorScheme.secondary
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (dark) 0.22f else 0.14f),
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (dark) 0.55f else 0.72f)
                    )
                )
            )
            .border(
                width = 0.7.dp,
                color = if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f),
                shape = shape
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            file.isEncryptedClientSide -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Encrypted Vault File",
                        tint = StatusEmerald,
                        modifier = Modifier.size(iconSize)
                    )
                    if (!compact) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "AES-256",
                            style = MaterialTheme.typography.labelSmall,
                            color = StatusEmerald
                        )
                    }
                }
            }

            displayThumbFile != null -> {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(displayThumbFile)
                        .crossfade(!performanceMode)
                        .size(if (compact) 160 else 420)
                        .build(),
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                if (file.category == FileCategory.VIDEO.name) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.18f))
                    )
                    Box(
                        modifier = Modifier
                            .size(if (compact) 22.dp else 38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.62f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Video",
                            tint = Color.White,
                            modifier = Modifier.size(if (compact) 14.dp else 22.dp)
                        )
                    }
                    if (!compact && !videoDurationLabel.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = videoDurationLabel!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                } else if (!compact && (ext == "PDF" || file.mimeType.equals("application/pdf", ignoreCase = true))) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "PDF",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }

            !textSnippet.isNullOrBlank() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    contentAlignment = Alignment.TopStart
                ) {
                    Text(
                        text = textSnippet!!,
                        style = MonoCodeStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (ext.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .clip(RoundedCornerShape(6.dp))
                                .background(accentColor.copy(alpha = 0.20f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = ext.take(6),
                                style = MaterialTheme.typography.labelSmall,
                                color = accentColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            else -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(4.dp)
                ) {
                    Icon(
                        imageVector = categoryIcon(file.category),
                        contentDescription = displayName,
                        tint = accentColor,
                        modifier = Modifier.size(if (compact) iconSize else 34.dp)
                    )
                    if (!compact && ext.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(accentColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = ".${ext.take(6)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = accentColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

private val StatusCoralAccent = Color(0xFFFF6E7F)

fun formatDurationShort(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%d:%02d", mins, secs)
    }
}
