package com.example.security

import android.util.Base64
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.LicensePayload
import com.example.domain.model.LicensePlanType
import com.example.domain.model.LicenseStatus
import com.example.domain.model.PricingTier
import com.example.domain.model.SignedLicenseCertificate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.crypto.util.PrivateKeyInfoFactory
import org.bouncycastle.crypto.util.SubjectPublicKeyInfoFactory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class OfflineIssuedKeyRecord(
    val licenseId: String,
    val customerName: String = "",
    val customerHandle: String = "",
    val telegramUserId: Long = 0L,
    val phoneNumberDisplay: String = "",
    val boundPhoneHash: String = "",
    val boundDeviceIdHash: String = "",
    val planTierId: String,
    val planName: String,
    val quotaBytes: Long,
    val durationMonths: Int,
    val extraDays: Int = 0,
    val amountMmk: Long = 0L,
    val paymentMethod: String = "KBZPay",
    val paymentRef: String = "",
    val note: String = "",
    val issuedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val revoked: Boolean = false,
    val token: String
)

data class OfflineKeypairBundle(
    val privateKeyPkcs8Base64: String,
    val publicKeySpkiBase64: String
)

data class OfflineKeyIssueRequest(
    val tierId: String,
    val planName: String,
    val quotaBytes: Long,
    val phoneNumber: String = "",
    val telegramUserId: Long = 0L,
    val customLicenseId: String = "",
    val durationMonths: Int,
    val extraDays: Int = 0,
    val customerName: String = "",
    val customerHandle: String = "",
    val amountMmk: Long = 0L,
    val paymentMethod: String = "KBZPay",
    val paymentRef: String = "",
    val boundDeviceIdRaw: String = "",
    val note: String = "",
    val nowEpochMs: Long = System.currentTimeMillis()
)

data class KeyCheckReport(
    val rawInput: String,
    val parsedSuccessfully: Boolean,
    val signatureValid: Boolean,
    val signatureScheme: String = "",
    val matchedPublicKeySource: String = "",
    val planSecretValid: Boolean,
    val phoneMatchStatus: String,
    val accountMatchStatus: String = "",
    val deviceMatchStatus: String = "",
    val evaluation: LicenseEvaluation?,
    val parseError: String? = null
) {
    val payload: LicensePayload? get() = evaluation?.certificate?.payload
    val isOverallUsable: Boolean
        get() = evaluation?.status == LicenseStatus.ACTIVE || evaluation?.status == LicenseStatus.EXPIRING_SOON
}

/**
 * Pure offline Ed25519 license issuer and diagnostic verifier for KilooDrive.
 *
 * Key security properties:
 * - No Ed25519 private key is ever embedded or hardcoded in the APK.
 * - New licenses (version = 3) are signed with Ed25519 over deterministic canonical UTF-8 JSON
 *   covering every security-relevant field (licenseId, quota, expiry, account, device, plan, note).
 * - Owner key backups use PBKDF2-HMAC-SHA256 (120k iterations) + AES-256-GCM authenticated encryption.
 */
object Ed25519OfflineKeyIssuer {

    private const val ENCRYPTED_BACKUP_PREFIX = "KDKEY1."
    private const val PBKDF2_ITERATIONS = 120_000
    private const val BACKUP_SALT_BYTES = 16
    private const val BACKUP_IV_BYTES = 12

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val PLAN_SECRETS: Map<String, String> = mapOf(
        "tier_kiddo" to "KD_SEC_KIDDO_10G_9F3A81C4",
        "tier_50gb" to "KD_SEC_VANTA_50G_7D2B19E6",
        "tier_100gb" to "KD_SEC_NEBULA_100G_4C9E52A1",
        "tier_250gb" to "KD_SEC_QUANTUM_250G_B817F0D3",
        "tier_500gb" to "KD_SEC_AETHER_500G_E542C97A",
        "tier_1tb" to "KD_SEC_ETERNITY_1T_1A6D84F9",
        "tier_2tb" to "KD_SEC_TITAN_2T_6F09E3B2",
        "tier_5tb" to "KD_SEC_COSMOS_5T_C37A25D8",
        "tier_10tb" to "KD_SEC_GALAXY_10T_9E14B680",
        "tier_500tb" to "KD_SEC_COSMIC_500T_A7E4C912",
        "tier_custom" to "KD_SEC_CUSTOM_TIER_5D82A7F1"
    )

