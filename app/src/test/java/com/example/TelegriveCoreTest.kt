package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TelegriveDatabase
import com.example.data.repository.CloudStorageRepository
import com.example.data.repository.LicenseRepository
import com.example.data.repository.PricingRepository
import com.example.data.sync.SyncEngine
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.LicensePayload
import com.example.domain.model.LicensePlanType
import com.example.domain.model.LicenseStatus
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.RevocationListPayload
import com.example.domain.model.SignedLicenseCertificate
import com.example.domain.model.SignedRevocationList
import com.example.domain.model.TelegramAppUpdateEnvelope
import com.example.domain.model.TelegramAuthStep
import com.example.domain.model.TelegramUser
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.RemoteChannelSnapshot
import com.example.domain.telegram.RemoteFileRecord
import com.example.domain.telegram.TelegramChannelAppUpdate
import com.example.domain.telegram.TelegramChannelOption
import com.example.domain.telegram.TelegramGateway
import com.example.domain.telegram.TelegramUploadResult
import com.example.security.Ed25519LicenseVerifier
import com.example.security.PrivateSpaceCrypto
import com.example.security.SecureVaultStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.crypto.util.SubjectPublicKeyInfoFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TelegriveCoreTest {

    private lateinit var context: Context
    private lateinit var db: TelegriveDatabase
    private lateinit var vault: SecureVaultStorage
    private lateinit var crypto: PrivateSpaceCrypto
    private lateinit var fakeGateway: FakeTestTelegramGateway
    private lateinit var storageRepo: CloudStorageRepository
    private lateinit var licenseRepo: LicenseRepository
    private lateinit var syncEngine: SyncEngine

    private lateinit var testPrivKey: Ed25519PrivateKeyParameters
    private lateinit var testPubSpkiB64: String
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TelegriveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = SecureVaultStorage(context)
        crypto = PrivateSpaceCrypto(context)
        fakeGateway = FakeTestTelegramGateway()
        storageRepo = CloudStorageRepository(
            context = context,
            folderDao = db.folderDao(),
            fileDao = db.fileDao(),
            pendingOpDao = db.pendingOpDao(),
            backupDao = db.backupDao(),
            telegramGateway = fakeGateway,
            privateCrypto = crypto
        )
        licenseRepo = LicenseRepository(vault)
        syncEngine = SyncEngine(
            context = context,
            fileDao = db.fileDao(),
            pendingOpDao = db.pendingOpDao(),
            telegramGateway = fakeGateway,
            privateCrypto = crypto
        )

        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = gen.generateKeyPair()
        testPrivKey = pair.private as Ed25519PrivateKeyParameters
        val pub = pair.public as Ed25519PublicKeyParameters
        testPubSpkiB64 = Base64.getEncoder().encodeToString(
            SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(pub).encoded
        )
        licenseRepo.setPublicKeyForTesting(testPubSpkiB64)
        licenseRepo.clearLocalLicenseBinding()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun signCert(payload: LicensePayload): SignedLicenseCertificate {
        val signer = Ed25519Signer()
        signer.init(true, testPrivKey)
        val msg = payload.canonicalSigningString().toByteArray(StandardCharsets.UTF_8)
        signer.update(msg, 0, msg.size)
        val sigB64 = Base64.getEncoder().encodeToString(signer.generateSignature())
        return SignedLicenseCertificate(payload, sigB64)
    }

    private fun signRevList(payload: RevocationListPayload): SignedRevocationList {
        val signer = Ed25519Signer()
        signer.init(true, testPrivKey)
        val msg = payload.canonicalSigningString().toByteArray(StandardCharsets.UTF_8)
        signer.update(msg, 0, msg.size)
        val sigB64 = Base64.getEncoder().encodeToString(signer.generateSignature())
        return SignedRevocationList(payload, sigB64)
    }

    @Test
    fun `auth flows support phone QR 2FA channel discovery and no duplicate channels`() = runBlocking {
        fakeGateway.start()
        assertEquals(TelegramAuthStep.WaitPhoneOrQr, fakeGateway.authStep.value)

        fakeGateway.requestQrCodeLogin()
        assertTrue(fakeGateway.authStep.value is TelegramAuthStep.WaitQrCode)

        fakeGateway.submitPhoneNumber("+95912345678")
        assertTrue(fakeGateway.authStep.value is TelegramAuthStep.WaitCode)

        fakeGateway.submitVerificationCode("12345")
        assertTrue(fakeGateway.authStep.value is TelegramAuthStep.WaitPassword)

        fakeGateway.submitPassword("my-2fa-secret")
        assertTrue(fakeGateway.authStep.value is TelegramAuthStep.Ready)

        // Channel does not exist -> consent -> create once -> reconnect returns same ID
        assertEquals(null, fakeGateway.findExistingStorageChannel().getOrNull())
        val createdId = fakeGateway.createStorageChannel().getOrThrow()
        assertEquals(createdId, fakeGateway.findExistingStorageChannel().getOrNull())
    }

    @Test
    fun `license verification enforces signature account binding expiration warnings locked status and revocation`() {
        val now = 1_700_000_000_000L
        val userId = 424242L
        val thirtyGb = 30L * DefaultPricingCatalog.GB

        // 1. Valid active license
        val activePayload = LicensePayload(
            licenseId = "TGL-ACTIVE01",
            telegramUserId = userId,
            quotaBytes = thirtyGb,
            planName = "30 GB Monthly",
            planType = LicensePlanType.MONTHLY,
            issuedAtEpochMs = now,
            activatedAtEpochMs = now,
            expiresAtEpochMs = now + 10L * 24 * 60 * 60 * 1000L
        )
        val activeCert = signCert(activePayload)
        val token = Ed25519LicenseVerifier.encodeCertificateToken(activeCert)
        val evalActive = licenseRepo.activateLicense(token, userId, now).getOrThrow()
        assertEquals(LicenseStatus.ACTIVE, evalActive.status)
        assertTrue(evalActive.isPremiumUnlocked)

        // 2. Multi-device restore with same Telegram user ID works; cross-account fails
        val crossAccountAttempt = licenseRepo.activateLicense(token, 999999L, now)
        assertTrue(crossAccountAttempt.isFailure)

        // 3. Tampered certificate rejected
        val tampered = activeCert.copy(payload = activePayload.copy(quotaBytes = 10L * DefaultPricingCatalog.TB))
        val tamperedAttempt = licenseRepo.activateLicense(json.encodeToString(tampered), userId, now)
        assertTrue(tamperedAttempt.isFailure)

        // 4. 3-day and 1-day expiration warnings
        val eval3Days = licenseRepo.evaluateForUser(
            userId,
            activePayload.expiresAtEpochMs - (2L * 24 * 60 * 60 * 1000L)
        )
        assertEquals(LicenseStatus.EXPIRING_SOON, eval3Days.status)
        assertTrue(eval3Days.warningBannerMessage!!.contains("3-Day"))

        val eval1Day = licenseRepo.evaluateForUser(
            userId,
            activePayload.expiresAtEpochMs - (12L * 60 * 60 * 1000L)
        )
        assertEquals(LicenseStatus.EXPIRING_SOON, eval1Day.status)
        assertTrue(eval1Day.warningBannerMessage!!.contains("1-Day"))

        // 5. Expired -> LOCKED
        val evalExpired = licenseRepo.evaluateForUser(
            userId,
            activePayload.expiresAtEpochMs + 1000L
        )
        assertEquals(LicenseStatus.EXPIRED, evalExpired.status)
        assertFalse(evalExpired.isPremiumUnlocked)

        // 6. Signed revocation list locks the license
        val revList = signRevList(RevocationListPayload(now, listOf("TGL-ACTIVE01")))
        val revRes = licenseRepo.importSignedRevocationList(json.encodeToString(revList))
        assertTrue(revRes.isSuccess)
        val evalRevoked = licenseRepo.evaluateForUser(userId, now)
        assertEquals(LicenseStatus.REVOKED, evalRevoked.status)
        assertFalse(evalRevoked.isPremiumUnlocked)
    }

    @Test
    fun `offline queue upload sync quota enforcement trash restore and cross-device metadata reconciliation`() = runBlocking {
        storageRepo.ensureDefaultFolders()
        val channelId = fakeGateway.createStorageChannel().getOrThrow()

        // Create local file and test quota enforcement
        val sampleFile = File(context.cacheDir, "report.txt").apply {
            writeText("Telegrive confidential report content")
        }

        // Quota exceeded check
        val failQuota = storageRepo.validateUploadSizes(
            fileSizes = listOf(100L * 1024 * 1024),
            totalQuotaBytes = 50L * 1024 * 1024,
            isPremiumUnlocked = true
        )
        assertTrue(failQuota.isFailure)

        // Valid upload queued while offline/online -> processed by SyncEngine
        val queued = storageRepo.queueLocalFileUpload(
            file = sampleFile,
            mimeType = "text/plain",
            folderId = TelegriveConstants.ROOT_FOLDER_ID,
            isPrivateSpace = false,
            encryptClientSide = false,
            requiresWifi = false
        )

        val folder = storageRepo.createFolder("Work Docs", TelegriveConstants.ROOT_FOLDER_ID)
        val processed = syncEngine.processQueue(channelId, isPremiumUnlocked = true, wifiOnlyGlobal = false).getOrThrow()
        assertEquals(2, processed)

        // Rename & move to folder, then move to Trash and restore (message not deleted from Telegram!)
        storageRepo.renameFile(queued.id, "report_final.txt")
        storageRepo.moveFile(queued.id, folder.id)
        storageRepo.moveToTrash(queued.id)
        assertEquals(1, db.fileDao().observeTrashedFiles().first().size)
        assertTrue(fakeGateway.deletedMessageIds.isEmpty())

        storageRepo.restoreFromTrash(queued.id)
        assertEquals(0, db.fileDao().observeTrashedFiles().first().size)

        // Sync pending metadata patches, then simulate clean second device reconcile
        syncEngine.processQueue(channelId, isPremiumUnlocked = true, wifiOnlyGlobal = false).getOrThrow()
        db.fileDao().clearAll()
        db.folderDao().clearAll()

        val restoredCount = storageRepo.reconcileRemoteSnapshot(channelId).getOrThrow()
        assertEquals(1, restoredCount)
        val restoredFile = db.fileDao().getById(queued.id)
        assertNotNull(restoredFile)
        assertEquals("report_final.txt", restoredFile!!.name)
        assertEquals(folder.id, restoredFile.folderId)
        assertFalse(restoredFile.isTrashed)
    }

    @Test
    fun `private space AES-GCM encryption round trip and recovery key export import`() {
        val secretPayload = "Super secret private document bytes".toByteArray()
        val encrypted = crypto.encryptBytes(secretPayload)
        assertFalse(encrypted.contentEquals(secretPayload))

        val recoveryHex = crypto.exportRecoveryKeyHex()
        assertTrue(recoveryHex.replace("-", "").length == 64)
        assertTrue(crypto.importRecoveryKeyHex(recoveryHex))

        val decrypted = crypto.decryptBytes(encrypted)
        assertTrue(decrypted.contentEquals(secretPayload))
    }

    @Test
    fun `configurable pricing catalog seeds honest feature-only defaults and preserves edits`() = runBlocking {
        val pricingRepo = PricingRepository(db.pricingDao())
        pricingRepo.ensureSeeded()
        val initial = pricingRepo.tiers.first()
        assertEquals(5, initial.size)
        assertEquals("tier_free", initial[0].id)
        assertEquals(0L, initial[0].monthlyPriceMmk)
        assertEquals("tier_pro_monthly", initial[1].id)
        assertEquals(3_000L, initial[1].monthlyPriceMmk)
        assertEquals("tier_pro_yearly", initial[2].id)
        assertEquals("tier_student", initial[3].id)

        val lifetime = initial.last()
        assertEquals("tier_lifetime", lifetime.id)
        assertEquals(79_000L, lifetime.monthlyPriceMmk)

        val edited = lifetime.copy(monthlyPriceMmk = 69_000L, promoLabel = "Limited Launch", promoDiscountPercent = 10, isEnabled = true)
        pricingRepo.saveTier(edited)
        pricingRepo.ensureSeeded()
        val after = pricingRepo.tiers.first().first { it.id == edited.id }
        assertEquals(69_000L, after.monthlyPriceMmk)
        assertEquals(62_100L, after.effectiveMonthlyPriceMmk())

        licenseRepo.generateOwnerOfflineKeypair(TelegriveConstants.OWNER_TELEGRAM_USER_ID)
        val issued = licenseRepo.issueOfflinePhoneBoundKey(
            com.example.security.OfflineKeyIssueRequest(
                tierId = lifetime.id,
                planName = lifetime.label,
                quotaBytes = lifetime.quotaBytes,
                phoneNumber = "+959777888999",
                durationMonths = 1,
                amountMmk = after.effectiveMonthlyPriceMmk()
            ),
            ownerUserId = TelegriveConstants.OWNER_TELEGRAM_USER_ID
        ).getOrThrow()
        assertTrue(issued.token.startsWith("KDV1."))
    }

    @Test
    fun `price announcement persists and tracks dismissal in preferences`() = runBlocking {
        val prefs = com.example.data.preferences.TelegrivePreferences(context)
        val announcement = com.example.domain.model.PriceAnnouncement(
            id = "ann_test_500tb",
            title = "Cosmic Galaxy 500 TB Plan Live",
            message = "Get 500 TB cloud storage at 560,000 MMK/mo with 30% promo discount.",
            highlightBadge = "500 TB Launch",
            effectiveNote = "Effective immediately",
            changedSummary = "Cosmic Galaxy 500 TB: 560,000 MMK/mo",
            aiGenerated = true,
            publishedAtEpochMs = 1_700_000_000_000L
        )
        prefs.setLatestPriceAnnouncement(announcement)
        val loaded = prefs.state.first()
        assertEquals(announcement, loaded.latestPriceAnnouncement)

        prefs.dismissPriceAnnouncement(announcement.id)
        val afterDismiss = prefs.state.first()
        assertEquals(announcement.id, afterDismiss.dismissedAnnouncementId)
    }

    @Test
    fun `update metadata decodes release latest json schema`() {
        val sampleLatestJson = """
            {
              "version": "1.0.1",
              "versionCode": 10001,
              "releaseName": "Telegrive v1.0.1",
              "releaseNotes": "Automated GitHub Release for Telegrive v1.0.1",
              "downloadUrl": "https://github.com/E-equal-mc-square-2/Telegrive/releases/download/v1.0.1/Telegrive-v1.0.1.apk",
              "sha256": "abc123",
              "mandatoryUpdate": false,
              "minimumSupportedVersionCode": 1,
              "publishedAt": "2026-12-15T00:00:00Z"
            }
        """.trimIndent()
        val parsed = json.decodeFromString<com.example.data.update.UpdateMetadata>(sampleLatestJson)
        assertEquals("1.0.1", parsed.version)
        assertEquals(10001, parsed.versionCode)
        assertEquals("Telegrive v1.0.1", parsed.releaseName)
        assertFalse(parsed.mandatoryUpdate)
    }

    @Test
    fun `installation id persists across calls`() {
        val first = vault.getOrCreateInstallationId()
        val second = vault.getOrCreateInstallationId()
        assertTrue(first.startsWith("tgv_inst_"))
        assertEquals(first, second)
    }

    @Test
    fun `apk downloader resumes partial tmp file via HTTP 206 Range and verifies sha256`() = runBlocking {
        val fullPayload = ("TELEGRIVE_APK_HEADER_" + "0123456789ABCDEF".repeat(256)).toByteArray()
        val sha256 = java.security.MessageDigest.getInstance("SHA-256")
            .digest(fullPayload)
            .joinToString("") { "%02x".format(it) }

        val updatesDir = File(context.cacheDir, "telegrive_updates").apply { mkdirs() }
        org.robolectric.shadows.ShadowStatFs.registerStats(context.cacheDir.path, 100_000, 100_000, 100_000)
        File(updatesDir, "telegrive_v99999.apk").delete()
        val partialSplit = 128
        File(updatesDir, "telegrive_v99999.apk.tmp").writeBytes(fullPayload.copyOfRange(0, partialSplit))

        var seenRangeHeader: String? = null
        val server = java.net.ServerSocket(0)
        val serverThread = Thread {
            try {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Range:", ignoreCase = true)) {
                            seenRangeHeader = line.substringAfter(':').trim()
                        }
                    }
                    val remaining = fullPayload.copyOfRange(partialSplit, fullPayload.size)
                    val out = socket.getOutputStream()
                    val headers = (
                        "HTTP/1.1 206 Partial Content\r\n" +
                            "Content-Type: application/vnd.android.package-archive\r\n" +
                            "Content-Range: bytes $partialSplit-${fullPayload.size - 1}/${fullPayload.size}\r\n" +
                            "Content-Length: ${remaining.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray()
                    out.write(headers)
                    out.write(remaining)
                    out.flush()
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { server.close() }
            }
        }
        serverThread.isDaemon = true
        serverThread.start()

        val verifier = com.example.data.update.ApkChecksumVerifier(context)
        val downloader = com.example.data.update.ApkDownloader(
            context = context,
            verifier = verifier,
            allowLoopbackHttpForTests = true
        )
        val metadata = com.example.data.update.UpdateMetadata(
            version = "9.9.9",
            versionCode = 99999,
            releaseName = "Telegrive v9.9.9",
            releaseNotes = "Resumable HTTP Range update verification",
            downloadUrl = "http://127.0.0.1:${server.localPort}/Telegrive-v9.9.9.apk",
            sha256 = sha256,
            apkSizeBytes = fullPayload.size.toLong()
        )

        val resultFile = downloader.downloadApk(metadata) { _, _, _ -> }.getOrThrow()
        assertEquals("bytes=$partialSplit-", seenRangeHeader)
        assertEquals(fullPayload.size.toLong(), resultFile.length())
        assertTrue(resultFile.readBytes().contentEquals(fullPayload))
        assertEquals(sha256, verifier.calculateSha256(resultFile))
        serverThread.join(1000)
        resultFile.delete()
        Unit
    }

    @Test
    fun `offline KDV1 phone-bound key unlocks for matching phone blocks second person and validates per-plan secret`() {
        val now = 1_700_000_000_000L
        licenseRepo.setPublicKeyForTesting(null)
        licenseRepo.clearLocalLicenseBinding()
        licenseRepo.generateOwnerOfflineKeypair()

        val issued = licenseRepo.issueOfflinePhoneBoundKey(
            com.example.security.OfflineKeyIssueRequest(
                tierId = "tier_500gb",
                planName = "Aether Cloud (500 GB)",
                quotaBytes = 500L * DefaultPricingCatalog.GB,
                phoneNumber = "+959 123 45678",
                durationMonths = 6,
                customerName = "Kyaw",
                customerHandle = "@buyer",
                amountMmk = 168_000L,
                paymentMethod = "KBZPay",
                nowEpochMs = now
            )
        ).getOrThrow()

        assertTrue(issued.token.startsWith("KDV1."))

        // 1. Customer logs in with Myanmar local format 0912345678 -> normalized match succeeds
        val okEval = licenseRepo.activateLicense(
            rawInput = issued.token,
            authenticatedUserId = 777777L,
            nowEpochMs = now,
            authenticatedPhoneNumber = "0912345678"
        ).getOrThrow()
        assertEquals(LicenseStatus.ACTIVE, okEval.status)
        assertTrue(okEval.isPremiumUnlocked)
        assertTrue((okEval.daysRemaining ?: 0L) >= 175L)

        // 2. A second person with a different phone number CANNOT reuse the same key
        val secondPerson = licenseRepo.activateLicense(
            rawInput = issued.token,
            authenticatedUserId = 888888L,
            nowEpochMs = now,
            authenticatedPhoneNumber = "+95988887777"
        )
        assertTrue(secondPerson.isFailure)
        assertTrue(secondPerson.exceptionOrNull()?.message?.contains("Account mismatch") == true)

        // 3. Tampering with the per-plan secret or payload invalidates the Ed25519 signature immediately
        val parsed = Ed25519LicenseVerifier.parseCertificate(issued.token).getOrThrow()
        val forgedPlanSecret = parsed.copy(
            payload = parsed.payload.copy(planSecretTag = "0000000000000000")
        )
        assertEquals(
            LicenseStatus.INVALID_SIGNATURE,
            Ed25519LicenseVerifier.evaluateLicense(
                certificate = forgedPlanSecret,
                authenticatedTelegramUserId = 777777L,
                revokedLicenseIds = emptySet(),
                nowEpochMs = now,
                authenticatedPhoneNumber = "+95912345678",
                additionalTrustedPublicKeys = listOfNotNull(licenseRepo.ownerOfflinePublicKeySpki.value)
            ).status
        )

        // 4. Owner revoking the issued offline key immediately locks it
        licenseRepo.toggleOfflineIssuedRevocation(issued.licenseId, revoke = true)
        val afterRevoke = licenseRepo.evaluateForUser(
            authenticatedUserId = 777777L,
            nowEpochMs = now,
            authenticatedPhoneNumber = "0912345678"
        )
        assertEquals(LicenseStatus.REVOKED, afterRevoke.status)
        assertFalse(afterRevoke.isPremiumUnlocked)
    }

    @Test
    fun `owner 2140020900 keypair generation enforces owner auth and checker validates matching public key`() {
        val now = 1_700_000_000_000L
        licenseRepo.setPublicKeyForTesting(null)
        licenseRepo.clearLocalLicenseBinding()
        licenseRepo.clearLocalActivationsForTesting()

        // Non-owner cannot generate owner keypair
        val nonOwnerAttempt = runCatching { licenseRepo.generateOwnerOfflineKeypair(123456L) }
        assertTrue(nonOwnerAttempt.isFailure)

        // Owner 2140020900 generates a secure Ed25519 signing keypair
        val bundle = licenseRepo.generateOwnerOfflineKeypair(TelegriveConstants.OWNER_TELEGRAM_USER_ID)
        assertTrue(bundle.publicKeySpkiBase64.isNotBlank())

        val issued = licenseRepo.issueOfflinePhoneBoundKey(
            com.example.security.OfflineKeyIssueRequest(
                tierId = "tier_100gb",
                planName = "Nebula Vault (100 GB)",
                quotaBytes = 100L * DefaultPricingCatalog.GB,
                phoneNumber = "00959444555666",
                durationMonths = 3,
                nowEpochMs = now
            ),
            ownerUserId = TelegriveConstants.OWNER_TELEGRAM_USER_ID
        ).getOrThrow()

        // Client repository configured with the owner's exported public key verifies offline cleanly
        val customerRepo = LicenseRepository(vault).apply {
            allowLocalVaultPublicKey = false
            setPublicKeyForTesting(bundle.publicKeySpkiBase64)
        }
        val eval = customerRepo.activateLicense(
            rawInput = issued.token,
            authenticatedUserId = 987654L,
            nowEpochMs = now,
            authenticatedPhoneNumber = "09444555666"
        ).getOrThrow()
        assertEquals(LicenseStatus.ACTIVE, eval.status)
        assertTrue(eval.isPremiumUnlocked)

        // Checker accepts both KDV1. token and raw Base64 using trusted public key
        val rawBase64 = issued.token.removePrefix("KDV1.")
        val reportMatch = com.example.security.Ed25519OfflineKeyIssuer.inspectAndVerifyKey(
            rawTokenOrBase64 = rawBase64,
            testPhoneNumber = "+959444555666",
            revokedLicenseIds = emptySet(),
            additionalTrustedPublicKeys = listOf(bundle.publicKeySpkiBase64),
            nowEpochMs = now
        )
        assertTrue(reportMatch.parsedSuccessfully)
        assertTrue(reportMatch.signatureValid)
        assertTrue(reportMatch.planSecretValid)
        assertTrue(reportMatch.phoneMatchStatus.startsWith("Matches"))

        val reportMismatch = com.example.security.Ed25519OfflineKeyIssuer.inspectAndVerifyKey(
            rawTokenOrBase64 = issued.token,
            testPhoneNumber = "+959111222333",
            revokedLicenseIds = emptySet(),
            additionalTrustedPublicKeys = listOf(bundle.publicKeySpkiBase64),
            nowEpochMs = now
        )
        assertTrue(reportMismatch.phoneMatchStatus.startsWith("Mismatch"))
    }

    @Test
    fun `permanent delete removes all channel messages for fileId without posting delete tombstone`() = runBlocking {
        storageRepo.ensureDefaultFolders()
        val channelId = fakeGateway.createStorageChannel().getOrThrow()

        val sampleFile = File(context.cacheDir, "delete_me.txt").apply {
            writeText("Content to delete cleanly")
        }
        val queued = storageRepo.queueLocalFileUpload(
            file = sampleFile,
            mimeType = "text/plain",
            folderId = TelegriveConstants.ROOT_FOLDER_ID,
            isPrivateSpace = false,
            encryptClientSide = false,
            requiresWifi = false
        )
        syncEngine.processQueue(channelId, isPremiumUnlocked = true, wifiOnlyGlobal = false).getOrThrow()

        // Trash & restore should edit caption in-place instead of posting extra FILE_PATCH message
        storageRepo.moveToTrash(queued.id)
        syncEngine.processQueue(channelId, isPremiumUnlocked = true, wifiOnlyGlobal = false).getOrThrow()
        assertTrue(fakeGateway.editedCaptionMessageIds.isNotEmpty())
        assertTrue(fakeGateway.storedEnvelopes.none { it.entityType == "FILE_PATCH" && it.fileId == queued.id })

        // Now permanently delete -> deletes file message from Telegram and posts zero DELETE messages
        storageRepo.deletePermanently(queued.id)
        syncEngine.processQueue(channelId, isPremiumUnlocked = true, wifiOnlyGlobal = false).getOrThrow()

        assertTrue(fakeGateway.deletedMessageIds.isNotEmpty())
        assertTrue(fakeGateway.storedFiles.none { it.captionEnvelope?.fileId == queued.id })
        assertTrue(fakeGateway.storedEnvelopes.none { it.entityType == "DELETE" && it.fileId == queued.id })
    }

    @Test
    fun `private telegram update channel publishes and retrieves app releases`() = runBlocking {
        val updateChannelId = fakeGateway.createAppUpdateChannel().getOrThrow()
        val apkFile = File(context.cacheDir, "test_update.apk").apply { writeText("APK_BYTES") }
        val envelope = TelegramAppUpdateEnvelope(
            version = "2.0.0",
            versionCode = 20000,
            releaseName = "KilooDrive v2.0.0",
            releaseNotes = "New update via private channel",
            sha256 = "deadbeef",
            apkSizeBytes = apkFile.length(),
            mandatoryUpdate = false,
            minimumSupportedVersionCode = 1,
            publishedAtEpochMs = System.currentTimeMillis()
        )
        fakeGateway.publishAppUpdateToChannel(updateChannelId, apkFile, envelope) { }
        val releases = fakeGateway.fetchChannelAppUpdates(updateChannelId).getOrThrow()
        assertEquals(1, releases.size)
        assertEquals("2.0.0", releases.first().envelope.version)
        assertEquals(20000, releases.first().envelope.versionCode)
    }

    @Test
    fun `compact KD_SYNC_V1 token hides raw JSON in captions and decodes legacy TELEGRIVE_META_V1 losslessly`() = runBlocking {
        storageRepo.ensureDefaultFolders()
        val channelId = fakeGateway.createStorageChannel().getOrThrow()

        val sampleFile = File(context.cacheDir, "vault_photo.jpg").apply {
            writeText("JPEG_BYTES_SAMPLE")
        }
        val queued = storageRepo.queueLocalFileUpload(
            file = sampleFile,
            mimeType = "image/jpeg",
            folderId = TelegriveConstants.ROOT_FOLDER_ID,
            isPrivateSpace = false,
            encryptClientSide = false,
            requiresWifi = false
        )
        syncEngine.processQueue(channelId, isPremiumUnlocked = true, wifiOnlyGlobal = false).getOrThrow()

        val uploadedCaption = fakeGateway.lastUploadedCaption
        assertNotNull(uploadedCaption)
        assertTrue(uploadedCaption!!.startsWith(TelegriveConstants.COMPACT_METADATA_PREFIX))
        assertFalse(uploadedCaption.contains("TELEGRIVE_META_V1"))
        assertFalse(uploadedCaption.contains("\"sha256Hash\""))
        assertFalse(uploadedCaption.contains("\"entityType\""))

        // Legacy TELEGRIVE_META_V1: and new KD_SYNC_V1. both decode to the exact same envelope JSON without any key
        val decodedNewJson = TelegriveConstants.decodeMetadataPayload(uploadedCaption)
        assertNotNull(decodedNewJson)
        val decodedNewEnv = json.decodeFromString<RemoteMetadataEnvelope>(decodedNewJson!!)
        assertEquals(queued.id, decodedNewEnv.fileId)
        assertEquals("vault_photo.jpg", decodedNewEnv.name)

        val legacyCaption = "${TelegriveConstants.METADATA_MESSAGE_PREFIX}$decodedNewJson"
        val decodedLegacyJson = TelegriveConstants.decodeMetadataPayload(legacyCaption)
        assertEquals(decodedNewJson, decodedLegacyJson)
    }
}

