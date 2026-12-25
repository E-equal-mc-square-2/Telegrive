package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.LicenseRepository
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.LicensePayload
import com.example.domain.model.LicensePlanType
import com.example.domain.model.LicenseStatus
import com.example.domain.model.SignedLicenseCertificate
import com.example.domain.model.TelegriveConstants
import com.example.security.Ed25519LicenseVerifier
import com.example.security.Ed25519OfflineKeyIssuer
import com.example.security.OfflineKeyIssueRequest
import com.example.security.OfflineKeypairBundle
import com.example.security.SecureVaultStorage
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Ed25519LicenseSecurityTest {

    private lateinit var context: Context
    private lateinit var vault: SecureVaultStorage
    private lateinit var licenseRepo: LicenseRepository
    private lateinit var ownerKeys: OfflineKeypairBundle
    private val now = 1_750_000_000_000L

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        vault = SecureVaultStorage(context)
        vault.clearOwnerOfflineSigningKeypair()
        licenseRepo = LicenseRepository(vault)
        licenseRepo.clearLocalLicenseBinding()
        licenseRepo.clearLocalActivationsForTesting()
        ownerKeys = Ed25519OfflineKeyIssuer.generateKeypair()
        licenseRepo.setPublicKeyForTesting(ownerKeys.publicKeySpkiBase64)
    }

    private fun issueSampleLicense(
        telegramUserId: Long = 555666L,
        phoneNumber: String = "+95912345678",
        boundDeviceIdRaw: String = "",
        customLicenseId: String = "KD-SEC-001",
        note: String = "Signed promo note",
        durationMonths: Int = 3,
        quotaBytes: Long = 500L * DefaultPricingCatalog.GB
    ): Pair<com.example.security.OfflineIssuedKeyRecord, SignedLicenseCertificate> {
        val issued = Ed25519OfflineKeyIssuer.issueOfflineLicense(
            privateKeyPkcs8Base64 = ownerKeys.privateKeyPkcs8Base64,
            request = OfflineKeyIssueRequest(
                tierId = "tier_500gb",
                planName = "Aether Cloud (500 GB)",
                quotaBytes = quotaBytes,
                phoneNumber = phoneNumber,
                telegramUserId = telegramUserId,
                customLicenseId = customLicenseId,
                durationMonths = durationMonths,
                boundDeviceIdRaw = boundDeviceIdRaw,
                note = note,
                nowEpochMs = now
            )
        ).getOrThrow()
        val parsed = Ed25519LicenseVerifier.parseCertificate(issued.token).getOrThrow()
        return issued to parsed
    }

    @Test
    fun `valid canonical v3 Ed25519 license verifies offline and activates`() {
        val (issued, cert) = issueSampleLicense()
        assertEquals(3, cert.payload.version)
        assertTrue(issued.token.startsWith("KDV1."))

        val eval = licenseRepo.activateLicense(
            rawInput = issued.token,
            authenticatedUserId = 555666L,
            nowEpochMs = now,
            authenticatedPhoneNumber = "0912345678"
        ).getOrThrow()

        assertEquals(LicenseStatus.ACTIVE, eval.status)
        assertTrue(eval.isPremiumUnlocked)
        assertEquals(500L * DefaultPricingCatalog.GB, eval.certificate?.payload?.quotaBytes)
    }

    @Test
    fun `tampered Ed25519 signature or corrupted signature byte is rejected`() {
        val (_, cert) = issueSampleLicense()
        val sigBytes = Base64.getDecoder().decode(cert.signatureBase64)
        sigBytes[0] = (sigBytes[0].toInt() xor 0xFF).toByte()
        val forgedToken = Ed25519LicenseVerifier.encodeCertificateToken(
            cert.copy(signatureBase64 = Base64.getEncoder().encodeToString(sigBytes))
        )

        val result = licenseRepo.activateLicense(
            rawInput = forgedToken,
            authenticatedUserId = 555666L,
            nowEpochMs = now,
            authenticatedPhoneNumber = "0912345678"
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("Invalid Ed25519 signature") == true)
    }

    @Test
    fun `modifying quota expiration planName licenseId or note invalidates canonical v3 signature`() {
        val (_, cert) = issueSampleLicense()
        val mutations = listOf(
            cert.copy(payload = cert.payload.copy(quotaBytes = 9999L * DefaultPricingCatalog.TB)),
            cert.copy(payload = cert.payload.copy(expiresAtEpochMs = cert.payload.expiresAtEpochMs + 86_400_000L)),
            cert.copy(payload = cert.payload.copy(planName = "Cosmic Hacked Plan")),
            cert.copy(payload = cert.payload.copy(licenseId = "KD-TAMPERED-999")),
            cert.copy(payload = cert.payload.copy(note = "Tampered note"))
        )

        for (tamperedCert in mutations) {
            val eval = Ed25519LicenseVerifier.evaluateLicense(
                certificate = tamperedCert,
                authenticatedTelegramUserId = 555666L,
                revokedLicenseIds = emptySet(),
                nowEpochMs = now,
                publicKeySpkiBase64 = ownerKeys.publicKeySpkiBase64,
                authenticatedPhoneNumber = "0912345678"
            )
            assertEquals(LicenseStatus.INVALID_SIGNATURE, eval.status)
            assertFalse(eval.isPremiumUnlocked)
        }
    }

    @Test
    fun `expired license is rejected with EXPIRED status`() {
        val (issued, _) = issueSampleLicense(durationMonths = 1)
        val afterExpiry = now + 45L * 24 * 60 * 60 * 1000L
        val result = licenseRepo.activateLicense(
            rawInput = issued.token,
            authenticatedUserId = 555666L,
            nowEpochMs = afterExpiry,
            authenticatedPhoneNumber = "0912345678"
        )
        assertTrue(result.isFailure)
        val eval = licenseRepo.evaluateForUser(
            authenticatedUserId = 555666L,
            nowEpochMs = afterExpiry,
            authenticatedPhoneNumber = "0912345678"
        )
        assertEquals(LicenseStatus.EXPIRED, eval.status)
        assertFalse(eval.isPremiumUnlocked)
    }

    @Test
    fun `device mismatch returns DEVICE_MISMATCH and rejects activation`() {
        val (_, cert) = issueSampleLicense(boundDeviceIdRaw = "tgv_inst_other_device_xyz")
        val eval = Ed25519LicenseVerifier.evaluateLicense(
            certificate = cert,
            authenticatedTelegramUserId = 555666L,
            revokedLicenseIds = emptySet(),
            nowEpochMs = now,
            publicKeySpkiBase64 = ownerKeys.publicKeySpkiBase64,
            authenticatedPhoneNumber = "0912345678",
            currentInstallationId = vault.getOrCreateInstallationId()
        )
        assertEquals(LicenseStatus.DEVICE_MISMATCH, eval.status)
        assertFalse(eval.isPremiumUnlocked)

        val token = Ed25519LicenseVerifier.encodeCertificateToken(cert)
        val activateRes = licenseRepo.activateLicense(
            rawInput = token,
            authenticatedUserId = 555666L,
            nowEpochMs = now,
            authenticatedPhoneNumber = "0912345678"
        )
        assertTrue(activateRes.isFailure)
        assertTrue(activateRes.exceptionOrNull()?.message?.contains("Device mismatch") == true)
    }

    @Test
    fun `account mismatch on Telegram UID or Phone returns ACCOUNT_MISMATCH`() {
        val (_, cert) = issueSampleLicense(telegramUserId = 555666L, phoneNumber = "+95912345678")

        val wrongUidEval = Ed25519LicenseVerifier.evaluateLicense(
            certificate = cert,
            authenticatedTelegramUserId = 999111L,
            revokedLicenseIds = emptySet(),
            nowEpochMs = now,
            publicKeySpkiBase64 = ownerKeys.publicKeySpkiBase64,
            authenticatedPhoneNumber = "+95912345678"
        )
        assertEquals(LicenseStatus.ACCOUNT_MISMATCH, wrongUidEval.status)
        assertFalse(wrongUidEval.isPremiumUnlocked)

        val wrongPhoneEval = Ed25519LicenseVerifier.evaluateLicense(
            certificate = cert,
            authenticatedTelegramUserId = 555666L,
            revokedLicenseIds = emptySet(),
            nowEpochMs = now,
            publicKeySpkiBase64 = ownerKeys.publicKeySpkiBase64,
            authenticatedPhoneNumber = "+95999988877"
        )
        assertEquals(LicenseStatus.ACCOUNT_MISMATCH, wrongPhoneEval.status)
        assertFalse(wrongPhoneEval.isPremiumUnlocked)
    }

    @Test
    fun `malformed base64 oversized token and missing required fields are rejected safely`() {
        // Missing KDV1 prefix
        assertTrue(Ed25519LicenseVerifier.parseCertificate("TG-PREM-NOT-KDV1").isFailure)

        // Malformed Base64 characters
        assertTrue(Ed25519LicenseVerifier.parseCertificate("KDV1.!!!not_valid_base64!!!").isFailure)

        // Oversized input (> 16,384 chars)
        val oversized = "KDV1." + "A".repeat(20_000)
        assertTrue(Ed25519LicenseVerifier.parseCertificate(oversized).isFailure)

        // Valid Base64 JSON missing required fields / wrong types
        val missingFieldJson = """{"payload":{"licenseId":"KD-1"},"signatureBase64":"${"A".repeat(88)}"}"""
        val b64Missing = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(missingFieldJson.toByteArray(StandardCharsets.UTF_8))
        assertTrue(Ed25519LicenseVerifier.parseCertificate("KDV1.$b64Missing").isFailure)
    }

    @Test
    fun `duplicate activation on a different local account is blocked offline`() {
        val (issued, _) = issueSampleLicense(telegramUserId = 0L, phoneNumber = "")

        val firstActivation = licenseRepo.activateLicense(
            rawInput = issued.token,
            authenticatedUserId = 100001L,
            nowEpochMs = now,
            authenticatedPhoneNumber = null
        )
        assertTrue(firstActivation.isSuccess)

        val secondAccountActivation = licenseRepo.activateLicense(
            rawInput = issued.token,
            authenticatedUserId = 200002L,
            nowEpochMs = now,
            authenticatedPhoneNumber = null
        )
        assertTrue(secondAccountActivation.isFailure)
        assertTrue(
            secondAccountActivation.exceptionOrNull()?.message?.contains("Duplicate activation blocked") == true
        )
    }

    @Test
    fun `issuing fails cleanly when private key is unavailable and encrypted backup recovery restores signing`() {
        // No private key stored yet
        assertFalse(licenseRepo.hasOwnerOfflinePrivateKey())
        val issueWithoutKey = licenseRepo.issueOfflinePhoneBoundKey(
            OfflineKeyIssueRequest(
                tierId = "tier_50gb",
                planName = "Vanta Pulse (50 GB)",
                quotaBytes = 50L * DefaultPricingCatalog.GB,
                durationMonths = 1,
                nowEpochMs = now
            ),
            ownerUserId = TelegriveConstants.OWNER_TELEGRAM_USER_ID
        )
        assertTrue(issueWithoutKey.isFailure)
        assertTrue(
            issueWithoutKey.exceptionOrNull()?.message?.contains("Private signing key is unavailable") == true
        )

        // Generate keypair -> export encrypted backup -> wipe key -> wrong passphrase rejected -> right passphrase restores
        val bundle = licenseRepo.generateOwnerOfflineKeypair(TelegriveConstants.OWNER_TELEGRAM_USER_ID)
        val encryptedBackup = licenseRepo.exportEncryptedOwnerKeyBackup(
            passphrase = "CorrectHorseBattery99!",
            ownerUserId = TelegriveConstants.OWNER_TELEGRAM_USER_ID
        ).getOrThrow()
        assertTrue(encryptedBackup.startsWith("KDKEY1."))

        vault.clearOwnerOfflineSigningKeypair()
        assertFalse(licenseRepo.hasOwnerOfflinePrivateKey())

        val wrongPass = licenseRepo.importEncryptedOwnerKeyBackup(
            backupToken = encryptedBackup,
            passphrase = "WrongPassword123",
            ownerUserId = TelegriveConstants.OWNER_TELEGRAM_USER_ID
        )
        assertTrue(wrongPass.isFailure)

        val restoredPub = licenseRepo.importEncryptedOwnerKeyBackup(
            backupToken = encryptedBackup,
            passphrase = "CorrectHorseBattery99!",
            ownerUserId = TelegriveConstants.OWNER_TELEGRAM_USER_ID
        ).getOrThrow()
        assertEquals(bundle.publicKeySpkiBase64, restoredPub)
        assertTrue(licenseRepo.hasOwnerOfflinePrivateKey())
    }

    @Test
    fun `public key mismatch rejects license signed by a different Ed25519 keypair`() {
        val (issued, _) = issueSampleLicense()
        val otherKeys = Ed25519OfflineKeyIssuer.generateKeypair()
        licenseRepo.setPublicKeyForTesting(otherKeys.publicKeySpkiBase64)

        val activateRes = licenseRepo.activateLicense(
            rawInput = issued.token,
            authenticatedUserId = 555666L,
            nowEpochMs = now,
            authenticatedPhoneNumber = "0912345678"
        )
        assertTrue(activateRes.isFailure)
        assertTrue(activateRes.exceptionOrNull()?.message?.contains("Invalid Ed25519 signature") == true)
    }

    @Test
    fun `cannot sign or forge license using only the embedded public key`() {
        val (_, cert) = issueSampleLicense()
        // Attempt to treat public key bytes as a private key -> rejected / cannot mint valid signature
        val pubBytes = Base64.getDecoder().decode(ownerKeys.publicKeySpkiBase64)
        val rawAttempt = runCatching {
            Ed25519OfflineKeyIssuer.issueOfflineLicense(
                privateKeyPkcs8Base64 = Base64.getEncoder().encodeToString(pubBytes),
                request = OfflineKeyIssueRequest(
                    tierId = "tier_500tb",
                    planName = "Cosmic 500 TB",
                    quotaBytes = 500L * DefaultPricingCatalog.TB,
                    durationMonths = 12,
                    nowEpochMs = now
                )
            ).getOrThrow()
        }
        assertTrue(rawAttempt.isFailure)

        // Confirm valid signature still rejects forged signature string reusing original cert's token
        val forgedCert = cert.copy(signatureBase64 = Base64.getEncoder().encodeToString(ByteArray(64) { 1 }))
        val forgedToken = Ed25519LicenseVerifier.encodeCertificateToken(forgedCert)
        assertTrue(
            licenseRepo.activateLicense(forgedToken, 555666L, now, "0912345678").isFailure
        )
    }

    @Test
    fun `signed legacy v1 license still verifies while unsigned or tampered legacy fails`() {
        val legacyPayload = LicensePayload(
            licenseId = "TGL-LEGACY01",
            telegramUserId = 445566L,
            quotaBytes = 100L * DefaultPricingCatalog.GB,
            planName = "Nebula Legacy 100GB",
            planType = LicensePlanType.MONTHLY,
            issuedAtEpochMs = now,
            activatedAtEpochMs = now,
            expiresAtEpochMs = now + 30L * 24 * 60 * 60 * 1000L,
            version = 1
        )
        val privBytes = Base64.getDecoder().decode(ownerKeys.privateKeyPkcs8Base64)
        val privParam = PrivateKeyFactory.createKey(privBytes) as Ed25519PrivateKeyParameters
        val signer = Ed25519Signer().apply { init(true, privParam) }
        val legacyBytes = legacyPayload.canonicalSigningString().toByteArray(StandardCharsets.UTF_8)
        signer.update(legacyBytes, 0, legacyBytes.size)
        val sigB64 = Base64.getEncoder().encodeToString(signer.generateSignature())

        val legacyToken = Ed25519LicenseVerifier.encodeCertificateToken(
            SignedLicenseCertificate(legacyPayload, sigB64)
        )
        assertTrue(legacyToken.startsWith("TGV1."))

        val okEval = licenseRepo.activateLicense(legacyToken, 445566L, now).getOrThrow()
        assertEquals(LicenseStatus.ACTIVE, okEval.status)

        // Unsigned legacy spoof attempt (all-zero signature) fails
        val spoofedLegacy = Ed25519LicenseVerifier.encodeCertificateToken(
            SignedLicenseCertificate(legacyPayload, Base64.getEncoder().encodeToString(ByteArray(64)))
        )
        assertTrue(licenseRepo.activateLicense(spoofedLegacy, 445566L, now).isFailure)
    }
}
