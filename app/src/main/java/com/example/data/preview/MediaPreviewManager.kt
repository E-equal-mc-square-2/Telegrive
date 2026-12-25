package com.example.data.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import com.example.data.local.CloudFileEntity
import com.example.domain.model.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class ArchiveEntryPreview(
    val name: String,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val isDirectory: Boolean
)

/**
 * Generates and caches compact visual thumbnails and file inspection snippets locally
 * inside app-private storage (filesDir/telegrive_thumbs). Never persists plaintext thumbnails
 * on disk for client-side AES-GCM encrypted Private Space files.
 */
class MediaPreviewManager(private val context: Context) {

    private val thumbsDir: File
        get() = File(context.filesDir, THUMBS_DIR_NAME).apply { mkdirs() }

    fun existingThumbnailFor(file: CloudFileEntity): File? {
        if (file.isEncryptedClientSide) return null
        file.thumbnailLocalPath?.takeIf { it.isNotBlank() }?.let { path ->
            val f = File(path)
            if (f.exists() && f.length() > 0L) return f
        }
        val deterministic = File(thumbsDir, "${sanitizeFileKey(file.id)}.jpg")
        return deterministic.takeIf { it.exists() && it.length() > 0L }
    }

    fun targetThumbnailFile(fileId: String): File {
        return File(thumbsDir, "${sanitizeFileKey(fileId)}.jpg")
    }

    fun deleteThumbnail(fileId: String, explicitPath: String? = null) {
        runCatching {
            explicitPath?.takeIf { it.isNotBlank() }?.let { File(it).delete() }
            targetThumbnailFile(fileId).delete()
        }
    }

    fun clearAllThumbnails(): Long {
        var reclaimed = 0L
        thumbsDir.listFiles()?.forEach { f ->
            reclaimed += f.length()
            runCatching { f.delete() }
        }
        return reclaimed
    }

    suspend fun generateThumbnailIfSupported(
        file: CloudFileEntity,
        sourceFile: File,
        maxDimensionPx: Int = DEFAULT_THUMB_MAX_PX
    ): File? = withContext(Dispatchers.IO) {
        if (file.isEncryptedClientSide) return@withContext null
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext null

        val dest = targetThumbnailFile(file.id)
        if (dest.exists() && dest.length() > 0L) return@withContext dest

        val ext = file.name.substringAfterLast('.', "").lowercase()
        val bitmap: Bitmap? = runCatching {
            when {
                file.category == FileCategory.IMAGE.name ||
                    file.mimeType.startsWith("image/", ignoreCase = true) -> {
                    decodeSampledOrientedBitmap(sourceFile, maxDimensionPx)
                }
                file.category == FileCategory.VIDEO.name ||
                    file.mimeType.startsWith("video/", ignoreCase = true) -> {
                    extractVideoFrameBitmap(sourceFile, maxDimensionPx)
                }
                ext == "pdf" || file.mimeType.equals("application/pdf", ignoreCase = true) -> {
                    renderPdfPageZeroBitmap(sourceFile, maxDimensionPx)
                }
                file.category == FileCategory.AUDIO.name ||
                    file.mimeType.startsWith("audio/", ignoreCase = true) -> {
                    extractAudioAlbumArtBitmap(sourceFile, maxDimensionPx)
                }
                else -> null
            }
        }.getOrNull()

        if (bitmap == null) return@withContext null
        return@withContext writeJpegSafely(bitmap, dest)
    }