internal class FakeTestTelegramGateway : TelegramGateway {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _authStep = MutableStateFlow<TelegramAuthStep>(TelegramAuthStep.Initializing)
    override val authStep: StateFlow<TelegramAuthStep> = _authStep
    override val isConnected = MutableStateFlow(true)
    private val updates = MutableSharedFlow<RemoteMetadataEnvelope>(extraBufferCapacity = 16)

    var channelId: Long = 0L
    var updateChannelId: Long = 0L
    var nextMsgId: Long = 100L
    val storedFiles = mutableListOf<RemoteFileRecord>()
    val storedEnvelopes = mutableListOf<RemoteMetadataEnvelope>()
    val storedEnvelopeMsgIds = mutableMapOf<String, MutableList<Long>>()
    val editedCaptionMessageIds = mutableListOf<Long>()
    val deletedMessageIds = mutableListOf<Long>()
    val channelUpdates = mutableListOf<TelegramChannelAppUpdate>()
    var lastUploadedCaption: String? = null

    private val testUser = TelegramUser(424242L, "Kyaw", "Zayar", "kyaw_tg", "+95912345678")

    override fun start() {
        _authStep.value = TelegramAuthStep.WaitPhoneOrQr
    }

    override suspend fun submitPhoneNumber(phoneNumber: String): Result<Unit> {
        _authStep.value = TelegramAuthStep.WaitCode(phoneNumber, 5, "Telegram app")
        return Result.success(Unit)
    }

