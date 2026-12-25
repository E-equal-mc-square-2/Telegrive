package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CloudFileEntity
import com.example.data.local.ShareLinkEntity
import com.example.data.share.ShareExpiryPreset
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.components.LiquidTextField
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun ShareLinksScreen(
    links: List<ShareLinkEntity>,
    botUsername: String,
    webShareBaseUrl: String,
    formatUrl: (ShareLinkEntity) -> String,
    onBack: () -> Unit,
    onSaveShareHosts: (botUsername: String, webShareBaseUrl: String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onRevokeLink: (String) -> Unit,
    onDeleteLink: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    var botInput by remember(botUsername) { mutableStateOf(botUsername) }
    var webUrlInput by remember(webShareBaseUrl) { mutableStateOf(webShareBaseUrl) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("share_links_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("share_links_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Shared Links", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "Telegram bot deep links & optional HTTPS web share page",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LiquidPillBadge(
                    text = "${links.count { !it.isRevoked }} active",
                    color = StatusEmerald
                )
            }
        }

        item {
            GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                LiquidSectionHeader(title = "Share Endpoints")
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Level 1 works immediately with your Telegram bot deep link. Add an HTTPS share page URL only if you host the optional static share page (Level 2). Private vault files can never be shared.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                LiquidTextField(
                    value = botInput,
                    onValueChange = { botInput = it },
                    label = "Level 1 Bot Username",
                    placeholder = "KilooDriveBot",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                LiquidTextField(
                    value = webUrlInput,
                    onValueChange = { webUrlInput = it },
                    label = "Level 2 Web Share URL (optional HTTPS)",
                    placeholder = "https://share.example.com",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                LiquidPrimaryButton(
                    onClick = { onSaveShareHosts(botInput.trim().removePrefix("@"), webUrlInput.trim()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Share Settings")
                }
            }
        }

        item {
            LiquidSectionHeader(title = "All Links (${links.size})")
        }

        if (links.isEmpty()) {
            item {
                GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No share links yet. Open any public file's menu or the slide-up player and tap Share Link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(links, key = { it.id }) { link ->
                val now = System.currentTimeMillis()
                val isExpired = link.expiresAtMs != null && now >= link.expiresAtMs
                val badgeText = when {
                    link.isRevoked -> "REVOKED"
                    isExpired -> "EXPIRED"
                    link.passwordHash.isNotBlank() -> "LOCKED"
                    else -> "ACTIVE"
                }
                val badgeColor = when {
                    link.isRevoked || isExpired -> StatusCoral
                    link.passwordHash.isNotBlank() -> StatusAmber
                    else -> StatusEmerald
                }
                val shareUrl = formatUrl(link)
                GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = link.fileName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${Formatters.formatBytes(link.sizeBytes)} • ${link.downloadCount}${if (link.maxDownloads > 0) "/${link.maxDownloads}" else ""} downloads",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        LiquidPillBadge(text = badgeText, color = badgeColor)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = shareUrl,
                        style = MonoCodeStyle,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append(if (link.expiresAtMs != null) "Expires ${Formatters.formatDateTime(link.expiresAtMs)}" else "Never expires")
                            if (link.viewOnly) append(" • View only")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!link.isRevoked && !isExpired) {
                            LiquidSecondaryButton(
                                onClick = { onCopyUrl(shareUrl) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Copy URL")
                            }
                            LiquidSecondaryButton(
                                onClick = { onRevokeLink(link.id) },
                                tint = StatusCoral,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Revoke")
                            }
                        } else {
                            LiquidSecondaryButton(
                                onClick = { onDeleteLink(link.id) },
                                tint = StatusCoral,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Remove")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CreateShareLinkDialog(
    file: CloudFileEntity,
    onDismiss: () -> Unit,
    onCreate: (expiry: ShareExpiryPreset, password: String, maxDownloads: Int, viewOnly: Boolean) -> Unit
) {
    var expiry by remember { mutableStateOf(ShareExpiryPreset.SEVEN_DAYS) }
    var password by remember { mutableStateOf("") }
    var maxDownloadsStr by remember { mutableStateOf("") }
    var viewOnly by remember { mutableStateOf(false) }

    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Share URL", style = MaterialTheme.typography.titleLarge) },
        dismissButton = {
            LiquidSecondaryButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            LiquidPrimaryButton(
                onClick = {
                    val limit = maxDownloadsStr.toIntOrNull()?.coerceAtLeast(0) ?: 0
                    onCreate(expiry, password, limit, viewOnly)
                    onDismiss()
                },
                enabled = !file.isPrivateSpace && !file.isEncryptedClientSide,
                modifier = Modifier.testTag("create_share_link_confirm_button")
            ) {
                Text("Create Link")
            }
        }
    ) {
        if (file.isPrivateSpace || file.isEncryptedClientSide) {
            Text(
                text = "Private vault files can never be shared by URL.",
                style = MaterialTheme.typography.bodyMedium,
                color = StatusCoral
            )
            return@LiquidGlassDialog
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = file.displayName(),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text("Expiry", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LiquidSegmentedControl(
                options = ShareExpiryPreset.entries,
                selectedOption = expiry,
                labelProvider = { it.label },
                onSelect = { expiry = it }
            )
            LiquidTextField(
                value = password,
                onValueChange = { password = it },
                label = "Password (optional)",
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LiquidTextField(
                value = maxDownloadsStr,
                onValueChange = { maxDownloadsStr = it.filter { c -> c.isDigit() } },
                label = "Max downloads (blank = unlimited)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("View only (disable download)", style = MaterialTheme.typography.bodySmall)
                Switch(checked = viewOnly, onCheckedChange = { viewOnly = it })
            }
        }
    }
}