    fun normalizePhoneForBinding(rawPhone: String): String {
        var digits = rawPhone.trim().filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        if (digits.startsWith("00") && digits.length > 6) {
            digits = digits.drop(2)
        }
        // Normalize Myanmar local numbers (09xxxxxxxx -> 959xxxxxxxx) to match Telegram international format
        return if (digits.startsWith("09") && digits.length in 8..12) {
            "95" + digits.drop(1)
        } else {
            digits
        }
    }

    fun hashNormalizedPhone(rawPhone: String): String {
        val normalized = normalizePhoneForBinding(rawPhone)
        if (normalized.isEmpty()) return ""
        return sha256Hex("KD_PHONE_V2:$normalized")
    }

    fun hashInstallationId(installationId: String): String {
        val trimmed = installationId.trim()
        if (trimmed.isEmpty()) return ""
        return sha256Hex("KD_DEV_V2:$trimmed")
    }

    fun secretCodeForPlan(tierId: String): String {
        return PLAN_SECRETS[tierId] ?: "KD_SEC_DYNAMIC_${tierId.uppercase(Locale.US)}_84B2D1"
    }

    fun derivePlanSecretTag(
        licenseId: String,
        tierId: String,
        quotaBytes: Long,
        durationMonths: Int,
        boundPhoneHash: String,
        expiresAtEpochMs: Long
    ): String {
        val secret = secretCodeForPlan(tierId)
        val message = "$licenseId|$tierId|$quotaBytes|$durationMonths|$boundPhoneHash|$expiresAtEpochMs"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(message.toByteArray(StandardCharsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    fun generateLicenseId(tierId: String = "tier_custom"): String {
        val randomSuffix = ByteArray(4).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02X".format(it) }
        val tierCode = tierId.removePrefix("tier_")
            .replace("[^A-Za-z0-9]".toRegex(), "")
            .uppercase(Locale.US)
            .take(6)
            .ifBlank { "CUST" }
        return "KD-$tierCode-$randomSuffix"
    }

    fun generateKeypair(): OfflineKeypairBundle {
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = gen.generateKeyPair()
        val priv = pair.private as Ed25519PrivateKeyParameters
        val pub = pair.public as Ed25519PublicKeyParameters

        val pkcs8 = PrivateKeyInfoFactory.createPrivateKeyInfo(priv).encoded
        val spki = SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(pub).encoded
        pkcs8.let { bytes ->
            val encodedPriv = encodeBase64(bytes)
            bytes.fill(0)
            return OfflineKeypairBundle(
                privateKeyPkcs8Base64 = encodedPriv,
                publicKeySpkiBase64 = encodeBase64(spki)
            )
        }
    }

    fun exportEncryptedPrivateKeyBackup(
        privateKeyPkcs8Base64: String,
        passphrase: String
    ): Result<String> = runCatching {
        require(passphrase.length >= 8) {
            "Backup passphrase must be at least 8 characters."
        }
        // Validate input parses as a genuine Ed25519 private key before encrypting
        val priv = parsePrivateKey(privateKeyPkcs8Base64)
        val canonicalPkcs8 = PrivateKeyInfoFactory.createPrivateKeyInfo(priv).encoded

        val rng = SecureRandom()
        val salt = ByteArray(BACKUP_SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(BACKUP_IV_BYTES).also { rng.nextBytes(it) }

        val keyBytes = deriveAesKeyFromPassphrase(passphrase, salt)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(ENCRYPTED_BACKUP_PREFIX.toByteArray(StandardCharsets.UTF_8))
            val ciphertext = cipher.doFinal(canonicalPkcs8)

            val envelope = ByteArray(salt.size + iv.size + ciphertext.size)
            System.arraycopy(salt, 0, envelope, 0, salt.size)
            System.arraycopy(iv, 0, envelope, salt.size, iv.size)
            System.arraycopy(ciphertext, 0, envelope, salt.size + iv.size, ciphertext.size)

            ENCRYPTED_BACKUP_PREFIX + encodeUrlSafeNoPadding(envelope)
        } finally {
            keyBytes.fill(0)
            canonicalPkcs8.fill(0)
        }
    }

    fun importEncryptedPrivateKeyBackup(
        backupToken: String,
        passphrase: String
    ): Result<OfflineKeypairBundle> = runCatching {
        val clean = backupToken.trim()
        require(clean.startsWith(ENCRYPTED_BACKUP_PREFIX)) {
            "Encrypted key backup must start with \"$ENCRYPTED_BACKUP_PREFIX\"."
        }
        require(passphrase.isNotEmpty()) { "Enter your backup passphrase." }

        val encoded = clean.removePrefix(ENCRYPTED_BACKUP_PREFIX).replace("\\s".toRegex(), "")
        val envelope = decodeBase64Flexible(encoded)
        require(envelope.size > BACKUP_SALT_BYTES + BACKUP_IV_BYTES + 16) {
            "Backup payload is corrupted or truncated."
        }

        val salt = envelope.copyOfRange(0, BACKUP_SALT_BYTES)
        val iv = envelope.copyOfRange(BACKUP_SALT_BYTES, BACKUP_SALT_BYTES + BACKUP_IV_BYTES)
        val ciphertext = envelope.copyOfRange(BACKUP_SALT_BYTES + BACKUP_IV_BYTES, envelope.size)

        val keyBytes = deriveAesKeyFromPassphrase(passphrase, salt)
        val pkcs8Bytes = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(ENCRYPTED_BACKUP_PREFIX.toByteArray(StandardCharsets.UTF_8))
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            throw SecurityException("Incorrect backup passphrase or corrupted encrypted key backup.")
        } finally {
            keyBytes.fill(0)
        }

        try {
            val pkInfo = PrivateKeyInfo.getInstance(pkcs8Bytes)
            val param = PrivateKeyFactory.createKey(pkInfo) as? Ed25519PrivateKeyParameters
                ?: throw IllegalArgumentException("Decrypted key is not a valid Ed25519 private key.")
            val pubSpki = SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(param.generatePublicKey()).encoded
            OfflineKeypairBundle(
                privateKeyPkcs8Base64 = encodeBase64(pkcs8Bytes),
                publicKeySpkiBase64 = encodeBase64(pubSpki)
            )
        } finally {
            pkcs8Bytes.fill(0)
        }
    }

    private fun deriveAesKeyFromPassphrase(passphrase: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun inspectAndVerifyKey(
        rawTokenOrBase64: String,
        testPhoneNumber: String?,
        revokedLicenseIds: Set<String>,
        additionalTrustedPublicKeys: List<String> = emptyList(),
        currentInstallationId: String? = null,
        testTelegramUserId: Long? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ): KeyCheckReport {
        val cert = Ed25519LicenseVerifier.parseCertificate(
            rawInput = rawTokenOrBase64,
            requirePrefixedToken = false
        ).getOrElse { err ->
            return KeyCheckReport(
                rawInput = rawTokenOrBase64,
                parsedSuccessfully = false,
                signatureValid = false,
                planSecretValid = false,
                phoneMatchStatus = "Unparsed",
                evaluation = null,
                parseError = err.localizedMessage ?: "Invalid Base64 / KDV1 key format."
            )
        }
        val payload = cert.payload
        val embeddedKey = Ed25519LicenseVerifier.configuredPublicKeyBase64().trim()
        val vaultKeys = additionalTrustedPublicKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val canonicalMsg = payload.canonicalSigningMessage()

        val matchedEmbedded = Ed25519LicenseVerifier.verifySignature(
            canonicalMessage = canonicalMsg,
            signatureBase64 = cert.signatureBase64,
            publicKeySpkiBase64 = embeddedKey
        )
        val matchedVault = !matchedEmbedded && vaultKeys.any { key ->
            Ed25519LicenseVerifier.verifySignature(
                canonicalMessage = canonicalMsg,
                signatureBase64 = cert.signatureBase64,
                publicKeySpkiBase64 = key
            )
        }
        val sigOk = matchedEmbedded || matchedVault
        val sigScheme = if (payload.version >= 3) {
            "Ed25519 Canonical JSON (v${payload.version})"
        } else {
            "Ed25519 Legacy Format (v${payload.version})"
        }
        val keySource = when {
            matchedEmbedded -> "Embedded App Public Key"
            matchedVault -> "Owner Vault Public Key (Export & embed in APK for customer devices)"
            else -> "No Matching Public Key"
        }

        val planSecretOk = if (payload.planSecretTag.isBlank()) {
            true
        } else {
            val expected = derivePlanSecretTag(
                licenseId = payload.licenseId,
                tierId = payload.planTierId.ifBlank { "tier_custom" },
                quotaBytes = payload.quotaBytes,
                durationMonths = payload.durationMonths,
                boundPhoneHash = payload.boundPhoneHash,
                expiresAtEpochMs = payload.expiresAtEpochMs
            )
            MessageDigest.isEqual(
                expected.toByteArray(StandardCharsets.UTF_8),
                payload.planSecretTag.toByteArray(StandardCharsets.UTF_8)
            )
        }

        val cleanPhone = testPhoneNumber?.trim().orEmpty()
        val phoneStatus = when {
            payload.boundPhoneHash.isBlank() -> "No Phone Lock"
            cleanPhone.isBlank() -> "Phone-Locked (Enter test phone to verify)"
            MessageDigest.isEqual(
                hashNormalizedPhone(cleanPhone).toByteArray(StandardCharsets.UTF_8),
                payload.boundPhoneHash.toByteArray(StandardCharsets.UTF_8)
            ) -> "Matches +${normalizePhoneForBinding(cleanPhone)}"
            else -> "Mismatch with +${normalizePhoneForBinding(cleanPhone)}"
        }

        val accountStatus = when {
            payload.telegramUserId == 0L -> "Any Telegram Account"
            testTelegramUserId == null || testTelegramUserId <= 0L -> "Locked to UID ${payload.telegramUserId}"
            testTelegramUserId == payload.telegramUserId -> "Matches UID ${payload.telegramUserId}"
            else -> "Mismatch (Expected UID ${payload.telegramUserId}, got $testTelegramUserId)"
        }

        val deviceStatus = when {
            payload.boundDeviceIdHash.isBlank() -> "Unbound (Any Device)"
            currentInstallationId.isNullOrBlank() -> "Device-Locked (No Install ID)"
            MessageDigest.isEqual(
                hashInstallationId(currentInstallationId).toByteArray(StandardCharsets.UTF_8),
                payload.boundDeviceIdHash.toByteArray(StandardCharsets.UTF_8)
            ) -> "Matches This Device"
            else -> "Device Mismatch"
        }

        val eval = Ed25519LicenseVerifier.evaluateLicense(
            certificate = cert,
            authenticatedTelegramUserId = testTelegramUserId,
            revokedLicenseIds = revokedLicenseIds,
            nowEpochMs = nowEpochMs,
            authenticatedPhoneNumber = cleanPhone.ifBlank { null },
            currentInstallationId = currentInstallationId,
            additionalTrustedPublicKeys = additionalTrustedPublicKeys,
            enforceAccountBindingWhenAuthenticated = cleanPhone.isNotBlank() || (testTelegramUserId != null && testTelegramUserId > 0L),
            enforceDeviceBinding = !currentInstallationId.isNullOrBlank()
        )

        return KeyCheckReport(
            rawInput = rawTokenOrBase64,
            parsedSuccessfully = true,
            signatureValid = sigOk,
            signatureScheme = sigScheme,
            matchedPublicKeySource = keySource,
            planSecretValid = planSecretOk,
            phoneMatchStatus = phoneStatus,
            accountMatchStatus = accountStatus,
            deviceMatchStatus = deviceStatus,
            evaluation = eval
        )
    }

    fun derivePublicKeySpki(privateKeyPkcs8Base64: String): Result<String> = runCatching {
        val priv = parsePrivateKey(privateKeyPkcs8Base64)
        val pub = priv.generatePublicKey()
        val spki = SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(pub).encoded
        encodeBase64(spki)
    }

    fun publicKeyFingerprintSha256(publicKeySpkiBase64: String): String {
        val clean = publicKeySpkiBase64.trim()
        if (clean.isEmpty()) return "Unavailable"
        val raw = runCatching { decodeBase64Flexible(clean) }.getOrNull() ?: return "Invalid"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw)
        return digest.take(8).joinToString(":") { "%02X".format(it) }
    }

    fun formatPublicKeyExportDocument(publicKeySpkiBase64: String): String {
        val spki = publicKeySpkiBase64.trim()
        val fingerprint = publicKeyFingerprintSha256(spki)
        return buildString {
            appendLine("# KilooDrive Ed25519 License Verification Public Key")
            appendLine("# Safe to distribute and embed in client builds. NEVER contains private key material.")
            appendLine("Algorithm: Ed25519 (X.509 SubjectPublicKeyInfo)")
            appendLine("Fingerprint-SHA256: $fingerprint")
            appendLine("TELEGRIVE_LICENSE_PUBLIC_KEY=$spki")
            appendLine()
            appendLine("-----BEGIN PUBLIC KEY-----")
            spki.chunked(64).forEach { appendLine(it) }
            appendLine("-----END PUBLIC KEY-----")
        }
    }

    fun formatLicenseExportText(record: OfflineIssuedKeyRecord): String {
        return buildString {
            appendLine("=== KILOODRIVE OFFLINE PREMIUM LICENSE ===")
            appendLine("License ID: ${record.licenseId}")
            appendLine("Plan: ${record.planName}")
            appendLine("Storage Quota: ${record.quotaBytes} bytes")
            appendLine("Duration: ${record.durationMonths} month(s)" + if (record.extraDays > 0) " + ${record.extraDays} day(s)" else "")
            if (record.telegramUserId > 0L) {
                appendLine("Bound Telegram User ID: ${record.telegramUserId}")
            }
            if (record.phoneNumberDisplay.isNotBlank()) {
                appendLine("Bound Phone: ${record.phoneNumberDisplay}")
            }
            if (record.boundDeviceIdHash.isNotBlank()) {
                appendLine("Bound Device Hash: ${record.boundDeviceIdHash.take(16)}...")
            }
            if (record.note.isNotBlank()) {
                appendLine("Note: ${record.note}")
            }
            appendLine("Issued Epoch Ms: ${record.issuedAtEpochMs}")
            appendLine("Expires Epoch Ms: ${record.expiresAtEpochMs}")
            appendLine()
            appendLine("LICENSE KEY (Paste into KilooDrive -> Premium -> Activate Key):")
            appendLine(record.token)
        }
    }

    fun computeExpiryEpochMs(nowEpochMs: Long, months: Int, extraDays: Int = 0): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowEpochMs
            if (months > 0) add(Calendar.MONTH, months)
            if (extraDays > 0) add(Calendar.DAY_OF_YEAR, extraDays)
        }
        return cal.timeInMillis
    }