    override suspend fun requestQrCodeLogin(): Result<Unit> {
        _authStep.value = TelegramAuthStep.WaitQrCode("tg://login?token=test_qr_token")
        return Result.success(Unit)
    }

    override suspend fun submitVerificationCode(code: String): Result<Unit> {
        _authStep.value = TelegramAuthStep.WaitPassword("hint", true)
        return Result.success(Unit)
    }

    override suspend fun submitEmailAddress(email: String) = Result.success(Unit)
    override suspend fun submitEmailCode(code: String) = Result.success(Unit)

    override suspend fun submitPassword(password: String): Result<Unit> {
        _authStep.value = TelegramAuthStep.Ready(testUser)
        return Result.success(Unit)
    }

    override suspend fun resendCode() = Result.success(Unit)
    override suspend fun logout(): Result<Unit> {
        _authStep.value = TelegramAuthStep.WaitPhoneOrQr
        return Result.success(Unit)
    }

    override suspend fun getCurrentUser() = Result.success(testUser)

    override suspend fun findExistingStorageChannel(preferredChannelId: Long): Result<Long?> {
        return Result.success(channelId.takeIf { it != 0L })
    }

    override suspend fun createStorageChannel(): Result<Long> {
        if (channelId == 0L) channelId = -10099887766L
        return Result.success(channelId)
    }

