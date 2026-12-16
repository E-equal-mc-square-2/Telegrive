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
    firebaseUser: FirebaseUser?,
    ownerRepository: OwnerRepository,
    pricingTiers: List<PricingTier>,
    backendBaseUrl: String,
    onSaveBackendBaseUrl: (String) -> Unit,
    onGoogleSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onSendPasswordReset: (String) -> Unit,
    onCopySensitive: (String, String) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uid = firebaseUser?.uid.orEmpty()
    val email = firebaseUser?.email.orEmpty()

    val ownerVm: OwnerViewModel = viewModel(
        key = "owner_panel_$uid",
        factory = viewModelFactory {
            initializer {
                OwnerViewModel(
                    ownerRepo = ownerRepository,
                    currentUid = uid,
                    currentEmail = email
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
    var resetEmailInput by remember(email) { mutableStateOf(email) }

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
                            text = stringResource(R.string.owner_control_center_title),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = if (email.isNotBlank()) email else "Protected Admin Session",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (firebaseUser != null) {
                    LiquidSecondaryButton(
                        onClick = onSignOut,
                        tint = StatusCoral,
                        modifier = Modifier.testTag("owner_sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.owner_sign_out))
                    }
                }
            }
        }

        when (val state = accessState) {
            is OwnerAccessUiState.SignedOut -> {
                item {
                    GlassCard(highlighted = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Owner Sign-In Required", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Sign in with your authorized Owner Google account. Every action is enforced by Firebase Auth custom claims (owner: true), Firebase App Check, and Firestore security rules.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        LiquidPrimaryButton(
                            onClick = onGoogleSignIn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("owner_google_signin_button")
                        ) {
                            Text(stringResource(R.string.owner_google_signin))
                        }
                        Spacer(Modifier.height(14.dp))
                        LiquidTextField(
                            value = resetEmailInput,
                            onValueChange = { resetEmailInput = it },
                            label = "Account Recovery Email",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        LiquidSecondaryButton(
                            onClick = { onSendPasswordReset(resetEmailInput) },
                            enabled = resetEmailInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.LockReset, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.owner_send_password_reset))
                        }
                    }
                }
            }

            is OwnerAccessUiState.Verifying -> {
                item {
                    GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("Verifying Owner custom claims with backend...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            is OwnerAccessUiState.Denied -> {
                item {
                    GlassCard(highlighted = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Owner Access Denied", style = MaterialTheme.typography.titleLarge, color = StatusCoral)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "First-time setup? Enter your OWNER_BOOTSTRAP_SECRET (configured in Firebase Secret Manager) or sign in with your configured OWNER_EMAIL to provision the owner: true custom claim.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        LiquidTextField(
                            value = bootstrapSecretInput,
                            onValueChange = { bootstrapSecretInput = it },
                            label = "Owner Bootstrap Secret (First-Time Provisioning)",
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LiquidSecondaryButton(
                                onClick = { ownerVm.verifyOwnerSession() },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) { Text("Re-Verify") }
                            LiquidPrimaryButton(
                                onClick = { ownerVm.bootstrapOwner(bootstrapSecretInput) },
                                enabled = !isBusy,
                                isLoading = isBusy,
                                modifier = Modifier
                                    .weight(1.2f)
                                    .testTag("owner_bootstrap_button")
                            ) { Text("Bootstrap Owner") }
                        }
                    }
                }
            }

            is OwnerAccessUiState.Verified -> {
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
                        onCopySensitive("Telegrive License Keys", rawText)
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
                                putExtra(Intent.EXTRA_TEXT, "Telegrive Premium Key(s):\n$rawText")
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
