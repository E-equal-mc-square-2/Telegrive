package com.example.ui.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.util.SafeFilePaths
import java.io.File

object DeviceFileActions {

    val TELEGRAM_PACKAGES = listOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.telegram.plus",
        "nekox.messenger",
        "org.thunderdog.challegram"
    )

    fun saveToPublicDownloads(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Result<String> = runCatching {
        require(sourceFile.exists() && sourceFile.length() > 0L) {
            "File is not available locally."
        }
        val safeName = SafeFilePaths.sanitizeFileName(displayName, sourceFile.name)
        val resolvedMime = mimeType.ifBlank { "application/octet-stream" }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/KilooDrive"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values)
                ?: error("Could not create entry in Downloads folder.")
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    sourceFile.inputStream().use { input -> input.copyTo(output) }
                } ?: error("Could not open Downloads output stream.")

                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                "Downloads/KilooDrive/$safeName"
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
        } else {
            error("SAF_REQUIRED")
        }
    }

    fun copyToSafUri(context: Context, sourceFile: File, targetUri: Uri): Result<Unit> = runCatching {
        context.contentResolver.openOutputStream(targetUri)?.use { output ->
            sourceFile.inputStream().use { input -> input.copyTo(output) }
        } ?: error("Could not open selected destination.")
    }

    fun findInstalledTelegramPackage(context: Context): String? {
        val pm = context.packageManager
        return TELEGRAM_PACKAGES.firstOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
    }

    fun resolveSharableFile(context: Context, sourceFile: File, displayName: String): File {
        val allowedRoots = listOf(
            File(context.filesDir, "telegrive_downloads").canonicalFile,
            File(context.filesDir, "telegrive_staging").canonicalFile,
            File(context.cacheDir, "telegrive_previews").canonicalFile,
            File(context.cacheDir, "telegrive_updates").canonicalFile
        )
        val canonicalSource = sourceFile.canonicalFile
        val isInsideAllowedRoot = allowedRoots.any { root ->
            val prefix = root.path.trimEnd(File.separatorChar) + File.separator
            canonicalSource.path.startsWith(prefix)
        }
        if (isInsideAllowedRoot) return sourceFile

        val shareDir = File(context.cacheDir, "telegrive_previews").apply { mkdirs() }
        val stagedCopy = SafeFilePaths.resolveChildFile(shareDir, "share_$displayName", "shared_file")
        sourceFile.copyTo(stagedCopy, overwrite = true)
        return stagedCopy
    }

    fun buildShareUri(context: Context, sourceFile: File, displayName: String): Uri {
        val sharable = resolveSharableFile(context, sourceFile, displayName)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", sharable)
    }

    fun buildSendInTelegramIntent(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Pair<Intent, Boolean> {
        val uri = buildShareUri(context, sourceFile, displayName)
        val resolvedMime = mimeType.ifBlank { "*/*" }
        val telegramPkg = findInstalledTelegramPackage(context)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = resolvedMime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, displayName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (telegramPkg != null) {
                setPackage(telegramPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return if (telegramPkg != null) {
            sendIntent to true
        } else {
            Intent.createChooser(sendIntent, "Send in Telegram").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } to false
        }
    }
}
