package com.example.data.sync

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat

enum class MediaAccessLevel {
    FULL,
    PARTIAL,
    DENIED
}

data class DeviceMediaItem(
    val contentUri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val bucketName: String,
    val dateAddedSec: Long,
    val isVideo: Boolean
)

data class DeviceMediaBucketSummary(
    val name: String,
    val imageCount: Int,
    val videoCount: Int
) {
    val totalCount: Int get() = imageCount + videoCount
}

object MediaPermissionHelper {

    fun requiredPermissionsForDevice(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
    }

    fun getAccessLevel(context: Context): MediaAccessLevel {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                val hasImages = isGranted(context, Manifest.permission.READ_MEDIA_IMAGES)
                val hasVideo = isGranted(context, Manifest.permission.READ_MEDIA_VIDEO)
                val hasPartial = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    isGranted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                when {
                    hasImages && hasVideo -> MediaAccessLevel.FULL
                    hasImages || hasVideo || hasPartial -> MediaAccessLevel.PARTIAL
                    else -> MediaAccessLevel.DENIED
                }
            }
            else -> {
                if (isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)) {
                    MediaAccessLevel.FULL
                } else {
                    MediaAccessLevel.DENIED
                }
            }
        }
    }

    fun hasAnyMediaAccess(context: Context): Boolean = getAccessLevel(context) != MediaAccessLevel.DENIED

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

object DeviceMediaStoreScanner {

    fun queryAllMedia(
        context: Context,
        includeVideos: Boolean
    ): List<DeviceMediaItem> {
        val access = MediaPermissionHelper.getAccessLevel(context)
        if (access == MediaAccessLevel.DENIED) return emptyList()

        val items = mutableListOf<DeviceMediaItem>()
        items += queryCollection(
            context = context,
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
            fallbackMime = "image/jpeg"
        )
        if (includeVideos) {
            items += queryCollection(
                context = context,
                collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                isVideo = true,
                fallbackMime = "video/mp4"
            )
        }
        return items.sortedByDescending { it.dateAddedSec }
    }

    fun summarizeBuckets(
        context: Context,
        includeVideos: Boolean = true
    ): List<DeviceMediaBucketSummary> {
        val media = queryAllMedia(context, includeVideos = includeVideos)
        if (media.isEmpty()) return emptyList()
        return media.groupBy { it.bucketName }
            .map { (name, entries) ->
                DeviceMediaBucketSummary(
                    name = name,
                    imageCount = entries.count { !it.isVideo },
                    videoCount = entries.count { it.isVideo }
                )
            }
            .sortedByDescending { it.totalCount }
    }

    private fun queryCollection(
        context: Context,
        collection: Uri,
        isVideo: Boolean,
        fallbackMime: String
    ): List<DeviceMediaItem> {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED
        )
        val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"
        val results = mutableListOf<DeviceMediaItem>()
        try {
            context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val bucketCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                val dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                if (idCol < 0) return@use

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = (if (nameCol >= 0 && !cursor.isNull(nameCol)) {
                        cursor.getString(nameCol)?.takeIf { it.isNotBlank() }
                    } else null) ?: if (isVideo) "video_$id.mp4" else "photo_$id.jpg"
                    val reportedMime = if (mimeCol >= 0 && !cursor.isNull(mimeCol)) {
                        cursor.getString(mimeCol).orEmpty()
                    } else ""
                    val resolvedMime = PhotoBackupManager.resolveMediaMimeType(displayName, reportedMime)
                        ?: fallbackMime
                    val sizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) {
                        cursor.getLong(sizeCol)
                    } else 0L
                    val bucketName = (if (bucketCol >= 0 && !cursor.isNull(bucketCol)) {
                        cursor.getString(bucketCol)?.takeIf { it.isNotBlank() }
                    } else null) ?: if (isVideo) "Videos" else "Photos"
                    val dateAdded = if (dateCol >= 0 && !cursor.isNull(dateCol)) {
                        cursor.getLong(dateCol)
                    } else 0L

                    val uri = ContentUris.withAppendedId(collection, id)
                    results += DeviceMediaItem(
                        contentUri = uri,
                        displayName = displayName,
                        mimeType = resolvedMime,
                        sizeBytes = sizeBytes,
                        bucketName = bucketName,
                        dateAddedSec = dateAdded,
                        isVideo = isVideo
                    )
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: Throwable) {
            return emptyList()
        }
        return results
    }
}
