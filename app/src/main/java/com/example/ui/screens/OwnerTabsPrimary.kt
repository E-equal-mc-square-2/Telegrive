package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.remote.AppConfigDoc
import com.example.data.remote.CustomerDoc
import com.example.data.remote.DashboardStatsDto
import com.example.data.remote.ParsedApkMetadata
import com.example.data.remote.ReleaseDoc
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.LicensePlanType
import com.example.domain.model.PricingTier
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
fun OwnerOverviewTab(
    stats: DashboardStatsDto?,
    appConfig: AppConfigDoc?,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onJumpToTab: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidSectionHeader(title = "Executive Overview")
            LiquidSecondaryButton(onClick = onRefresh, enabled = !isBusy) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh metrics")
                Spacer(Modifier.width(6.dp))
                Text("Refresh")
            }
        }

        GlassCard(highlighted = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Text("Paid Revenue", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(
                text = Formatters.formatMmk(stats?.paidRevenueMmk ?: 0L),
                style = MaterialTheme.typography.headlineMedium,
                color = StatusEmerald
            )
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StatChip("Active", (stats?.activeLicenses ?: 0).toString(), StatusEmerald)
                StatChip("Expiring ≤3d", (stats?.expiringSoonLicenses ?: 0).toString(), StatusAmber)
                StatChip("Expired/Rev", ((stats?.expiredLicenses ?: 0) + (stats?.revokedLicenses ?: 0)).toString(), StatusCoral)
                StatChip("Unused", (stats?.unusedLicenses ?: 0).toString(), MaterialTheme.colorScheme.primary)
            }
        }

        GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Text("App Release & Storage Queue", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OverviewRow("Latest Version", "v${appConfig?.latestVersionName ?: stats?.latestVersionName ?: "1.0.0"} (Code ${appConfig?.latestVersionCode ?: stats?.latestVersionCode ?: 0})")
            LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
            OverviewRow("Auto-Update Feed", if (appConfig?.updatesEnabled == true) "Enabled" else "Paused")
            LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
            OverviewRow("Total Customers", (stats?.totalCustomers ?: 0).toString())
            LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
            OverviewRow(
                "Telegram Transfer Queue",
                "Pending ${stats?.pendingTelegramJobs ?: 0} • Failed ${stats?.failedTelegramJobs ?: 0}"
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidPrimaryButton(onClick = { onJumpToTab(1) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Publish, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("App Updates")
                }
                LiquidSecondaryButton(onClick = { onJumpToTab(2) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Key, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Gen Keys")
                }
            }
        }
    }
}

