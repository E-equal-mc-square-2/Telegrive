package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.update.UpdateMetadata
import com.example.data.update.UpdateState
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun UpdateDialog(
    updateState: UpdateState,
    currentVersionName: String,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallUpdate: () -> Unit,
    onDismiss: () -> Unit
) {
    val metadata: UpdateMetadata? = when (updateState) {
        is UpdateState.UpdateAvailable -> updateState.metadata
        is UpdateState.Downloading -> updateState.metadata
        is UpdateState.ReadyToInstall -> updateState.metadata
        else -> null
    }

    val isMandatory = metadata?.mandatoryUpdate == true
    val iconTint = when (updateState) {
        is UpdateState.ReadyToInstall -> StatusEmerald
        is UpdateState.Failed -> StatusCoral
        is UpdateState.UpdateAvailable -> if (isMandatory) StatusCoral else MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.primary
    }

    LiquidGlassDialog(
        onDismissRequest = {
            if (!isMandatory) {
                if (updateState is UpdateState.Downloading) onCancelDownload()
                onDismiss()
            }
        },
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isMandatory,
            dismissOnClickOutside = !isMandatory
        ),
        modifier = Modifier.testTag("update_dialog"),
        icon = {
            val icon = when (updateState) {
                is UpdateState.ReadyToInstall -> Icons.Rounded.InstallMobile
                is UpdateState.Downloading, is UpdateState.Verifying -> Icons.Rounded.Download
                is UpdateState.Failed -> Icons.Rounded.ErrorOutline
                else -> Icons.Rounded.SystemUpdate
            }
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(iconTint.copy(alpha = 0.14f))
                    .border(0.8.dp, iconTint.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(28.dp))
            }
        },
        title = {
            Text(
                text = when {
                    updateState is UpdateState.Failed -> "Update Failed"
                    updateState is UpdateState.ReadyToInstall -> "Update Ready to Install"
                    updateState is UpdateState.Downloading -> "Downloading Update"
                    updateState is UpdateState.Verifying -> "Verifying Package"
                    isMandatory -> "Mandatory Update"
                    else -> "New Version Available"
                },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        dismissButton = if (!isMandatory) {
            {
                when (updateState) {
                    is UpdateState.Downloading -> {
                        LiquidSecondaryButton(onClick = onCancelDownload) {
                            Text("Cancel")
                        }
                    }

                    is UpdateState.UpdateAvailable,
                    is UpdateState.ReadyToInstall,
                    is UpdateState.Failed,
                    is UpdateState.InstallationPending -> {
                        LiquidSecondaryButton(onClick = onDismiss) {
                            Text("Later")
                        }
                    }

                    else -> Unit
                }
            }
        } else {
            null
        },
        confirmButton = {
            when (updateState) {
                is UpdateState.UpdateAvailable -> {
                    LiquidPrimaryButton(
                        onClick = onStartDownload,
                        modifier = Modifier.testTag("update_now_button")
                    ) {
                        Text("Update Now")
                    }
                }

                is UpdateState.ReadyToInstall -> {
                    LiquidPrimaryButton(
                        onClick = onInstallUpdate,
                        containerColor = StatusEmerald,
                        contentColor = Color(0xFF061B12),
                        modifier = Modifier.testTag("install_update_button")
                    ) {
                        Text("Install Update")
                    }
                }

                is UpdateState.Failed -> {
                    if (updateState.canRetry) {
                        LiquidPrimaryButton(onClick = onStartDownload) {
                            Text("Retry")
                        }
                    }
                }

                else -> Unit
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            if (metadata != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = if (isDarkGlassTheme()) 0.05f else 0.7f))
                        .border(
                            0.75.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Current v$currentVersionName",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = buildString {
                                append("Latest v${metadata.version}")
                                if (metadata.apkSizeBytes > 0L) {
                                    append(" • ${Formatters.formatBytes(metadata.apkSizeBytes)}")
                                }
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isMandatory) StatusCoral else StatusEmerald
                        )
                    }
                    if (isMandatory) {
                        LiquidPillBadge(text = "MANDATORY", color = StatusCoral)
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (metadata.releaseNotes.isNotBlank()) {
                    Text(
                        text = "What's New",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = metadata.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.heightIn(max = 170.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }

            when (updateState) {
                is UpdateState.Downloading -> {
                    val dark = isDarkGlassTheme()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(if (dark) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(updateState.progress.coerceIn(0f, 1f))
                                .height(7.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)
                                    )
                                )
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${(updateState.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (updateState.totalBytes > 0) {
                            Text(
                                text = "${Formatters.formatBytes(updateState.downloadedBytes)} / ${Formatters.formatBytes(updateState.totalBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                is UpdateState.Verifying -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Verifying SHA-256 and package signature...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is UpdateState.ReadyToInstall -> {
                    Text(
                        text = "Package verified. Tap Install Update to launch the Android system installer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StatusEmerald
                    )
                }

                is UpdateState.InstallationPending -> {
                    Text(
                        text = "The Android system package installer has been launched. Follow the on-screen instructions to complete the installation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                is UpdateState.Failed -> {
                    Text(
                        text = updateState.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = StatusCoral
                    )
                }

                else -> Unit
            }
        }
    }
}
