package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.LicenseStatus
import com.example.security.Ed25519OfflineKeyIssuer
import com.example.security.KeyCheckReport
import com.example.security.OfflineIssuedKeyRecord
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidTextField
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
internal fun LicenseCheckerSection(
    checkerKeyInput: String,
    checkerPhoneInput: String,
    checkerTelegramIdInput: String,
    latestIssuedKey: OfflineIssuedKeyRecord?,
    issuedKeys: List<OfflineIssuedKeyRecord>,
    checkerReport: KeyCheckReport?,
    onKeyInputChange: (String) -> Unit,
    onPhoneInputChange: (String) -> Unit,
    onTelegramIdInputChange: (String) -> Unit,
    onRunVerify: () -> Unit,
    onLoadLastKey: (OfflineIssuedKeyRecord) -> Unit,
    onCopySensitive: (String, String) -> Unit,
    onNotify: (String) -> Unit,
    onActivateLicense: ((String) -> Unit)?
) {
    val context = LocalContext.current

    LiquidSectionHeader(title = "Ed25519 Offline License Checker")
    Spacer(Modifier.height(8.dp))
    GlassCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Verify any KDV1 or signed TGV1 license strictly offline using the embedded public key. Tests Ed25519 signature over canonical UTF-8 payload, expiration, quota, account binding, and device binding.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        LiquidTextField(
            value = checkerKeyInput,
            onValueChange = onKeyInputChange,
            inputTestTag = "checker_key_input",
            label = "Paste KDV1 / Signed License Key",
            placeholder = "KDV1.eyJwYXlsb2Fk...",
            singleLine = false,
            minLines = 3,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiquidSecondaryButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val pasted = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (pasted.isNotBlank()) {
                        onKeyInputChange(pasted)
                    } else {
                        onNotify("Clipboard is empty.")
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Paste")
            }
            val lastRec = latestIssuedKey ?: issuedKeys.firstOrNull()
            if (lastRec != null) {
                LiquidSecondaryButton(
                    onClick = { onLoadLastKey(lastRec) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("checker_load_last_button")
                ) {
                    Text("Load Last Key")
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidTextField(
                value = checkerTelegramIdInput,
                onValueChange = { onTelegramIdInputChange(it.filter { c -> c.isDigit() }) },
                inputTestTag = "checker_telegram_id_input",
                label = "Test Telegram ID (Optional)",
                placeholder = "e.g. 777777",
                leadingIcon = Icons.Rounded.Person,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            LiquidTextField(
                value = checkerPhoneInput,
                onValueChange = onPhoneInputChange,
                inputTestTag = "checker_phone_input",
                label = "Test Phone (Optional)",
                placeholder = "+959xxxxxxxxx",
                leadingIcon = Icons.Rounded.PhoneAndroid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(12.dp))
        LiquidPrimaryButton(
            onClick = onRunVerify,
            enabled = checkerKeyInput.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("checker_verify_button")
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Verify Ed25519 Signature & Bindings")
        }
    }

    checkerReport?.let { report ->
        Spacer(Modifier.height(12.dp))
        val eval = report.evaluation
        val payload = report.payload
        val statusColor = when {
            !report.parsedSuccessfully || !report.signatureValid || !report.planSecretValid -> StatusCoral
            eval?.status == LicenseStatus.ACTIVE -> StatusEmerald
            eval?.status == LicenseStatus.EXPIRING_SOON -> StatusAmber
            else -> StatusCoral
        }
        val statusLabel = when {
            !report.parsedSuccessfully -> "INVALID FORMAT"
            !report.signatureValid -> LicenseStatus.INVALID_SIGNATURE.badgeLabel
            !report.planSecretValid -> LicenseStatus.INVALID.badgeLabel
            eval != null -> eval.status.badgeLabel
            else -> "INVALID"
        }

        GlassCard(
            highlighted = true,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("checker_report_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Verification Report", style = MaterialTheme.typography.titleLarge)
                LiquidPillBadge(
                    text = statusLabel,
                    color = statusColor,
                    icon = if (statusColor == StatusEmerald) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel
                )
            }
            Spacer(Modifier.height(10.dp))
            if (!report.parsedSuccessfully) {
                Text(
                    text = report.parseError ?: "Could not parse license token.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusCoral
                )
            } else if (payload != null) {
                CheckerDetailRow(
                    label = "Ed25519 Signature",
                    value = if (report.signatureValid) "VALID (${report.matchedPublicKeySource})" else "INVALID SIGNATURE",
                    color = if (report.signatureValid) StatusEmerald else StatusCoral
                )
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                if (report.signatureScheme.isNotBlank()) {
                    CheckerDetailRow("Signing Format", report.signatureScheme, MaterialTheme.colorScheme.primary)
                    LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                }
                CheckerDetailRow(
                    label = "Account Binding",
                    value = report.accountMatchStatus.ifBlank { "Any Telegram Account" },
                    color = when {
                        report.accountMatchStatus.startsWith("Matches") -> StatusEmerald
                        report.accountMatchStatus.startsWith("Mismatch") -> StatusCoral
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                CheckerDetailRow(
                    label = "Phone Binding",
                    value = report.phoneMatchStatus,
                    color = when {
                        report.phoneMatchStatus.startsWith("Matches") -> StatusEmerald
                        report.phoneMatchStatus.startsWith("Mismatch") -> StatusCoral
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                CheckerDetailRow(
                    label = "Device Binding",
                    value = report.deviceMatchStatus.ifBlank { "Unbound" },
                    color = when {
                        report.deviceMatchStatus.startsWith("Matches") -> StatusEmerald
                        report.deviceMatchStatus.contains("Mismatch") -> StatusCoral
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                CheckerDetailRow("License ID", payload.licenseId, MaterialTheme.colorScheme.primary)
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                CheckerDetailRow("Plan & Quota", "${payload.planName} • ${Formatters.formatBytes(payload.quotaBytes)}", MaterialTheme.colorScheme.onSurface)
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                CheckerDetailRow("Expires", Formatters.formatDateTime(payload.expiresAtEpochMs), MaterialTheme.colorScheme.onSurface)
                if (payload.note.isNotBlank()) {
                    LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                    CheckerDetailRow("Signed Note", payload.note, MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (eval?.daysRemaining != null) {
                    LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                    CheckerDetailRow("Remaining", "${eval.daysRemaining} day(s)", statusColor)
                }
                if (!eval?.errorDetail.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(eval!!.errorDetail!!, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidSecondaryButton(
                        onClick = {
                            onCopySensitive("Checked Key", report.rawInput.trim())
                            onNotify("Copied KDV1 license key.")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy")
                    }
                    if (onActivateLicense != null && report.signatureValid && report.planSecretValid) {
                        LiquidPrimaryButton(
                            onClick = { onActivateLicense(report.rawInput.trim()) },
                            modifier = Modifier.weight(1.2f)
                        ) {
                            Text("Activate on Device")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun IssuedLicenseHistoryCard(
    rec: OfflineIssuedKeyRecord,
    onCheck: (OfflineIssuedKeyRecord) -> Unit,
    onCopySensitive: (String, String) -> Unit,
    onExportLicenseFile: (OfflineIssuedKeyRecord) -> Unit,
    onSend: (OfflineIssuedKeyRecord) -> Unit,
    onToggleRevocation: (String, Boolean) -> Unit,
    onNotify: (String) -> Unit
) {
    GlassCard(
        highlighted = !rec.revoked,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${rec.planName} • ${Formatters.formatBytes(rec.quotaBytes)}",
                    style = MaterialTheme.typography.titleSmall
                )
                val bindingParts = buildList {
                    if (rec.telegramUserId > 0L) add("UID ${rec.telegramUserId}")
                    if (rec.phoneNumberDisplay.isNotBlank()) add(rec.phoneNumberDisplay)
                    if (rec.boundDeviceIdHash.isNotBlank()) add("Device-Locked")
                    if (rec.customerName.isNotBlank()) add(rec.customerName)
                }
                Text(
                    text = if (bindingParts.isNotEmpty()) bindingParts.joinToString(" • ") else "Unbound Portable License",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${rec.licenseId} • ${rec.durationMonths}M${if (rec.extraDays > 0) "+${rec.extraDays}D" else ""} • Exp ${Formatters.formatDateOnly(rec.expiresAtEpochMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            LiquidPillBadge(
                text = if (rec.revoked) "REVOKED" else "ISSUED",
                color = if (rec.revoked) StatusCoral else StatusEmerald
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquidSecondaryButton(
                onClick = { onCheck(rec) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Check", maxLines = 1)
            }
            LiquidSecondaryButton(
                onClick = {
                    onCopySensitive("KilooDrive Offline Key", rec.token)
                    onNotify("Copied ${rec.licenseId} KDV1 key.")
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Copy", maxLines = 1)
            }
            LiquidSecondaryButton(
                onClick = { onExportLicenseFile(rec) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Export", maxLines = 1)
            }
            LiquidSecondaryButton(
                onClick = { onSend(rec) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Send", maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        LiquidSecondaryButton(
            onClick = { onToggleRevocation(rec.licenseId, !rec.revoked) },
            tint = if (rec.revoked) StatusEmerald else StatusCoral,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (rec.revoked) "Restore Local Status" else "Mark Revoked Locally")
        }
    }
}

@Composable
internal fun OwnerKeyVaultDialog(
    hasPrivateSigningKey: Boolean,
    isKeystoreProtected: Boolean,
    publicKeySpkiBase64: String?,
    onDismiss: () -> Unit,
    onGenerateKeypair: () -> Unit,
    onImportPrivateKey: (String) -> Unit,
    onExportEncryptedBackup: ((String) -> Result<String>)?,
    onImportEncryptedBackup: ((String, String) -> Unit)?,
    onCopySensitive: (String, String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    var backupPassphrase by remember { mutableStateOf("") }
    var generatedBackupToken by remember { mutableStateOf<String?>(null) }
    var restoreToken by remember { mutableStateOf("") }
    var restorePassphrase by remember { mutableStateOf("") }
    var importPrivKeyText by remember { mutableStateOf("") }
    var showRawImport by remember { mutableStateOf(false) }

    var pendingExportContent by remember { mutableStateOf<String?>(null) }
    val exportTextLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val content = pendingExportContent
        pendingExportContent = null
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                onNotify("Exported file successfully.")
            }.onFailure { err ->
                onNotify("Export failed: ${err.localizedMessage}")
            }
        }
    }

    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("Owner Ed25519 Key Management", style = MaterialTheme.typography.titleLarge) },
        dismissButton = {
            LiquidSecondaryButton(onClick = onDismiss) { Text("Close") }
        },
        confirmButton = {
            LiquidPrimaryButton(
                onClick = {
                    onGenerateKeypair()
                },
                modifier = Modifier.testTag("vault_generate_keypair_button")
            ) {
                Text(if (hasPrivateSigningKey) "Rotate Keypair" else "Generate Ed25519 Keypair")
            }
        }
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidPillBadge(
                    text = if (hasPrivateSigningKey) "PRIVATE KEY LOADED" else "NO PRIVATE KEY",
                    color = if (hasPrivateSigningKey) StatusEmerald else StatusCoral,
                    icon = Icons.Rounded.Lock
                )
                LiquidPillBadge(
                    text = if (isKeystoreProtected) "KEYSTORE AES-GCM" else "APP VAULT",
                    color = if (isKeystoreProtected) StatusEmerald else StatusAmber,
                    icon = Icons.Rounded.Shield
                )
            }

            Text(
                text = "Private key stays exclusively in the encrypted Owner Vault and is never included in exported licenses, logs, or customer builds.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            val displayPubKey = publicKeySpkiBase64?.takeIf { it.isNotBlank() }
                ?: com.example.security.Ed25519LicenseVerifier.configuredPublicKeyBase64()
            val fingerprint = remember(displayPubKey) {
                Ed25519OfflineKeyIssuer.publicKeyFingerprintSha256(displayPubKey)
            }

            Text("Verification Public Key (SHA-256: $fingerprint):", style = MaterialTheme.typography.labelMedium)
            Text(displayPubKey, style = MonoCodeStyle, color = StatusEmerald, maxLines = 2, overflow = TextOverflow.Ellipsis)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidSecondaryButton(
                    onClick = {
                        onCopySensitive("KilooDrive Public Key", displayPubKey)
                        onNotify("Copied Ed25519 public key.")
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy PubKey")
                }
                LiquidSecondaryButton(
                    onClick = {
                        pendingExportContent = Ed25519OfflineKeyIssuer.formatPublicKeyExportDocument(displayPubKey)
                        exportTextLauncher.launch("kiloodrive_ed25519_public_key.txt")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_public_key_button")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export .txt")
                }
            }

            if (hasPrivateSigningKey && onExportEncryptedBackup != null) {
                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                Text("Encrypted Key Backup (PBKDF2 + AES-256-GCM)", style = MaterialTheme.typography.labelMedium)
                LiquidTextField(
                    value = backupPassphrase,
                    onValueChange = { backupPassphrase = it },
                    label = "Backup Passphrase (8+ chars)",
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LiquidSecondaryButton(
                    onClick = {
                        onExportEncryptedBackup(backupPassphrase)
                            .onSuccess { token ->
                                generatedBackupToken = token
                                onNotify("Created encrypted KDKEY1 backup.")
                            }
                            .onFailure { err ->
                                onNotify(err.localizedMessage ?: "Backup failed.")
                            }
                    },
                    enabled = backupPassphrase.length >= 8,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Create Encrypted Private Key Backup")
                }

                generatedBackupToken?.let { token ->
                    Text(token, style = MonoCodeStyle, color = StatusAmber, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidSecondaryButton(
                            onClick = {
                                onCopySensitive("KilooDrive Encrypted Key Backup", token)
                                onNotify("Copied encrypted backup token.")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Copy Backup")
                        }
                        LiquidSecondaryButton(
                            onClick = {
                                pendingExportContent = "# KilooDrive Encrypted Owner Signing Key Backup\n$token\n"
                                exportTextLauncher.launch("kiloodrive_owner_key_backup.txt")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save Backup .txt")
                        }
                    }
                }
            }

            LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
            Text("Restore Encrypted Backup (KDKEY1.)", style = MaterialTheme.typography.labelMedium)
            LiquidTextField(
                value = restoreToken,
                onValueChange = { restoreToken = it },
                label = "Encrypted Backup Token",
                placeholder = "KDKEY1....",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LiquidTextField(
                value = restorePassphrase,
                onValueChange = { restorePassphrase = it },
                label = "Backup Passphrase",
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LiquidSecondaryButton(
                onClick = {
                    if (onImportEncryptedBackup != null) {
                        onImportEncryptedBackup(restoreToken, restorePassphrase)
                        restoreToken = ""
                        restorePassphrase = ""
                    }
                },
                enabled = restoreToken.isNotBlank() && restorePassphrase.isNotEmpty() && onImportEncryptedBackup != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Decrypt & Restore Signing Key")
            }

            TextButton(onClick = { showRawImport = !showRawImport }) {
                Text(if (showRawImport) "Hide Raw PKCS#8 Import" else "Advanced: Import Raw PKCS#8 Private Key")
            }
            if (showRawImport) {
                LiquidTextField(
                    value = importPrivKeyText,
                    onValueChange = { importPrivKeyText = it },
                    label = "PKCS#8 Base64 Private Key",
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LiquidSecondaryButton(
                    onClick = {
                        onImportPrivateKey(importPrivKeyText)
                        importPrivKeyText = ""
                    },
                    enabled = importPrivKeyText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Import PKCS#8 Private Key")
                }
            }
        }
    }
}

@Composable
internal fun GeneratedLicenseResultDialog(
    rec: OfflineIssuedKeyRecord,
    onDismiss: () -> Unit,
    onCopySensitive: (String, String) -> Unit,
    onExportLicenseFile: (OfflineIssuedKeyRecord) -> Unit,
    onVerifyInChecker: (OfflineIssuedKeyRecord) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = StatusEmerald,
                modifier = Modifier.size(36.dp)
            )
        },
        title = { Text("Signed Ed25519 License Ready", style = MaterialTheme.typography.titleLarge) },
        dismissButton = {
            LiquidSecondaryButton(
                onClick = {
                    onCopySensitive("KilooDrive Key", rec.token)
                    onNotify("Copied KDV1 license key securely.")
                },
                modifier = Modifier.testTag("generated_key_copy_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy")
            }
        },
        confirmButton = {
            LiquidPrimaryButton(
                onClick = {
                    sendKeyToBuyerTelegram(context, rec)
                    onDismiss()
                },
                modifier = Modifier.testTag("generated_key_send_button")
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Send Key")
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = buildString {
                    appendLine("${rec.planName} • ${Formatters.formatBytes(rec.quotaBytes)}")
                    appendLine("License ID: ${rec.licenseId}")
                    if (rec.telegramUserId > 0L) appendLine("Bound Telegram UID: ${rec.telegramUserId}")
                    if (rec.phoneNumberDisplay.isNotBlank()) appendLine("Bound Phone: ${rec.phoneNumberDisplay}")
                    if (rec.boundDeviceIdHash.isNotBlank()) appendLine("Bound Device: Locked")
                    append("Expires: ${Formatters.formatDateTime(rec.expiresAtEpochMs)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = StatusEmerald
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    .padding(10.dp)
            ) {
                Text(
                    text = rec.token,
                    style = MonoCodeStyle,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("generated_kdv1_token_text")
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LiquidSecondaryButton(
                    onClick = { onExportLicenseFile(rec) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("generated_key_export_button")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export .txt")
                }
                TextButton(
                    onClick = { onVerifyInChecker(rec) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("generated_key_verify_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Checker")
                }
            }
        }
    }
}

@Composable
internal fun CheckerDetailRow(
    label: String,
    value: String,
    color: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

internal fun sendKeyToBuyerTelegram(context: Context, rec: OfflineIssuedKeyRecord) {
    val msg = buildString {
        appendLine("Your KilooDrive Premium Offline License Key:")
        appendLine()
        appendLine("• License ID: ${rec.licenseId}")
        appendLine("• Plan: ${rec.planName} (${Formatters.formatBytes(rec.quotaBytes)})")
        appendLine("• Duration: ${rec.durationMonths} Month(s)" + if (rec.extraDays > 0) " + ${rec.extraDays} Day(s)" else "")
        if (rec.telegramUserId > 0L) appendLine("• Bound Telegram ID: ${rec.telegramUserId}")
        if (rec.phoneNumberDisplay.isNotBlank()) appendLine("• Bound Phone: ${rec.phoneNumberDisplay}")
        appendLine("• Expires: ${Formatters.formatDateOnly(rec.expiresAtEpochMs)}")
        if (rec.note.isNotBlank()) appendLine("• Note: ${rec.note}")
        appendLine()
        appendLine("Paste this key in KilooDrive → Premium → Activate Key:")
        appendLine()
        append(rec.token)
    }

    val handle = rec.customerHandle.trim().trimStart('@')
    if (handle.isNotBlank()) {
        val dmUri = Uri.parse("https://t.me/$handle?text=${Uri.encode(msg)}")
        val dmIntent = Intent(Intent.ACTION_VIEW, dmUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(dmIntent) }.isSuccess) return
    }

    val shareIntent = Intent.createChooser(
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, msg)
        },
        "Send KilooDrive Key"
    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    runCatching { context.startActivity(shareIntent) }
}
