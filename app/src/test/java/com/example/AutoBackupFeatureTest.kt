package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BackupAlbumEntity
import com.example.data.local.TelegriveDatabase
import com.example.data.preferences.UserPreferencesState
import com.example.data.repository.CloudStorageRepository
import com.example.data.sync.PhotoBackupManager
import com.example.security.PrivateSpaceCrypto
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoBackupFeatureTest {

    private lateinit var context: Context
    private lateinit var db: TelegriveDatabase
    private lateinit var crypto: PrivateSpaceCrypto
    private lateinit var storageRepo: CloudStorageRepository
    private lateinit var backupManager: PhotoBackupManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TelegriveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        crypto = PrivateSpaceCrypto(context)
        storageRepo = CloudStorageRepository(
            context = context,
            folderDao = db.folderDao(),
            fileDao = db.fileDao(),
            pendingOpDao = db.pendingOpDao(),
            backupDao = db.backupDao(),
            telegramGateway = FakeTestTelegramGateway(),
            privateCrypto = crypto
        )
        backupManager = PhotoBackupManager(
            context = context,
            backupDao = db.backupDao(),
            storageRepo = storageRepo,
            privateCrypto = crypto
        )
    }

    @After
    fun tearDown() {
        FakeSafDocumentProvider.reset()
        db.close()
    }

    @Test
    fun preferences_defaultIncludesVideosForAutoBackup() {
        val prefs = UserPreferencesState()
        assertTrue(prefs.backupVideos)
    }

    @Test
    fun resolveMediaMimeType_handlesProviderFallbacksAndRejectsNonMedia() {
        assertEquals("image/jpeg", PhotoBackupManager.resolveMediaMimeType("pic.bin", "image/jpeg"))
        assertEquals("video/mp4", PhotoBackupManager.resolveMediaMimeType("clip.bin", "video/mp4"))
        assertEquals("image/heic", PhotoBackupManager.resolveMediaMimeType("IMG_0001.HEIC", "application/octet-stream"))
        assertEquals("video/quicktime", PhotoBackupManager.resolveMediaMimeType("holiday.mov", ""))
        assertEquals("video/x-matroska", PhotoBackupManager.resolveMediaMimeType("movie.mkv", "application/octet-stream"))
        assertNull(PhotoBackupManager.resolveMediaMimeType("report.pdf", "application/pdf"))
        assertNull(PhotoBackupManager.resolveMediaMimeType("notes.txt", "application/octet-stream"))
    }

    @Test
    fun formatAlbumDisplayName_extractsCleanFolderName() {
        val nested = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADCIM%2FCamera")
        assertEquals("Camera", PhotoBackupManager.formatAlbumDisplayName(nested, "Fallback"))
        val top = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADCIM")
        assertEquals("DCIM", PhotoBackupManager.formatAlbumDisplayName(top, "Fallback"))
    }

    @Test
    fun scanDetailed_returnsZeroEnabledAlbumsWhenNoneConfigured() = runBlocking {
        val res = backupManager.scanAndQueueEnabledAlbumsDetailed(
            includeVideos = true,
            wifiOnly = false,
            chargingOnly = false,
            isOnWifi = true,
            isCharging = true,
            totalQuotaBytes = 10L * 1024L * 1024L * 1024L,
            isPremiumUnlocked = true
        )
        assertTrue(res.isSuccess)
        val summary = res.getOrThrow()
        assertEquals(0, summary.enabledAlbumCount)
        assertEquals(0, summary.queuedCount)
    }

    @Test
    fun scanDetailed_scansSubfoldersRecursivelyRespectsVideosSkipsDuplicatesAndIsolatesRevokedAlbum() = runBlocking {
        val providerInfo = android.content.pm.ProviderInfo().apply {
            authority = FakeSafDocumentProvider.AUTHORITY
            exported = false
        }
        Robolectric.buildContentProvider(FakeSafDocumentProvider::class.java).create(providerInfo)

        val imgFile = File(context.cacheDir, "fake_img.jpg").apply { writeBytes("fake-jpeg-bytes".toByteArray()) }
        val vidFile = File(context.cacheDir, "fake_vid.mp4").apply { writeBytes("fake-mp4-bytes".toByteArray()) }
        val pdfFile = File(context.cacheDir, "fake_doc.pdf").apply { writeBytes("fake-pdf-bytes".toByteArray()) }

        FakeSafDocumentProvider.childrenByParent["primary:DCIM"] = listOf(
            FakeSafEntry("primary:DCIM/Camera", "Camera", DocumentsContract.Document.MIME_TYPE_DIR, 0L, null)
        )
        FakeSafDocumentProvider.childrenByParent["primary:DCIM/Camera"] = listOf(
            FakeSafEntry("primary:DCIM/Camera/IMG_1.jpg", "IMG_1.jpg", "application/octet-stream", imgFile.length(), imgFile),
            FakeSafEntry("primary:DCIM/Camera/VID_1.mp4", "VID_1.mp4", "application/octet-stream", vidFile.length(), vidFile),
            FakeSafEntry("primary:DCIM/Camera/notes.pdf", "notes.pdf", "application/pdf", pdfFile.length(), pdfFile)
        )
        FakeSafDocumentProvider.revokedDocIds.add("primary:Revoked")

        val dcimTree = DocumentsContract.buildTreeDocumentUri(FakeSafDocumentProvider.AUTHORITY, "primary:DCIM")
        val revokedTree = DocumentsContract.buildTreeDocumentUri(FakeSafDocumentProvider.AUTHORITY, "primary:Revoked")

        db.backupDao().upsertAlbum(
            BackupAlbumEntity(
                treeUri = revokedTree.toString(),
                displayName = "Revoked",
                isEnabled = true
            )
        )
        db.backupDao().upsertAlbum(
            BackupAlbumEntity(
                treeUri = dcimTree.toString(),
                displayName = "DCIM",
                isEnabled = true
            )
        )

        // First scan with videos OFF should queue only the image and isolate the revoked folder.
        val imagesOnly = backupManager.scanAndQueueEnabledAlbumsDetailed(
            includeVideos = false,
            wifiOnly = false,
            chargingOnly = false,
            isOnWifi = true,
            isCharging = true,
            totalQuotaBytes = 10L * 1024L * 1024L,
            isPremiumUnlocked = true
        ).getOrThrow()
        assertEquals(1, imagesOnly.queuedCount)
        assertEquals(1, imagesOnly.permissionLostCount)

        // Second scan with videos ON should skip the already-backed-up image and queue the video.
        val withVideos = backupManager.scanAndQueueEnabledAlbumsDetailed(
            includeVideos = true,
            wifiOnly = false,
            chargingOnly = false,
            isOnWifi = true,
            isCharging = true,
            totalQuotaBytes = 10L * 1024L * 1024L,
            isPremiumUnlocked = true
        ).getOrThrow()
        assertEquals(1, withVideos.queuedCount)
        assertEquals(1, withVideos.skippedDuplicates)
        assertEquals(1, withVideos.permissionLostCount)

        val queuedFiles = db.fileDao().getAllActiveSnapshot()
        assertEquals(2, queuedFiles.size)
        assertTrue(queuedFiles.all { it.albumName == "Camera" })
        assertTrue(queuedFiles.any { it.mimeType == "image/jpeg" })
        assertTrue(queuedFiles.any { it.mimeType == "video/mp4" })
    }
}

internal data class FakeSafEntry(
    val docId: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val backingFile: File?
)

class FakeSafDocumentProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val parentDocId = DocumentsContract.getDocumentId(uri)
        if (parentDocId in revokedDocIds) {
            throw SecurityException("Revoked SAF access for $parentDocId")
        }
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        return MatrixCursor(cols).apply {
            childrenByParent[parentDocId].orEmpty().forEach { entry ->
                addRow(arrayOf<Any?>(entry.docId, entry.displayName, entry.mimeType, entry.sizeBytes))
            }
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val docId = DocumentsContract.getDocumentId(uri)
        val file = childrenByParent.values.flatten().firstOrNull { it.docId == docId }?.backingFile
            ?: throw java.io.FileNotFoundException("No backing file for $docId")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "com.example.test.fakesaf"
        internal val childrenByParent = mutableMapOf<String, List<FakeSafEntry>>()
        val revokedDocIds = mutableSetOf<String>()

        fun reset() {
            childrenByParent.clear()
            revokedDocIds.clear()
        }
    }
}
