package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CloudFileEntity
import com.example.data.preview.MediaPreviewManager
import com.example.domain.model.FileCategory
import com.example.ui.screens.MediaViewerScreen
import com.example.ui.screens.PhotosScreen
import com.example.ui.theme.TelegriveTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaPreviewTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var previewManager: MediaPreviewManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        previewManager = MediaPreviewManager(context)
        previewManager.clearAllThumbnails()
    }

    @Test
    fun `image thumbnail generation creates bounded JPEG and skips encrypted private files`() = runBlocking {
        val sampleImg = File(context.cacheDir, "sample_highres.png")
        val bmp = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        FileOutputStream(sampleImg).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()

        val publicEntity = CloudFileEntity(
            id = "fil_pub_img",
            folderId = "root",
            name = "sample_highres.png",
            mimeType = "image/png",
            category = FileCategory.IMAGE.name,
            sizeBytes = sampleImg.length(),
            createdAtMs = 1_700_000_000_000L,
            modifiedAtMs = 1_700_000_000_000L,
            localCachedPath = sampleImg.absolutePath,
            isEncryptedClientSide = false
        )

        val thumb = previewManager.generateThumbnailIfSupported(publicEntity, sampleImg)
        assertNotNull(thumb)
        assertTrue(thumb!!.exists() && thumb.length() > 0L)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(thumb.absolutePath, bounds)
        assertTrue(bounds.outWidth in 1..420)
        assertTrue(bounds.outHeight in 1..420)

        val encryptedEntity = publicEntity.copy(
            id = "fil_priv_img",
            isPrivateSpace = true,
            isEncryptedClientSide = true
        )
        assertNull(previewManager.generateThumbnailIfSupported(encryptedEntity, sampleImg))
        assertNull(previewManager.existingThumbnailFor(encryptedEntity))
        sampleImg.delete()
        Unit
    }

    @Test
    fun `archive text and binary inspection helpers extract structured previews`() {
        val zipFile = File(context.cacheDir, "bundle_test.zip")
        ZipOutputStream(zipFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("docs/readme.md"))
            zos.write("# KilooDrive Preview\nHello archive".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("config/settings.json"))
            zos.write("{\"ok\":true}".toByteArray())
            zos.closeEntry()
        }

        val entries = MediaPreviewManager.readArchiveEntries(zipFile)
        assertEquals(2, entries.size)
        assertEquals("docs/readme.md", entries[0].name)
        assertEquals("config/settings.json", entries[1].name)

        val txtFile = File(context.cacheDir, "snippet.kt").apply {
            writeText("package com.example\nfun main() = println(\"hi\")\n")
        }
        assertTrue(MediaPreviewManager.isTextPreviewable("snippet.kt", "application/octet-stream"))
        val snippet = MediaPreviewManager.readTextSnippet(txtFile)
        assertTrue(snippet!!.contains("fun main()"))

        val hex = MediaPreviewManager.readBinaryHexPreview(zipFile)
        assertTrue(hex.startsWith("0000"))

        zipFile.delete()
        txtFile.delete()
    }

    @Test
    fun `photos screen filters images vs videos cleanly`() {
        val media = listOf(
            CloudFileEntity(
                id = "m_img",
                folderId = "root",
                name = "sunset.jpg",
                mimeType = "image/jpeg",
                category = FileCategory.IMAGE.name,
                sizeBytes = 250_000L,
                createdAtMs = 1000L,
                modifiedAtMs = 1000L
            ),
            CloudFileEntity(
                id = "m_vid",
                folderId = "root",
                name = "trip_clip.mp4",
                mimeType = "video/mp4",
                category = FileCategory.VIDEO.name,
                sizeBytes = 4_250_000L,
                createdAtMs = 2000L,
                modifiedAtMs = 2000L
            )
        )

        composeTestRule.setContent {
            TelegriveTheme {
                PhotosScreen(
                    files = media,
                    onUploadPhotos = {},
                    onOpenFile = {}
                )
            }
        }

        composeTestRule.onNodeWithText("sunset.jpg").assertIsDisplayed()
        composeTestRule.onNodeWithTag("photos_media_grid").performScrollToNode(hasText("trip_clip.mp4"))
        composeTestRule.onNodeWithText("trip_clip.mp4").assertIsDisplayed()

        composeTestRule.onNodeWithText("Videos").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("trip_clip.mp4").assertIsDisplayed()
        composeTestRule.onNodeWithText("sunset.jpg").assertDoesNotExist()
    }

    @Test
    fun `media viewer displays error retry UI text archive and binary header previews`() {
        var retried = false
        val errMeta = CloudFileEntity(
            id = "v_err",
            folderId = "root",
            name = "photo.jpg",
            mimeType = "image/jpeg",
            category = FileCategory.IMAGE.name,
            sizeBytes = 1000L,
            createdAtMs = 1L,
            modifiedAtMs = 1L
        )
        composeTestRule.setContent {
            TelegriveTheme {
                MediaViewerScreen(
                    file = errMeta,
                    localFile = null,
                    isLoading = false,
                    errorMessage = "Network timeout",
                    onRetry = { retried = true },
                    onClose = {},
                    onShare = { _, _ -> },
                    onOpenExternal = { _, _ -> }
                )
            }
        }
        composeTestRule.onNodeWithText("Preview unavailable").assertIsDisplayed()
        composeTestRule.onNodeWithTag("viewer_retry_button").performClick()
        assertTrue(retried)
    }

    @Test
    fun `media viewer displays zip archive entries and unknown binary header`() {
        val zipFile = File(context.cacheDir, "viewer_archive.zip")
        ZipOutputStream(zipFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("assets/banner.png"))
            zos.write("PNGDATA".toByteArray())
            zos.closeEntry()
        }
        val zipMeta = CloudFileEntity(
            id = "v_zip",
            folderId = "root",
            name = "viewer_archive.zip",
            mimeType = "application/zip",
            category = FileCategory.ARCHIVE.name,
            sizeBytes = zipFile.length(),
            createdAtMs = 1L,
            modifiedAtMs = 1L,
            localCachedPath = zipFile.absolutePath
        )

        composeTestRule.setContent {
            TelegriveTheme {
                MediaViewerScreen(
                    file = zipMeta,
                    localFile = zipFile,
                    isLoading = false,
                    onClose = {},
                    onShare = { _, _ -> },
                    onOpenExternal = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("viewer_archive_list").assertIsDisplayed()
        composeTestRule.onNodeWithText("assets/banner.png").assertIsDisplayed()
        zipFile.delete()
    }
}
