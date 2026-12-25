package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.PricingTier
import com.example.domain.model.TelegriveConstants
import com.example.security.Ed25519LicenseVerifier
import com.example.security.Ed25519OfflineKeyIssuer
import com.example.security.KeyCheckReport
import com.example.security.OfflineIssuedKeyRecord
import com.example.security.OfflineKeyIssueRequest
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSearchBar
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.components.LiquidTextField
import com.example.ui.components.isDarkGlassTheme
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

private val PAYMENT_METHODS = listOf("KBZPay", "WavePay", "AYA Pay", "CB Pay", "Cash / Promo")
private val QUICK_MONTH_PRESETS = listOf(1, 3, 6, 12, 24, 36)

@Composable
fun OfflineKeyStudioScreen(
    pricingTiers: List<PricingTier>,
    hasPrivateSigningKey: Boolean,
    publicKeySpkiBase64: String?,
    currentInstallationId: String,
    issuedKeys: List<OfflineIssuedKeyRecord>,
    latestIssuedKey: OfflineIssuedKeyRecord?,
    onGenerateKeypair: () -> Unit,
    onImportPrivateKey: (String) -> Unit,
    onIssueOfflineKey: (OfflineKeyIssueRequest) -> Unit,
    onClearLatestIssuedKey: () -> Unit,
    onToggleRevocation: (String, Boolean) -> Unit,
    onCopySensitive: (String, String) -> Unit,
    onNotify: (String) -> Unit,
    onOpenFirebaseOwnerPanel: (() -> Unit)? = null,
    isOwner: Boolean = true,
    onInspectKey: ((String, String?) -> KeyCheckReport)? = null,
    onActivateLicense: ((String) -> Unit)? = null,
    isKeystoreProtected: Boolean = false,
    onExportEncryptedBackup: ((String) -> Result<String>)? = null,
    onImportEncryptedBackup: ((String, String) -> Unit)? = null,
    onInspectKeyWithUid: ((String, String?, Long?) -> KeyCheckReport)? = null,
    modifier: Modifier = Modifier
) {
    if (!isOwner) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassCard(
                highlighted = true,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("key_studio_owner_locked_card")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, contentDescription = "Locked", tint = StatusCoral, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Owner Access Only", style = MaterialTheme.typography.titleLarge, color = StatusCoral)
                        Text(
                            text = "Key Studio is locked exclusively to Owner Telegram ID ${TelegriveConstants.OWNER_TELEGRAM_USER_ID} (${TelegriveConstants.OWNER_TELEGRAM_HANDLE}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        return
    }

    val context = LocalContext.current
    val dark = isDarkGlassTheme()
    val selectableTiers = remember(pricingTiers) {
        val paid = pricingTiers.filter { it.monthlyPriceMmk > 0L }
        paid.ifEmpty { DefaultPricingCatalog.initialTiers.filter { it.monthlyPriceMmk > 0L } }
    }

    var studioTab by remember { mutableIntStateOf(0) }

    // Generator state
    var isCustomTierSelected by remember { mutableStateOf(false) }
    var selectedTier by remember(selectableTiers) {
        mutableStateOf(
            selectableTiers.firstOrNull { it.id == "tier_500gb" } ?: selectableTiers.first()
        )
    }
    var planDropdownExpanded by remember { mutableStateOf(false) }
    var customPlanName by remember { mutableStateOf("Custom Cloud") }
    var customQuotaGbText by remember {
        mutableStateOf(((selectedTier.quotaBytes / DefaultPricingCatalog.GB).coerceAtLeast(1L)).toString())
    }
    var customLicenseIdText by remember {
        mutableStateOf(Ed25519OfflineKeyIssuer.generateLicenseId(selectedTier.id))
    }

    var customerTelegramIdText by remember { mutableStateOf("") }
    var customerPhone by remember { mutableStateOf("") }
    var monthsText by remember { mutableStateOf("1") }
    var extraDaysText by remember { mutableStateOf("0") }
    var showOptionalDetails by remember { mutableStateOf(false) }
    var customerName by remember { mutableStateOf("") }
    var customerHandle by remember { mutableStateOf("") }
    var amountMmkText by remember { mutableStateOf("") }
    var amountManuallyEdited by remember { mutableStateOf(false) }
    var paymentMethod by remember { mutableStateOf(PAYMENT_METHODS.first()) }
    var paymentMethodExpanded by remember { mutableStateOf(false) }
    var paymentRef by remember { mutableStateOf("") }
    var lockToSpecificDevice by remember { mutableStateOf(false) }
    var customDeviceIdText by remember { mutableStateOf("") }
    var ownerNote by remember { mutableStateOf("") }
    var previewTimestampMs by remember { mutableStateOf(System.currentTimeMillis()) }

    // Checker state
    var checkerKeyInput by remember { mutableStateOf("") }
    var checkerPhoneInput by remember { mutableStateOf("") }
    var checkerTelegramIdInput by remember { mutableStateOf("") }
    var checkerReport by remember { mutableStateOf<KeyCheckReport?>(null) }

    var showVaultDialog by remember { mutableStateOf(false) }
    var ledgerSearch by remember { mutableStateOf("") }

    var pendingFileExport by remember { mutableStateOf<String?>(null) }
    val exportDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val content = pendingFileExport
        pendingFileExport = null
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                onNotify("Saved file successfully.")
            }.onFailure { err ->
                onNotify("Could not save file: ${err.localizedMessage}")
            }
        }
    }

    val runCheck: (String, String?, Long?) -> KeyCheckReport = { raw, phone, tgUid ->
        when {
            onInspectKeyWithUid != null -> onInspectKeyWithUid(raw, phone, tgUid)
            onInspectKey != null -> onInspectKey(raw, phone)
            else -> Ed25519OfflineKeyIssuer.inspectAndVerifyKey(
                rawTokenOrBase64 = raw,
                testPhoneNumber = phone,
                revokedLicenseIds = emptySet(),
                additionalTrustedPublicKeys = listOfNotNull(publicKeySpkiBase64),
                currentInstallationId = currentInstallationId,
                testTelegramUserId = tgUid
            )
        }
    }

    val effectiveMonths = monthsText.toIntOrNull()?.coerceIn(0, 120) ?: 1
    val effectiveExtraDays = extraDaysText.toIntOrNull()?.coerceIn(0, 3650) ?: 0
    val effectiveTierId = if (isCustomTierSelected) "tier_custom" else selectedTier.id
    val parsedQuotaGb = customQuotaGbText.toLongOrNull()?.coerceIn(1L, 1_000_000L)
        ?: (selectedTier.quotaBytes / DefaultPricingCatalog.GB).coerceAtLeast(1L)
    val effectiveQuotaBytes = parsedQuotaGb * DefaultPricingCatalog.GB
    val effectivePlanLabel = if (isCustomTierSelected) {
        "${customPlanName.ifBlank { "Custom Cloud" }} ($parsedQuotaGb GB)"
    } else if (effectiveQuotaBytes != selectedTier.quotaBytes) {
        "${selectedTier.label.substringBefore(" (")} (${Formatters.formatBytes(effectiveQuotaBytes)})"
    } else {
        selectedTier.label
    }

    LaunchedEffect(selectedTier, isCustomTierSelected, monthsText, customQuotaGbText) {
        if (!amountManuallyEdited) {
            val suggested = if (isCustomTierSelected || effectiveQuotaBytes != selectedTier.quotaBytes) {
                parsedQuotaGb * 80L * effectiveMonths.coerceAtLeast(1)
            } else {
                Ed25519OfflineKeyIssuer.suggestMmkPrice(selectedTier, effectiveMonths.coerceAtLeast(1))
            }
            amountMmkText = suggested.toString()
        }
    }

    val normalizedPhone = remember(customerPhone) {
        Ed25519OfflineKeyIssuer.normalizePhoneForBinding(customerPhone)
    }
    val parsedTelegramUserId = customerTelegramIdText.trim().toLongOrNull() ?: 0L
    val currentIssueRequest = remember(
        effectiveTierId,
        effectivePlanLabel,
        effectiveQuotaBytes,
        customerPhone,
        parsedTelegramUserId,
        customLicenseIdText,
        effectiveMonths,
        effectiveExtraDays,
        customerName,
        customerHandle,
        amountMmkText,
        paymentMethod,
        paymentRef,
        lockToSpecificDevice,
        customDeviceIdText,
        ownerNote,
        previewTimestampMs
    ) {
        OfflineKeyIssueRequest(
            tierId = effectiveTierId,
            planName = effectivePlanLabel,
            quotaBytes = effectiveQuotaBytes,
            phoneNumber = customerPhone,
            telegramUserId = parsedTelegramUserId,
            customLicenseId = customLicenseIdText,
            durationMonths = effectiveMonths,
            extraDays = effectiveExtraDays,
            customerName = customerName,
            customerHandle = customerHandle,
            amountMmk = amountMmkText.toLongOrNull() ?: 0L,
            paymentMethod = paymentMethod,
            paymentRef = paymentRef,
            boundDeviceIdRaw = if (lockToSpecificDevice) customDeviceIdText else "",
            note = ownerNote,
            nowEpochMs = previewTimestampMs
        )
    }
    val payloadPreview = remember(currentIssueRequest) {
        runCatching { Ed25519OfflineKeyIssuer.buildLicensePayloadPreview(currentIssueRequest) }.getOrNull()
    }

    val filteredIssuedKeys = remember(issuedKeys, ledgerSearch) {
        val q = ledgerSearch.trim().lowercase()
        if (q.isEmpty()) issuedKeys else issuedKeys.filter { rec ->
            rec.licenseId.lowercase().contains(q) ||
                rec.phoneNumberDisplay.lowercase().contains(q) ||
                rec.telegramUserId.toString().contains(q) ||
                rec.customerName.lowercase().contains(q) ||
                rec.customerHandle.lowercase().contains(q) ||
                rec.planName.lowercase().contains(q)
        }
    }

    val displayPublicKey = publicKeySpkiBase64?.takeIf { it.isNotBlank() }
        ?: Ed25519LicenseVerifier.configuredPublicKeyBase64()
    val pubFingerprint = remember(displayPublicKey) {
        Ed25519OfflineKeyIssuer.publicKeyFingerprintSha256(displayPublicKey)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Card
        item {
            GlassCard(highlighted = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                .border(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VpnKey,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Ed25519 License Studio", style = MaterialTheme.typography.headlineSmall)
                            Text(
                                text = "Canonical KDV1 Signer • PubKey $pubFingerprint",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusEmerald
                            )
                        }
                    }
                    LiquidPillBadge(
                        text = if (hasPrivateSigningKey) "KEY READY" else "NO KEY",
                        color = if (hasPrivateSigningKey) StatusEmerald else StatusCoral,
                        icon = if (hasPrivateSigningKey) Icons.Rounded.VerifiedUser else Icons.Rounded.Key
                    )
                }
                Spacer(Modifier.height(10.dp))
                LiquidSegmentedControl(
                    options = listOf(0, 1, 2),
                    selectedOption = studioTab,
                    labelProvider = { idx ->
                        when (idx) {
                            0 -> "Generator"
                            1 -> "Checker"
                            else -> "History (${issuedKeys.size})"
                        }
                    },
                    onSelect = { studioTab = it },
                    modifier = Modifier.testTag("studio_tab_switcher")
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidSecondaryButton(
                        onClick = { showVaultDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("offline_studio_vault_button")
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Key Vault & Backup")
                    }
                    LiquidSecondaryButton(
                        onClick = {
                            pendingFileExport = Ed25519OfflineKeyIssuer.formatPublicKeyExportDocument(displayPublicKey)
                            exportDocumentLauncher.launch("kiloodrive_ed25519_public_key.txt")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export PubKey")
                    }
                }
                if (onOpenFirebaseOwnerPanel != null) {
                    Spacer(Modifier.height(6.dp))
                    LiquidSecondaryButton(
                        onClick = onOpenFirebaseOwnerPanel,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Back to Owner Control Center")
                    }
                }
            }
        }

        // TAB 0: License Generator
        if (studioTab == 0) {
            if (!hasPrivateSigningKey) {
                item {
                    GlassCard(highlighted = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Private Signing Key Required", style = MaterialTheme.typography.titleMedium, color = StatusCoral)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "No Ed25519 private signing key is loaded in this device's Keystore vault. Generate a new keypair or restore an encrypted KDKEY1 backup before signing licenses.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        LiquidPrimaryButton(
                            onClick = { showVaultDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open Key Vault & Generate Key")
                        }
                    }
                }
            }

            item {
                LiquidSectionHeader(title = "Ed25519 Offline License Generator")
                Spacer(Modifier.height(8.dp))
                GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    // 1. Plan Dropdown & Custom Quota
                    Text(
                        text = "1. Premium Plan & Custom Storage Quota",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (dark) MaterialTheme.colorScheme.surface.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.85f))
                                .border(0.85.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .clickable { planDropdownExpanded = true }
                                .padding(horizontal = 14.dp, vertical = 14.dp)
                                .testTag("offline_plan_dropdown"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = effectivePlanLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Quota: ${Formatters.formatBytes(effectiveQuotaBytes)} • Ed25519 Canonical v3",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ArrowDropDown,
                                contentDescription = "Select storage plan",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        DropdownMenu(
                            expanded = planDropdownExpanded,
                            onDismissRequest = { planDropdownExpanded = false }
                        ) {
                            selectableTiers.forEach { tier ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(tier.label, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                text = "${Formatters.formatMmk(tier.effectiveMonthlyPriceMmk())}/mo",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    },
                                    onClick = {
                                        isCustomTierSelected = false
                                        selectedTier = tier
                                        customQuotaGbText = (tier.quotaBytes / DefaultPricingCatalog.GB).coerceAtLeast(1L).toString()
                                        customLicenseIdText = Ed25519OfflineKeyIssuer.generateLicenseId(tier.id)
                                        amountManuallyEdited = false
                                        planDropdownExpanded = false
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Custom Plan Size (Enter GB)", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "Custom plan name, storage quota & expiration",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                },
                                onClick = {
                                    isCustomTierSelected = true
                                    customLicenseIdText = Ed25519OfflineKeyIssuer.generateLicenseId("tier_custom")
                                    amountManuallyEdited = false
                                    planDropdownExpanded = false
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isCustomTierSelected) {
                            LiquidTextField(
                                value = customPlanName,
                                onValueChange = { customPlanName = it },
                                label = "Custom Plan Title",
                                singleLine = true,
                                modifier = Modifier.weight(1.3f)
                            )
                        }
                        LiquidTextField(
                            value = customQuotaGbText,
                            onValueChange = {
                                customQuotaGbText = it.filter { c -> c.isDigit() }
                                amountManuallyEdited = false
                            },
                            inputTestTag = "offline_quota_gb_input",
                            label = "Storage Quota (GB)",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    LiquidTextField(
                        value = customLicenseIdText,
                        onValueChange = { customLicenseIdText = it },
                        inputTestTag = "offline_license_id_input",
                        label = "License ID",
                        placeholder = "KD-CUSTOM-XXXX",
                        singleLine = true,
                        trailing = {
                            IconButton(
                                onClick = {
                                    customLicenseIdText = Ed25519OfflineKeyIssuer.generateLicenseId(effectiveTierId)
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Randomize license ID")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(12.dp))

                    // 2. Expiration Duration
                    LiquidTextField(
                        value = monthsText,
                        onValueChange = {
                            monthsText = it.filter { c -> c.isDigit() }
                            amountManuallyEdited = false
                        },
                        inputTestTag = "offline_months_input",
                        label = "2. Duration (Months)",
                        placeholder = "1",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QUICK_MONTH_PRESETS.forEach { preset ->
                            val active = monthsText == preset.toString()
                            LiquidSecondaryButton(
                                onClick = {
                                    monthsText = preset.toString()
                                    amountManuallyEdited = false
                                },
                                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("${preset}M", maxLines = 1)
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // 3. Optional Account & Phone Binding
                    Text(
                        text = "3. Optional Bindings (Telegram Account / Phone / Device)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LiquidTextField(
                        value = customerTelegramIdText,
                        onValueChange = { customerTelegramIdText = it.filter { c -> c.isDigit() } },
                        inputTestTag = "offline_telegram_id_input",
                        label = "Optional Telegram User ID",
                        placeholder = "Leave blank for any Telegram account",
                        leadingIcon = Icons.Rounded.Person,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LiquidTextField(
                        value = customerPhone,
                        onValueChange = { customerPhone = it },
                        inputTestTag = "offline_phone_input",
                        label = "Optional Customer Phone (Normalized Lock)",
                        placeholder = "+959xxxxxxxxx or leave blank",
                        leadingIcon = Icons.Rounded.PhoneAndroid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (normalizedPhone.length >= 7) {
                        Spacer(Modifier.height(6.dp))
                        LiquidPillBadge(
                            text = "Phone-Bound: +$normalizedPhone",
                            color = StatusEmerald,
                            icon = Icons.Rounded.Shield
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Optional Device Install ID Binding", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Pin license to one specific app installation.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = lockToSpecificDevice, onCheckedChange = { lockToSpecificDevice = it })
                    }
                    if (lockToSpecificDevice) {
                        Spacer(Modifier.height(8.dp))
                        LiquidTextField(
                            value = customDeviceIdText,
                            onValueChange = { customDeviceIdText = it },
                            label = "Target Install ID",
                            placeholder = "tgv_inst_...",
                            singleLine = true,
                            trailing = {
                                TextButton(onClick = { customDeviceIdText = currentInstallationId }) {
                                    Text("This Device")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    LiquidTextField(
                        value = ownerNote,
                        onValueChange = { ownerNote = it },
                        inputTestTag = "offline_note_input",
                        label = "License Note (Cryptographically Signed)",
                        placeholder = "Customer remark / receipt memo",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Collapsible Extra Buyer & Bonus Days
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        onClick = { showOptionalDetails = !showOptionalDetails },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = if (showOptionalDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (showOptionalDetails) "Hide Bonus Days & Buyer Ledger Fields" else "Bonus Days, Buyer Handle & Payment Log")
                    }

                    if (showOptionalDetails) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LiquidTextField(
                                value = customerName,
                                onValueChange = { customerName = it },
                                label = "Buyer Name",
                                placeholder = "e.g. Aung Aung",
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            LiquidTextField(
                                value = customerHandle,
                                onValueChange = { customerHandle = it },
                                label = "Telegram @handle",
                                placeholder = "@username",
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LiquidTextField(
                                value = extraDaysText,
                                onValueChange = { extraDaysText = it.filter { c -> c.isDigit() } },
                                label = "Extra Bonus Days",
                                placeholder = "0",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            LiquidTextField(
                                value = amountMmkText,
                                onValueChange = {
                                    amountMmkText = it.filter { c -> c.isDigit() }
                                    amountManuallyEdited = true
                                },
                                label = "Amount Paid (MMK)",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1.2f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(modifier = Modifier.weight(1f)) {
                                Column {
                                    Text(
                                        text = "Payment",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (dark) MaterialTheme.colorScheme.surface.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.85f))
                                            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                            .clickable { paymentMethodExpanded = true }
                                            .padding(horizontal = 12.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(paymentMethod, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Payment method", modifier = Modifier.size(18.dp))
                                    }
                                }
                                DropdownMenu(
                                    expanded = paymentMethodExpanded,
                                    onDismissRequest = { paymentMethodExpanded = false }
                                ) {
                                    PAYMENT_METHODS.forEach { method ->
                                        DropdownMenuItem(
                                            text = { Text(method) },
                                            onClick = {
                                                paymentMethod = method
                                                paymentMethodExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                            LiquidTextField(
                                value = paymentRef,
                                onValueChange = { paymentRef = it },
                                label = "Tx Ref",
                                placeholder = "Last 6 digits",
                                singleLine = true,
                                modifier = Modifier.weight(1.2f)
                            )
                        }
                    }

                    // Live Signed Payload Preview
                    if (payloadPreview != null) {
                        Spacer(Modifier.height(12.dp))
                        LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                        Spacer(Modifier.height(10.dp))
                        Text("License Payload Preview (Signed v3)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = buildString {
                                appendLine("ID: ${payloadPreview.licenseId} • Plan: ${payloadPreview.planName}")
                                appendLine("Quota: ${Formatters.formatBytes(payloadPreview.quotaBytes)} (${payloadPreview.quotaBytes} B)")
                                appendLine("Expires: ${Formatters.formatDateTime(payloadPreview.expiresAtEpochMs)}")
                                append(
                                    "Bindings: " + listOfNotNull(
                                        payloadPreview.telegramUserId.takeIf { it > 0L }?.let { "UID=$it" },
                                        payloadPreview.boundPhoneHash.takeIf { it.isNotEmpty() }?.let { "PhoneHash=${it.take(8)}..." },
                                        payloadPreview.boundDeviceIdHash.takeIf { it.isNotEmpty() }?.let { "DeviceHash=${it.take(8)}..." }
                                    ).ifEmpty { listOf("Portable (No Account/Device Lock)") }.joinToString(", ")
                                )
                            },
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    val phoneValid = customerPhone.isBlank() || normalizedPhone.length >= 7
                    LiquidPrimaryButton(
                        onClick = {
                            previewTimestampMs = System.currentTimeMillis()
                            onIssueOfflineKey(
                                currentIssueRequest.copy(nowEpochMs = previewTimestampMs)
                            )
                            customLicenseIdText = Ed25519OfflineKeyIssuer.generateLicenseId(effectiveTierId)
                        },
                        enabled = hasPrivateSigningKey && phoneValid && (effectiveMonths > 0 || effectiveExtraDays > 0),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("offline_generate_key_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Generate Signed Ed25519 License")
                    }
                }
            }
        }

        // TAB 1: Checker
        if (studioTab == 1) {
            item {
                LicenseCheckerSection(
                    checkerKeyInput = checkerKeyInput,
                    checkerPhoneInput = checkerPhoneInput,
                    checkerTelegramIdInput = checkerTelegramIdInput,
                    latestIssuedKey = latestIssuedKey,
                    issuedKeys = issuedKeys,
                    checkerReport = checkerReport,
                    onKeyInputChange = {
                        checkerKeyInput = it
                        checkerReport = if (it.isNotBlank()) {
                            runCheck(it, checkerPhoneInput.ifBlank { null }, checkerTelegramIdInput.toLongOrNull())
                        } else {
                            null
                        }
                    },
                    onPhoneInputChange = {
                        checkerPhoneInput = it
                        if (checkerKeyInput.isNotBlank()) {
                            checkerReport = runCheck(checkerKeyInput, it.ifBlank { null }, checkerTelegramIdInput.toLongOrNull())
                        }
                    },
                    onTelegramIdInputChange = {
                        checkerTelegramIdInput = it
                        if (checkerKeyInput.isNotBlank()) {
                            checkerReport = runCheck(checkerKeyInput, checkerPhoneInput.ifBlank { null }, it.toLongOrNull())
                        }
                    },
                    onRunVerify = {
                        checkerReport = runCheck(
                            checkerKeyInput,
                            checkerPhoneInput.ifBlank { null },
                            checkerTelegramIdInput.toLongOrNull()
                        )
                    },
                    onLoadLastKey = { rec ->
                        checkerKeyInput = rec.token
                        checkerPhoneInput = rec.phoneNumberDisplay
                        checkerTelegramIdInput = rec.telegramUserId.takeIf { it > 0L }?.toString().orEmpty()
                        checkerReport = runCheck(
                            rec.token,
                            rec.phoneNumberDisplay.ifBlank { null },
                            rec.telegramUserId.takeIf { it > 0L }
                        )
                    },
                    onCopySensitive = onCopySensitive,
                    onNotify = onNotify,
                    onActivateLicense = onActivateLicense
                )
            }
        }

        // TAB 2: History
        if (studioTab == 2) {
            item {
                LiquidSectionHeader(title = "Local License Generation History (${issuedKeys.size})")
                Spacer(Modifier.height(8.dp))
                LiquidSearchBar(
                    query = ledgerSearch,
                    onQueryChange = { ledgerSearch = it },
                    placeholder = "Search ID, Telegram UID, phone, name, or plan"
                )
            }

            if (filteredIssuedKeys.isEmpty()) {
                item {
                    GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = if (issuedKeys.isEmpty()) {
                                "No offline licenses generated on this device yet. Use the Generator tab to sign your first Ed25519 KDV1 license."
                            } else {
                                "No issued licenses match \"$ledgerSearch\"."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(filteredIssuedKeys, key = { it.licenseId }) { rec ->
                    IssuedLicenseHistoryCard(
                        rec = rec,
                        onCheck = { selected ->
                            checkerKeyInput = selected.token
                            checkerPhoneInput = selected.phoneNumberDisplay
                            checkerTelegramIdInput = selected.telegramUserId.takeIf { it > 0L }?.toString().orEmpty()
                            checkerReport = runCheck(
                                selected.token,
                                selected.phoneNumberDisplay.ifBlank { null },
                                selected.telegramUserId.takeIf { it > 0L }
                            )
                            studioTab = 1
                        },
                        onCopySensitive = onCopySensitive,
                        onExportLicenseFile = { selected ->
                            pendingFileExport = Ed25519OfflineKeyIssuer.formatLicenseExportText(selected)
                            exportDocumentLauncher.launch("${selected.licenseId}.txt")
                        },
                        onSend = { selected -> sendKeyToBuyerTelegram(context, selected) },
                        onToggleRevocation = onToggleRevocation,
                        onNotify = onNotify
                    )
                }
            }
        }
    }

    if (showVaultDialog) {
        OwnerKeyVaultDialog(
            hasPrivateSigningKey = hasPrivateSigningKey,
            isKeystoreProtected = isKeystoreProtected,
            publicKeySpkiBase64 = publicKeySpkiBase64,
            onDismiss = { showVaultDialog = false },
            onGenerateKeypair = onGenerateKeypair,
            onImportPrivateKey = onImportPrivateKey,
            onExportEncryptedBackup = onExportEncryptedBackup,
            onImportEncryptedBackup = onImportEncryptedBackup,
            onCopySensitive = onCopySensitive,
            onNotify = onNotify
        )
    }

    latestIssuedKey?.let { rec ->
        GeneratedLicenseResultDialog(
            rec = rec,
            onDismiss = onClearLatestIssuedKey,
            onCopySensitive = onCopySensitive,
            onExportLicenseFile = { selected ->
                pendingFileExport = Ed25519OfflineKeyIssuer.formatLicenseExportText(selected)
                exportDocumentLauncher.launch("${selected.licenseId}.txt")
            },
            onVerifyInChecker = { selected ->
                checkerKeyInput = selected.token
                checkerPhoneInput = selected.phoneNumberDisplay
                checkerTelegramIdInput = selected.telegramUserId.takeIf { it > 0L }?.toString().orEmpty()
                checkerReport = runCheck(
                    selected.token,
                    selected.phoneNumberDisplay.ifBlank { null },
                    selected.telegramUserId.takeIf { it > 0L }
                )
                studioTab = 1
                onClearLatestIssuedKey()
            },
            onNotify = onNotify
        )
    }
}
