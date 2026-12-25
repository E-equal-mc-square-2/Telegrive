package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CloudFileEntity
import com.example.data.local.TelegriveDatabase
import com.example.data.repository.CloudStorageRepository
import com.example.domain.model.TelegriveConstants
import com.example.security.PrivateSpaceCrypto
import com.example.util.DateGroupUtils
import com.example.util.FileNameUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaSortingAndDatesTest {

    private lateinit var context: Context
    private lateinit var db: TelegriveDatabase
    private lateinit var repo: CloudStorageRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TelegriveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = CloudStorageRepository(
            context = context,
            folderDao = db.folderDao(),
            fileDao = db.fileDao(),
            pendingOpDao = db.pendingOpDao(),
            backupDao = db.backupDao(),
            telegramGateway = FakeTestTelegramGateway().apply { channelId = -100123456L },
            privateCrypto = PrivateSpaceCrypto(context)
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun sortTimestampMs_putsThreeDaysAgoBeforeTwelveDaysAgoRegardlessOfUploadOrder() = runBlocking {
        val now = System.currentTimeMillis()
        val dayMs = 24L * 60L * 60L * 1000L

        val oldPhotoUploadedToday = CloudFileEntity(
            id = "fil_old_cap",
            folderId = TelegriveConstants.ROOT_FOLDER_ID,
            name = "old_photo.jpg",
            originalName = "old_photo.jpg",
            mimeType = "image/jpeg",
            category = "IMAGE",
            sizeBytes = 500L,
            createdAtMs = now,
            modifiedAtMs = now,
            capturedAtMs = now - 12L * dayMs,
            addedAtMs = now,
            uploadedAtMs = now
        )
        val newerPhotoUploadedEarlier = CloudFileEntity(
            id = "fil_new_cap",
            folderId = TelegriveConstants.ROOT_FOLDER_ID,
            name = "newer_photo.jpg",
            originalName = "newer_photo.jpg",
            mimeType = "image/jpeg",
            category = "IMAGE",
            sizeBytes = 600L,
            createdAtMs = now - 10L * dayMs,
            modifiedAtMs = now - 10L * dayMs,
            capturedAtMs = now - 3L * dayMs,
            addedAtMs = now - 10L * dayMs,
            uploadedAtMs = now - 10L * dayMs
        )

        db.fileDao().upsert(oldPhotoUploadedToday)
        db.fileDao().upsert(newerPhotoUploadedEarlier)

        val sorted = listOf(oldPhotoUploadedToday, newerPhotoUploadedEarlier)
            .sortedByDescending { it.sortTimestampMs() }
        assertEquals("fil_new_cap", sorted.first().id)
        assertEquals("fil_old_cap", sorted.last().id)

        // Room DAO query must return the same capture-date descending order
        val daoOrdered = db.fileDao().observeActivePublicFiles().first()
        assertEquals("fil_new_cap", daoOrdered.first().id)
        assertEquals("fil_old_cap", daoOrdered.last().id)
    }

    @Test
    fun dateGroupUtils_returnsRealRelativeHeaders() {
        val cal = Calendar.getInstance()
        cal.set(2026, Calendar.DECEMBER, 21, 15, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val now = cal.timeInMillis
        val dayMs = 24L * 60L * 60L * 1000L

        assertEquals("Today", DateGroupUtils.dateHeaderFor(now - 60_000L, nowMs = now))
        assertEquals("Yesterday", DateGroupUtils.dateHeaderFor(now - dayMs, nowMs = now))
        assertEquals("This week", DateGroupUtils.dateHeaderFor(now - 3L * dayMs, nowMs = now))

        val olderCal = Calendar.getInstance().apply {
            set(2025, Calendar.MARCH, 10, 10, 0, 0)
        }
        assertEquals("March 2025", DateGroupUtils.dateHeaderFor(olderCal.timeInMillis, nowMs = now))
    }

    @Test
    fun recomputeCapturedDatesAndResort_preservesExistingCapturedDateAndFillsMissing() = runBlocking {
        val now = System.currentTimeMillis()
        val fixedCapture = now - 5L * 24L * 60L * 60L * 1000L

        db.fileDao().upsert(
            CloudFileEntity(
                id = "fil_has_cap",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "keep.jpg",
                mimeType = "image/jpeg",
                category = "IMAGE",
                sizeBytes = 100L,
                createdAtMs = now,
                modifiedAtMs = now,
                capturedAtMs = fixedCapture,
                addedAtMs = now,
                uploadedAtMs = now
            )
        )
        db.fileDao().upsert(
            CloudFileEntity(
                id = "fil_missing_cap",
                folderId = TelegriveConstants.ROOT_FOLDER_ID,
                name = "fill.mp4",
                mimeType = "video/mp4",
                category = "VIDEO",
                sizeBytes = 200L,
                createdAtMs = now - 1000L,
                modifiedAtMs = now - 1000L,
                capturedAtMs = 0L,
                addedAtMs = 0L
            )
        )

        val updated = repo.recomputeCapturedDatesAndResort()
        assertEquals(1, updated)
        assertEquals(fixedCapture, db.fileDao().getById("fil_has_cap")!!.capturedAtMs)
        assertEquals(now - 1000L, db.fileDao().getById("fil_missing_cap")!!.capturedAtMs)
    }

    @Test
    fun friendlyFallbackName_includesDateAndTime() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 19, 14, 12, 0)
        }
        val bareUuid = "${UUID.randomUUID()}.mp4"
        val display = FileNameUtils.resolveDisplayName(
            originalName = bareUuid,
            fallbackName = bareUuid,
            mimeType = "video/mp4",
            createdAtMs = cal.timeInMillis
        )
        assertTrue(display.startsWith("Video • "))
        assertTrue(display.contains("14:12"))
        assertTrue(display.endsWith(".mp4"))
    }
}