    override suspend fun uploadFile(
        channelId: Long,
        localFile: File,
        fileName: String,
        captionMetadata: String,
        onProgress: (Int) -> Unit,
        thumbnailFile: File?
    ): Result<TelegramUploadResult> {
        val msgId = nextMsgId++
        lastUploadedCaption = captionMetadata
        val payloadJson = TelegriveConstants.decodeMetadataPayload(captionMetadata)
        val env = if (payloadJson != null) {
            runCatching { json.decodeFromString<RemoteMetadataEnvelope>(payloadJson) }.getOrNull()
        } else null
        storedFiles.add(
            RemoteFileRecord(
                telegramMessageId = msgId,
                telegramFileId = msgId.toInt(),
                telegramRemoteFileId = "remote_$msgId",
                fileName = fileName,
                mimeType = env?.mimeType ?: "application/octet-stream",
                sizeBytes = localFile.length(),
                createdAtMs = System.currentTimeMillis(),
                captionEnvelope = env
            )
        )
        onProgress(100)
        return Result.success(TelegramUploadResult(msgId, msgId.toInt(), "remote_$msgId"))
    }

    override suspend fun sendMetadataEnvelope(channelId: Long, envelopeJson: String): Result<Long> {
        val env = json.decodeFromString<RemoteMetadataEnvelope>(envelopeJson)
        storedEnvelopes.add(env)
        val msgId = nextMsgId++
        env.fileId?.let { fid ->
            storedEnvelopeMsgIds.getOrPut(fid) { mutableListOf() }.add(msgId)
        }
        return Result.success(msgId)
    }

