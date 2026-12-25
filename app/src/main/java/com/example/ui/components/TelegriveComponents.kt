package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.CloudFileEntity
import com.example.data.local.CloudFolderEntity
import com.example.domain.model.FileCategory
import com.example.domain.model.PriceAnnouncement
import com.example.domain.model.StorageBreakdown
import com.example.domain.model.SyncStatus
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.StatusSky
import com.example.ui.util.Formatters

@Composable
fun SyncStatusBadge(
    status: SyncStatus,
    modifier: Modifier = Modifier
) {
    val (color, icon) = when (status) {
        SyncStatus.ONLINE -> StatusEmerald to Icons.Rounded.CloudDone
        SyncStatus.OFFLINE -> StatusCoral to Icons.Rounded.CloudOff
        SyncStatus.SYNCING -> StatusAmber to Icons.Rounded.Sync
        SyncStatus.UPLOADING -> StatusSky to Icons.Rounded.Sync
        SyncStatus.DOWNLOADING -> StatusSky to Icons.Rounded.Sync
        SyncStatus.SYNC_FAILED -> StatusCoral to Icons.Rounded.ErrorOutline
    }

    LiquidPillBadge(
        text = status.label,
        color = color,
        icon = icon,
        modifier = modifier.testTag("sync_status_badge")
    )
}

@Composable
fun StorageQuotaCard(
    planLabel: String,
    breakdown: StorageBreakdown,
    onUpgradeClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val animatedFraction by animateFloatAsState(
        targetValue = breakdown.usageFraction.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "quota_progress"
    )
    val dark = isDarkGlassTheme()

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        highlighted = true,
        shape = RoundedCornerShape(24.dp),
        onClick = onUpgradeClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                LiquidPillBadge(
                    text = planLabel,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = Formatters.formatBytes(breakdown.usedBytes),
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Your Telegram storage — no KilooDrive limit",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "Channel Limit",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Unlimited",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Telegram's own rules/limits still apply. Files stay in your private channel; download & export are always free.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (breakdown.deduplicatedSavedBytes > 0L) {
                Text(
                    text = "Dedup saved ${Formatters.formatBytes(breakdown.deduplicatedSavedBytes)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = StatusEmerald
                )
            } else {
                Text(
                    text = "Unlimited encrypted transfers",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Manage",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Clean flat folder row designed to sit inside a LiquidSectionContainer with hairline dividers.
 */
@Composable
fun FolderRowItem(
    folder: CloudFolderEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .testTag("folder_item_${folder.id}")
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                .border(0.7.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (folder.isPrivateSpace) Icons.Rounded.Lock else Icons.Rounded.Folder,
                contentDescription = folder.name,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folder.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (folder.syncState == "SYNCED") "Synced folder" else "Pending sync",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun FolderRowCard(
    folder: CloudFolderEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LiquidSectionContainer(modifier = modifier) {
        FolderRowItem(folder = folder, onClick = onClick)
    }
}

/**
 * Clean flat file row designed to sit inside a LiquidSectionContainer with optional trailing menu action.
 */
@Composable
fun CloudFileRowItem(
    file: CloudFileEntity,
    isSelected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    onRequestPreview: (CloudFileEntity) -> Unit = {},
    trailingAction: (@Composable () -> Unit)? = null
) {
    val bgTint = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(bgTint)
            .testTag("file_item_${file.id}")
            .clickable { if (selectionMode) onToggleSelect() else onClick() }
            .padding(start = 16.dp, end = 8.dp, top = 11.dp, bottom = 11.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onToggleSelect),
            contentAlignment = Alignment.Center
        ) {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            } else {
                CloudFilePreviewThumbnail(
                    file = file,
                    modifier = Modifier.size(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    iconSize = 22.dp,
                    compact = true,
                    onRequestPreview = onRequestPreview
                )
            }
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = file.displayName(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (file.isEncryptedClientSide) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Client-side encrypted",
                        tint = StatusEmerald,
                        modifier = Modifier.size(14.dp)
                    )
                }
                if (file.isDownloadedOffline) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = "Available offline locally",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "${Formatters.formatBytes(file.sizeBytes)} • ${file.syncState.replace('_', ' ')}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onToggleFavorite,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("fav_toggle_${file.id}")
        ) {
            Icon(
                imageVector = if (file.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = if (file.isFavorite) "Remove favorite" else "Add favorite",
                tint = if (file.isFavorite) StatusAmber else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
        trailingAction?.invoke()
    }
}

@Composable
fun CloudFileRow(
    file: CloudFileEntity,
    isSelected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    onRequestPreview: (CloudFileEntity) -> Unit = {},
    trailingAction: (@Composable () -> Unit)? = null
) {
    LiquidSectionContainer(modifier = modifier, highlighted = isSelected) {
        CloudFileRowItem(
            file = file,
            isSelected = isSelected,
            selectionMode = selectionMode,
            onClick = onClick,
            onToggleSelect = onToggleSelect,
            onToggleFavorite = onToggleFavorite,
            onRequestPreview = onRequestPreview,
            trailingAction = trailingAction
        )
    }
}

@Composable
fun EmptyCloudState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(136.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_empty_cloud_1797270024688),
                    contentDescription = title,
                    modifier = Modifier.size(136.dp),
                    contentScale = ContentScale.Crop
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

fun categoryIcon(categoryName: String) = when (runCatching { FileCategory.valueOf(categoryName) }.getOrNull()) {
    FileCategory.IMAGE -> Icons.Rounded.Image
    FileCategory.VIDEO -> Icons.Rounded.VideoFile
    FileCategory.AUDIO -> Icons.Rounded.AudioFile
    FileCategory.DOCUMENT -> Icons.Rounded.Description
    FileCategory.ARCHIVE -> Icons.Rounded.Archive
    else -> Icons.Rounded.InsertDriveFile
}

@Composable
fun PriceAnnouncementCard(
    announcement: PriceAnnouncement,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
    onViewPlans: (() -> Unit)? = null
) {
    GlassCard(
        highlighted = true,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("price_announcement_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                LiquidPillBadge(
                    text = announcement.highlightBadge.ifBlank { "Plan Update" },
                    color = StatusAmber,
                    icon = Icons.Rounded.Campaign
                )
                if (announcement.publishedAtEpochMs > 0L) {
                    Text(
                        text = Formatters.formatDateOnly(announcement.publishedAtEpochMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("dismiss_announcement_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss announcement",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = announcement.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = announcement.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (announcement.changedSummary.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                    .border(
                        0.75.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = announcement.changedSummary,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (announcement.effectiveNote.isNotBlank() || onViewPlans != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = announcement.effectiveNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusEmerald,
                    modifier = Modifier.weight(1f)
                )
                if (onViewPlans != null) {
                    TextButton(
                        onClick = onViewPlans,
                        modifier = Modifier.testTag("announcement_view_plans_button")
                    ) {
                        Text("View Plans")
                    }
                }
            }
        }
    }
}
