package com.example.security

import android.util.Base64
import com.example.BuildConfig
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.LicenseStatus
import com.example.domain.model.SignedLicenseCertificate
import com.example.domain.model.SignedRevocationList
import com.example.domain.model.TelegriveConstants
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.crypto.util.PublicKeyFactory
import java.nio.charset.StandardCharsets

/**
 * Cryptographic offline license verifier using Ed25519 asymmetric signatures.
 * Only the owner's PUBLIC verification key ever exists in the customer app.
 * The private signing key resides exclusively in the separate Owner License Generator tool.
 */
object Ed25519LicenseVerifier {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private const val FALLBACK_PUBLIC_KEY_SPKI_B64 =
        "MCowBQYDK2VwAyEAz6x7K2t7L1uW9k2P6vM8R0nJ5tL4yQ9xB7vN3mK2pQ8="

    fun configuredPublicKeyBase64(): String {
        val fromConfig = BuildConfig.TELEGRIVE_LICENSE_PUBLIC_KEY.trim()
        return fromConfig.ifEmpty { FALLBACK_PUBLIC_KEY_SPKI_B64 }
    }

    fun parseCertificate(rawInput: String): Result<SignedLicenseCertificate> = runCatching {
        val trimmed = rawInput.trim()
        val jsonText = if (trimmed.startsWith("TGV1.")) {
            val encoded = trimmed.removePrefix("TGV1.")
            String(decodeBase64Flexible(encoded), StandardCharsets.UTF_8)
        } else {
            trimmed
        }
        json.decodeFromString<SignedLicenseCertificate>(jsonText)
    }

    fun encodeCertificateToken(cert: SignedLicenseCertificate): String {
        val jsonBytes = json.encodeToString(SignedLicenseCertificate.serializer(), cert)
            .toByteArray(StandardCharsets.UTF_8)
        return "TGV1." + Base64.encodeToString(jsonBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun verifySignature(
        canonicalMessage: String,
        signatureBase64: String,
        publicKeySpkiBase64: String = configuredPublicKeyBase64()
    ): Boolean {
        return try {
            val spkiBytes = decodeBase64Flexible(publicKeySpkiBase64)
            val publicKeyParams = parseEd25519PublicKey(spkiBytes) ?: return false
            val sigBytes = decodeBase64Flexible(signatureBase64)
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
        publicKeySpkiBase64: String = configuredPublicKeyBase64()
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

        // 1. Verify cryptographic signature (never trust locally stored JSON blindly)
        val signatureValid = verifySignature(
            canonicalMessage = payload.canonicalSigningString(),
            signatureBase64 = certificate.signatureBase64,
            publicKeySpkiBase64 = publicKeySpkiBase64
        )
        if (!signatureValid) {
            return LicenseEvaluation(
                status = LicenseStatus.INVALID,
                certificate = certificate,
                daysRemaining = null,
                hoursRemaining = null,
                warningBannerMessage = null,
                errorDetail = "License signature failed cryptographic verification."
            )
        }

        // 2. Verify account binding (one license belongs to one Telegram User ID)
        if (authenticatedTelegramUserId != null && payload.telegramUserId != authenticatedTelegramUserId) {
            return LicenseEvaluation(
                status = LicenseStatus.INVALID,
                certificate = certificate,
                daysRemaining = null,
                hoursRemaining = null,
                warningBannerMessage = null,
                errorDetail = "This license is bound to Telegram User ID ${payload.telegramUserId}, not your signed-in account ($authenticatedTelegramUserId)."
            )
        }

        // 3. Check signed revocation list
        if (revokedLicenseIds.contains(payload.licenseId)) {
            return LicenseEvaluation(
                status = LicenseStatus.REVOKED,
                certificate = certificate,
                daysRemaining = null,
                hoursRemaining = null,
                warningBannerMessage = null,
                errorDetail = "This license has been revoked. Contact ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} for assistance."
            )
        }

        // 4. Enforce locked expiration policy
        val remainingMs = payload.expiresAtEpochMs - nowEpochMs
        if (remainingMs <= 0L) {
            return LicenseEvaluation(
                status = LicenseStatus.EXPIRED,
                certificate = certificate,
                daysRemaining = 0L,
                hoursRemaining = 0L,
                warningBannerMessage = "Your ${payload.planName} plan has expired. Renew with ${TelegriveConstants.OWNER_TELEGRAM_HANDLE} to unlock uploads, downloads, and file management."
            )
        }

        val hoursRemaining = (remainingMs + 3_599_999L) / 3_600_000L
        val daysRemaining = remainingMs / (24L * 60L * 60L * 1000L)

        // 5. Expiring Soon warnings: 3 days before and 1 day before expiration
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

    private fun parseEd25519PublicKey(bytes: ByteArray): Ed25519PublicKeyParameters? {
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
