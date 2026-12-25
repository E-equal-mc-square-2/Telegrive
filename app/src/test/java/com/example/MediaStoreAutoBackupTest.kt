package com.example

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TelegriveDatabase
import com.example.data.preferences.UserPreferencesState
import com.example.data.repository.CloudStorageRepository
import com.example.data.sync.DeviceMediaStoreScanner
import com.example.data.sync.MediaAccessLevel
import com.example.data.sync.MediaPermissionHelper
import com.example.data.sync.PhotoBackupManager
import com.example.security.PrivateSpaceCrypto
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaStoreAutoBackupTest {

    private lateinit var app: Application
    private lateinit var db: TelegriveDatabase
    private lateinit var storageRepo: CloudStorageRepository
    private lateinit var backupManager: PhotoBackupManager

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, TelegriveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val crypto = PrivateSpaceCrypto(app)
        storageRepo = CloudStorageRepository(
            context = app,
            folderDao = db.folderDao(),
            fileDao = db.fileDao(),
            pendingOpDao = db.pendingOpDao(),
            backupDao = db.backupDao(),
            telegramGateway = FakeTestTelegramGateway(),
            privateCrypto = crypto
        )
        backupManager = PhotoBackupManager(
            context = app,
            backupDao = db.backupDao(),
            storageRepo = storageRepo,
            privateCrypto = crypto
        )
    }

    @After
    fun tearDown() {
        FakeMediaStoreProvider.reset()
        db.close()
    }

    @Test
    fun preferences_defaultsToAutoBackupAllDeviceMediaAndVideos() {
        val prefs = UserPreferencesState()
        assertTrue(prefs.autoBackupAllDeviceMedia)
        assertTrue(prefs.backupVideos)
    }

    @Test
    fun permissionHelper_reportsDeniedPartialAndFullAccurately() {
        val required = MediaPermissionHelper.requiredPermissionsForDevice()
        assertTrue(required.contains(Manifest.permission.READ_MEDIA_IMAGES))
        assertTrue(required.contains(Manifest.permission.READ_MEDIA_VIDEO))
        assertTrue(required.contains(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))

        assertEquals(MediaAccessLevel.DENIED, MediaPermissionHelper.getAccessLevel(app))
        assertFalse(MediaPermissionHelper.hasAnyMediaAccess(app))

        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        assertEquals(MediaAccessLevel.PARTIAL, MediaPermissionHelper.getAccessLevel(app))
        assertTrue(MediaPermissionHelper.hasAnyMediaAccess(app))

        shadowOf(app).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
        assertEquals(MediaAccessLevel.FULL, MediaPermissionHelper.getAccessLevel(app))
    }

    @Test
    fun scanAllDeviceMedia_reportsNeedsPermissionWhenDenied() = runBlocking {
        val summary = backupManager.scanAndQueueEnabledAlbumsDetailed(
            includeVideos = true,
            wifiOnly = false,
            chargingOnly = false,
            isOnWifi = true,
            isCharging = true,
            totalQuotaBytes = 10L * 1024L * 1024L * 1024L,
            isPremiumUnlocked = true,
            scanAllDeviceMedia = true
        ).getOrThrow()

        assertTrue(summary.needsMediaPermission)
        assertEquals(0, summary.queuedCount)
    }

    @Test
    fun scanAllDeviceMedia_automaticallyFindsImagesAndVideosWithoutFolderPicking() = runBlocking {
        shadowOf(app).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
        val info = ProviderInfo().apply {
            authority = "media"
            exported = false
        }
        Robolectric.buildContentProvider(FakeMediaStoreProvider::class.java).create(info)

        val camPhoto = File(app.cacheDir, "ms_cam.jpg").apply { writeBytes("cam-photo".toByteArray()) }
        val shotPhoto = File(app.cacheDir, "ms_shot.png").apply { writeBytes("shot-photo".toByteArray()) }
        val movieVid = File(app.cacheDir, "ms_movie.mp4").apply { writeBytes("movie-video".toByteArray()) }

        FakeMediaStoreProvider.images += listOf(
            FakeMediaRow(1L, "IMG_01.jpg", "image/jpeg", camPhoto.length(), "Camera", 2000L, camPhoto),
            FakeMediaRow(2L, "SCR_01.png", "image/png", shotPhoto.length(), "Screenshots", 1500L, shotPhoto)
        )
        FakeMediaStoreProvider.videos += listOf(
            FakeMediaRow(3L, "MOV_01.mp4", "video/mp4", movieVid.length(), "Movies", 2500L, movieVid)
        )

        val buckets = DeviceMediaStoreScanner.summarizeBuckets(app, includeVideos = true)
        assertEquals(3, buckets.size)
        assertEquals(3, buckets.sumOf { it.totalCount })

        val imagesOnly = backupManager.scanAndQueueEnabledAlbumsDetailed(
            includeVideos = false,
            wifiOnly = false,
            chargingOnly = false,
            isOnWifi = true,
            isCharging = true,
            totalQuotaBytes = 10L * 1024L * 1024L * 1024L,
            isPremiumUnlocked = true,
            scanAllDeviceMedia = true
        ).getOrThrow()
        assertFalse(imagesOnly.needsMediaPermission)
        assertEquals(2, imagesOnly.deviceMediaFoundCount)
        assertEquals(2, imagesOnly.queuedCount)

        val withVideos = backupManager.scanAndQueueEnabledAlbumsDetailed(
            includeVideos = true,
            wifiOnly = false,
            chargingOnly = false,
            isOnWifi = true,
            isCharging = true,
            totalQuotaBytes = 10L * 1024L * 1024L * 1024L,
            isPremiumUnlocked = true,
            scanAllDeviceMedia = true
        ).getOrThrow()
        assertEquals(3, withVideos.deviceMediaFoundCount)
        assertEquals(1, withVideos.queuedCount)
        assertEquals(2, withVideos.skippedDuplicates)

        val saved = db.fileDao().getAllActiveSnapshot()
        assertEquals(3, saved.size)
        assertEquals(setOf("Camera", "Screenshots", "Movies"), saved.mapNotNull { it.albumName }.toSet())
    }
}

internal data class FakeMediaRow(
    val id: Long,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val bucketName: String,
    val dateAddedSec: Long,
    val file: File
)

class FakeMediaStoreProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val rows = when {
            uri.toString().contains("/images/") -> images
            uri.toString().contains("/video/") -> videos
            else -> emptyList()
        }
        val cols = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED
        )
        return MatrixCursor(cols).apply {
            rows.forEach { row ->
                addRow(
                    arrayOf<Any?>(
                        row.id,
                        row.displayName,
                        row.mimeType,
                        row.sizeBytes,
                        row.bucketName,
                        row.dateAddedSec
                    )
                )
            }
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val id = uri.lastPathSegment?.toLongOrNull()
        val match = (images + videos).firstOrNull { it.id == id }
            ?: throw java.io.FileNotFoundException("Not found: $uri")
        return ParcelFileDescriptor.open(match.file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        internal val images = mutableListOf<FakeMediaRow>()
        internal val videos = mutableListOf<FakeMediaRow>()

        fun reset() {
            images.clear()
            videos.clear()
        }
    }
}
