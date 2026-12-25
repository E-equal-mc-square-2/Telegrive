package com.example.security

import android.util.Base64
import com.example.BuildConfig
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.LicensePlanType
import com.example.domain.model.LicensePayload
import com.example.domain.model.LicenseStatus
import com.example.domain.model.SignedLicenseCertificate
import com.example.domain.model.SignedRevocationList
import com.example.domain.model.TelegriveConstants
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.crypto.util.PublicKeyFactory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Production-grade cryptographic offline license verifier using Ed25519 asymmetric signatures.
 *
 * Security invariants:
 * - Only the owner's PUBLIC verification key exists in customer builds.
 * - Never logs or exposes private key material or raw secrets.
 * - Validates input bounds, prefix ("KDV1." / explicit legacy "TGV1."), Base64, required JSON fields,
 *   and types before cryptographic verification.
 * - Verifies the Ed25519 signature over deterministic canonical UTF-8 payload bytes BEFORE
 *   trusting quota, expiration, account binding, or device binding.
 */
object Ed25519LicenseVerifier {

    const val LICENSE_PREFIX_KDV1 = "KDV1."
    const val LEGACY_PREFIX_TGV1 = "TGV1."
    private const val MAX_LICENSE_TOKEN_CHARS = 16_384
    private const val MAX_DECODED_JSON_BYTES = 12_288
    private const val MAX_QUOTA_BYTES = 10_000L * DefaultPricingCatalog.TB

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val STRICT_BASE64_REGEX = Regex("^[A-Za-z0-9+/=_-]+$")

    private const val FALLBACK_PUBLIC_KEY_SPKI_B64 =
        "MCowBQYDK2VwAyEArZa4PLw5GdYY3Iz1B7a2hD3rb6qeVHEYFtxjRwBEBfA="

    fun configuredPublicKeyBase64(): String {
        val fromConfig = BuildConfig.TELEGRIVE_LICENSE_PUBLIC_KEY.trim()
        if (fromConfig.isNotEmpty()) {
            val decoded = decodeBase64StrictOrNull(fromConfig)
            if (decoded != null && parseEd25519PublicKey(decoded) != null) {
                return fromConfig
            }
        }
        return FALLBACK_PUBLIC_KEY_SPKI_B64
    }

    fun parseCertificate(
        rawInput: String,
        requirePrefixedToken: Boolean = true
    ): Result<SignedLicenseCertificate> = runCatching {
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "License key is empty." }
        require(trimmed.length <= MAX_LICENSE_TOKEN_CHARS) {
            "License input exceeds maximum allowed size ($MAX_LICENSE_TOKEN_CHARS chars)."
        }

        val compactPayloadToken = trimmed.replace("\\s".toRegex(), "")
        val jsonText = when {
            compactPayloadToken.startsWith(LICENSE_PREFIX_KDV1) -> {
                val encoded = compactPayloadToken.removePrefix(LICENSE_PREFIX_KDV1)
                decodeOuterBase64Json(encoded)
            }
            compactPayloadToken.startsWith(LEGACY_PREFIX_TGV1) -> {
                val encoded = compactPayloadToken.removePrefix(LEGACY_PREFIX_TGV1)
                decodeOuterBase64Json(encoded)
            }
            !requirePrefixedToken && trimmed.startsWith("{") -> {
                require(trimmed.toByteArray(StandardCharsets.UTF_8).size <= MAX_DECODED_JSON_BYTES) {
                    "License payload exceeds maximum size."
                }
                trimmed
            }
            !requirePrefixedToken -> {
                decodeOuterBase64Json(compactPayloadToken)
            }
            else -> {
                throw IllegalArgumentException("Invalid license prefix. Key must start with \"$LICENSE_PREFIX_KDV1\".")
            }
        }

