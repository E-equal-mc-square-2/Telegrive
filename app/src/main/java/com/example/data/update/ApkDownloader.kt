package com.example.data.update

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

class ApkDownloader(
    private val context: Context,
    private val verifier: ApkChecksumVerifier
) {

    private val updatesDir: File by lazy {
        File(context.cacheDir, "telegrive_updates").apply { mkdirs() }
    }

    suspend fun downloadApk(
        metadata: UpdateMetadata,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            updatesDir.mkdirs()
            val destinationFile = File(updatesDir, "telegrive_v${metadata.versionCode}.apk")

            // 1. Check if complete, verified file already exists
            if (destinationFile.exists() && destinationFile.length() > 0L) {
                if (metadata.sha256.isBlank() ||
                    verifier.calculateSha256(destinationFile).equals(metadata.sha256, ignoreCase = true)
                ) {
                    onProgress(1f, destinationFile.length(), destinationFile.length())
                    return@runCatching destinationFile
                } else {
                    destinationFile.delete()
                }
            }

            // 2. Clean up any stale partial downloads from previous attempts
            cleanUpOldUpdates(keepVersionCode = metadata.versionCode)

            val tempFile = File(updatesDir, "telegrive_v${metadata.versionCode}.apk.tmp")
            if (tempFile.exists()) tempFile.delete()

            // 3. Connect and follow redirects (GitHub release downloads redirect to AWS/fastly)
            var currentUrl = metadata.downloadUrl
            var connection: HttpsURLConnection? = null
            var redirectCount = 0
            val maxRedirects = 6

            while (redirectCount < maxRedirects) {
                val url = URL(currentUrl)
                connection = (url.openConnection() as HttpsURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "Telegrive-Android-AutoUpdater")
                    setRequestProperty("Accept", "application/octet-stream, application/vnd.android.package-archive")
                }

                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: error("Redirect without Location header")
                    currentUrl = location
                    redirectCount++
                    connection.disconnect()
                    continue
                }

                if (code !in 200..299) {
                    error("Failed to download APK (HTTP $code)")
                }
                break
            }

            val conn = connection ?: error("Unable to open connection")
            val contentLength = conn.contentLengthLong.takeIf { it > 0 } ?: 0L

            // 4. Check available storage space
            val stat = StatFs(context.cacheDir.path)
            val availableSpace = stat.availableBytes
            if (contentLength > 0 && availableSpace < contentLength * 2) {
                error("Insufficient device storage to download update (${contentLength / (1024 * 1024)} MB required).")
            }

            // 5. Stream download to temp file with cancellation and progress reporting
            var downloadedBytes = 0L
            val inputStream: InputStream = conn.inputStream
            val outputStream = FileOutputStream(tempFile)

            try {
                val buffer = ByteArray(16384)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    if (!coroutineContext.isActive) {
                        tempFile.delete()
                        error("Download was canceled.")
                    }
                    outputStream.write(buffer, 0, bytesRead)
                    downloadedBytes += bytesRead

                    val fraction = if (contentLength > 0) {
                        (downloadedBytes.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    onProgress(fraction, downloadedBytes, contentLength)
                }
                outputStream.flush()
            } finally {
                outputStream.close()
                inputStream.close()
                conn.disconnect()
            }

            if (!tempFile.renameTo(destinationFile)) {
                tempFile.copyTo(destinationFile, overwrite = true)
                tempFile.delete()
            }

            onProgress(1f, destinationFile.length(), destinationFile.length())
            destinationFile
        }
    }

    fun cleanUpOldUpdates(keepVersionCode: Int? = null) {
        updatesDir.listFiles()?.forEach { file ->
            if (keepVersionCode != null && file.name == "telegrive_v$keepVersionCode.apk") {
                // Keep
            } else {
                runCatching { file.delete() }
            }
        }
    }
}
