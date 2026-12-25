package com.example

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CloudFileEntity
import com.example.data.local.TelegriveDatabase
import com.example.data.repository.CloudStorageRepository
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.TelegriveConstants
import com.example.domain.telegram.RemoteFileRecord
import com.example.security.PrivateSpaceCrypto
import com.example.ui.util.DeviceFileActions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FileActionsFeatureTest {

    private lateinit var context: Context
    private lateinit var db: TelegriveDatabase
    private lateinit var fakeGateway: FakeTestTelegramGateway
    private lateinit var storageRepo: CloudStorageRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TelegriveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakeGateway = FakeTestTelegramGateway()
        storageRepo = CloudStorageRepository(
            context = context,
            folderDao = db.folderDao(),
            fileDao = db.fileDao(),
            pendingOpDao = db.pendingOpDao(),
            backupDao = db.backupDao(),
            telegramGateway = fakeGateway,
            privateCrypto = PrivateSpaceCrypto(context)
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun migration1To2_addsIsHiddenFromPhotosAndPreservesExistingRows() {
        val dbFile = File(context.cacheDir, "migration_test_${System.nanoTime()}.db")
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            rawDb.execSQL(
                """
                CREATE TABLE cloud_files (
                    id TEXT NOT NULL PRIMARY KEY,
                    folderId TEXT NOT NULL,
                    name TEXT NOT NULL,
                    mimeType TEXT NOT NULL,
                    sizeBytes INTEGER NOT NULL,
                    category TEXT NOT NULL,
                    createdAtMs INTEGER NOT NULL,
                    modifiedAtMs INTEGER NOT NULL,
                    lastOpenedAtMs INTEGER NOT NULL,
                    telegramMessageId INTEGER,
                    telegramFileId INTEGER,
                    telegramRemoteFileId TEXT,
                    sha256Hash TEXT,
                    localCachedPath TEXT,
                    thumbnailPath TEXT,
                    isDownloadedOffline INTEGER NOT NULL,
                    isFavorite INTEGER NOT NULL,
                    isPrivateSpace INTEGER NOT NULL,
                    isEncryptedClientSide INTEGER NOT NULL,
                    isTrashed INTEGER NOT NULL,
                    trashedAtMs INTEGER,
                    albumName TEXT,
                    syncState TEXT NOT NULL,
                    lastError TEXT
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO cloud_files VALUES (
                    'fil_legacy', 'root', 'LegacyPhoto.jpg', 'image/jpeg', 4096, 'IMAGE',
                    1000, 1000, 0, 101, 10, 'rem_10', 'abc', NULL, NULL,
                    0, 1, 0, 0, 0, NULL, 'Camera', 'SYNCED', NULL
                )
                """.trimIndent()
            )
            rawDb.version = 1
        } finally {
            rawDb.close()
        }

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.absolutePath)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    if (oldVersion == 1 && newVersion == 2) {
                        TelegriveDatabase.MIGRATION_1_2.migrate(db)
                    }
                }
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val migratedDb = helper.writableDatabase
        try {
            migratedDb.query("SELECT id, name, isFavorite, isHiddenFromPhotos FROM cloud_files WHERE id = 'fil_legacy'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("fil_legacy", cursor.getString(0))
                assertEquals("LegacyPhoto.jpg", cursor.getString(1))
                assertEquals(1, cursor.getInt(2))
                assertEquals(0, cursor.getInt(3))
            }
        } finally {
            migratedDb.close()
            helper.close()
            dbFile.delete()
        }
    }

    @Test
    fun toggleHiddenFromPhotos_persistsFlagAndEnqueuesMetadataPatch() = runBlocking {
        val now = System.currentTimeMillis()
        db.fileDao().upsert(
            CloudFileEntity(
                id = "fil_photo",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "Sunset.jpg",
                mimeType = "image/jpeg",
                category = "IMAGE",
                sizeBytes = 2048L,
                createdAtMs = now,
                modifiedAtMs = now,
                telegramMessageId = 321L,
                telegramFileId = 32,
                syncState = "SYNCED"
            )
        )

        storageRepo.toggleHiddenFromPhotos("fil_photo")

        val updated = db.fileDao().getById("fil_photo")
        assertNotNull(updated)
        assertTrue(updated!!.isHiddenFromPhotos)
        assertEquals("PENDING_META", updated.syncState)

        val pending = db.pendingOpDao().getActiveOperationsSnapshot()
        assertEquals(1, pending.size)
        assertEquals("fil_photo", pending.first().targetFileId)
        assertTrue(pending.first().payloadJson?.contains("\"isHiddenFromPhotos\":true") == true)

        storageRepo.toggleHiddenFromPhotos("fil_photo")
        assertFalse(db.fileDao().getById("fil_photo")!!.isHiddenFromPhotos)
    }

    @Test
    fun removeOfflineCopy_onlyDeletesSyncedFiles() = runBlocking {
        val downloadsDir = File(context.filesDir, "telegrive_downloads").apply { mkdirs() }
        val stagingDir = File(context.filesDir, "telegrive_staging").apply { mkdirs() }
        val syncedFile = File(downloadsDir, "synced_doc.pdf").apply { writeText("offline-ok") }
        val pendingFile = File(stagingDir, "uploading_doc.pdf").apply { writeText("keep-uploading") }
        val now = System.currentTimeMillis()

        db.fileDao().upsert(
            CloudFileEntity(
                id = "fil_synced",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "synced_doc.pdf",
                mimeType = "application/pdf",
                sizeBytes = syncedFile.length(),
                createdAtMs = now,
                modifiedAtMs = now,
                localCachedPath = syncedFile.absolutePath,
                isDownloadedOffline = true,
                syncState = "SYNCED"
            )
        )
        db.fileDao().upsert(
            CloudFileEntity(
                id = "fil_uploading",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "uploading_doc.pdf",
                mimeType = "application/pdf",
                sizeBytes = pendingFile.length(),
                createdAtMs = now,
                modifiedAtMs = now,
                localCachedPath = pendingFile.absolutePath,
                isDownloadedOffline = true,
                syncState = "PENDING_UPLOAD"
            )
        )

        assertTrue(storageRepo.removeOfflineCopy("fil_synced"))
        assertFalse(syncedFile.exists())
        val syncedAfter = db.fileDao().getById("fil_synced")!!
        assertFalse(syncedAfter.isDownloadedOffline)
        assertNull(syncedAfter.localCachedPath)

        assertFalse(storageRepo.removeOfflineCopy("fil_uploading"))
        assertTrue(pendingFile.exists())
        assertTrue(db.fileDao().getById("fil_uploading")!!.isDownloadedOffline)
    }

    @Test
    fun reconcileRemoteSnapshot_restoresHiddenFromPhotosFlag() = runBlocking {
        val now = System.currentTimeMillis()
        fakeGateway.storedFiles.add(
            RemoteFileRecord(
                telegramMessageId = 909L,
                telegramFileId = 90,
                telegramRemoteFileId = "rem_90",
                fileName = "HiddenSelfie.jpg",
                mimeType = "image/jpeg",
                sizeBytes = 500L,
                createdAtMs = now,
                captionEnvelope = RemoteMetadataEnvelope(
                    opId = "op_hidden",
                    entityType = "FILE",
                    timestampMs = now,
                    fileId = "fil_remote_hidden",
                    name = "HiddenSelfie.jpg",
                    modifiedAtMs = now,
                    isHiddenFromPhotos = true
                )
            )
        )

        storageRepo.reconcileRemoteSnapshot(channelId = -100555L)

        val imported = db.fileDao().getById("fil_remote_hidden")
        assertNotNull(imported)
        assertTrue(imported!!.isHiddenFromPhotos)
    }

    @Test
    fun deviceFileActions_resolveSharableFileAndTelegramChooserFallback() {
        val allowedDir = File(context.filesDir, "telegrive_staging").apply { mkdirs() }
        val inRoot = File(allowedDir, "already_safe.txt").apply { writeText("hello") }
        val resolvedInRoot = DeviceFileActions.resolveSharableFile(context, inRoot, "already_safe.txt")
        assertEquals(inRoot.canonicalPath, resolvedInRoot.canonicalPath)

        val outsideFile = File(context.cacheDir, "external_tmp.txt").apply { writeText("external") }
        val resolvedOutside = DeviceFileActions.resolveSharableFile(context, outsideFile, "shared_name.txt")
        assertTrue(resolvedOutside.exists())
        assertTrue(resolvedOutside.canonicalPath.contains("telegrive_previews"))
        assertEquals("external", resolvedOutside.readText())

        val (intent, targetedTelegram) = DeviceFileActions.buildSendInTelegramIntent(
            context = context,
            sourceFile = inRoot,
            displayName = "already_safe.txt",
            mimeType = "text/plain"
        )
        assertFalse(targetedTelegram)
        assertEquals(Intent.ACTION_CHOOSER, intent.action)
        val innerIntent = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(innerIntent)
        assertEquals(Intent.ACTION_SEND, innerIntent!!.action)
        assertTrue((innerIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertNotNull(innerIntent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
    }
}