    private fun writeJpegSafely(bitmap: Bitmap, dest: File): File? {
        val temp = File(dest.parentFile, "${dest.name}.tmp")
        return try {
            FileOutputStream(temp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 84, out)
            }
            if (temp.exists() && temp.length() > 0L) {
                if (dest.exists()) dest.delete()
                if (temp.renameTo(dest)) dest else {
                    temp.copyTo(dest, overwrite = true)
                    temp.delete()
                    dest
                }
            } else {
                temp.delete()
                null
            }
        } catch (_: Throwable) {
            temp.delete()
            null
        } finally {
            bitmap.recycle()
        }
    }

    companion object {
        private const val THUMBS_DIR_NAME = "telegrive_thumbs"
        private const val DEFAULT_THUMB_MAX_PX = 420

        private fun sanitizeFileKey(id: String): String {
            return id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        }

        fun decodeSampledOrientedBitmap(file: File, maxDimensionPx: Int = 2048): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val decoded = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(file.absolutePath, opts)
            } else {
                null
            }

            val baseBitmap = decoded ?: run {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching {
                        val source = ImageDecoder.createSource(file)
                        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                            val maxSide = max(info.size.width, info.size.height)
                            if (maxSide > maxDimensionPx && maxSide > 0) {
                                val ratio = maxDimensionPx.toFloat() / maxSide.toFloat()
                                decoder.setTargetSize(
                                    (info.size.width * ratio).roundToInt().coerceAtLeast(1),
                                    (info.size.height * ratio).roundToInt().coerceAtLeast(1)
                                )
                            }
                        }
                    }.getOrNull()
                } else {
                    null
                }
            } ?: return null

            val rotated = applyExifOrientation(file, baseBitmap)
            return scaleDownIfNeeded(rotated, maxDimensionPx)
        }

        private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
            val orientation = runCatching {
                ExifInterface(file.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
                else -> return bitmap
            }

            return runCatching {
                val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (transformed != bitmap) bitmap.recycle()
                transformed
            }.getOrDefault(bitmap)
        }

        fun extractVideoFrameBitmap(file: File, maxDimensionPx: Int = DEFAULT_THUMB_MAX_PX): Bitmap? {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(file.absolutePath)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val targetUs = when {
                    durationMs >= 2000L -> 1_000_000L
                    durationMs > 200L -> (durationMs * 500L)
                    else -> 0L
                }
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        targetUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        maxDimensionPx,
                        maxDimensionPx
                    ) ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } else {
                    retriever.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
                frame?.let { scaleDownIfNeeded(it, maxDimensionPx) }
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        fun extractVideoDurationMs(file: File): Long? {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(file.absolutePath)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        fun extractAudioAlbumArtBitmap(file: File, maxDimensionPx: Int = DEFAULT_THUMB_MAX_PX): Bitmap? {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(file.absolutePath)
                val art = retriever.embeddedPicture ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(art, 0, art.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
                val decoded = BitmapFactory.decodeByteArray(
                    art,
                    0,
                    art.size,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                ) ?: return null
                scaleDownIfNeeded(decoded, maxDimensionPx)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        fun renderPdfPageZeroBitmap(file: File, maxDimensionPx: Int = DEFAULT_THUMB_MAX_PX): Bitmap? {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            return try {
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                if (renderer.pageCount <= 0) return null
                renderer.openPage(0).use { page ->
                    val ratio = maxDimensionPx.toFloat() / max(page.width, page.height).coerceAtLeast(1).toFloat()
                    val targetW = (page.width * ratio).roundToInt().coerceIn(64, maxDimensionPx)
                    val targetH = (page.height * ratio).roundToInt().coerceIn(64, maxDimensionPx)
                    val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
        }

        fun readArchiveEntries(file: File, maxEntries: Int = 250): List<ArchiveEntryPreview> {
            val entries = mutableListOf<ArchiveEntryPreview>()
            runCatching {
                ZipInputStream(file.inputStream().buffered()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null && entries.size < maxEntries) {
                        entries.add(
                            ArchiveEntryPreview(
                                name = entry.name,
                                compressedSize = entry.compressedSize.coerceAtLeast(0L),
                                uncompressedSize = entry.size.coerceAtLeast(0L),
                                isDirectory = entry.isDirectory
                            )
                        )
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            return entries
        }

        fun readTextSnippet(file: File, maxLines: Int = 5, maxChars: Int = 240): String? {
            return runCatching {
                if (!file.exists() || file.length() == 0L) return null
                val lines = file.bufferedReader().use { reader ->
                    val collected = mutableListOf<String>()
                    repeat(maxLines) {
                        val line = reader.readLine() ?: return@repeat
                        collected.add(line)
                    }
                    collected
                }
                val joined = lines.joinToString("\n").trim()
                if (joined.isBlank()) null else joined.take(maxChars)
            }.getOrNull()
        }

        fun readBinaryHexPreview(file: File, maxBytes: Int = 192): String {
            return runCatching {
                val buf = ByteArray(maxBytes)
                val read = file.inputStream().use { it.read(buf) }
                if (read <= 0) return ""
                buildString {
                    for (offset in 0 until read step 8) {
                        val sliceEnd = (offset + 8).coerceAtMost(read)
                        append(String.format("%04X  ", offset))
                        for (i in offset until sliceEnd) {
                            append(String.format("%02X ", buf[i]))
                        }
                        for (i in sliceEnd until (offset + 8)) {
                            append("   ")
                        }
                        append(" ")
                        for (i in offset until sliceEnd) {
                            val ch = buf[i].toInt() and 0xFF
                            append(if (ch in 32..126) ch.toChar() else '.')
                        }
                        append('\n')
                    }
                }.trimEnd()
            }.getOrDefault("")
        }

        fun isTextPreviewable(fileName: String, mimeType: String): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return mimeType.startsWith("text/", ignoreCase = true) ||
                mimeType.equals("application/json", ignoreCase = true) ||
                mimeType.equals("application/xml", ignoreCase = true) ||
                ext in setOf(
                    "txt", "md", "markdown", "json", "csv", "tsv", "log",
                    "xml", "html", "htm", "yaml", "yml", "toml", "ini", "conf",
                    "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "dart",
                    "sql", "sh", "gradle", "properties", "env", "srt", "vtt", "css"
                )
        }

        fun isArchivePreviewable(fileName: String, mimeType: String): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return mimeType.equals("application/zip", ignoreCase = true) ||
                mimeType.equals("application/vnd.android.package-archive", ignoreCase = true) ||
                ext in setOf("zip", "jar", "apk", "aab", "docx", "xlsx", "pptx")
        }

        private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
            var sampleSize = 1
            if (width > maxDim || height > maxDim) {
                var halfW = width / 2
                var halfH = height / 2
                while ((halfW / sampleSize) >= maxDim || (halfH / sampleSize) >= maxDim) {
                    sampleSize *= 2
                }
            }
            return sampleSize.coerceAtLeast(1)
        }

        private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
            val maxSide = max(bitmap.width, bitmap.height)
            if (maxSide <= maxDim || maxSide <= 0) return bitmap
            val ratio = maxDim.toFloat() / maxSide.toFloat()
            val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
            val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            if (scaled != bitmap) bitmap.recycle()
            return scaled
        }
    }
}
