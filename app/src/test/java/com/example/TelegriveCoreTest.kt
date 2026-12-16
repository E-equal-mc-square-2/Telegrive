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
import com.example.domain.model.TelegramAuthStep
import com.example.domain.model.TelegramUser
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.RemoteChannelSnapshot
import com.example.domain.telegram.RemoteFileRecord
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
    fun `configurable pricing catalog seeds defaults and persists edits`() = runBlocking {
        val pricingRepo = PricingRepository(db.pricingDao())
        pricingRepo.ensureSeeded()
        val initial = pricingRepo.tiers.first()
        assertEquals(9, initial.size)
        assertEquals("Kiddo (10 GB)", initial[0].label)
        assertEquals("Vanta Pulse (50 GB)", initial[1].label)
        assertEquals("Eternity Prime (1 TB)", initial[5].label)
        assertEquals(5_000L, initial[1].monthlyPriceMmk)
        assertEquals(3_500L, initial[1].effectiveMonthlyPriceMmk())
        assertEquals(25, initial[1].yearlyDiscountPercent)
        assertEquals(31_500L, initial[1].effectiveYearlyPriceMmk())

        val edited = initial.first().copy(monthlyPriceMmk = 4_000L, promoLabel = "Promo", promoDiscountPercent = 10, isEnabled = false)
        pricingRepo.saveTier(edited)
        val after = pricingRepo.tiers.first().first { it.id == edited.id }
        assertEquals(4_000L, after.monthlyPriceMmk)
        assertEquals(3_600L, after.effectiveMonthlyPriceMmk())
        assertFalse(after.isEnabled)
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
        val downloader = com.example.data.update.ApkDownloader(context, verifier)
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
}

private class FakeTestTelegramGateway : TelegramGateway {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _authStep = MutableStateFlow<TelegramAuthStep>(TelegramAuthStep.Initializing)
    override val authStep: StateFlow<TelegramAuthStep> = _authStep
    override val isConnected = MutableStateFlow(true)
    private val updates = MutableSharedFlow<RemoteMetadataEnvelope>(extraBufferCapacity = 16)

    var channelId: Long = 0L
    var nextMsgId: Long = 100L
    val storedFiles = mutableListOf<RemoteFileRecord>()
    val storedEnvelopes = mutableListOf<RemoteMetadataEnvelope>()
    val deletedMessageIds = mutableListOf<Long>()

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
        onProgress: (Int) -> Unit
    ): Result<TelegramUploadResult> {
        val msgId = nextMsgId++
        val env = if (captionMetadata.startsWith(TelegriveConstants.METADATA_MESSAGE_PREFIX)) {
            runCatching {
                json.decodeFromString<RemoteMetadataEnvelope>(
                    captionMetadata.removePrefix(TelegriveConstants.METADATA_MESSAGE_PREFIX)
                )
            }.getOrNull()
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
        return Result.success(nextMsgId++)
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
        return Result.success(Unit)
    }

    override fun observeIncomingMetadataUpdates(): Flow<RemoteMetadataEnvelope> = updates
}
