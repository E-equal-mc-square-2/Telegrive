package com.telegrive.licensegen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class OwnerLicenseManagerTest {

    @Test
    fun `issue renew and revoke licenses with encrypted owner storage`() {
        val tempDir = Files.createTempDirectory("tg_owner_test").toFile()
        val mgr = OwnerLicenseManager(tempDir)
        val pass = "owner-secret-passphrase"

        val pubKey = mgr.generateAndStoreKeyPair(pass)
        assertTrue(pubKey.isNotBlank())

        val now = 1_700_000_000_000L
        val issued = mgr.issueLicense(
            passphrase = pass,
            telegramUserId = 123456789L,
            quotaBytes = 50L * 1024L * 1024L * 1024L,
            planName = "50 GB Monthly",
            planType = PlanType.MONTHLY,
            durationDays = 30,
            paymentAmountMmk = 5_000L,
            paymentReference = "KBZPay #9981",
            nowMs = now
        )
        val token = mgr.exportToken(issued.certificate)
        assertTrue(token.startsWith("TGV1."))

        // Renew BEFORE expiration -> extends existing expiry
        val renewedEarly = mgr.renewLicense(
            passphrase = pass,
            previousLicenseId = issued.certificate.payload.licenseId,
            planType = PlanType.MONTHLY,
            durationDays = 30,
            paymentAmountMmk = 5_000L,
            paymentReference = "WavePay #441",
            nowMs = now + 5L * 24L * 60L * 60L * 1000L
        )
        assertEquals(
            issued.certificate.payload.expiresAtEpochMs + 30L * 24L * 60L * 60L * 1000L,
            renewedEarly.certificate.payload.expiresAtEpochMs
        )

        val revList = mgr.revokeAndExportList(pass, issued.certificate.payload.licenseId, nowMs = now + 1000L)
        assertTrue(revList.payload.revokedLicenseIds.contains(issued.certificate.payload.licenseId))
        assertEquals(2, mgr.listRecords(pass).size)
    }
}
