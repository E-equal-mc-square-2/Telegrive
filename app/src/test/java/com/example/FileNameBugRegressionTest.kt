package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CloudFileEntity
import com.example.data.local.TelegriveDatabase
import com.example.data.repository.CloudStorageRepository
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.RemoteFileRecord
import com.example.security.PrivateSpaceCrypto
import com.example.util.FileNameUtils
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FileNameBugRegressionTest {

    private lateinit var context: Context
    private lateinit var db: TelegriveDatabase
    private lateinit var crypto: PrivateSpaceCrypto
    private lateinit var gateway: FakeTestTelegramGateway
    private lateinit var repo: CloudStorageRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TelegriveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        crypto = PrivateSpaceCrypto(context)
        gateway = FakeTestTelegramGateway().apply { channelId = -100123456L }
        repo = CloudStorageRepository(
            context = context,
            folderDao = db.folderDao(),
            fileDao = db.fileDao(),
            pendingOpDao = db.pendingOpDao(),
            backupDao = db.backupDao(),
            telegramGateway = gateway,
            privateCrypto = crypto
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun fileNameUtils_stripsUuidPrefixAndCreatesFriendlyFallbackForBareUuid() {
        val uuid = "8a1ae7ed-b3e1-4d2a-8b9a-1234567890ab"
        assertEquals("test-photo.jpg", FileNameUtils.stripInternalPrefix("${uuid}_test-photo.jpg"))
        assertEquals("test-photo.jpg", FileNameUtils.stripInternalPrefix("fil_${uuid}_test-photo.jpg"))
        assertTrue(FileNameUtils.isUuidOrStorageName("$uuid.jpg"))
        assertFalse(FileNameUtils.isUuidOrStorageName("test-photo.jpg"))

        val fallback = FileNameUtils.resolveDisplayName(
            originalName = "$uuid.jpg",
            fallbackName = uuid,
            mimeType = "image/jpeg",
            createdAtMs = 1_766_275_200_000L
        )
        assertTrue(fallback.startsWith("Photo • "))
        assertTrue(fallback.endsWith(".jpg"))
    }

    @Test
    fun uploadReconcileAndExport_preservesRealFileNameDespiteUuidStagedPath() = runBlocking {
        repo.ensureDefaultFolders()
        val stagedFile = File(context.cacheDir, "${UUID.randomUUID()}_test-photo.jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        }
        try {
            val entity = repo.queueLocalFileUpload(
                file = stagedFile,
                mimeType = "image/jpeg",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                isPrivateSpace = false,
                encryptClientSide = false,
                requiresWifi = false,
                originalName = "test-photo.jpg"
            )

            // Stored entity and pending upload op must keep the real original name
            assertEquals("test-photo.jpg", entity.name)
            assertEquals("test-photo.jpg", entity.originalName)
            assertEquals("test-photo.jpg", entity.displayName())
            assertEquals("test-photo.jpg", entity.exportFileName())

            val pendingOps = db.pendingOpDao().getActiveOperationsSnapshot()
            assertEquals(1, pendingOps.size)
            assertEquals("test-photo.jpg", pendingOps.first().displayName)

            // Simulate remote upload & restart/reconciliation where Telegram returns a UUID document name
            val remoteUuid = "${UUID.randomUUID()}.jpg"
            gateway.storedFiles.add(
                RemoteFileRecord(
                    telegramMessageId = 777L,
                    telegramFileId = 777,
                    telegramRemoteFileId = "remote_777",
                    fileName = remoteUuid,
                    mimeType = "image/jpeg",
                    sizeBytes = stagedFile.length(),
                    createdAtMs = System.currentTimeMillis(),
                    captionEnvelope = RemoteMetadataEnvelope(
                        opId = "op-1",
                        entityType = "FILE",
                        timestampMs = System.currentTimeMillis(),
                        fileId = entity.id,
                        parentFolderId = TelegriveConstants.ROOT_FOLDER_ID,
                        name = "test-photo.jpg",
                        originalName = "test-photo.jpg",
                        mimeType = "image/jpeg",
                        sizeBytes = stagedFile.length()
                    )
                )
            )

            // Mark local synced and wipe local row to simulate fresh restart reconciliation
            db.fileDao().deleteById(entity.id)
            val reconcile = repo.reconcileRemoteSnapshot(gateway.channelId)
            assertTrue(reconcile.isSuccess)

            val restored = db.fileDao().getById(entity.id)!!
            assertEquals("test-photo.jpg", restored.name)
            assertEquals("test-photo.jpg", restored.originalName)
            assertEquals("test-photo.jpg", restored.displayName())
            assertEquals("test-photo.jpg", restored.exportFileName())

            // Download/export must save with the original name intact
            val downloaded = repo.downloadForOffline(restored) {}.getOrThrow()
            assertTrue(downloaded.name.endsWith("test-photo.jpg"))
        } finally {
            stagedFile.delete()
        }
    }

    @Test
    fun repairLegacyUuidFileNames_cleansUuidPrefixedAndBareUuidRows() = runBlocking {
        val prefixedId = "fil_legacy_prefixed"
        val bareId = "fil_legacy_bare"
        val uuid = "123e4567-e89b-12d3-a456-426614174000"
        val now = System.currentTimeMillis()

        db.fileDao().upsert(
            CloudFileEntity(
                id = prefixedId,
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "${uuid}_holiday.mp4",
                originalName = "",
                mimeType = "video/mp4",
                sizeBytes = 100L,
                createdAtMs = now,
                modifiedAtMs = now
            )
        )
        db.fileDao().upsert(
            CloudFileEntity(
                id = bareId,
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "$uuid.png",
                originalName = "",
                mimeType = "image/png",
                sizeBytes = 50L,
                createdAtMs = now,
                modifiedAtMs = now
            )
        )

        val repairedCount = repo.repairLegacyUuidFileNames()
        assertEquals(2, repairedCount)

        val fixedPrefixed = db.fileDao().getById(prefixedId)!!
        assertEquals("holiday.mp4", fixedPrefixed.name)
        assertEquals("holiday.mp4", fixedPrefixed.originalName)

        val fixedBare = db.fileDao().getById(bareId)!!
        assertTrue(fixedBare.name.startsWith("Photo • "))
        assertTrue(fixedBare.name.endsWith(".png"))
        assertEquals(fixedBare.name, fixedBare.originalName)
    }
}
