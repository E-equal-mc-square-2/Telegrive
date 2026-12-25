package com.example.util

import android.content.Context
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Extracts authentic capture timestamps (EXIF / MediaStore DATE_TAKEN / video metadata)
 * and formats human-friendly date section headers (Today / Yesterday / This week / Month YYYY).
 */
object DateGroupUtils {

    private val MONTH_YEAR_FORMAT = ThreadLocal.withInitial {
        SimpleDateFormat("MMMM yyyy", Locale.US)
    }

    private val EXIF_DATE_FORMAT = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
    }

    private val VIDEO_DATE_FORMATS = listOf(
        "yyyyMMdd'T'HHmmss.SSS'Z'",
        "yyyyMMdd'T'HHmmss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd HH:mm:ss"
    )

    /**
     * Resolves a human-friendly timeline header for a media item using its real capturedAt/addedAt timestamp.
     */
    fun dateHeaderFor(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val safeTs = timestampMs.takeIf { it > 0L } ?: nowMs
        val targetCal = Calendar.getInstance().apply { timeInMillis = safeTs }
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }

        val targetDay = startOfDayMillis(targetCal)
        val todayStart = startOfDayMillis(nowCal)
        val dayDiff = ((todayStart - targetDay) / (24L * 60L * 60L * 1000L)).toInt()

        return when {
            dayDiff == 0 -> "Today"
            dayDiff == 1 -> "Yesterday"
            dayDiff in 2..6 -> "This week"
            else -> MONTH_YEAR_FORMAT.get()?.format(Date(safeTs)) ?: "Earlier"
        }
    }

    private fun startOfDayMillis(cal: Calendar): Long {
        val copy = cal.clone() as Calendar
        copy.set(Calendar.HOUR_OF_DAY, 0)
        copy.set(Calendar.MINUTE, 0)
        copy.set(Calendar.SECOND, 0)
        copy.set(Calendar.MILLISECOND, 0)
        return copy.timeInMillis
    }

    /**
     * Attempts to extract the true capture time from a ContentResolver URI (MediaStore DATE_TAKEN)
     * and falls back to EXIF / video metadata on the staged local file.
     */
    fun extractCapturedAtMs(
        context: Context,
        uri: Uri? = null,
        localFile: File? = null,
        mimeType: String = ""
    ): Long {
        if (uri != null) {
            val resolverTs = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_MODIFIED),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val takenIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                        if (takenIdx >= 0 && !cursor.isNull(takenIdx)) {
                            val taken = cursor.getLong(takenIdx)
                            if (taken > 0L) return@use taken
                        }
                        val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                        if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                            val modSec = cursor.getLong(modIdx)
                            if (modSec > 0L) return@use modSec * 1000L
                        }
                    }
                    0L
                } ?: 0L
            }.getOrDefault(0L)
            if (resolverTs > 0L) return resolverTs
        }

        if (localFile != null && localFile.exists() && localFile.length() > 0L) {
            val lowerMime = mimeType.lowercase(Locale.US)
            if (lowerMime.startsWith("image/") || localFile.extension.lowercase(Locale.US) in setOf("jpg", "jpeg", "heic", "heif", "webp", "dng")) {
                val exifTs = extractExifDateMs(localFile)
                if (exifTs > 0L) return exifTs
            }
            if (lowerMime.startsWith("video/") || localFile.extension.lowercase(Locale.US) in setOf("mp4", "mov", "mkv", "webm", "3gp", "m4v")) {
                val videoTs = extractVideoDateMs(localFile)
                if (videoTs > 0L) return videoTs
            }
            val lm = localFile.lastModified()
            if (lm > 0L) return lm
        }
        return 0L
    }

    fun extractExifDateMs(file: File): Long {
        return runCatching {
            val exif = ExifInterface(file.absolutePath)
            val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                ?: return@runCatching 0L
            EXIF_DATE_FORMAT.get()?.parse(raw)?.time ?: 0L
        }.getOrDefault(0L)
    }

    fun extractVideoDateMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val raw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.trim()
                ?: return 0L
            for (pattern in VIDEO_DATE_FORMATS) {
                val parsed = runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }.parse(raw)?.time
                }.getOrNull()
                if (parsed != null && parsed > 0L) return parsed
            }
            0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
