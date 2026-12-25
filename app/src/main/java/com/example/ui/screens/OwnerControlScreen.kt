package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.remote.OwnerRepository
import com.example.domain.model.PricingTier
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidTextField
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.example.data.ai.PricingAiUiState
import com.example.data.remote.ParsedApkMetadata
import com.example.domain.model.PriceAnnouncement
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.TelegramChannelAppUpdate
import com.example.domain.telegram.TelegramChannelOption
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.components.isDarkGlassTheme
import com.example.ui.viewmodel.OwnerAccessUiState
import com.example.ui.viewmodel.OwnerViewModel
import com.google.firebase.auth.FirebaseUser

private val OWNER_TAB_TITLES = listOf(
    "Overview",
    "App Updates",
    "Premium Keys",
    "Customers",
    "Licenses",
    "Telegram",
    "Settings",
    "Logs"
)

@Composable
fun OwnerControlScreen(
    ownerRepository: OwnerRepository,
    pricingTiers: List<PricingTier>,
    backendBaseUrl: String,
    onSaveBackendBaseUrl: (String) -> Unit,
    onCopySensitive: (String, String) -> Unit,
    onNotify: (String) -> Unit,
    onOpenOfflineKeyStudio: (() -> Unit)? = null,
    isTelegramOwner: Boolean = false,
    selectedUpdateChannelId: Long = 0L,
    availableChannels: List<TelegramChannelOption> = emptyList(),
    channelUpdates: List<TelegramChannelAppUpdate> = emptyList(),
    parsedChannelApk: ParsedApkMetadata? = null,
    channelUploadProgress: Float? = null,
    isChannelBusy: Boolean = false,
    onRefreshUpdateChannels: () -> Unit = {},
    onSelectUpdateChannel: (Long) -> Unit = {},
    onCreateUpdateChannel: () -> Unit = {},
    onInspectChannelApkUri: (Uri) -> Unit = {},
    onClearChannelApk: () -> Unit = {},
    onPublishChannelApk: (String, String, Boolean, Int, String) -> Unit = { _, _, _, _, _ -> },
    pricingAiState: PricingAiUiState = PricingAiUiState.Idle,
    onCalculatePricingWithAi: (String) -> Unit = {},
    onClearPricingAiProposal: () -> Unit = {},
    onPublishPricingAndAnnouncement: (List<PricingTier>, PriceAnnouncement) -> Unit = { _, _ -> },
    hasPrivateSigningKey: Boolean = false,
    isKeystoreProtected: Boolean = false,
    ownerPublicKeySpki: String = "",
    issuedOfflineLicensesCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val hasFirebaseSession = ownerRepository.hasSignedInUser()
    val ownerVm: OwnerViewModel = viewModel(
        key = "owner_panel_tg_${TelegriveConstants.OWNER_TELEGRAM_USER_ID}_fb_$hasFirebaseSession",
        factory = viewModelFactory {
            initializer {
                OwnerViewModel(
                    ownerRepo = ownerRepository,
                    currentUid = if (hasFirebaseSession) {
                        TelegriveConstants.OWNER_TELEGRAM_USER_ID.toString()
                    } else {
                        ""
                    },
                    currentEmail = "owner@kiloodrive.mm"
                )
            }
        }
    )

    val accessState by ownerVm.accessState.collectAsStateWithLifecycle()
    val appConfig by ownerVm.appConfig.collectAsStateWithLifecycle()
    val releases by ownerVm.releases.collectAsStateWithLifecycle()
    val licenses by ownerVm.licenses.collectAsStateWithLifecycle()
    val customers by ownerVm.customers.collectAsStateWithLifecycle()
    val releaseJobs by ownerVm.releaseJobs.collectAsStateWithLifecycle()
    val auditLogs by ownerVm.auditLogs.collectAsStateWithLifecycle()
    val stats by ownerVm.dashboardStats.collectAsStateWithLifecycle()
    val health by ownerVm.systemHealth.collectAsStateWithLifecycle()
    val tgConn by ownerVm.telegramConnection.collectAsStateWithLifecycle()
    val parsedApk by ownerVm.parsedApk.collectAsStateWithLifecycle()
    val uploadProgress by ownerVm.uploadProgress.collectAsStateWithLifecycle()
    val generatedBatch by ownerVm.generatedKeysBatch.collectAsStateWithLifecycle()
    val isBusy by ownerVm.isBusy.collectAsStateWithLifecycle()
    val statusBanner by ownerVm.statusBanner.collectAsStateWithLifecycle()

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            onNotify(msg)
            ownerVm.clearBanner()
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var bootstrapSecretInput by remember { mutableStateOf("") }
    var showFirebaseOptionalSection by remember { mutableStateOf(!isTelegramOwner) }

    var channelDropdownExpanded by remember { mutableStateOf(false) }
    var releaseTitleInput by remember(parsedChannelApk) {
        mutableStateOf(parsedChannelApk?.let { "KilooDrive v${it.versionName}" } ?: "")
    }
    var releaseNotesInput by remember { mutableStateOf("") }
    var releaseTrack by remember { mutableStateOf("production") }
    var releaseMandatory by remember { mutableStateOf(false) }
    var releaseMinCode by remember { mutableStateOf("1") }

    val channelApkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onInspectChannelApkUri(uri)
        }
    }

    val effectivePubKey = ownerPublicKeySpki.ifBlank {
        com.example.security.Ed25519LicenseVerifier.configuredPublicKeyBase64()
    }
    val pubKeyFingerprint = remember(effectivePubKey) {
        com.example.security.Ed25519OfflineKeyIssuer.publicKeyFingerprintSha256(effectivePubKey)
    }
    val exportPubKeyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val doc = com.example.security.Ed25519OfflineKeyIssuer.formatPublicKeyExportDocument(effectivePubKey)
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(doc.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                onNotify("Exported Ed25519 public verification key.")
            }.onFailure { err ->
                onNotify("Failed to export public key: ${err.localizedMessage}")
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AdminPanelSettings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (isTelegramOwner) "Owner Update & Control" else stringResource(R.string.owner_control_center_title),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = if (isTelegramOwner) {
                                "Owner Verified • Telegram ID ${TelegriveConstants.OWNER_TELEGRAM_USER_ID}"
                            } else {
                                "Protected Admin Session"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isTelegramOwner) StatusEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (isTelegramOwner) {
            item {
                LiquidSectionHeader(title = "Private Telegram Update Channel")
                Spacer(Modifier.height(8.dp))
                val dark = isDarkGlassTheme()
                val activeChannel = availableChannels.firstOrNull { it.channelId == selectedUpdateChannelId }
                GlassCard(highlighted = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Publish APK Updates via Telegram",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Upload new KilooDrive APKs directly to your Private Telegram Update Channel — no GitHub Releases or Firebase Blaze required.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))

                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (dark) MaterialTheme.colorScheme.surface.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.85f))
                                .border(0.85.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .clickable { channelDropdownExpanded = true }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeChannel?.title
                                        ?: if (selectedUpdateChannelId != 0L) "Private Update Channel Selected" else "No Update Channel Selected",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = if (selectedUpdateChannelId != 0L) {
                                        "Ready • ${channelUpdates.size} published release(s)"
                                    } else {
                                        "Tap to choose or create a private channel"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selectedUpdateChannelId != 0L) StatusEmerald else StatusAmber
                                )
                            }
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Select channel")
                        }
                        DropdownMenu(
                            expanded = channelDropdownExpanded,
                            onDismissRequest = { channelDropdownExpanded = false }
                        ) {
                            availableChannels.forEach { ch ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (ch.isUpdateChannel) "${ch.title} (Official)" else ch.title,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    },
                                    onClick = {
                                        onSelectUpdateChannel(ch.channelId)
                                        channelDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidSecondaryButton(
                            onClick = onCreateUpdateChannel,
                            enabled = !isChannelBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Create Channel")
                        }
                        LiquidSecondaryButton(
                            onClick = onRefreshUpdateChannels,
                            enabled = !isChannelBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Refresh")
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                    Spacer(Modifier.height(12.dp))

                    LiquidSecondaryButton(
                        onClick = {
                            channelApkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                        },
                        enabled = !isChannelBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("owner_channel_pick_apk_button")
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (parsedChannelApk == null) "Select KilooDrive APK (.apk)"
                            else "Change APK (${parsedChannelApk.fileName})"
                        )
                    }

                    if (parsedChannelApk != null) {
                        Spacer(Modifier.height(10.dp))
                        LiquidPillBadge(
                            text = "v${parsedChannelApk.versionName} (Code ${parsedChannelApk.versionCode}) • ${Formatters.formatBytes(parsedChannelApk.sizeBytes)}",
                            color = StatusEmerald,
                            icon = Icons.Rounded.CheckCircle
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "SHA-256: ${parsedChannelApk.sha256.take(28)}...",
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        LiquidSegmentedControl(
                            options = listOf("production", "beta"),
                            selectedOption = releaseTrack,
                            labelProvider = { if (it == "beta") "Beta Track" else "Production" },
                            onSelect = { releaseTrack = it }
                        )
                        Spacer(Modifier.height(10.dp))
                        LiquidTextField(
                            value = releaseTitleInput,
                            onValueChange = { releaseTitleInput = it },
                            label = "Release Title",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        LiquidTextField(
                            value = releaseNotesInput,
                            onValueChange = { releaseNotesInput = it },
                            label = "Release Notes",
                            singleLine = false,
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        LiquidTextField(
                            value = releaseMinCode,
                            onValueChange = { releaseMinCode = it.filter { c -> c.isDigit() } },
                            label = "Minimum Supported Version Code",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Mandatory Update", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = releaseMandatory, onCheckedChange = { releaseMandatory = it })
                        }
                        if (channelUploadProgress != null) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { channelUploadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LiquidSecondaryButton(
                                onClick = onClearChannelApk,
                                enabled = !isChannelBusy,
                                modifier = Modifier.weight(0.8f)
                            ) {
                                Text("Clear")
                            }
                            LiquidPrimaryButton(
                                onClick = {
                                    onPublishChannelApk(
                                        releaseTitleInput,
                                        releaseNotesInput,
                                        releaseMandatory,
                                        releaseMinCode.toIntOrNull() ?: 1,
                                        releaseTrack
                                    )
                                },
                                enabled = !isChannelBusy,
                                isLoading = isChannelBusy,
                                modifier = Modifier
                                    .weight(1.6f)
                                    .testTag("owner_channel_publish_button")
                            ) {
                                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Publish to Channel")
                            }
                        }
                    }

                    if (channelUpdates.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                        Spacer(Modifier.height(10.dp))
                        Text("Published in Private Channel", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        channelUpdates.take(5).forEach { rel ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${rel.envelope.releaseName} (Code ${rel.envelope.versionCode})",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = "${Formatters.formatBytes(rel.envelope.apkSizeBytes)} • ${Formatters.formatDateOnly(rel.envelope.publishedAtEpochMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                LiquidPillBadge(
                                    text = if (rel.envelope.mandatoryUpdate) "MANDATORY" else rel.envelope.channel.uppercase(),
                                    color = if (rel.envelope.mandatoryUpdate) StatusCoral else StatusEmerald
                                )
                            }
                        }
                    }
                }
            }
        }

        if (onOpenOfflineKeyStudio != null) {
            item {
                GlassCard(highlighted = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ed25519 Offline License System", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "PubKey Fingerprint: $pubKeyFingerprint • $issuedOfflineLicensesCount issued",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LiquidPillBadge(
                            text = if (hasPrivateSigningKey) {
                                if (isKeystoreProtected) "KEYSTORE READY" else "KEY READY"
                            } else {
                                "KEY REQUIRED"
                            },
                            color = if (hasPrivateSigningKey) StatusEmerald else StatusAmber
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Sign canonical KDV1 offline licenses with your hardware-wrapped private key, preview payloads, export .txt keys/public keys, and manage encrypted backups.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidSecondaryButton(
                            onClick = {
                                onCopySensitive("KilooDrive Ed25519 Public Key", effectivePubKey)
                                onNotify("Copied Ed25519 public key.")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy PubKey")
                        }
                        LiquidSecondaryButton(
                            onClick = { exportPubKeyLauncher.launch("kiloodrive_ed25519_public_key.txt") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Export PubKey .txt")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    LiquidPrimaryButton(
                        onClick = onOpenOfflineKeyStudio,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("owner_open_offline_studio_button")
                    ) {
                        Text("Open License Generator & Checker")
                    }
                }
            }
        }

        if (isTelegramOwner) {
            item {
                OwnerPricingAiSection(
                    pricingTiers = pricingTiers,
                    pricingAiState = pricingAiState,
                    isBusy = isBusy || isChannelBusy,
                    onCalculateWithAi = onCalculatePricingWithAi,
                    onClearProposal = onClearPricingAiProposal,
                    onPublishPricing = onPublishPricingAndAnnouncement
                )
            }
        }

    val effectiveAccessState = if (isTelegramOwner) {
        OwnerAccessUiState.Verified(
            uid = TelegriveConstants.OWNER_TELEGRAM_USER_ID.toString(),
            email = "owner@telegram.org",
            expiresAtEpochMs = System.currentTimeMillis() + 86400000L * 365L
        )
    } else {
        accessState
    }

    when (effectiveAccessState) {
        is OwnerAccessUiState.SignedOut,
        is OwnerAccessUiState.Denied -> {
            val deniedMsg = if (effectiveAccessState is OwnerAccessUiState.Denied) effectiveAccessState.message else "Telegram owner verification required."
            item {
                GlassCard(highlighted = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("Telegram Owner Verification", style = MaterialTheme.typography.titleLarge, color = StatusCoral)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = deniedMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Owner session is authenticated via Telegram ID ${TelegriveConstants.OWNER_TELEGRAM_USER_ID} (@E_equal_mc_squared).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    LiquidPrimaryButton(
                        onClick = { ownerVm.verifyOwnerSession() },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth().testTag("owner_reverify_button")
                    ) { Text("Verify Telegram Owner") }
                }
            }
        }

        is OwnerAccessUiState.Verifying -> {
            item {
                GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Verifying Telegram Owner session...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        is OwnerAccessUiState.Verified -> {
            val state = effectiveAccessState
                item {
                    GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LiquidPillBadge(
                                text = "OWNER CLAIM VERIFIED",
                                color = StatusEmerald,
                                icon = Icons.Rounded.VerifiedUser
                            )
                            Text(
                                text = "Session exp ${Formatters.formatDateTime(state.expiresAtEpochMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OWNER_TAB_TITLES.forEachIndexed { idx, title ->
                            val active = selectedTab == idx
                            if (active) {
                                LiquidPrimaryButton(
                                    onClick = { selectedTab = idx },
                                    modifier = Modifier.testTag("owner_tab_$idx")
                                ) {
                                    Text(title)
                                }
                            } else {
                                LiquidSecondaryButton(
                                    onClick = { selectedTab = idx },
                                    modifier = Modifier.testTag("owner_tab_$idx")
                                ) {
                                    Text(title)
                                }
                            }
                        }
                    }
                }

                item {
                    when (selectedTab) {
                        0 -> OwnerOverviewTab(
                            stats = stats,
                            appConfig = appConfig,
                            isBusy = isBusy,
                            onRefresh = { ownerVm.refreshOperationalMetrics() },
                            onJumpToTab = { selectedTab = it }
                        )
                        1 -> OwnerAppUpdatesTab(
                            releases = releases,
                            appConfig = appConfig,
                            parsedApk = parsedApk,
                            uploadProgress = uploadProgress,
                            isBusy = isBusy,
                            onInspectApkUri = ownerVm::inspectApkUri,
                            onClearApk = ownerVm::clearParsedApk,
                            onUploadApk = ownerVm::uploadApkRelease,
                            onPublishRelease = ownerVm::publishRelease,
                            onDisableRelease = ownerVm::disableRelease,
                            onSetLatest = ownerVm::setLatestRelease,
                            onProcessTelegramApk = ownerVm::processTelegramApk
                        )
                        2 -> OwnerPremiumKeysTab(
                            isBusy = isBusy,
                            pricingTiers = pricingTiers,
                            onGenerateKeys = ownerVm::generateLicenseKeys
                        )
                        3 -> OwnerCustomersTab(
                            customers = customers,
                            isBusy = isBusy,
                            onUpdatePaymentStatus = ownerVm::updatePaymentStatus
                        )
                        4 -> OwnerLicensesTab(
                            licenses = licenses,
                            isBusy = isBusy,
                            onRevokeOrLock = ownerVm::revokeLicense,
                            onExtend = ownerVm::extendLicense,
                            onRenew = ownerVm::renewLicense,
                            onResetBinding = ownerVm::resetBinding
                        )
                        5 -> OwnerTelegramStorageTab(
                            telegramConnection = tgConn,
                            systemHealth = health,
                            releaseJobs = releaseJobs,
                            isBusy = isBusy,
                            onCheckConnection = ownerVm::checkTelegramConnection,
                            onRetryJob = ownerVm::retryReleaseJob
                        )
                        6 -> OwnerSystemSettingsTab(
                            appConfig = appConfig,
                            systemHealth = health,
                            backendBaseUrl = backendBaseUrl,
                            isBusy = isBusy,
                            onSaveBackendBaseUrl = onSaveBackendBaseUrl,
                            onSaveAppConfig = ownerVm::saveAppConfig
                        )
                        else -> OwnerAuditLogsTab(logs = auditLogs)
                    }
                }
            }
        }
    }

    generatedBatch?.let { batch ->
        val rawText = remember(batch) {
            batch.keys.joinToString("\n") { "${it.rawKey} (${it.planName} • ${it.planType})" }
        }
        LiquidGlassDialog(
            onDismissRequest = { ownerVm.clearGeneratedKeysBatch() },
            title = { Text("Generated ${batch.count} Key(s)", style = MaterialTheme.typography.titleLarge) },
            dismissButton = {
                LiquidSecondaryButton(
                    onClick = {
                        onCopySensitive("KilooDrive License Keys", rawText)
                        onNotify("Copied raw key(s) securely.")
                    }
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy All")
                }
            },
            confirmButton = {
                LiquidPrimaryButton(
                    onClick = {
                        val shareIntent = Intent.createChooser(
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "KilooDrive Premium Key(s):\n$rawText")
                            },
                            "Send License Key"
                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        runCatching { context.startActivity(shareIntent) }
                        ownerVm.clearGeneratedKeysBatch()
                    }
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Share")
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Save or send these keys now — Firestore only stores their irreversible SHA-256 hash.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusAmber
                )
                batch.keys.take(10).forEach { item ->
                    Text(item.rawKey, style = MonoCodeStyle)
                }
                if (batch.keys.size > 10) {
                    Text("+${batch.keys.size - 10} more keys (use Copy All).", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
