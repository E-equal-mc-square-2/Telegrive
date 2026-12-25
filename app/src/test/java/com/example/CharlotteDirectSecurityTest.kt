package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.charlotte.CharlotteActionCatalog
import com.example.data.charlotte.CharlotteCommandExecutor
import com.example.data.charlotte.CharlotteCommandStatus
import com.example.data.charlotte.CharlotteDirectManager
import com.example.data.charlotte.CharlotteDirectRequest
import com.example.data.charlotte.CharlotteDirectResult
import com.example.domain.model.TelegriveConstants
import com.example.security.SecureVaultStorage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CharlotteDirectSecurityTest {

    private lateinit var vault: SecureVaultStorage
    private lateinit var manager: CharlotteDirectManager
    private lateinit var token: String

    private val ownerId = TelegriveConstants.OWNER_TELEGRAM_USER_ID
    private val nonOwnerId = 999_888_777L
    private val pairedDeviceId = "dev_redmi_kiloo_01"

    private var readExecCount = 0
    private var approvedExecCount = 0

    private val fakeExecutor = object : CharlotteCommandExecutor {
        override suspend fun executeReadOnly(request: CharlotteDirectRequest): CharlotteDirectResult {
            readExecCount++
            return CharlotteDirectResult(
                requestId = request.id,
                ok = true,
                status = CharlotteCommandStatus.EXECUTED.name,
                message = "Read OK",
                data = mapOf(
                    "usedBytes" to "1024",
                    "session_token" to "super-secret-session",
                    "vault_key" to "aes-key-bytes",
                    "license" to "KDV1.secret.sig",
                    "pair_code" to "kd_pair_secret"
                )
            )
        }

        override suspend fun executeApproved(request: CharlotteDirectRequest): CharlotteDirectResult {
            approvedExecCount++
            return CharlotteDirectResult(
                requestId = request.id,
                ok = true,
                status = CharlotteCommandStatus.APPROVED.name,
                message = "Executed ${request.action}"
            )
        }
    }

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        vault = SecureVaultStorage(context)
        vault.disconnectAndClearCharlotte()
        manager = CharlotteDirectManager(vault)
        token = manager.generatePairToken()
        readExecCount = 0
        approvedExecCount = 0
    }

    @Test
    fun ownerOnly_pairingAndKillSwitchBlockNonOwners() {
        assertTrue(manager.pairDevice(nonOwnerId, pairedDeviceId, "Kiloo Phone", token, true).isFailure)
        assertFalse(manager.isEnabled.value)

        assertTrue(manager.pairDevice(ownerId, pairedDeviceId, "Kiloo Phone", token, true).isSuccess)
        assertTrue(manager.isEnabled.value)

        assertTrue(manager.disconnectKillSwitch(nonOwnerId, clearPairing = true).isFailure)
        assertTrue(manager.isEnabled.value)

        assertTrue(manager.disconnectKillSwitch(ownerId, clearPairing = true).isSuccess)
        assertFalse(manager.isEnabled.value)
        assertEquals("", vault.loadCharlotteDeviceId())
        assertEquals("", vault.loadCharlottePairToken())
    }

    @Test
    fun unpairedDeviceAndInvalidToken_areRejected() = runBlocking {
        manager.pairDevice(ownerId, pairedDeviceId, "Kiloo Phone", token, true).getOrThrow()

        val wrongDevice = CharlotteDirectRequest("r1", "storage_stats", ownerId, "other_device")
        val res1 = manager.handleDirectRequest(ownerId, token, wrongDevice, deviceOnline = true, executor = fakeExecutor)
        assertFalse(res1.ok)
        assertEquals(CharlotteCommandStatus.BLOCKED.name, res1.status)

        val badTokenReq = CharlotteDirectRequest("r2", "storage_stats", ownerId, pairedDeviceId)
        val res2 = manager.handleDirectRequest(ownerId, "wrong_token_value_123456", badTokenReq, deviceOnline = true, executor = fakeExecutor)
        assertFalse(res2.ok)
        assertEquals(CharlotteCommandStatus.BLOCKED.name, res2.status)
        assertEquals(0, readExecCount)
    }

    @Test
    fun offlinePhone_queuesHonestlyAndFlushesLater() = runBlocking {
        manager.pairDevice(ownerId, pairedDeviceId, "Kiloo Phone", token, true).getOrThrow()
        val req = CharlotteDirectRequest("r_off", "storage_stats", ownerId, pairedDeviceId)

        val offlineRes = manager.handleDirectRequest(ownerId, token, req, deviceOnline = false, executor = fakeExecutor)
        assertFalse(offlineRes.ok)
        assertEquals(CharlotteCommandStatus.QUEUED_OFFLINE.name, offlineRes.status)
        assertEquals(0, readExecCount)
        assertEquals(1, manager.offlineQueue.value.size)

        val flushed = manager.flushOfflineQueue(ownerId, fakeExecutor)
        assertEquals(1, flushed.size)
        assertTrue(flushed.first().ok)
        assertEquals(CharlotteCommandStatus.EXECUTED.name, flushed.first().status)
        assertEquals(1, readExecCount)
        assertEquals(0, manager.offlineQueue.value.size)
    }

    @Test
    fun tiersAndRedaction_enforceApprovalTypedPhraseAndSecretScrubbing() = runBlocking {
        manager.pairDevice(ownerId, pairedDeviceId, "Kiloo Phone", token, true).getOrThrow()

        // Tier 1 runs immediately and redacts sensitive fields
        val readReq = CharlotteDirectRequest("r_t1", "storage_stats", ownerId, pairedDeviceId)
        val readRes = manager.handleDirectRequest(ownerId, token, readReq, deviceOnline = true, executor = fakeExecutor)
        assertTrue(readRes.ok)
        assertEquals("1024", readRes.data["usedBytes"])
        assertEquals("[REDACTED]", readRes.data["session_token"])
        assertEquals("[REDACTED]", readRes.data["vault_key"])
        assertEquals("[REDACTED_LICENSE]", readRes.data["license"])
        assertEquals("[REDACTED]", readRes.data["pair_code"])

        // Tier 2 queues for approval
        val renameReq = CharlotteDirectRequest("r_t2", "fix_names_sorting", ownerId, pairedDeviceId)
        val t2Res = manager.handleDirectRequest(ownerId, token, renameReq, deviceOnline = true, executor = fakeExecutor)
        assertEquals(CharlotteCommandStatus.PENDING_APPROVAL.name, t2Res.status)
        assertEquals(0, approvedExecCount)
        assertTrue(manager.approvePending(ownerId, "r_t2", "", fakeExecutor).isSuccess)
        assertEquals(1, approvedExecCount)

        // Tier 3 requires exact typed phrase
        val trashReq = CharlotteDirectRequest("r_t3", "trash_file", ownerId, pairedDeviceId, mapOf("fileId" to "f1"))
        val t3Res = manager.handleDirectRequest(ownerId, token, trashReq, deviceOnline = true, executor = fakeExecutor)
        assertEquals(CharlotteCommandStatus.PENDING_APPROVAL.name, t3Res.status)
        assertTrue(manager.approvePending(ownerId, "r_t3", "WRONG", fakeExecutor).isFailure)
        assertEquals(1, approvedExecCount)
        assertTrue(manager.approvePending(ownerId, "r_t3", "TRASH", fakeExecutor).isSuccess)
        assertEquals(2, approvedExecCount)

        // Direct catalog redaction check
        val scrubbed = CharlotteActionCatalog.redactSensitiveMap(mapOf("api_hash" to "abc", "name" to "ok.jpg"))
        assertEquals("[REDACTED]", scrubbed["api_hash"])
        assertEquals("ok.jpg", scrubbed["name"])
    }
}
