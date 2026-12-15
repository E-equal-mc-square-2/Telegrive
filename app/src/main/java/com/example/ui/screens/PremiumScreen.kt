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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.LicensePlanType
import com.example.domain.model.LicenseStatus
import com.example.domain.model.PricingTier
import com.example.domain.model.SignedLicenseCertificate
import com.example.domain.model.StorageBreakdown
import com.example.domain.model.TelegramUser
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.TelegramBotSalesRouter
import com.example.ui.components.GlassCard
import com.example.ui.components.StorageQuotaCard
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun PremiumScreen(
    user: TelegramUser?,
    evaluation: LicenseEvaluation,
    storageBreakdown: StorageBreakdown,
    pricingTiers: List<PricingTier>,
    licenseHistory: List<SignedLicenseCertificate>,
    onActivateLicense: (String) -> Unit,
    onRestoreLicense: (String) -> Unit,
    onImportRevocationList: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var licenseInput by remember { mutableStateOf("") }
    var revocationInput by remember { mutableStateOf("") }
    var billingCycle by remember { mutableStateOf(LicensePlanType.MONTHLY) }
    var showRevocationBox by remember { mutableStateOf(false) }

    val openOwnerTelegram: () -> Unit = {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(TelegriveConstants.OWNER_TELEGRAM_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
        Unit
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0. Free Plan Advertisement Banner
        item {
            GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Verified,
                        contentDescription = null,
                        tint = StatusEmerald,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Kiddo Forever Free Plan Active",
                            style = MaterialTheme.typography.titleMedium,
                            color = StatusEmerald
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "You have 10 GB free cloud storage active by default — no key required! Explore our upgrade plans below featuring a 🔥 Forever 30% Off Sale on all 50GB+ tiers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 1. LOCKED / EXPIRED / REVOKED banner screen
        if (evaluation.status == LicenseStatus.EXPIRED || evaluation.status == LicenseStatus.REVOKED) {
            item {
                GlassCard(
                    highlighted = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("license_locked_card")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Locked",
                            tint = StatusCoral,
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = if (evaluation.status == LicenseStatus.REVOKED) "License Revoked (Locked)" else "License Expired (Locked)",
                                style = MaterialTheme.typography.titleLarge,
                                color = StatusCoral
                            )
                            Text(
                                text = "Plan: ${evaluation.certificate?.payload?.planName ?: "—"} • Expired: ${Formatters.formatDateOnly(evaluation.certificate?.payload?.expiresAtEpochMs ?: 0L)}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Premium uploads, downloads, and file management are locked. Your local database, metadata, and Telegram channel files remain completely preserved and will never be deleted on expiration.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = openOwnerTelegram,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contact_owner_renew_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Renew via ${TelegriveConstants.OWNER_TELEGRAM_HANDLE}")
                    }
                }
            }
        } else if (evaluation.status == LicenseStatus.EXPIRING_SOON && evaluation.warningBannerMessage != null) {
            item {
                GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = StatusAmber)
                        Spacer(Modifier.width(10.dp))
                        Text(evaluation.warningBannerMessage, color = StatusAmber, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // 2. Current License Status & Storage Breakdown
        item {
            Text("Telegrive Premium", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))

            val cert = evaluation.certificate?.payload
            GlassCard(highlighted = evaluation.isPremiumUnlocked, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (evaluation.isPremiumUnlocked) Icons.Filled.Verified else Icons.Filled.Key,
                            contentDescription = null,
                            tint = if (evaluation.isPremiumUnlocked) StatusEmerald else MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                text = cert?.planName ?: "No Active Plan",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = evaluation.status.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = when (evaluation.status) {
                                    LicenseStatus.ACTIVE -> StatusEmerald
                                    LicenseStatus.EXPIRING_SOON -> StatusAmber
                                    LicenseStatus.EXPIRED, LicenseStatus.REVOKED, LicenseStatus.INVALID -> StatusCoral
                                    LicenseStatus.UNLICENSED -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                    user?.let {
                        Text(
                            text = "UID ${it.userId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (cert != null) {
                    Spacer(Modifier.height(12.dp))
                    Text("License ID: ${cert.licenseId}", style = MaterialTheme.typography.labelSmall)
                    Text("Activated: ${Formatters.formatDateTime(cert.activatedAtEpochMs)}", style = MaterialTheme.typography.labelSmall)
                    Text("Expires: ${Formatters.formatDateTime(cert.expiresAtEpochMs)}", style = MaterialTheme.typography.labelSmall)
                }

                if (!evaluation.errorDetail.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(evaluation.errorDetail, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
                }
            }
        }

        item {
            StorageQuotaCard(
                planLabel = evaluation.certificate?.payload?.planName ?: "Capacity Overview",
                breakdown = storageBreakdown,
                onUpgradeClick = {}
            )
        }

        if (storageBreakdown.byCategoryBytes.isNotEmpty()) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Storage Breakdown by File Type", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    storageBreakdown.byCategoryBytes.forEach { (cat, bytes) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(cat.label, style = MaterialTheme.typography.bodyMedium)
                            Text(Formatters.formatBytes(bytes), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // 3. Activate or Renew License Key
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Activate / Restore License Key", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Licenses are cryptographically bound to your Telegram User ID (Ed25519 offline signature verification). Sign in with the same Telegram account on any device and paste your TGV1 certificate to restore access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = licenseInput,
                    onValueChange = { licenseInput = it },
                    label = { Text("Paste TGV1 token or signed JSON certificate") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("license_key_input")
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onActivateLicense(licenseInput) },
                        enabled = licenseInput.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("activate_license_button")
                    ) {
                        Text("Activate Key")
                    }
                    OutlinedButton(
                        onClick = openOwnerTelegram,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("contact_owner_button")
                    ) {
                        Text("Buy via Telegram")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Official payment & support: ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} • Offline-only license verification cannot guarantee instantaneous remote revocation unless you import a signed revocation list.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = { showRevocationBox = !showRevocationBox }) {
                    Text(if (showRevocationBox) "Hide Revocation List Import" else "Import Signed Revocation List")
                }
                if (showRevocationBox) {
                    OutlinedTextField(
                        value = revocationInput,
                        onValueChange = { revocationInput = it },
                        label = { Text("Signed Revocation List JSON") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { onImportRevocationList(revocationInput) },
                        enabled = revocationInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Verify & Apply Revocation List")
                    }
                }
            }
        }

        // 4. Configurable Storage Plans Catalog
        item {
            Text("Storage Plans", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LicensePlanType.entries.forEach { cycle ->
                    FilterChip(
                        selected = billingCycle == cycle,
                        onClick = { billingCycle = cycle },
                        label = { Text(cycle.label) }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Yearly subscribers get +25% extra off on top of the Forever 30% Off sale!",
                style = MaterialTheme.typography.labelMedium,
                color = StatusEmerald
            )
        }

        items(pricingTiers, key = { it.id }) { tier ->
            GlassCard(
                highlighted = tier.promoLabel != null && tier.isEnabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tier.label, style = MaterialTheme.typography.titleLarge)
                            if (tier.promoLabel != null) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = tier.promoLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StatusAmber
                                )
                            }
                        }
                        val priceText = when (billingCycle) {
                            LicensePlanType.MONTHLY -> "${Formatters.formatMmk(tier.effectiveMonthlyPriceMmk())} / month"
                            LicensePlanType.YEARLY -> {
                                val bonusLabel = if (tier.promoDiscountPercent > 0) {
                                    "+${tier.yearlyDiscountPercent}% extra off"
                                } else {
                                    "${tier.yearlyDiscountPercent}% off"
                                }
                                "${Formatters.formatMmk(tier.effectiveYearlyPriceMmk())} / year ($bonusLabel)"
                            }
                            LicensePlanType.CUSTOM -> if (tier.customPriceMmk != null && tier.customDurationDays != null) {
                                "${Formatters.formatMmk(tier.customPriceMmk)} / ${tier.customDurationDays} days"
                            } else {
                                "Custom duration — contact ${TelegriveConstants.OWNER_TELEGRAM_HANDLE}"
                            }
                        }
                        Text(
                            text = if (tier.isEnabled) priceText else "Unavailable (pending capacity verification)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (tier.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (tier.isEnabled && tier.monthlyPriceMmk > 0L) {
                        val botPlanId = TelegramBotSalesRouter.mapTierToBotPlanId(tier.id, billingCycle)
                        val canOrder = botPlanId != null
                        OutlinedButton(
                            onClick = {
                                if (botPlanId != null) {
                                    val uri = TelegramBotSalesRouter.buildDeepLink(botPlanId)
                                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    runCatching { context.startActivity(intent) }
                                }
                            },
                            enabled = canOrder,
                            modifier = Modifier.testTag("order_button_${tier.id}")
                        ) {
                            Text(if (canOrder) "Order" else "Plan Unavailable")
                        }
                    } else if (tier.monthlyPriceMmk == 0L) {
                        Text(
                            text = "Active",
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusEmerald
                        )
                    }
                }
            }
        }

        // 5. Purchase / Activation History
        if (licenseHistory.isNotEmpty()) {
            item {
                Text("License History", style = MaterialTheme.typography.titleMedium)
            }
            items(licenseHistory, key = { it.payload.licenseId }) { cert ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusEmerald, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(cert.payload.planName, style = MaterialTheme.typography.titleSmall)
                            }
                            Text(
                                text = "ID ${cert.payload.licenseId} • Exp ${Formatters.formatDateOnly(cert.payload.expiresAtEpochMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { onRestoreLicense(cert.payload.licenseId) }) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Restore")
                        }
                    }
                }
            }
        }
    }
}