    override suspend fun editFileMetadataCaption(
        channelId: Long,
        messageId: Long,
        captionMetadata: String
    ): Result<Unit> {
        val payloadJson = TelegriveConstants.decodeMetadataPayload(captionMetadata)
        val env = if (payloadJson != null) {
            runCatching { json.decodeFromString<RemoteMetadataEnvelope>(payloadJson) }.getOrNull()
        } else null
        val idx = storedFiles.indexOfFirst { it.telegramMessageId == messageId }
        if (idx >= 0) {
            editedCaptionMessageIds.add(messageId)
            storedFiles[idx] = storedFiles[idx].copy(captionEnvelope = env)
        }
        return Result.success(Unit)
    }

    override suspend fun findAllMessageIdsForFile(channelId: Long, fileId: String): Result<List<Long>> {
        val ids = linkedSetOf<Long>()
        storedFiles.filter { it.captionEnvelope?.fileId == fileId }.forEach { ids.add(it.telegramMessageId) }
        storedEnvelopeMsgIds[fileId]?.let { ids.addAll(it) }
        return Result.success(ids.toList())
    }

    override suspend fun downloadFile(
        telegramFileId: Int?,
        telegramRemoteFileId: String?,
        destinationFile: File,
        onProgress: (Int) -> Unit
    ): Result<File> {
        destinationFile.parentFile?.mkdirs()
        destinationFile.writeText("Downloaded content")
        onProgress(100)
        return Result.success(destinationFile)
    }

