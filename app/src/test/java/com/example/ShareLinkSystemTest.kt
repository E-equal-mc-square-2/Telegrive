package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CloudFileEntity
import com.example.data.local.TelegriveDatabase
import com.example.data.share.ShareAccessResult
import com.example.data.share.ShareExpiryPreset
import com.example.data.share.ShareLinkManager
import com.example.domain.model.TelegriveConstants
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShareLinkSystemTest {

    private lateinit var db: TelegriveDatabase
    private lateinit var manager: ShareLinkManager

    private val publicFile = CloudFileEntity(
        id = "fil_pub_1",
        folderId = TelegriveConstants.ROOT_FOLDER_ID,
        name = "vacation.mp4",
        originalName = "vacation.mp4",
        mimeType = "video/mp4",
        category = "VIDEO",
        sizeBytes = 4096L,
        createdAtMs = 1_766_275_200_000L,
        modifiedAtMs = 1_766_275_200_000L,
        isPrivateSpace = false,
        isEncryptedClientSide = false
    )

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TelegriveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        manager = ShareLinkManager(db.shareLinkDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun privateOrEncryptedFiles_andHttpWebUrls_areRejected() = runBlocking {
        val priv = publicFile.copy(id = "fil_priv", isPrivateSpace = true)
        val enc = publicFile.copy(id = "fil_enc", isEncryptedClientSide = true)

        assertTrue(manager.createShareLink(priv, ShareExpiryPreset.ONE_DAY).isFailure)
        assertTrue(manager.createShareLink(enc, ShareExpiryPreset.ONE_DAY).isFailure)
        assertTrue(
            manager.createShareLink(
                publicFile,
                ShareExpiryPreset.ONE_DAY,
                webShareBaseUrl = "http://insecure.example.com"
            ).isFailure
        )
    }

    @Test
    fun level1AndLevel2Urls_formatProperlyWithHighEntropyToken() = runBlocking {
        val level1 = manager.createShareLink(
            file = publicFile,
            expiryPreset = ShareExpiryPreset.SEVEN_DAYS,
            botUsername = "@KilooDriveBot"
        ).getOrThrow()
        assertTrue(level1.token.length >= 32) // 192 bits base64url
        assertEquals("https://t.me/KilooDriveBot?start=${level1.token}", manager.formatShareUrl(level1))

        val level2 = manager.createShareLink(
            file = publicFile,
            expiryPreset = ShareExpiryPreset.NEVER,
            webShareBaseUrl = "https://share.kiloodrive.app/"
        ).getOrThrow()
        assertEquals("https://share.kiloodrive.app/s/${level2.token}", manager.formatShareUrl(level2))
    }

    @Test
    fun passwordExpiryMaxDownloadsViewOnlyRevokeAndRename_allEnforced() = runBlocking {
        val link = manager.createShareLink(
            file = publicFile,
            expiryPreset = ShareExpiryPreset.ONE_HOUR,
            password = "secret-password",
            maxDownloads = 1,
            viewOnly = false
        ).getOrThrow()

        // Wrong password denied
        val badPass = manager.evaluateAccess(link.token, providedPassword = "wrong", recordDownload = true)
        assertTrue(badPass is ShareAccessResult.Denied)

        // Right password allowed & increments downloadCount to 1
        val ok = manager.evaluateAccess(link.token, providedPassword = "secret-password", recordDownload = true)
        assertTrue(ok is ShareAccessResult.Allowed)

        // Max downloads reached
        val capped = manager.evaluateAccess(link.token, providedPassword = "secret-password", recordDownload = false)
        assertTrue(capped is ShareAccessResult.Denied)

        // Expiry check
        val viewOnlyLink = manager.createShareLink(
            file = publicFile,
            expiryPreset = ShareExpiryPreset.ONE_HOUR,
            viewOnly = true
        ).getOrThrow()
        val viewAccess = manager.evaluateAccess(viewOnlyLink.token, recordDownload = true)
        assertTrue(viewAccess is ShareAccessResult.Allowed && viewAccess.viewOnly)
        assertEquals(0, db.shareLinkDao().getByToken(viewOnlyLink.token)!!.downloadCount)

        val expired = manager.evaluateAccess(
            viewOnlyLink.token,
            nowMs = viewOnlyLink.expiresAtMs!! + 1_000L
        )
        assertTrue(expired is ShareAccessResult.Denied)

        // Rename propagation
        manager.syncRenamedFile(publicFile.id, "renamed_vacation.mp4")
        assertEquals("renamed_vacation.mp4", db.shareLinkDao().getByToken(viewOnlyLink.token)!!.fileName)

        // Instant revoke kills link
        manager.revokeLink(viewOnlyLink.id)
        val revoked = manager.evaluateAccess(viewOnlyLink.token)
        assertTrue(revoked is ShareAccessResult.Denied)
    }
}
