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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.charlotte.CharlotteActionLogEntry
import com.example.data.charlotte.CharlottePendingApproval
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidTextField
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun CharlotteDirectScreen(
    isOwner: Boolean,
    enabled: Boolean,
    deviceOnline: Boolean,
    initialDeviceId: String,
    initialDeviceLabel: String,
    initialPairToken: String,
    pendingApprovals: List<CharlottePendingApproval>,
    offlineQueueCount: Int,
    actionLog: List<CharlotteActionLogEntry>,
    onBack: () -> Unit,
    onGeneratePairToken: () -> String,
    onSavePairing: (deviceId: String, deviceLabel: String, token: String, enabled: Boolean) -> Unit,
    onKillSwitch: () -> Unit,
    onFlushOfflineQueue: () -> Unit,
    onApprove: (requestId: String, typedConfirmation: String) -> Unit,
    onReject: (requestId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    if (!isOwner) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Owner access required",
                style = MaterialTheme.typography.titleLarge,
                color = StatusCoral
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Charlotte Direct Management is locked exclusively to Kiloo's Telegram account.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            LiquidSecondaryButton(onClick = onBack) { Text("Back") }
        }
        return
    }

    var deviceId by remember(initialDeviceId) { mutableStateOf(initialDeviceId) }
    var deviceLabel by remember(initialDeviceLabel) { mutableStateOf(initialDeviceLabel.ifBlank { "Kiloo's Phone" }) }
    var pairToken by remember(initialPairToken) { mutableStateOf(initialPairToken) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("charlotte_direct_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("charlotte_direct_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Charlotte Direct", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "Owner-only paired-device management (No MCP • No Worker)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LiquidPillBadge(
                    text = when {
                        !enabled -> "OFF"
                        deviceOnline -> "ONLINE"
                        else -> "OFFLINE"
                    },
                    color = when {
                        !enabled -> StatusCoral
                        deviceOnline -> StatusEmerald
                        else -> StatusAmber
                    }
                )
            }
        }

        item {
            GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                LiquidSectionHeader(title = "Paired-Device Link")
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Uses your existing paired-device link directly on this phone. No public endpoint, no MCP server, and no Cloudflare Worker. Telegram session, vault keys, and license keys are never exposed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                if (!deviceOnline) {
                    LiquidPillBadge(
                        text = "Phone offline — commands wait honestly until reconnected",
                        color = StatusAmber
                    )
                    Spacer(Modifier.height(10.dp))
                }
                LiquidTextField(
                    value = deviceLabel,
                    onValueChange = { deviceLabel = it },
                    label = "Device Label",
                    placeholder = "Kiloo's Phone",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                LiquidTextField(
                    value = deviceId,
                    onValueChange = { deviceId = it },
                    label = "Paired Device ID",
                    placeholder = "tgv_inst_...",
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("charlotte_device_id_input")
                )
                Spacer(Modifier.height(10.dp))
                LiquidTextField(
                    value = pairToken,
                    onValueChange = { pairToken = it },
                    label = "Pairing Token (encrypted in vault)",
                    placeholder = "kd_pair_...",
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("charlotte_pair_token_input")
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidSecondaryButton(
                        onClick = { pairToken = onGeneratePairToken() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("charlotte_generate_token_button")
                    ) {
                        Text("New Token")
                    }
                    LiquidPrimaryButton(
                        onClick = { onSavePairing(deviceId, deviceLabel, pairToken, true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("charlotte_pair_save_button")
                    ) {
                        Text(if (enabled) "Update Link" else "Enable Link")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (offlineQueueCount > 0) {
                        LiquidSecondaryButton(
                            onClick = onFlushOfflineQueue,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Run Queued ($offlineQueueCount)")
                        }
                    }
                    LiquidSecondaryButton(
                        onClick = onKillSwitch,
                        tint = StatusCoral,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("charlotte_kill_switch_button")
                    ) {
                        Text("Disconnect Charlotte")
                    }
                }
            }
        }

        if (pendingApprovals.isNotEmpty()) {
            item {
                LiquidSectionHeader(title = "Pending Approvals (${pendingApprovals.size})")
            }
            items(pendingApprovals, key = { it.request.id }) { item ->
                var typedConfirm by remember(item.request.id) { mutableStateOf("") }
                GlassCard(highlighted = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.summary,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        LiquidPillBadge(
                            text = "Tier ${item.tier}",
                            color = if (item.tier >= 3) StatusCoral else StatusAmber
                        )
                    }
                    if (item.tier >= 3 && item.requiredPhrase.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        LiquidTextField(
                            value = typedConfirm,
                            onValueChange = { typedConfirm = it },
                            label = "Type '${item.requiredPhrase}' to confirm",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiquidSecondaryButton(
                            onClick = { onReject(item.request.id) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Reject")
                        }
                        LiquidPrimaryButton(
                            onClick = { onApprove(item.request.id, typedConfirm) },
                            enabled = item.tier < 3 || typedConfirm.trim().equals(item.requiredPhrase, ignoreCase = true),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Approve")
                        }
                    }
                }
            }
        }

        item {
            LiquidSectionHeader(title = "Action Log")
            Spacer(Modifier.height(6.dp))
            if (actionLog.isEmpty()) {
                GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No Charlotte actions recorded yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LiquidSectionContainer {
                    actionLog.take(30).forEachIndexed { idx, entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.action} • ${Formatters.formatDateTime(entry.timestampMs)}",
                                    style = MonoCodeStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            LiquidPillBadge(
                                text = entry.status,
                                color = when (entry.status) {
                                    "EXECUTED", "APPROVED" -> StatusEmerald
                                    "PENDING_APPROVAL", "QUEUED_OFFLINE" -> StatusAmber
                                    else -> StatusCoral
                                }
                            )
                        }
                        if (idx < actionLog.take(30).lastIndex) {
                            LiquidDivider(insetStart = 14.dp, insetEnd = 14.dp)
                        }
                    }
                }
            }
        }
    }
}