        validateAndDecodeCertificateJson(jsonText)
    }

    private fun decodeOuterBase64Json(encoded: String): String {
        require(encoded.isNotEmpty()) { "Encoded license payload is empty." }
        val bytes = decodeBase64StrictOrNull(encoded)
            ?: throw IllegalArgumentException("Malformed Base64 license encoding.")
        require(bytes.size <= MAX_DECODED_JSON_BYTES) {
            "Decoded license exceeds maximum allowed size ($MAX_DECODED_JSON_BYTES bytes)."
        }
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun validateAndDecodeCertificateJson(jsonText: String): SignedLicenseCertificate {
        val rootElement = runCatching { json.parseToJsonElement(jsonText) }
            .getOrElse { throw IllegalArgumentException("Malformed JSON license structure.") }
        val rootObj = rootElement as? JsonObject
            ?: throw IllegalArgumentException("License root must be a JSON object.")

        val sigPrimitive = rootObj["signatureBase64"] as? JsonPrimitive
            ?: throw IllegalArgumentException("Missing required field: signatureBase64.")
        require(sigPrimitive.isString && sigPrimitive.content.isNotBlank()) {
            "Invalid or empty signatureBase64."
        }
        val sigBytes = decodeBase64StrictOrNull(sigPrimitive.content.trim())
            ?: throw IllegalArgumentException("Malformed Base64 signature.")
        require(sigBytes.size == 64) {
            "Invalid Ed25519 signature byte length."
        }

        val payloadObj = rootObj["payload"] as? JsonObject
            ?: throw IllegalArgumentException("Missing required field: payload.")

        val licenseId = requireNonBlankString(payloadObj, "licenseId", maxLength = 128)
        val telegramUserId = requireLong(payloadObj, "telegramUserId")
        require(telegramUserId >= 0L) { "telegramUserId must be non-negative." }
        val quotaBytes = requireLong(payloadObj, "quotaBytes")
        require(quotaBytes in 1L..MAX_QUOTA_BYTES) {
            "Invalid storage quota ($quotaBytes bytes)."
        }
        val planName = requireNonBlankString(payloadObj, "planName", maxLength = 160)
        val planTypeRaw = requireNonBlankString(payloadObj, "planType", maxLength = 32)
        val planType = runCatching { LicensePlanType.valueOf(planTypeRaw) }.getOrElse {
            throw IllegalArgumentException("Unsupported planType: $planTypeRaw.")
        }
        val issuedAtEpochMs = requireLong(payloadObj, "issuedAtEpochMs")
        val activatedAtEpochMs = requireLong(payloadObj, "activatedAtEpochMs")
        val expiresAtEpochMs = requireLong(payloadObj, "expiresAtEpochMs")
        require(issuedAtEpochMs > 0L && activatedAtEpochMs > 0L && expiresAtEpochMs > 0L) {
            "License timestamps must be positive."
        }

        val version = (payloadObj["version"] as? JsonPrimitive)?.intOrNull ?: 1
        require(version in 1..100) { "Unsupported license version: $version." }

        if (version >= 3) {
            // Canonical JSON v3 requires explicit presence & type safety of every signed field
            requireStringField(payloadObj, "note", maxLength = 1024)
            requireStringField(payloadObj, "boundPhoneHash", maxLength = 128)
            requireStringField(payloadObj, "boundDeviceIdHash", maxLength = 128)
            requireInt(payloadObj, "durationMonths")
            requireStringField(payloadObj, "planTierId", maxLength = 64)
            requireStringField(payloadObj, "planSecretTag", maxLength = 128)
        }

        val note = (payloadObj["note"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        val boundPhoneHash = (payloadObj["boundPhoneHash"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        val boundDeviceIdHash = (payloadObj["boundDeviceIdHash"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        val durationMonths = (payloadObj["durationMonths"] as? JsonPrimitive)?.intOrNull ?: 0
        val planTierId = (payloadObj["planTierId"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        val planSecretTag = (payloadObj["planSecretTag"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""

        return SignedLicenseCertificate(
            payload = LicensePayload(
                licenseId = licenseId,
                telegramUserId = telegramUserId,
                quotaBytes = quotaBytes,
                planName = planName,
                planType = planType,
                issuedAtEpochMs = issuedAtEpochMs,
                activatedAtEpochMs = activatedAtEpochMs,
                expiresAtEpochMs = expiresAtEpochMs,
                version = version,
                note = note,
                boundPhoneHash = boundPhoneHash,
                boundDeviceIdHash = boundDeviceIdHash,
                durationMonths = durationMonths,
                planTierId = planTierId,
                planSecretTag = planSecretTag
            ),
            signatureBase64 = sigPrimitive.content.trim()
        )
    }

    private fun requireNonBlankString(obj: JsonObject, key: String, maxLength: Int): String {
        val prim = obj[key] as? JsonPrimitive
            ?: throw IllegalArgumentException("Missing required field: $key.")
        if (!prim.isString || prim.content.isBlank()) {
            throw IllegalArgumentException("Field $key must be a non-empty string.")
        }
        if (prim.content.length > maxLength) {
            throw IllegalArgumentException("Field $key exceeds maximum length.")
        }
        return prim.content
    }

    private fun requireStringField(obj: JsonObject, key: String, maxLength: Int): String {
        val prim = obj[key] as? JsonPrimitive
            ?: throw IllegalArgumentException("Missing required field: $key.")
        if (!prim.isString) {
            throw IllegalArgumentException("Field $key must be a string.")
        }
        if (prim.content.length > maxLength) {
            throw IllegalArgumentException("Field $key exceeds maximum length.")
        }
        return prim.content
    }

    private fun requireLong(obj: JsonObject, key: String): Long {
        val prim = obj[key] as? JsonPrimitive
            ?: throw IllegalArgumentException("Missing required field: $key.")
        if (prim.isString) {
            throw IllegalArgumentException("Field $key must be a numeric integer.")
        }
        return prim.longOrNull
            ?: throw IllegalArgumentException("Field $key must be a valid 64-bit integer.")
    }

    private fun requireInt(obj: JsonObject, key: String): Int {
        val prim = obj[key] as? JsonPrimitive
            ?: throw IllegalArgumentException("Missing required field: $key.")
        if (prim.isString) {
            throw IllegalArgumentException("Field $key must be an integer.")
        }
        return prim.intOrNull
            ?: throw IllegalArgumentException("Field $key must be a valid integer.")
    }

    fun encodeCertificateToken(cert: SignedLicenseCertificate): String {
        val jsonBytes = json.encodeToString(SignedLicenseCertificate.serializer(), cert)
            .toByteArray(StandardCharsets.UTF_8)
        val useKdv1 = cert.payload.version >= 2 ||
            cert.payload.boundPhoneHash.isNotEmpty() ||
            cert.payload.boundDeviceIdHash.isNotEmpty() ||
            cert.payload.planSecretTag.isNotEmpty()
        val prefix = if (useKdv1) LICENSE_PREFIX_KDV1 else LEGACY_PREFIX_TGV1
        return prefix + encodeUrlSafeNoPadding(jsonBytes)
    }

    fun verifySignature(
        canonicalMessage: String,
        signatureBase64: String,
        publicKeySpkiBase64: String = configuredPublicKeyBase64()
    ): Boolean {
        return try {
            val spkiBytes = decodeBase64StrictOrNull(publicKeySpkiBase64) ?: return false
            val publicKeyParams = parseEd25519PublicKey(spkiBytes) ?: return false
            val sigBytes = decodeBase64StrictOrNull(signatureBase64) ?: return false
            if (sigBytes.size != 64) return false

            val verifier = Ed25519Signer()
            verifier.init(false, publicKeyParams)
            val messageBytes = canonicalMessage.toByteArray(StandardCharsets.UTF_8)
            verifier.update(messageBytes, 0, messageBytes.size)
            verifier.verifySignature(sigBytes)
        } catch (_: Exception) {
            false
        }
    }

    fun verifyRevocationList(
        signedList: SignedRevocationList,
        publicKeySpkiBase64: String = configuredPublicKeyBase64()
    ): Boolean {
        return verifySignature(
            canonicalMessage = signedList.payload.canonicalSigningString(),
            signatureBase64 = signedList.signatureBase64,
            publicKeySpkiBase64 = publicKeySpkiBase64
        )
    }

    fun evaluateLicense(
        certificate: SignedLicenseCertificate?,
        authenticatedTelegramUserId: Long?,
        revokedLicenseIds: Set<String>,
        nowEpochMs: Long = System.currentTimeMillis(),
        publicKeySpkiBase64: String = configuredPublicKeyBase64(),
        authenticatedPhoneNumber: String? = null,
        currentInstallationId: String? = null,
        additionalTrustedPublicKeys: List<String> = emptyList(),
        enforceAccountBindingWhenAuthenticated: Boolean = true,
        enforceDeviceBinding: Boolean = true
    ): LicenseEvaluation {
        if (certificate == null) {
            return LicenseEvaluation(
                status = LicenseStatus.UNLICENSED,
                certificate = null,
                daysRemaining = null,
                hoursRemaining = null,
                warningBannerMessage = null
            )
        }

        val payload = certificate.payload

        // 1. Verify Ed25519 signature BEFORE trusting ANY payload value (quota, expiry, bindings)
        val candidateKeys = (listOf(publicKeySpkiBase64) + additionalTrustedPublicKeys)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val canonicalMsg = payload.canonicalSigningMessage()
        val signatureValid = candidateKeys.any { key ->
            verifySignature(
                canonicalMessage = canonicalMsg,
                signatureBase64 = certificate.signatureBase64,
                publicKeySpkiBase64 = key
            )
        }
        if (!signatureValid) {
            return LicenseEvaluation(
                status = LicenseStatus.INVALID_SIGNATURE,
                certificate = certificate,
                daysRemaining = null,
                hoursRemaining = null,
                warningBannerMessage = null,
                errorDetail = "Invalid Ed25519 signature. License payload was modified or signed by an untrusted key."
            )
        }

        // 2. Validate storage quota bounds
        if (payload.quotaBytes <= 0L || payload.quotaBytes > MAX_QUOTA_BYTES || payload.licenseId.isBlank() || payload.planName.isBlank()) {
            return LicenseEvaluation(
                status = LicenseStatus.INVALID,
                certificate = certificate,
                daysRemaining = null,
                hoursRemaining = null,
                warningBannerMessage = null,
                errorDetail = "Invalid storage quota or missing required license metadata."
            )
        }

        // 3. Verify per-plan HMAC secret tag when present
        if (payload.planSecretTag.isNotBlank()) {
            val expectedTag = Ed25519OfflineKeyIssuer.derivePlanSecretTag(
                licenseId = payload.licenseId,
                tierId = payload.planTierId.ifBlank { "tier_custom" },
                quotaBytes = payload.quotaBytes,
                durationMonths = payload.durationMonths,
                boundPhoneHash = payload.boundPhoneHash,
                expiresAtEpochMs = payload.expiresAtEpochMs
            )
            if (!MessageDigest.isEqual(
                    expectedTag.toByteArray(StandardCharsets.UTF_8),
                    payload.planSecretTag.toByteArray(StandardCharsets.UTF_8)
                )
            ) {
                return LicenseEvaluation(
                    status = LicenseStatus.INVALID,
                    certificate = certificate,
                    daysRemaining = null,
                    hoursRemaining = null,
                    warningBannerMessage = null,
                    errorDetail = "Plan quota integrity tag verification failed."
                )
            }
        }

        // 4. Check local revocation list
        if (revokedLicenseIds.contains(payload.licenseId)) {
            return LicenseEvaluation(
                status = LicenseStatus.REVOKED,
                certificate = certificate,
                daysRemaining = null,
                hoursRemaining = null,
                warningBannerMessage = null,
                errorDetail = "This license has been revoked locally. Contact ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} for assistance."
            )
        }

        // 5. Strict expiration validation
        val remainingMs = payload.expiresAtEpochMs - nowEpochMs
        if (remainingMs <= 0L || payload.expiresAtEpochMs <= payload.issuedAtEpochMs) {
            return LicenseEvaluation(
                status = LicenseStatus.EXPIRED,
                certificate = certificate,
                daysRemaining = 0L,
                hoursRemaining = 0L,
                warningBannerMessage = "Your ${payload.planName} plan has expired. Renew with ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} to unlock uploads, downloads, and file management.",
                errorDetail = "License expired on ${payload.expiresAtEpochMs}."
            )
        }

        // 6. Enforce Telegram User ID binding when present
        if (payload.telegramUserId != 0L && enforceAccountBindingWhenAuthenticated) {
            if (authenticatedTelegramUserId == null || authenticatedTelegramUserId <= 0L) {
                return LicenseEvaluation(
                    status = LicenseStatus.ACCOUNT_MISMATCH,
                    certificate = certificate,
                    daysRemaining = null,
                    hoursRemaining = null,
                    warningBannerMessage = null,
                    errorDetail = "Account mismatch: sign in to Telegram User ID ${payload.telegramUserId} to use this license."
                )
            }
            if (payload.telegramUserId != authenticatedTelegramUserId) {
                return LicenseEvaluation(
                    status = LicenseStatus.ACCOUNT_MISMATCH,
                    certificate = certificate,
                    daysRemaining = null,
                    hoursRemaining = null,
                    warningBannerMessage = null,
                    errorDetail = "Account mismatch: license is bound to Telegram ID ${payload.telegramUserId}, current account is $authenticatedTelegramUserId."
                )
            }
        }

        // 7. Enforce optional Telegram phone number binding
        if (payload.boundPhoneHash.isNotBlank() && enforceAccountBindingWhenAuthenticated) {
            val cleanPhone = authenticatedPhoneNumber?.trim().orEmpty()
            if (cleanPhone.isEmpty()) {
                return LicenseEvaluation(
                    status = LicenseStatus.ACCOUNT_MISMATCH,
                    certificate = certificate,
                    daysRemaining = null,
                    hoursRemaining = null,
                    warningBannerMessage = null,
                    errorDetail = "Account mismatch: sign in with the Telegram phone number this key is bound to."
                )
            }
            val actualPhoneHash = Ed25519OfflineKeyIssuer.hashNormalizedPhone(cleanPhone)
            if (!MessageDigest.isEqual(
                    actualPhoneHash.toByteArray(StandardCharsets.UTF_8),
                    payload.boundPhoneHash.toByteArray(StandardCharsets.UTF_8)
                )
            ) {
                return LicenseEvaluation(
                    status = LicenseStatus.ACCOUNT_MISMATCH,
                    certificate = certificate,
                    daysRemaining = null,
                    hoursRemaining = null,
                    warningBannerMessage = null,
                    errorDetail = "Account mismatch: phone number does not match this license's bound phone."
                )
            }
        }

        // 8. Enforce optional device installation lock strictly when present
        if (payload.boundDeviceIdHash.isNotBlank() && enforceDeviceBinding) {
            val cleanInstallId = currentInstallationId?.trim().orEmpty()
            if (cleanInstallId.isEmpty()) {
                return LicenseEvaluation(
                    status = LicenseStatus.DEVICE_MISMATCH,
                    certificate = certificate,
                    daysRemaining = null,
                    hoursRemaining = null,
                    warningBannerMessage = null,
                    errorDetail = "Device mismatch: device installation identity is unavailable."
                )
            }
            val actualDeviceHash = Ed25519OfflineKeyIssuer.hashInstallationId(cleanInstallId)
            if (!MessageDigest.isEqual(
                    actualDeviceHash.toByteArray(StandardCharsets.UTF_8),
                    payload.boundDeviceIdHash.toByteArray(StandardCharsets.UTF_8)
                )
            ) {
                return LicenseEvaluation(
                    status = LicenseStatus.DEVICE_MISMATCH,
                    certificate = certificate,
                    daysRemaining = null,
                    hoursRemaining = null,
                    warningBannerMessage = null,
                    errorDetail = "Device mismatch: this license is bound to a different device installation."
                )
            }
        }

        val hoursRemaining = (remainingMs + 3_599_999L) / 3_600_000L
        val daysRemaining = remainingMs / (24L * 60L * 60L * 1000L)

        // 9. Valid / Expiring Soon
        return when {
            remainingMs <= TelegriveConstants.ONE_DAY_MS -> LicenseEvaluation(
                status = LicenseStatus.EXPIRING_SOON,
                certificate = certificate,
                daysRemaining = daysRemaining,
                hoursRemaining = hoursRemaining,
                warningBannerMessage = "1-Day Renewal Alert: Your ${payload.planName} license expires in ${hoursRemaining}h. Contact ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} to renew without losing access."
            )
            remainingMs <= TelegriveConstants.THREE_DAYS_MS -> LicenseEvaluation(
                status = LicenseStatus.EXPIRING_SOON,
                certificate = certificate,
                daysRemaining = daysRemaining,
                hoursRemaining = hoursRemaining,
                warningBannerMessage = "3-Day Renewal Alert: Your ${payload.planName} license expires in ${daysRemaining.coerceAtLeast(1)} day(s). Renew early to extend your existing expiration date."
            )
            else -> LicenseEvaluation(
                status = LicenseStatus.ACTIVE,
                certificate = certificate,
                daysRemaining = daysRemaining,
                hoursRemaining = hoursRemaining,
                warningBannerMessage = null
            )
        }
    }

    internal fun parseEd25519PublicKey(bytes: ByteArray): Ed25519PublicKeyParameters? {
        return try {
            if (bytes.size == 32) {
                Ed25519PublicKeyParameters(bytes, 0)
            } else {
                val keyParam = PublicKeyFactory.createKey(bytes)
                keyParam as? Ed25519PublicKeyParameters
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun encodeUrlSafeNoPadding(bytes: ByteArray): String {
        return try {
            Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        } catch (_: Throwable) {
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }

    private fun decodeBase64StrictOrNull(input: String): ByteArray? {
        val compact = input.trim()
        if (compact.isEmpty() || !STRICT_BASE64_REGEX.matches(compact)) return null
        if (compact.length % 4 == 1) return null
        val normalized = compact.replace('-', '+').replace('_', '/')
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        return try {
            Base64.decode(padded, Base64.DEFAULT)
        } catch (_: Throwable) {
            runCatching { java.util.Base64.getDecoder().decode(padded) }.getOrNull()
        }
    }
}
