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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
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
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.components.LiquidTextField
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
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
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        // Account
        item {
            LiquidSectionHeader(title = "Telegram Account")
            Spacer(Modifier.height(8.dp))
            LiquidSectionContainer {
                SettingsInfoRow("Profile", user?.displayName ?: "Not signed in")
                LiquidDivider()
                SettingsInfoRow("User ID", user?.userId?.toString() ?: "—")
                LiquidDivider()
                SettingsInfoRow("Storage ID", if (channelId != 0L) channelId.toString() else "Not connected")
                LiquidDivider()
                SettingsInfoRow(
                    label = "MTProto Session",
                    value = if (isConnected) "Connected via TDLib" else "Disconnected",
                    valueColor = if (isConnected) StatusEmerald else StatusCoral
                )
                if (user != null) {
                    LiquidDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        LiquidSecondaryButton(
                            onClick = onLogoutTelegram,
                            tint = StatusCoral,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_logout_button")
                        ) {
                            Text("Disconnect Account (Log Out)")
                        }
                    }
                }
            }
        }

        // Storage & Sync
        item {
            LiquidSectionHeader(title = "Storage & Sync")
            Spacer(Modifier.height(8.dp))
            GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Cloud Usage", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "${Formatters.formatBytes(storageBreakdown.usedBytes)} / ${Formatters.formatBytes(storageBreakdown.totalQuotaBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(10.dp))
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Spacer(Modifier.height(4.dp))
                SettingsSwitchRow("Wi-Fi-only uploads", prefs.wifiOnlyUploads, onToggleWifiOnlyUploads)
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                SettingsSwitchRow("Auto-download previews", prefs.autoDownloadPreviews, onToggleAutoDownloadPreviews)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidSecondaryButton(onClick = onSyncNow, modifier = Modifier.weight(1f)) {
                        Text("Sync Now")
                    }
                    LiquidSecondaryButton(onClick = onClearCache, modifier = Modifier.weight(1f)) {
                        Text("Clear Cache")
                    }
                }
            }
        }

        // Security & App Lock
        item {
            LiquidSectionHeader(title = "Security & App Lock")
            Spacer(Modifier.height(8.dp))
            GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "App Lock secures local device access. Private Space adds optional AES-256-GCM encryption before upload.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Spacer(Modifier.height(4.dp))
                SettingsSwitchRow(
                    label = "App Lock (${if (hasPinConfigured) "PIN configured" else "Off"})",
                    checked = prefs.appLockEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) showPinDialog = true else onDisableAppLock()
                    }
                )
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                SettingsSwitchRow("Biometric authentication", prefs.biometricEnabled, onToggleBiometric)
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Auto-lock timeout",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                LiquidSegmentedControl(
                    options = listOf(0, 60, 300),
                    selectedOption = prefs.autoLockTimeoutSeconds,
                    labelProvider = { sec ->
                        when (sec) {
                            0 -> "Immediate"
                            60 -> "1 min"
                            else -> "5 min"
                        }
                    },
                    onSelect = onChangeLockTimeout
                )
                Spacer(Modifier.height(14.dp))
                LiquidSecondaryButton(
                    onClick = { onNavigate(TelegriveDestination.PRIVATE_SPACE) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Private Space & Recovery Key")
                }
            }
        }

        // Appearance & Commercial Catalog
        item {
            LiquidSectionHeader(title = "Appearance & Plans")
            Spacer(Modifier.height(8.dp))
            GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                SettingsSwitchRow("Dark Liquid Glass Theme", prefs.darkTheme, onToggleDarkTheme)
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Current Plan", style = MaterialTheme.typography.bodyMedium)
                    LiquidPillBadge(
                        text = "${licenseEvaluation.certificate?.payload?.planName ?: "Kiddo"} • ${licenseEvaluation.status.label}",
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidPrimaryButton(
                        onClick = { onNavigate(TelegriveDestination.PREMIUM) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Premium & Keys")
                    }
                    LiquidSecondaryButton(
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
            LiquidSectionHeader(title = "Software Updates")
            Spacer(Modifier.height(8.dp))
            GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                val stateText = when (updateState) {
                    is UpdateState.Checking -> "Checking for updates..."
                    is UpdateState.UpToDate -> "Telegrive is up to date (v$currentVersionName)"
                    is UpdateState.UpdateAvailable -> "New version v${updateState.metadata.version} available"
                    is UpdateState.Downloading -> "Downloading update (${(updateState.progress * 100).toInt()}%)..."
                    is UpdateState.Verifying -> "Verifying update package..."
                    is UpdateState.ReadyToInstall -> "Ready to install v${updateState.metadata.version}"
                    is UpdateState.InstallationPending -> "Installer launched"
                    is UpdateState.Failed -> "Update check failed"
                    else -> "Automatic & manual update manager"
                }
                Text(
                    text = "Installed v$currentVersionName (Code $currentVersionCode)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stateText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Spacer(Modifier.height(4.dp))
                SettingsSwitchRow("Automatic update checks", prefs.autoCheckUpdates, onToggleAutoCheckUpdates)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidPrimaryButton(
                        onClick = onCheckForUpdates,
                        enabled = updateState !is UpdateState.Checking && updateState !is UpdateState.Downloading,
                        isLoading = updateState is UpdateState.Checking,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("check_updates_button")
                    ) {
                        Text("Check Now")
                    }
                    if (updateState is UpdateState.UpdateAvailable || updateState is UpdateState.ReadyToInstall) {
                        LiquidSecondaryButton(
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

        // Owner Control Center (Backend-Verified Admin Gate)
        item {
            LiquidSectionHeader(title = "Administration")
            Spacer(Modifier.height(8.dp))
            GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Owner Control Center",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Manage APK releases, Telegram update storage, TG-PREM license keys, customer payments, and audit logs. Protected by Firebase Auth owner claims.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                LiquidSecondaryButton(
                    onClick = { onNavigate(TelegriveDestination.OWNER_PANEL) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_owner_panel_button")
                ) {
                    Text("Open Owner Panel")
                }
            }
        }

        // About & Legal
        item {
            LiquidSectionHeader(title = "About & Legal")
            Spacer(Modifier.height(8.dp))
            GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Text("Telegrive v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Made By Kilometres De Vanta • Sign E = mc²",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Creator: Kyaw Zayar Win • Support: ${TelegriveConstants.OWNER_TELEGRAM_HANDLE}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { showPrivacyDialog = true }) { Text("Privacy") }
                    TextButton(onClick = { showTermsDialog = true }) { Text("Terms") }
                    TextButton(onClick = { showOssDialog = true }) { Text("Licenses") }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidSecondaryButton(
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
                    LiquidSecondaryButton(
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
                Spacer(Modifier.height(10.dp))
                LiquidSecondaryButton(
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
        LiquidGlassDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Set App Lock PIN", style = MaterialTheme.typography.titleLarge) },
            dismissButton = {
                LiquidSecondaryButton(onClick = { showPinDialog = false }) { Text("Cancel") }
            },
            confirmButton = {
                LiquidPrimaryButton(
                    onClick = {
                        onConfigurePin(pin)
                        showPinDialog = false
                    },
                    enabled = pin.length >= 4
                ) { Text("Save PIN") }
            }
        ) {
            LiquidTextField(
                value = pin,
                onValueChange = { pin = it.filter { c -> c.isDigit() } },
                label = "Minimum 4 digits",
                placeholder = "••••",
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showPricingEditor) {
        LiquidGlassDialog(
            onDismissRequest = { showPricingEditor = false },
            title = { Text("Configurable Pricing Catalog", style = MaterialTheme.typography.titleLarge) },
            dismissButton = {
                LiquidSecondaryButton(onClick = onResetPricingDefaults) { Text("Reset") }
            },
            confirmButton = {
                LiquidPrimaryButton(onClick = { showPricingEditor = false }) { Text("Done") }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Adjust monthly MMK prices, yearly discounts, promos, or disable tiers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LiquidSectionContainer {
                    pricingTiers.forEachIndexed { index, tier ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tier.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = Formatters.formatMmk(tier.monthlyPriceMmk),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { editingTier = tier }) { Text("Edit") }
                        }
                        if (index < pricingTiers.lastIndex) {
                            LiquidDivider()
                        }
                    }
                }
            }
        }
    }

    editingTier?.let { target ->
        var priceStr by remember(target.id) { mutableStateOf(target.monthlyPriceMmk.toString()) }
        var discountStr by remember(target.id) { mutableStateOf(target.yearlyDiscountPercent.toString()) }
        var promoLabel by remember(target.id) { mutableStateOf(target.promoLabel ?: "") }
        var promoPct by remember(target.id) { mutableStateOf(target.promoDiscountPercent.toString()) }
        var enabled by remember(target.id) { mutableStateOf(target.isEnabled) }

        LiquidGlassDialog(
            onDismissRequest = { editingTier = null },
            title = { Text("Edit ${target.label}", style = MaterialTheme.typography.titleLarge) },
            dismissButton = {
                LiquidSecondaryButton(onClick = { editingTier = null }) { Text("Cancel") }
            },
            confirmButton = {
                LiquidPrimaryButton(onClick = {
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
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidTextField(
                    value = priceStr,
                    onValueChange = { priceStr = it.filter { c -> c.isDigit() } },
                    label = "Monthly Price (MMK)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LiquidTextField(
                    value = discountStr,
                    onValueChange = { discountStr = it.filter { c -> c.isDigit() } },
                    label = "Yearly Discount (%)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LiquidTextField(
                    value = promoLabel,
                    onValueChange = { promoLabel = it },
                    label = "Promo Badge (optional)",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LiquidTextField(
                    value = promoPct,
                    onValueChange = { promoPct = it.filter { c -> c.isDigit() } },
                    label = "Promo Discount (%)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SettingsSwitchRow("Plan Enabled", enabled) { enabled = it }
            }
        }
    }

    if (showPrivacyDialog) {
        LiquidGlassDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Telegrive Privacy Policy", style = MaterialTheme.typography.titleLarge) },
            confirmButton = { LiquidPrimaryButton(onClick = { showPrivacyDialog = false }) { Text("Close") } }
        ) {
            Text(
                text = "1. Zero Developer File Servers: Telegrive communicates directly with Telegram via MTProto (TDLib). Your files, photos, and metadata reside in your own private Telegram cloud and local device database.\n\n" +
                    "2. No Session Collection: Telegrive never collects or transmits your Telegram credentials, 2FA password, or session keys to any developer server.\n\n" +
                    "3. Client-Side Encryption: Enable AES-256-GCM Private Space encryption in Telegrive for end-to-end client-side file encryption before upload.\n\n" +
                    "4. Least-Privilege Permissions: Telegrive uses the Android Photo Picker and Storage Access Framework without requesting broad media storage permissions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showTermsDialog) {
        LiquidGlassDialog(
            onDismissRequest = { showTermsDialog = false },
            title = { Text("Terms of Service", style = MaterialTheme.typography.titleLarge) },
            confirmButton = { LiquidPrimaryButton(onClick = { showTermsDialog = false }) { Text("Close") } }
        ) {
            Text(
                text = "Telegrive is an independent commercial client powered by Telegram MTProto. Usage remains subject to Telegram's own file-size limits (2 GB standard), API rate limits, and Terms of Service.\n\n" +
                    "Premium capacity licenses are issued per Telegram User ID by ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} and verified offline using Ed25519 digital signatures. When a license expires, Telegrive locks premium operations without deleting your cloud files.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showOssDialog) {
        LiquidGlassDialog(
            onDismissRequest = { showOssDialog = false },
            title = { Text("Open-Source Licenses", style = MaterialTheme.typography.titleLarge) },
            confirmButton = { LiquidPrimaryButton(onClick = { showOssDialog = false }) { Text("Close") } }
        ) {
            Text(
                text = "• TDLib (Telegram Database Library) — Boost Software License 1.0\n" +
                    "• AndroidX Jetpack Compose, Room, WorkManager, Biometric, Media3 — Apache License 2.0\n" +
                    "• Kotlinx Serialization & Coroutines — Apache License 2.0\n" +
                    "• Bouncy Castle Crypto (Ed25519) — MIT X11 License\n" +
                    "• ZXing Core — Apache License 2.0\n" +
                    "• Coil — Apache License 2.0",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsInfoRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, color = valueColor)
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
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