    fun suggestMmkPrice(tier: PricingTier, months: Int): Long {
        val m = months.coerceAtLeast(1)
        return when {
            tier.monthlyPriceMmk <= 0L -> 0L
            m % 12 == 0 -> (m / 12) * tier.effectiveYearlyPriceMmk()
            m >= 12 -> {
                val years = m / 12
                val remMonths = m % 12
                years * tier.effectiveYearlyPriceMmk() + remMonths * tier.effectiveMonthlyPriceMmk()
            }
            else -> m * tier.effectiveMonthlyPriceMmk()
        }
    }

    /**
     * Builds the preview LicensePayload prior to signing so the Owner Panel can render
     * exact deterministic metadata before generating a signature.
     */
    fun buildLicensePayloadPreview(request: OfflineKeyIssueRequest): LicensePayload {
        val normalizedPhone = normalizePhoneForBinding(request.phoneNumber)
        if (request.phoneNumber.isNotBlank()) {
            require(normalizedPhone.length >= 7) {
                "Phone number must contain at least 7 digits when phone binding is enabled."
            }
        }
        val months = request.durationMonths.coerceIn(0, 120)
        val extraDays = request.extraDays.coerceIn(0, 3650)
        require(months > 0 || extraDays > 0) {
            "Duration must be at least 1 month or 1 day."
        }
        require(request.quotaBytes > 0L) {
            "Storage quota must be greater than 0."
        }
        require(request.telegramUserId >= 0L) {
            "Telegram User ID must be non-negative."
        }

        val phoneHash = if (normalizedPhone.isNotEmpty()) sha256Hex("KD_PHONE_V2:$normalizedPhone") else ""
        val deviceHash = if (request.boundDeviceIdRaw.isNotBlank()) {
            hashInstallationId(request.boundDeviceIdRaw)
        } else {
            ""
        }

        val sanitizedCustomId = request.customLicenseId.trim()
            .replace("[^A-Za-z0-9_-]".toRegex(), "")
            .take(64)
        val licenseId = sanitizedCustomId.ifBlank { generateLicenseId(request.tierId) }

        val expiresAt = computeExpiryEpochMs(request.nowEpochMs, months, extraDays)
        val planType = when {
            months == 1 && extraDays == 0 -> LicensePlanType.MONTHLY
            months == 12 && extraDays == 0 -> LicensePlanType.YEARLY
            else -> LicensePlanType.CUSTOM
        }
        val effectiveTierId = request.tierId.ifBlank {
            DefaultPricingCatalog.initialTiers.firstOrNull { it.label == request.planName }?.id ?: "tier_custom"
        }
        val planSecretTag = derivePlanSecretTag(
            licenseId = licenseId,
            tierId = effectiveTierId,
            quotaBytes = request.quotaBytes,
            durationMonths = months,
            boundPhoneHash = phoneHash,
            expiresAtEpochMs = expiresAt
        )

        val trimmedPlanBase = request.planName.trim().ifBlank { "KilooDrive Custom" }
        val durationSuffix = when {
            months > 0 && extraDays > 0 -> "${months}M+${extraDays}D"
            months > 0 -> "${months}M"
            else -> "${extraDays}D"
        }

        return LicensePayload(
            licenseId = licenseId,
            telegramUserId = request.telegramUserId,
            quotaBytes = request.quotaBytes,
            planName = "$trimmedPlanBase • $durationSuffix",
            planType = planType,
            issuedAtEpochMs = request.nowEpochMs,
            activatedAtEpochMs = request.nowEpochMs,
            expiresAtEpochMs = expiresAt,
            version = 3,
            note = request.note.trim().take(500),
            boundPhoneHash = phoneHash,
            boundDeviceIdHash = deviceHash,
            durationMonths = months,
            planTierId = effectiveTierId,
            planSecretTag = planSecretTag
        )
    }