    override suspend fun fetchChannelHistory(channelId: Long): Result<RemoteChannelSnapshot> {
        return Result.success(
            RemoteChannelSnapshot(
                channelId = channelId,
                title = TelegriveConstants.STORAGE_CHANNEL_TITLE,
                files = storedFiles.toList(),
                metadataEnvelopes = storedEnvelopes.toList()
            )
        )
    }

    override suspend fun deleteMessagesPermanently(channelId: Long, messageIds: List<Long>): Result<Unit> {
        deletedMessageIds.addAll(messageIds)
        storedFiles.removeAll { it.telegramMessageId in messageIds }
        return Result.success(Unit)
    }

    override suspend fun listAvailableChannels(): Result<List<TelegramChannelOption>> {
        val list = mutableListOf<TelegramChannelOption>()
        if (channelId != 0L) {
            list.add(TelegramChannelOption(channelId, TelegriveConstants.STORAGE_CHANNEL_TITLE, false))
        }
        if (updateChannelId != 0L) {
            list.add(TelegramChannelOption(updateChannelId, TelegriveConstants.UPDATE_CHANNEL_TITLE, true))
        }
        return Result.success(list)
    }

    override suspend fun findAppUpdateChannel(preferredChannelId: Long): Result<Long?> {
        return Result.success(updateChannelId.takeIf { it != 0L })
    }

    override suspend fun createAppUpdateChannel(): Result<Long> {
        if (updateChannelId == 0L) updateChannelId = -10077665544L
        return Result.success(updateChannelId)
    }

    override suspend fun publishAppUpdateToChannel(
        channelId: Long,
        apkFile: File,
        envelope: TelegramAppUpdateEnvelope,
        onProgress: (Int) -> Unit
    ): Result<Long> {
        val msgId = nextMsgId++
        channelUpdates.add(
            TelegramChannelAppUpdate(
                channelId = channelId,
                messageId = msgId,
                telegramFileId = msgId.toInt(),
                telegramRemoteFileId = "apk_remote_$msgId",
                fileName = apkFile.name,
                envelope = envelope
            )
        )
        onProgress(100)
        return Result.success(msgId)
    }

    override suspend fun fetchChannelAppUpdates(channelId: Long): Result<List<TelegramChannelAppUpdate>> {
        return Result.success(channelUpdates.filter { it.channelId == channelId }.sortedByDescending { it.envelope.versionCode })
    }

    override fun observeIncomingMetadataUpdates(): Flow<RemoteMetadataEnvelope> = updates
}
