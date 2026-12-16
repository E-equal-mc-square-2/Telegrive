package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.remote.AppConfigDoc
import com.example.data.remote.AuditLogDoc
import com.example.data.remote.LicenseDoc
import com.example.data.remote.ReleaseJobDoc
import com.example.data.remote.SystemHealthDto
import com.example.data.remote.TelegramConnectionDto
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSearchBar
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.components.LiquidTextField
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun OwnerLicensesTab(
    licenses: List<LicenseDoc>,
    isBusy: Boolean,
    onRevokeOrLock: (String, String, Boolean) -> Unit,
    onExtend: (String, Int) -> Unit,
    onRenew: (String, Int, Long) -> Unit,
    onResetBinding: (String, Boolean) -> Unit
) {
    var statusFilter by remember { mutableStateOf("all") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedLicense by remember { mutableStateOf<LicenseDoc?>(null) }

    val filtered = remember(licenses, statusFilter, searchQuery) {
        licenses.filter { lic ->
            val matchFilter = statusFilter == "all" || lic.status.equals(statusFilter, ignoreCase = true)
            val q = searchQuery.trim().lowercase()
            val matchQuery = q.isEmpty() ||
                lic.keyPrefix.lowercase().contains(q) ||
                lic.planName.lowercase().contains(q) ||
                lic.issuedCertificateId.lowercase().contains(q) ||
                lic.boundTelegramUserId.toString().contains(q)
            matchFilter && matchQuery
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LiquidSectionHeader(title = "Licenses (${filtered.size})")
        LiquidSearchBar(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            placeholder = "Search prefix, cert ID, Telegram ID, or plan"
        )
        LiquidSegmentedControl(
            options = listOf("all", "unused", "active", "expired", "revoked"),
            selectedOption = statusFilter,
            labelProvider = { it.replaceFirstChar { c -> c.uppercase() } },
            onSelect = { statusFilter = it }
        )

        if (filtered.isEmpty()) {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "No matching licenses found.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            filtered.forEach { lic ->
                GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(lic.keyPrefix, style = MonoCodeStyle)
                            Text("${lic.planName} • ${lic.planType}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = buildString {
                                    if (lic.boundTelegramUserId > 0L) append("TG ${lic.boundTelegramUserId} • ")
                                    if (lic.expiresAtEpochMs > 0L) append("Exp ${Formatters.formatDateOnly(lic.expiresAtEpochMs)}")
                                    else append("${lic.durationDays}d duration")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            LiquidPillBadge(
                                text = lic.status.uppercase(),
                                color = when (lic.status) {
                                    "active" -> StatusEmerald
                                    "unused", "generated" -> MaterialTheme.colorScheme.primary
                                    "expired" -> StatusAmber
                                    else -> StatusCoral
                                }
                            )
                            TextButton(onClick = { selectedLicense = lic }) { Text("Actions") }
                        }
                    }
                }
            }
        }
    }

    selectedLicense?.let { lic ->
        var extendDays by remember(lic.id) { mutableStateOf("30") }
        var renewAmount by remember(lic.id) { mutableStateOf(lic.paymentAmountMmk.toString()) }
        var reason by remember(lic.id) { mutableStateOf("Admin action") }

        LiquidGlassDialog(
            onDismissRequest = { selectedLicense = null },
            title = { Text(lic.keyPrefix, style = MaterialTheme.typography.titleLarge) },
            dismissButton = { LiquidSecondaryButton(onClick = { selectedLicense = null }) { Text("Close") } }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Plan: ${lic.planName} (${lic.status.uppercase()})\nCert: ${lic.issuedCertificateId.ifBlank { "Not activated yet" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LiquidTextField(
                    value = extendDays,
                    onValueChange = { extendDays = it.filter { c -> c.isDigit() } },
                    label = "Extend / Renew Days",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LiquidTextField(
                    value = renewAmount,
                    onValueChange = { renewAmount = it.filter { c -> c.isDigit() } },
                    label = "Renewal Payment Amount (MMK)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidPrimaryButton(
                        enabled = !isBusy,
                        onClick = {
                            onExtend(lic.id, (extendDays.toIntOrNull() ?: 30).coerceAtLeast(1))
                            selectedLicense = null
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Extend") }
                    LiquidSecondaryButton(
                        enabled = !isBusy,
                        onClick = {
                            onRenew(lic.id, (extendDays.toIntOrNull() ?: 30).coerceAtLeast(1), renewAmount.toLongOrNull() ?: 0L)
                            selectedLicense = null
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Renew") }
                }
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidSecondaryButton(
                        enabled = !isBusy,
                        onClick = {
                            onResetBinding(lic.id, false)
                            selectedLicense = null
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Reset Device") }
                    LiquidSecondaryButton(
                        enabled = !isBusy,
                        tint = StatusAmber,
                        onClick = {
                            onResetBinding(lic.id, true)
                            selectedLicense = null
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Unbind TG") }
                }
                LiquidTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = "Lock / Revoke Reason",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidSecondaryButton(
                        enabled = !isBusy,
                        tint = StatusAmber,
                        onClick = {
                            onRevokeOrLock(lic.id, reason, true)
                            selectedLicense = null
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Lock") }
                    LiquidSecondaryButton(
                        enabled = !isBusy,
                        tint = StatusCoral,
                        onClick = {
                            onRevokeOrLock(lic.id, reason, false)
                            selectedLicense = null
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Revoke") }
                }
            }
        }
    }
}

@Composable
fun OwnerTelegramStorageTab(
    telegramConnection: TelegramConnectionDto?,
    systemHealth: SystemHealthDto?,
    releaseJobs: List<ReleaseJobDoc>,
    isBusy: Boolean,
    onCheckConnection: () -> Unit,
    onRetryJob: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LiquidSectionHeader(title = "Telegram Storage & Local Bot API")
        GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Bot API Endpoint: ${telegramConnection?.botApiBaseUrl ?: systemHealth?.localBotApiUrl ?: "Not checked"}",
                style = MonoCodeStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Mode", style = MaterialTheme.typography.bodySmall)
                LiquidPillBadge(
                    text = if (telegramConnection?.localBotApiMode == true) "LOCAL BOT API (2GB)" else "STANDARD BOT API",
                    color = if (telegramConnection?.localBotApiMode == true) StatusEmerald else StatusAmber
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Relay Service", style = MaterialTheme.typography.bodySmall)
                LiquidPillBadge(
                    text = systemHealth?.relayStatusText?.ifBlank { "Unchecked" } ?: "Unchecked",
                    color = if (systemHealth?.relayHealthy == true) StatusEmerald else StatusCoral
                )
            }
            if (!telegramConnection?.error.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(telegramConnection!!.error!!, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
            }
            Spacer(Modifier.height(12.dp))
            LiquidPrimaryButton(
                onClick = onCheckConnection,
                enabled = !isBusy,
                isLoading = isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Check Bot & Channel Health")
            }
        }

        LiquidSectionHeader(title = "Release Transfer Jobs (${releaseJobs.size})")
        if (releaseJobs.isEmpty()) {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Text("No release transfer jobs recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            releaseJobs.forEach { job ->
                GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Release ${job.releaseId}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${job.sourceType} • Attempts: ${job.attemptCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LiquidPillBadge(
                            text = job.status.uppercase(),
                            color = when (job.status) {
                                "completed" -> StatusEmerald
                                "failed" -> StatusCoral
                                else -> StatusAmber
                            }
                        )
                    }
                    if (job.errorMessage.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(job.errorMessage, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
                    }
                    if (job.status == "failed" || job.status == "queued") {
                        Spacer(Modifier.height(8.dp))
                        LiquidSecondaryButton(
                            onClick = { onRetryJob(job.id) },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Retry / Process Job")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OwnerSystemSettingsTab(
    appConfig: AppConfigDoc?,
    systemHealth: SystemHealthDto?,
    backendBaseUrl: String,
    isBusy: Boolean,
    onSaveBackendBaseUrl: (String) -> Unit,
    onSaveAppConfig: (Boolean, Boolean, Int, String, String, Int) -> Unit
) {
    var updatesEnabled by remember(appConfig) { mutableStateOf(appConfig?.updatesEnabled ?: true) }
    var mandatoryUpdate by remember(appConfig) { mutableStateOf(appConfig?.mandatoryUpdate ?: false) }
    var minSupportedCode by remember(appConfig) { mutableStateOf((appConfig?.minimumSupportedVersionCode ?: 1).toString()) }
    var relayUrl by remember(appConfig) { mutableStateOf(appConfig?.relayBaseUrl ?: "") }
    var channelId by remember(appConfig) { mutableStateOf(appConfig?.telegramChannelId ?: "") }
    var ticketTtl by remember(appConfig) { mutableStateOf((appConfig?.ticketTtlSeconds ?: 180).toString()) }
    var fnBaseUrl by remember(backendBaseUrl) { mutableStateOf(backendBaseUrl) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LiquidSectionHeader(title = "Backend & Update Policy")
        GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            LiquidTextField(
                value = fnBaseUrl,
                onValueChange = { fnBaseUrl = it },
                label = "Cloud Functions Base URL",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            LiquidSecondaryButton(
                onClick = { onSaveBackendBaseUrl(fnBaseUrl) },
                enabled = fnBaseUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Update Client Backend URL") }

            Spacer(Modifier.height(14.dp))
            LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Updates Enabled", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = updatesEnabled, onCheckedChange = { updatesEnabled = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Force Mandatory Update", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = mandatoryUpdate, onCheckedChange = { mandatoryUpdate = it })
            }
            Spacer(Modifier.height(8.dp))
            LiquidTextField(
                value = minSupportedCode,
                onValueChange = { minSupportedCode = it.filter { c -> c.isDigit() } },
                label = "Minimum Supported Version Code",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            LiquidTextField(
                value = relayUrl,
                onValueChange = { relayUrl = it },
                label = "Cloud Run APK Relay URL",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            LiquidTextField(
                value = channelId,
                onValueChange = { channelId = it },
                label = "Private Telegram Channel ID",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            LiquidTextField(
                value = ticketTtl,
                onValueChange = { ticketTtl = it.filter { c -> c.isDigit() } },
                label = "Download Ticket TTL (seconds, 30-900)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            LiquidPrimaryButton(
                onClick = {
                    onSaveAppConfig(
                        updatesEnabled,
                        mandatoryUpdate,
                        minSupportedCode.toIntOrNull() ?: 1,
                        relayUrl,
                        channelId,
                        ticketTtl.toIntOrNull() ?: 180
                    )
                },
                enabled = !isBusy,
                isLoading = isBusy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save Remote Config") }
        }

        systemHealth?.secretsConfigured?.let { s ->
            LiquidSectionHeader(title = "Backend Secret Presence")
            LiquidSectionContainer {
                SecretRow("BOT_TOKEN", s.botToken)
                LiquidDivider()
                SecretRow("ED25519_PRIVATE_KEY", s.ed25519PrivateKey)
                LiquidDivider()
                SecretRow("DOWNLOAD_TICKET_SECRET", s.downloadTicketSecret)
                LiquidDivider()
                SecretRow("RELAY_INTERNAL_SECRET", s.relayInternalSecret)
                LiquidDivider()
                SecretRow("TELEGRAM_WEBHOOK_SECRET", s.telegramWebhookSecret)
            }
        }
    }
}

@Composable
fun OwnerAuditLogsTab(logs: List<AuditLogDoc>) {
    var categoryFilter by remember { mutableStateOf("all") }
    val filtered = remember(logs, categoryFilter) {
        if (categoryFilter == "all") logs else logs.filter { it.category == categoryFilter }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LiquidSectionHeader(title = "Audit Logs (${filtered.size})")
        LiquidSegmentedControl(
            options = listOf("all", "auth", "release", "license", "security"),
            selectedOption = categoryFilter,
            labelProvider = { it.replaceFirstChar { c -> c.uppercase() } },
            onSelect = { categoryFilter = it }
        )

        if (filtered.isEmpty()) {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Text("No audit entries matching filter.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LiquidSectionContainer {
                filtered.forEachIndexed { idx, log ->
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(log.action, style = MaterialTheme.typography.titleSmall)
                            LiquidPillBadge(
                                text = log.category.uppercase(),
                                color = when (log.severity) {
                                    "error", "critical" -> StatusCoral
                                    "warning" -> StatusAmber
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(log.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "${log.actorEmail} • ${log.targetId}",
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (idx < filtered.lastIndex) LiquidDivider()
                }
            }
        }
    }
}

@Composable
private fun SecretRow(name: String, configured: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, style = MonoCodeStyle)
        LiquidPillBadge(
            text = if (configured) "SET" else "MISSING",
            color = if (configured) StatusEmerald else StatusCoral
        )
    }
}