    fun issueOfflineLicense(
        privateKeyPkcs8Base64: String,
        request: OfflineKeyIssueRequest
    ): Result<OfflineIssuedKeyRecord> = runCatching {
        val priv = parsePrivateKey(privateKeyPkcs8Base64)
        val payload = buildLicensePayloadPreview(request)

        val signer = Ed25519Signer()
        signer.init(true, priv)
        val canonicalBytes = payload.canonicalJsonSigningString().toByteArray(StandardCharsets.UTF_8)
        signer.update(canonicalBytes, 0, canonicalBytes.size)
        val sigBase64 = encodeBase64(signer.generateSignature())

        val cert = SignedLicenseCertificate(payload = payload, signatureBase64 = sigBase64)
        val token = Ed25519LicenseVerifier.encodeCertificateToken(cert)

        OfflineIssuedKeyRecord(
            licenseId = payload.licenseId,
            customerName = request.customerName.trim(),
            customerHandle = request.customerHandle.trim().trimStart('@'),
            telegramUserId = payload.telegramUserId,
            phoneNumberDisplay = request.phoneNumber.trim(),
            boundPhoneHash = payload.boundPhoneHash,
            boundDeviceIdHash = payload.boundDeviceIdHash,
            planTierId = payload.planTierId,
            planName = request.planName.trim().ifBlank { payload.planName },
            quotaBytes = payload.quotaBytes,
            durationMonths = payload.durationMonths,
            extraDays = request.extraDays.coerceIn(0, 3650),
            amountMmk = request.amountMmk,
            paymentMethod = request.paymentMethod.trim(),
            paymentRef = request.paymentRef.trim(),
            note = payload.note,
            issuedAtEpochMs = payload.issuedAtEpochMs,
            expiresAtEpochMs = payload.expiresAtEpochMs,
            revoked = false,
            token = token
        )
    }