@Composable
fun OwnerAppUpdatesTab(
    releases: List<ReleaseDoc>,
    appConfig: AppConfigDoc?,
    parsedApk: ParsedApkMetadata?,
    uploadProgress: Float?,
    isBusy: Boolean,
    onInspectApkUri: (Uri) -> Unit,
    onClearApk: () -> Unit,
    onUploadApk: (Uri, String, String, String, Boolean, Int, Boolean) -> Unit,
    onPublishRelease: (String, Boolean?, Int?) -> Unit,
    onDisableRelease: (String) -> Unit,
    onSetLatest: (String, Boolean?, Int?) -> Unit,
    onProcessTelegramApk: (String) -> Unit
) {
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var releaseName by remember(parsedApk) {
        mutableStateOf(parsedApk?.let { "Telegrive v${it.versionName}" } ?: "")
    }
    var releaseNotes by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf("production") }
    var mandatoryUpdate by remember { mutableStateOf(false) }
    var minSupportedCode by remember { mutableStateOf((appConfig?.minimumSupportedVersionCode ?: 1).toString()) }
    var autoPublish by remember { mutableStateOf(false) }

    val apkPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pickedUri = uri
            onInspectApkUri(uri)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LiquidSectionHeader(title = "Method A — Upload APK via App")
        GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Max 250 MB • Verified package com.telegrive.mm.app • Stages temporarily in Firebase Storage then moves permanently to your Private Telegram Update Channel.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            LiquidSecondaryButton(
                onClick = {
                    apkPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("owner_pick_apk_button")
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (parsedApk == null) "Select Telegrive APK (.apk)" else "Change APK (${parsedApk.fileName})")
            }

            if (parsedApk != null && pickedUri != null) {
                Spacer(Modifier.height(10.dp))
                LiquidPillBadge(
                    text = "v${parsedApk.versionName} (Code ${parsedApk.versionCode}) • ${Formatters.formatBytes(parsedApk.sizeBytes)}",
                    color = StatusEmerald,
                    icon = Icons.Rounded.CheckCircle
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "SHA-256: ${parsedApk.sha256.take(24)}...",
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                LiquidSegmentedControl(
                    options = listOf("production", "beta"),
                    selectedOption = channel,
                    labelProvider = { if (it == "beta") "Beta Channel" else "Production" },
                    onSelect = { channel = it }
                )
                Spacer(Modifier.height(10.dp))
                LiquidTextField(
                    value = releaseName,
                    onValueChange = { releaseName = it },
                    label = "Release Title",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LiquidTextField(
                    value = releaseNotes,
                    onValueChange = { releaseNotes = it },
                    label = "Release Notes / Changelog",
                    singleLine = false,
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LiquidTextField(
                    value = minSupportedCode,
                    onValueChange = { minSupportedCode = it.filter { ch -> ch.isDigit() } },
                    label = "Minimum Supported Version Code",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mandatory Update", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = mandatoryUpdate, onCheckedChange = { mandatoryUpdate = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-Publish after Telegram Transfer", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = autoPublish, onCheckedChange = { autoPublish = it })
                }

                if (uploadProgress != null) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { uploadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Uploading ${(uploadProgress * 100).toInt()}%...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidSecondaryButton(
                        onClick = {
                            pickedUri = null
                            onClearApk()
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Clear")
                    }
                    LiquidPrimaryButton(
                        onClick = {
                            onUploadApk(
                                pickedUri!!,
                                releaseName,
                                releaseNotes,
                                channel,
                                mandatoryUpdate,
                                minSupportedCode.toIntOrNull() ?: 1,
                                autoPublish
                            )
                        },
                        enabled = !isBusy,
                        isLoading = isBusy,
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("owner_upload_apk_button")
                    ) {
                        Text("Upload & Stage")
                    }
                }
            }
        }

        LiquidSectionHeader(title = "Release History & Method B Bot Releases (${releases.size})")
        if (releases.isEmpty()) {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "No releases recorded yet. Upload via Method A above or forward an APK to @Telegrive_Update_Bot.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            releases.forEach { rel ->
                val isCurrentLatest = appConfig?.latestReleaseId == rel.id
                GlassCard(highlighted = isCurrentLatest, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${rel.releaseName} (Code ${rel.versionCode})", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${rel.channel.uppercase()} • ${rel.sourceType} • ${Formatters.formatBytes(rel.apkSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LiquidPillBadge(
                            text = if (isCurrentLatest) "LATEST" else rel.status.uppercase(),
                            color = when {
                                isCurrentLatest || rel.status == "published" -> StatusEmerald
                                rel.status.contains("fail") || rel.status == "disabled" -> StatusCoral
                                else -> StatusAmber
                            }
                        )
                    }
                    if (rel.failureReason.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(rel.failureReason, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (rel.telegramFileId.isNotBlank() && rel.apkSha256.isBlank()) {
                            LiquidSecondaryButton(
                                onClick = { onProcessTelegramApk(rel.id) },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Verify Bot APK") }
                        }
                        if (rel.telegramFileId.isNotBlank() && rel.apkSha256.isNotBlank() && rel.status != "published") {
                            LiquidPrimaryButton(
                                onClick = { onPublishRelease(rel.id, rel.mandatoryUpdate, rel.minimumSupportedVersionCode) },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Publish") }
                        }
                        if (rel.status == "published" && !isCurrentLatest) {
                            LiquidPrimaryButton(
                                onClick = { onSetLatest(rel.id, rel.mandatoryUpdate, rel.minimumSupportedVersionCode) },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Set Latest") }
                        }
                        if (rel.status != "disabled") {
                            LiquidSecondaryButton(
                                onClick = { onDisableRelease(rel.id) },
                                tint = StatusCoral,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Disable") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OwnerPremiumKeysTab(
    isBusy: Boolean,
    pricingTiers: List<PricingTier> = DefaultPricingCatalog.initialTiers,
    onGenerateKeys: (Int, String, String, String, Long, Int, Long, String, Long, String) -> Unit
) {
    val paidTiers = remember(pricingTiers) { pricingTiers.filter { it.monthlyPriceMmk > 0L } }
    var selectedTier by remember { mutableStateOf(paidTiers.firstOrNull() ?: DefaultPricingCatalog.initialTiers[1]) }
    var planType by remember { mutableStateOf(LicensePlanType.MONTHLY) }
    var quantityText by remember { mutableStateOf("1") }
    var customDaysText by remember { mutableStateOf("30") }
    var paymentStatus by remember { mutableStateOf("paid") }
    var amountMmkText by remember(selectedTier, planType) {
        mutableStateOf(
            when (planType) {
                LicensePlanType.MONTHLY -> selectedTier.effectiveMonthlyPriceMmk().toString()
                LicensePlanType.YEARLY -> selectedTier.effectiveYearlyPriceMmk().toString()
                LicensePlanType.CUSTOM -> (selectedTier.customPriceMmk ?: selectedTier.effectiveMonthlyPriceMmk()).toString()
            }
        )
    }
    var note by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LiquidSectionHeader(title = "Generate TG-PREM Keys")
        GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Keys are SHA-256 hashed before Firestore storage. Raw keys appear once after creation so you can send them via Telegram or copy safely.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Text("Plan Tier: ${selectedTier.label}", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                paidTiers.take(4).forEach { tier ->
                    val shortName = tier.label.substringAfter("(").substringBefore(")")
                    LiquidSecondaryButton(
                        onClick = { selectedTier = tier },
                        tint = if (selectedTier.id == tier.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(shortName, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                paidTiers.drop(4).take(4).forEach { tier ->
                    val shortName = tier.label.substringAfter("(").substringBefore(")")
                    LiquidSecondaryButton(
                        onClick = { selectedTier = tier },
                        tint = if (selectedTier.id == tier.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(shortName, maxLines = 1)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            LiquidSegmentedControl(
                options = LicensePlanType.entries,
                selectedOption = planType,
                labelProvider = { it.label },
                onSelect = { planType = it }
            )

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidTextField(
                    value = quantityText,
                    onValueChange = { quantityText = it.filter { c -> c.isDigit() } },
                    label = "Quantity (1-100)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                LiquidTextField(
                    value = if (planType == LicensePlanType.CUSTOM) customDaysText else if (planType == LicensePlanType.YEARLY) "365" else "30",
                    onValueChange = { customDaysText = it.filter { c -> c.isDigit() } },
                    label = "Duration (Days)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            LiquidSegmentedControl(
                options = listOf("paid", "pending"),
                selectedOption = paymentStatus,
                labelProvider = { if (it == "paid") "Paid" else "Pending" },
                onSelect = { paymentStatus = it }
            )
            Spacer(Modifier.height(8.dp))
            LiquidTextField(
                value = amountMmkText,
                onValueChange = { amountMmkText = it.filter { c -> c.isDigit() } },
                label = "Payment Amount (MMK)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            LiquidTextField(
                value = note,
                onValueChange = { note = it },
                label = "Customer / Promo Note (Optional)",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            LiquidPrimaryButton(
                onClick = {
                    val qty = (quantityText.toIntOrNull() ?: 1).coerceIn(1, 100)
                    val days = when (planType) {
                        LicensePlanType.MONTHLY -> 30
                        LicensePlanType.YEARLY -> 365
                        LicensePlanType.CUSTOM -> (customDaysText.toIntOrNull() ?: 30).coerceAtLeast(1)
                    }
                    onGenerateKeys(
                        qty,
                        selectedTier.id,
                        selectedTier.label,
                        planType.name,
                        selectedTier.quotaBytes,
                        days,
                        0L,
                        paymentStatus,
                        amountMmkText.toLongOrNull() ?: 0L,
                        note
                    )
                },
                enabled = !isBusy,
                isLoading = isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("owner_generate_keys_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Generate License Key(s)")
            }
        }
    }
}

@Composable
fun OwnerCustomersTab(
    customers: List<CustomerDoc>,
    isBusy: Boolean,
    onUpdatePaymentStatus: (String?, String?, String, Long?, String?) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var filterStatus by remember { mutableStateOf("all") }
    var selectedCustomer by remember { mutableStateOf<CustomerDoc?>(null) }

    val filtered = remember(customers, search, filterStatus) {
        customers.filter { c ->
            val matchFilter = filterStatus == "all" || c.paymentStatus.equals(filterStatus, ignoreCase = true)
            val q = search.trim().lowercase()
            val matchQuery = q.isEmpty() ||
                c.displayName.lowercase().contains(q) ||
                c.email.lowercase().contains(q) ||
                c.telegramUsername.lowercase().contains(q) ||
                c.telegramUserId.toString().contains(q)
            matchFilter && matchQuery
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LiquidSectionHeader(title = "Customers (${filtered.size})")
        LiquidSearchBar(
            query = search,
            onQueryChange = { search = it },
            placeholder = "Search Telegram ID, email, or name"
        )
        LiquidSegmentedControl(
            options = listOf("all", "paid", "pending", "refunded"),
            selectedOption = filterStatus,
            labelProvider = { it.replaceFirstChar { c -> c.uppercase() } },
            onSelect = { filterStatus = it }
        )

        if (filtered.isEmpty()) {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "No matching customers yet. Customers appear automatically when users redeem TG-PREM keys.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LiquidSectionContainer {
                filtered.forEachIndexed { idx, cust ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cust.displayName.ifBlank { "Telegram ${cust.telegramUserId}" }, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "TG ${cust.telegramUserId} • ${cust.activePlanName.ifBlank { "No Plan" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${cust.email} • Paid ${Formatters.formatMmk(cust.totalPaidMmk)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            LiquidPillBadge(
                                text = cust.paymentStatus.uppercase(),
                                color = when (cust.paymentStatus) {
                                    "paid" -> StatusEmerald
                                    "pending" -> StatusAmber
                                    else -> StatusCoral
                                }
                            )
                            TextButton(onClick = { selectedCustomer = cust }) {
                                Text("Manage")
                            }
                        }
                    }
                    if (idx < filtered.lastIndex) LiquidDivider()
                }
            }
        }
    }

    selectedCustomer?.let { target ->
        var nextStatus by remember(target.id) { mutableStateOf(target.paymentStatus) }
        var paidMmk by remember(target.id) { mutableStateOf(target.totalPaidMmk.toString()) }
        var notes by remember(target.id) { mutableStateOf(target.notes) }

        LiquidGlassDialog(
            onDismissRequest = { selectedCustomer = null },
            title = { Text(target.displayName.ifBlank { "Customer" }, style = MaterialTheme.typography.titleLarge) },
            dismissButton = { LiquidSecondaryButton(onClick = { selectedCustomer = null }) { Text("Cancel") } },
            confirmButton = {
                LiquidPrimaryButton(
                    enabled = !isBusy,
                    onClick = {
                        onUpdatePaymentStatus(
                            target.id,
                            target.activeLicenseId.takeIf { it.isNotBlank() },
                            nextStatus,
                            paidMmk.toLongOrNull(),
                            notes
                        )
                        selectedCustomer = null
                    }
                ) { Text("Save") }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Telegram User ID: ${target.telegramUserId}", style = MonoCodeStyle)
                LiquidSegmentedControl(
                    options = listOf("paid", "pending", "rejected", "refunded"),
                    selectedOption = nextStatus,
                    labelProvider = { it.replaceFirstChar { c -> c.uppercase() } },
                    onSelect = { nextStatus = it }
                )
                LiquidTextField(
                    value = paidMmk,
                    onValueChange = { paidMmk = it.filter { c -> c.isDigit() } },
                    label = "Total Paid (MMK)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LiquidTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = "Owner Notes",
                    singleLine = false,
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OverviewRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}
