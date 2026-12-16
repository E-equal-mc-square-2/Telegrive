package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionContainer
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.components.LiquidTextField
import com.example.ui.components.StorageQuotaCard
import com.example.ui.theme.MonoCodeStyle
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
    modifier: Modifier = Modifier,
    firebaseUserEmail: String? = null,
    onGoogleSignIn: (() -> Unit)? = null,
    onSyncLicenseStatus: (() -> Unit)? = null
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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 0. Free Plan Banner (compact so expired card stays immediately visible on screen)
        item {
            GlassCard(
                highlighted = true,
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(StatusEmerald.copy(alpha = 0.14f))
                            .border(0.75.dp, StatusEmerald.copy(alpha = 0.3f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = StatusEmerald,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Kiddo Forever Free Plan Active",
                            style = MaterialTheme.typography.titleMedium,
                            color = StatusEmerald
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "10 GB free cloud storage is active by default — no key required. Upgrade below with our Forever 30% Off Sale on 50GB+ plans.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 1. LOCKED / EXPIRED / REVOKED banner card
        if (evaluation.status == LicenseStatus.EXPIRED || evaluation.status == LicenseStatus.REVOKED) {
            item {
                GlassCard(
                    highlighted = true,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("license_locked_card")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(StatusCoral.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Locked",
                                tint = StatusCoral,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (evaluation.status == LicenseStatus.REVOKED) "License Revoked (Locked)" else "License Expired (Locked)",
                                style = MaterialTheme.typography.titleLarge,
                                color = StatusCoral
                            )
                            Text(
                                text = "Plan: ${evaluation.certificate?.payload?.planName ?: "—"} • Expired: ${Formatters.formatDateOnly(evaluation.certificate?.payload?.expiresAtEpochMs ?: 0L)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Premium uploads, downloads, and file management are locked. Your local database, metadata, and cloud files remain completely preserved.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    LiquidPrimaryButton(
                        onClick = openOwnerTelegram,
                        containerColor = StatusCoral,
                        contentColor = Color(0xFF1F0606),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contact_owner_renew_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Renew via ${TelegriveConstants.OWNER_TELEGRAM_HANDLE}")
                    }
                }
            }
        } else if (evaluation.status == LicenseStatus.EXPIRING_SOON && evaluation.warningBannerMessage != null) {
            item {
                GlassCard(highlighted = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = StatusAmber)
                        Spacer(Modifier.width(10.dp))
                        Text(evaluation.warningBannerMessage, color = StatusAmber, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // 2. Current License Status & Storage Breakdown
        item {
            LiquidSectionHeader(title = "Telegrive Premium")
            Spacer(Modifier.height(8.dp))

            val cert = evaluation.certificate?.payload
            GlassCard(
                highlighted = evaluation.isPremiumUnlocked,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    (if (evaluation.isPremiumUnlocked) StatusEmerald else MaterialTheme.colorScheme.primary)
                                        .copy(alpha = 0.14f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (evaluation.isPremiumUnlocked) Icons.Rounded.Verified else Icons.Rounded.Key,
                                contentDescription = null,
                                tint = if (evaluation.isPremiumUnlocked) StatusEmerald else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = cert?.planName ?: "No Paid Plan",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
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
                        LiquidPillBadge(
                            text = "UID ${it.userId}",
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (cert != null) {
                    Spacer(Modifier.height(14.dp))
                    LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                    Spacer(Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("License ID", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(cert.licenseId, style = MonoCodeStyle, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Activated", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Formatters.formatDateTime(cert.activatedAtEpochMs), style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Expires", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Formatters.formatDateTime(cert.expiresAtEpochMs), style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (!evaluation.errorDetail.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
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
                LiquidSectionHeader(title = "Storage by File Type")
                Spacer(Modifier.height(6.dp))
                val entries = storageBreakdown.byCategoryBytes.entries.toList()
                LiquidSectionContainer {
                    entries.forEachIndexed { index, (cat, bytes) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(cat.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = Formatters.formatBytes(bytes),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (index < entries.lastIndex) {
                            LiquidDivider()
                        }
                    }
                }
            }
        }

        // 3. Activate or Restore License Key
        item {
            GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Activate or Restore License Key",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Enter a backend-issued TG-PREM-... key (requires Google Sign-In) or an offline signed TGV1 certificate. Ed25519 signature verification stays strictly enforced on-device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (onGoogleSignIn != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (!firebaseUserEmail.isNullOrBlank()) {
                                    "Google Account: $firebaseUserEmail"
                                } else {
                                    "Google Sign-In required for TG-PREM keys"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (!firebaseUserEmail.isNullOrBlank()) StatusEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        if (firebaseUserEmail.isNullOrBlank()) {
                            LiquidSecondaryButton(
                                onClick = onGoogleSignIn,
                                modifier = Modifier.testTag("premium_google_signin_button")
                            ) {
                                Text("Sign In")
                            }
                        } else if (onSyncLicenseStatus != null) {
                            TextButton(onClick = onSyncLicenseStatus) {
                                Text("Sync Status")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                LiquidTextField(
                    value = licenseInput,
                    onValueChange = { licenseInput = it },
                    inputTestTag = "license_key_input",
                    label = "TG-PREM Key, TGV1 Token, or Signed JSON",
                    placeholder = "TG-PREM-... or TGV1....",
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiquidPrimaryButton(
                        onClick = { onActivateLicense(licenseInput) },
                        enabled = licenseInput.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("activate_license_button")
                    ) {
                        Text("Activate Key")
                    }
                    LiquidSecondaryButton(
                        onClick = openOwnerTelegram,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("contact_owner_button")
                    ) {
                        Text("Support")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Support: ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} • Cryptographic verification stays strictly on-device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = { showRevocationBox = !showRevocationBox }) {
                    Text(if (showRevocationBox) "Hide Revocation List" else "Import Signed Revocation List")
                }
                if (showRevocationBox) {
                    LiquidTextField(
                        value = revocationInput,
                        onValueChange = { revocationInput = it },
                        label = "Signed Revocation List JSON",
                        singleLine = false,
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LiquidSecondaryButton(
                        onClick = { onImportRevocationList(revocationInput) },
                        enabled = revocationInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Verify & Apply Revocation List")
                    }
                }
            }
        }

        // 4. Storage Plans Catalog
        item {
            LiquidSectionHeader(title = "Storage Plans")
            Spacer(Modifier.height(10.dp))
            LiquidSegmentedControl(
                options = LicensePlanType.entries,
                selectedOption = billingCycle,
                labelProvider = { it.label },
                onSelect = { billingCycle = it }
            )
            Spacer(Modifier.height(10.dp))
            LiquidPillBadge(
                text = "Yearly saves +25% extra on top of Forever 30% Off",
                color = StatusEmerald,
                icon = Icons.Rounded.LocalOffer
            )
        }

        items(pricingTiers, key = { it.id }) { tier ->
            val cleanPromo = tier.promoLabel?.replace("🔥", "")?.trim()?.takeIf { it.isNotEmpty() }
            GlassCard(
                highlighted = cleanPromo != null && tier.isEnabled,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tier.label,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (cleanPromo != null) {
                            Spacer(Modifier.height(6.dp))
                            LiquidPillBadge(
                                text = cleanPromo,
                                color = StatusAmber,
                                icon = Icons.Rounded.LocalOffer
                            )
                        }
                        Spacer(Modifier.height(8.dp))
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
                            style = MaterialTheme.typography.titleSmall,
                            color = if (tier.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (tier.isEnabled && tier.monthlyPriceMmk > 0L) {
                        val botPlanId = TelegramBotSalesRouter.mapTierToBotPlanId(tier.id, billingCycle)
                        val canOrder = botPlanId != null
                        if (canOrder) {
                            LiquidPrimaryButton(
                                onClick = {
                                    val uri = TelegramBotSalesRouter.buildDeepLink(botPlanId!!)
                                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier.testTag("order_button_${tier.id}")
                            ) {
                                Text("Order")
                            }
                        } else {
                            LiquidSecondaryButton(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.testTag("order_button_${tier.id}")
                            ) {
                                Text("Unavailable")
                            }
                        }
                    } else if (tier.monthlyPriceMmk == 0L) {
                        LiquidPillBadge(
                            text = "Active",
                            color = StatusEmerald,
                            icon = Icons.Rounded.CheckCircle
                        )
                    }
                }
            }
        }

        // 5. License History
        if (licenseHistory.isNotEmpty()) {
            item {
                LiquidSectionHeader(title = "License History")
                Spacer(Modifier.height(6.dp))
                LiquidSectionContainer {
                    licenseHistory.forEachIndexed { index, cert ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusEmerald, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(cert.payload.planName, style = MaterialTheme.typography.titleSmall)
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "ID ${cert.payload.licenseId} • Exp ${Formatters.formatDateOnly(cert.payload.expiresAtEpochMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { onRestoreLicense(cert.payload.licenseId) }) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Restore")
                            }
                        }
                        if (index < licenseHistory.lastIndex) {
                            LiquidDivider()
                        }
                    }
                }
            }
        }
    }
}