    fun issuePhoneBoundOfflineKey(
        privateKeyPkcs8Base64: String,
        request: OfflineKeyIssueRequest
    ): Result<OfflineIssuedKeyRecord> = issueOfflineLicense(privateKeyPkcs8Base64, request)

    private fun parsePrivateKey(base64Input: String): Ed25519PrivateKeyParameters {
        val clean = base64Input
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("\\s".toRegex(), "")
        val raw = decodeBase64Flexible(clean)
        return when (raw.size) {
            32 -> Ed25519PrivateKeyParameters(raw, 0)
            else -> {
                val pkInfo = PrivateKeyInfo.getInstance(raw)
                val param = PrivateKeyFactory.createKey(pkInfo)
                param as? Ed25519PrivateKeyParameters
                    ?: throw IllegalArgumentException("Provided key is not a valid Ed25519 PKCS#8 private key.")
            }
        }
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun encodeBase64(bytes: ByteArray): String {
        return try {
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: Throwable) {
            java.util.Base64.getEncoder().encodeToString(bytes)
        }
    }

    private fun encodeUrlSafeNoPadding(bytes: ByteArray): String {
        return try {
            Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        } catch (_: Throwable) {
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }

    private fun decodeBase64Flexible(input: String): ByteArray {
        val normalized = input.trim().replace('-', '+').replace('_', '/')
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        return try {
            Base64.decode(padded, Base64.DEFAULT)
        } catch (_: Throwable) {
            java.util.Base64.getDecoder().decode(padded)
        }
    }
}
