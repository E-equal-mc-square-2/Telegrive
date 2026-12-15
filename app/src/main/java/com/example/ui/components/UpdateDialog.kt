package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.update.UpdateMetadata
import com.example.data.update.UpdateState
import com.example.ui.theme.StatusAmber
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

    AlertDialog(
        onDismissRequest = {
            if (!isMandatory) {
                if (updateState is UpdateState.Downloading) onCancelDownload()
                onDismiss()
            }
        },
        modifier = Modifier.testTag("update_dialog"),
        shape = RoundedCornerShape(24.dp),
        icon = {
            val icon = when (updateState) {
                is UpdateState.ReadyToInstall -> Icons.Filled.InstallMobile
                is UpdateState.Downloading, is UpdateState.Verifying -> Icons.Filled.Download
                is UpdateState.Failed -> Icons.Filled.ErrorOutline
                else -> Icons.Filled.SystemUpdate
            }
            val tint = when (updateState) {
                is UpdateState.ReadyToInstall -> StatusEmerald
                is UpdateState.Failed -> StatusCoral
                is UpdateState.UpdateAvailable -> if (isMandatory) StatusCoral else MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.primary
            }
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(36.dp))
        },
        title = {
            Text(
                text = when {
                    updateState is UpdateState.Failed -> "Update Failed"
                    updateState is UpdateState.ReadyToInstall -> "Update Ready to Install"
                    updateState is UpdateState.Downloading -> "Downloading Update"
                    updateState is UpdateState.Verifying -> "Verifying Update Package"
                    isMandatory -> "Mandatory Update Required"
                    else -> "New Version Available"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (metadata != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Current: v$currentVersionName", style = MaterialTheme.typography.labelSmall)
                                Text(
                                    "Latest: v${metadata.version}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (isMandatory) StatusCoral else StatusEmerald
                                )
                            }
                            if (isMandatory) {
                                Surface(
                                    color = StatusCoral.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "MANDATORY",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StatusCoral,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (metadata.releaseNotes.isNotBlank()) {
                        Text("What's New:", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = metadata.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.heightIn(max = 180.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                }

                when (updateState) {
                    is UpdateState.Downloading -> {
                        LinearProgressIndicator(
                            progress = { updateState.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${(updateState.progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium
                            )
                            if (updateState.totalBytes > 0) {
                                Text(
                                    text = "${Formatters.formatBytes(updateState.downloadedBytes)} / ${Formatters.formatBytes(updateState.totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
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
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "Verifying SHA-256 and package signature...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    is UpdateState.ReadyToInstall -> {
                        Text(
                            "Package verified. Tap Install Update to launch the Android system installer.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusEmerald
                        )
                    }

                    is UpdateState.InstallationPending -> {
                        Text(
                            "The Android system package installer has been launched. Please follow the on-screen instructions to complete the installation.",
                            style = MaterialTheme.typography.bodyMedium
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
        },
        confirmButton = {
            when (updateState) {
                is UpdateState.UpdateAvailable -> {
                    Button(
                        onClick = onStartDownload,
                        modifier = Modifier.testTag("update_now_button")
                    ) {
                        Text("Update Now")
                    }
                }

                is UpdateState.ReadyToInstall -> {
                    Button(
                        onClick = onInstallUpdate,
                        colors = ButtonDefaults.buttonColors(containerColor = StatusEmerald),
                        modifier = Modifier.testTag("install_update_button")
                    ) {
                        Text("Install Update")
                    }
                }

                is UpdateState.Failed -> {
                    if (updateState.canRetry) {
                        Button(onClick = onStartDownload) {
                            Text("Retry Download")
                        }
                    }
                }

                else -> Unit
            }
        },
        dismissButton = {
            if (!isMandatory) {
                when (updateState) {
                    is UpdateState.Downloading -> {
                        OutlinedButton(onClick = onCancelDownload) {
                            Text("Cancel")
                        }
                    }

                    is UpdateState.UpdateAvailable, is UpdateState.ReadyToInstall, is UpdateState.Failed, is UpdateState.InstallationPending -> {
                        TextButton(onClick = onDismiss) {
                            Text("Later")
                        }
                    }

                    else -> Unit
                }
            }
        }
    )
}
