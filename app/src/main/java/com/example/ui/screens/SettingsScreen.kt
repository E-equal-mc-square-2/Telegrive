package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.preferences.UserPreferencesState
import com.example.data.update.UpdateState
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.PricingTier
import com.example.domain.model.StorageBreakdown
import com.example.domain.model.TelegramUser
import com.example.domain.model.TelegriveConstants
import com.example.ui.components.GlassCard
import com.example.ui.theme.StatusCoral
import com.example.ui.util.Formatters
import com.example.ui.viewmodel.TelegriveDestination

@Composable
fun SettingsScreen(
    user: TelegramUser?,
    channelId: Long,
    isConnected: Boolean,
    prefs: UserPreferencesState,
    hasPinConfigured: Boolean,
    licenseEvaluation: LicenseEvaluation,
    storageBreakdown: StorageBreakdown,
    pricingTiers: List<PricingTier>,
    updateState: UpdateState,
    currentVersionName: String,
    currentVersionCode: Int,
    onToggleDarkTheme: (Boolean) -> Unit,
    onToggleWifiOnlyUploads: (Boolean) -> Unit,
    onToggleAutoDownloadPreviews: (Boolean) -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onClearCache: () -> Unit,
    onSyncNow: () -> Unit,
    onConfigurePin: (String) -> Unit,
    onDisableAppLock: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onChangeLockTimeout: (Int) -> Unit,
    onLogoutTelegram: () -> Unit,
    onSavePricingTier: (PricingTier) -> Unit,
    onResetPricingDefaults: () -> Unit,
    onNavigate: (TelegriveDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showPinDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showTermsDialog by remember { mutableStateOf(false) }
    var showOssDialog by remember { mutableStateOf(false) }
    var showPricingEditor by remember { mutableStateOf(false) }
    var editingTier by remember { mutableStateOf<PricingTier?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
        }

        // Account
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Telegram Account", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text("Profile: ${user?.displayName ?: "Not signed in"}", style = MaterialTheme.typography.bodyMedium)
                Text("Telegram User ID: ${user?.userId ?: "—"}", style = MaterialTheme.typography.labelSmall)
                Text("Storage Channel ID: ${if (channelId != 0L) channelId else "Not connected"}", style = MaterialTheme.typography.labelSmall)
                Text("MTProto Session: ${if (isConnected) "Connected via TDLib" else "Disconnected / Offline"}", style = MaterialTheme.typography.labelSmall)
                if (user != null) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onLogoutTelegram,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusCoral),
                        modifier = Modifier.testTag("settings_logout_button")
                    ) {
                        Text("Disconnect Account (Log Out)")
                    }
                }
            }
        }

        // Storage & Sync
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Storage & Synchronization", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Used: ${Formatters.formatBytes(storageBreakdown.usedBytes)} / ${Formatters.formatBytes(storageBreakdown.totalQuotaBytes)}",
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(Modifier.height(8.dp))
                SettingsSwitchRow("Wi-Fi-only uploads", prefs.wifiOnlyUploads, onToggleWifiOnlyUploads)
                SettingsSwitchRow("Auto-download file previews", prefs.autoDownloadPreviews, onToggleAutoDownloadPreviews)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onSyncNow, modifier = Modifier.weight(1f)) {
                        Text("Sync Now")
                    }
                    OutlinedButton(onClick = onClearCache, modifier = Modifier.weight(1f)) {
                        Text("Clear Cache")
                    }
                }
            }
        }

        // Security
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Security & App Lock", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "App Lock secures local device access. Private Space optionally adds AES-256-GCM encryption before upload.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                SettingsSwitchRow(
                    label = "App Lock (${if (hasPinConfigured) "PIN configured" else "Not configured"})",
                    checked = prefs.appLockEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) showPinDialog = true else onDisableAppLock()
                    }
                )
                SettingsSwitchRow("Biometric authentication", prefs.biometricEnabled, onToggleBiometric)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-lock timeout", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 60, 300).forEach { sec ->
                            val label = when (sec) {
                                0 -> "Now"
                                60 -> "1m"
                                else -> "5m"
                            }
                            TextButton(onClick = { onChangeLockTimeout(sec) }) {
                                Text(
                                    text = label,
                                    color = if (prefs.autoLockTimeoutSeconds == sec) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { onNavigate(TelegriveDestination.PRIVATE_SPACE) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open Private Space & Recovery Key")
                }
            }
        }

        // Appearance & Premium & Owner Catalog Editor
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Appearance & Commercial Catalog", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                SettingsSwitchRow("Dark Theme (Default)", prefs.darkTheme, onToggleDarkTheme)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Current License: ${licenseEvaluation.certificate?.payload?.planName ?: "None"} (${licenseEvaluation.status.label})",
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onNavigate(TelegriveDestination.PREMIUM) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Premium & Keys")
                    }
                    OutlinedButton(
                        onClick = { showPricingEditor = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_pricing_editor_button")
                    ) {
                        Text("Edit Pricing")
                    }
                }
            }
        }

        // Update Management
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Software Updates", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                val stateText = when (updateState) {
                    is UpdateState.Checking -> "Checking for updates..."
                    is UpdateState.UpToDate -> "Telegrive is up to date (v$currentVersionName)"
                    is UpdateState.UpdateAvailable -> "New version v${updateState.metadata.version} available!"
                    is UpdateState.Downloading -> "Downloading update (${(updateState.progress * 100).toInt()}%)..."
                    is UpdateState.Verifying -> "Verifying update package..."
                    is UpdateState.ReadyToInstall -> "Ready to install v${updateState.metadata.version}"
                    is UpdateState.InstallationPending -> "Installer launched"
                    is UpdateState.Failed -> "Update check failed"
                    else -> "Automatic & manual update manager"
                }
                Text(
                    text = "Installed: v$currentVersionName (Code $currentVersionCode)\nStatus: $stateText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                SettingsSwitchRow("Automatic update checks", prefs.autoCheckUpdates, onToggleAutoCheckUpdates)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onCheckForUpdates,
                        enabled = updateState !is UpdateState.Checking && updateState !is UpdateState.Downloading,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("check_updates_button")
                    ) {
                        if (updateState is UpdateState.Checking) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Check Now")
                    }
                    if (updateState is UpdateState.UpdateAvailable || updateState is UpdateState.ReadyToInstall) {
                        OutlinedButton(
                            onClick = onOpenUpdateDialog,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("view_update_button")
                        ) {
                            Text("View Update")
                        }
                    }
                }
            }
        }

        // About & Legal
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("About & Legal", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text("Telegrive v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall)
                Text("Made By Kilometres De Vanta • Sign E = mc²", style = MaterialTheme.typography.labelSmall)
                Text("Creator: Kyaw Zayar Win", style = MaterialTheme.typography.labelSmall)
                Text("Support: ${TelegriveConstants.OWNER_TELEGRAM_HANDLE}", style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showPrivacyDialog = true }) { Text("Privacy Policy") }
                    TextButton(onClick = { showTermsDialog = true }) { Text("Terms") }
                    TextButton(onClick = { showOssDialog = true }) { Text("OSS Licenses") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://kilometres-bio.netlify.app")).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Bio")
                    }
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://kilometres-museum.netlify.app")).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Museum")
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(TelegriveConstants.OWNER_TELEGRAM_URL)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Contact Owner (${TelegriveConstants.OWNER_TELEGRAM_HANDLE})")
                }
            }
        }
    }

    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Set App Lock PIN") },
            text = {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { c -> c.isDigit() } },
                    label = { Text("Minimum 4 digits") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onConfigurePin(pin)
                        showPinDialog = false
                    },
                    enabled = pin.length >= 4
                ) { Text("Save PIN") }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showPricingEditor) {
        AlertDialog(
            onDismissRequest = { showPricingEditor = false },
            title = { Text("Configurable Pricing Catalog") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Adjust monthly MMK prices, yearly discounts, promos, or disable tiers not yet approved for commercial release.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    pricingTiers.forEach { tier ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${tier.label} • ${Formatters.formatMmk(tier.monthlyPriceMmk)}", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { editingTier = tier }) { Text("Edit") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPricingEditor = false }) { Text("Done") }
            },
            dismissButton = {
                TextButton(onClick = onResetPricingDefaults) { Text("Reset Defaults") }
            }
        )
    }

    editingTier?.let { target ->
        var priceStr by remember(target.id) { mutableStateOf(target.monthlyPriceMmk.toString()) }
        var discountStr by remember(target.id) { mutableStateOf(target.yearlyDiscountPercent.toString()) }
        var promoLabel by remember(target.id) { mutableStateOf(target.promoLabel ?: "") }
        var promoPct by remember(target.id) { mutableStateOf(target.promoDiscountPercent.toString()) }
        var enabled by remember(target.id) { mutableStateOf(target.isEnabled) }

        AlertDialog(
            onDismissRequest = { editingTier = null },
            title = { Text("Edit ${target.label}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = priceStr,
                        onValueChange = { priceStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Monthly Price (MMK)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = discountStr,
                        onValueChange = { discountStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Yearly Discount (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = promoLabel,
                        onValueChange = { promoLabel = it },
                        label = { Text("Promo Badge (optional)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = promoPct,
                        onValueChange = { promoPct = it.filter { c -> c.isDigit() } },
                        label = { Text("Promo Discount (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    SettingsSwitchRow("Plan Enabled", enabled) { enabled = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSavePricingTier(
                        target.copy(
                            monthlyPriceMmk = priceStr.toLongOrNull() ?: target.monthlyPriceMmk,
                            yearlyDiscountPercent = (discountStr.toIntOrNull() ?: 25).coerceIn(0, 90),
                            promoLabel = promoLabel.trim().ifBlank { null },
                            promoDiscountPercent = (promoPct.toIntOrNull() ?: 0).coerceIn(0, 90),
                            isEnabled = enabled
                        )
                    )
                    editingTier = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingTier = null }) { Text("Cancel") }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Telegrive Privacy Policy") },
            text = {
                Text(
                    "1. Zero Developer File Servers: Telegrive communicates directly with Telegram via MTProto (TDLib). Your files, photos, and metadata reside in your own private Telegram channel and local device database.\n\n" +
                        "2. No Session Collection: Telegrive never collects or transmits your Telegram credentials, 2FA password, or session keys to any developer server.\n\n" +
                        "3. Telegram Cloud Security vs Client Encryption: Standard Telegram channels store files on Telegram's cloud infrastructure subject to Telegram's Privacy Policy and API Terms. Enable AES-256-GCM Private Space encryption in Telegrive for end-to-end client-side file encryption before upload.\n\n" +
                        "4. Least-Privilege Permissions: Telegrive uses the Android Photo Picker and Storage Access Framework without requesting broad media storage permissions."
                )
            },
            confirmButton = { TextButton(onClick = { showPrivacyDialog = false }) { Text("Close") } }
        )
    }

    if (showTermsDialog) {
        AlertDialog(
            onDismissRequest = { showTermsDialog = false },
            title = { Text("Terms of Service") },
            text = {
                Text(
                    "Telegrive is an independent commercial client powered by Telegram MTProto. Usage remains subject to Telegram's own file-size limits (2 GB standard), API rate limits, and Terms of Service.\n\n" +
                        "Premium capacity licenses are issued per Telegram User ID by ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} and verified offline using Ed25519 digital signatures. When a license expires, Telegrive locks premium operations without deleting your Telegram channel or files."
                )
            },
            confirmButton = { TextButton(onClick = { showTermsDialog = false }) { Text("Close") } }
        )
    }

    if (showOssDialog) {
        AlertDialog(
            onDismissRequest = { showOssDialog = false },
            title = { Text("Open-Source Licenses & Attribution") },
            text = {
                Text(
                    "• TDLib (Telegram Database Library) — Boost Software License 1.0\n" +
                        "• AndroidX Jetpack Compose, Room, WorkManager, Biometric, Media3 — Apache License 2.0\n" +
                        "• Kotlinx Serialization & Coroutines — Apache License 2.0\n" +
                        "• Bouncy Castle Crypto (Ed25519) — MIT X11 License\n" +
                        "• ZXing Core — Apache License 2.0\n" +
                        "• Coil — Apache License 2.0"
                )
            },
            confirmButton = { TextButton(onClick = { showOssDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
