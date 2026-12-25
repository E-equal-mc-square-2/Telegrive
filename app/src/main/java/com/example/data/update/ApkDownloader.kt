package com.example.data.update

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

class ApkDownloader(
    private val context: Context,
    private val verifier: ApkChecksumVerifier,
    private val ticketResolver: (suspend (UpdateMetadata) -> Result<String>)? = null,
    private val allowLoopbackHttpForTests: Boolean = false
) {
    companion object {
        const val MAX_APK_BYTES = 262_144_000L // 250 MB hard cap
    }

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

            // 1. Check if complete, SHA-256 verified file already exists
            if (destinationFile.exists() && destinationFile.length() > 0L) {
                if (metadata.sha256.isNotBlank() &&
                    verifier.calculateSha256(destinationFile).equals(metadata.sha256, ignoreCase = true)
                ) {
                    onProgress(1f, destinationFile.length(), destinationFile.length())
                    return@runCatching destinationFile
                } else {
                    destinationFile.delete()
                }
            }

            // 2. Clean up stale updates from other versions while keeping resumable partial .tmp for this version
            cleanUpOldUpdates(keepVersionCode = metadata.versionCode)

            val tempFile = File(updatesDir, "telegrive_v${metadata.versionCode}.apk.tmp")
            var existingBytes = if (tempFile.exists()) tempFile.length() else 0L
            if (metadata.apkSizeBytes > 0L && existingBytes > metadata.apkSizeBytes) {
                tempFile.delete()
                existingBytes = 0L
            }

            // 3. Resolve signed short-lived relay ticket URL or direct fallback URL
            val resolvedUrl = if (metadata.releaseId.isNotBlank() && ticketResolver != null) {
                ticketResolver.invoke(metadata).getOrThrow()
            } else {
                metadata.downloadUrl
            }
            if (resolvedUrl.isBlank()) {
                error("No download URL available for KilooDrive v${metadata.version}.")
            }

            // 4. Open HTTP/HTTPS connection with HTTP Range resume header and safe redirect following
            var currentUrl = resolvedUrl
            var connection: HttpURLConnection? = null
            var redirectCount = 0
            val maxRedirects = 6

            while (redirectCount < maxRedirects) {
                val url = URL(currentUrl)
                val scheme = url.protocol.lowercase()
                val isLoopbackAllowed = allowLoopbackHttpForTests &&
                    scheme == "http" &&
                    (url.host == "127.0.0.1" || url.host.equals("localhost", ignoreCase = true))
                if (scheme != "https" && !isLoopbackAllowed) {
                    error("Insecure download URL blocked: only HTTPS update downloads are allowed.")
                }
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 25_000
                    readTimeout = 45_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "KilooDrive-Android/${android.os.Build.VERSION.RELEASE}")
                    setRequestProperty("Accept", "application/octet-stream, application/vnd.android.package-archive")
                    if (existingBytes > 0L) {
                        setRequestProperty("Range", "bytes=$existingBytes-")
                    }
                    if (this is HttpsURLConnection) {
                        // Standard platform TLS trust
                    }
                }

                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: error("Redirect without Location header")
                    val resolvedRedirect = URL(url, location)
                    val redirectScheme = resolvedRedirect.protocol.lowercase()
                    if (redirectScheme != "https") {
                        connection.disconnect()
                        error("Insecure redirect blocked: only HTTPS redirects are allowed.")
                    }
                    currentUrl = resolvedRedirect.toString()
                    redirectCount++
                    connection.disconnect()
                    continue
                }

                if (code == 416) {
                    // Range invalid (e.g., partial file matches full size or file changed). Reset and restart from 0.
                    connection.disconnect()
                    tempFile.delete()
                    existingBytes = 0L
                    redirectCount++
                    continue
                }

                if (code !in 200..299) {
                    error("Failed to download APK (HTTP $code)")
                }
                break
            }

            val conn = connection ?: error("Unable to open download connection.")
            val isResuming = conn.responseCode == 206 && existingBytes > 0L
            if (!isResuming && existingBytes > 0L) {
                // Server ignored Range and returned full 200 OK -> restart cleanly
                tempFile.delete()
                existingBytes = 0L
            }

            val remainingLength = conn.contentLengthLong.takeIf { it > 0L } ?: 0L
            val totalExpectedBytes = when {
                metadata.apkSizeBytes > 0L -> metadata.apkSizeBytes
                isResuming && remainingLength > 0L -> existingBytes + remainingLength
                else -> remainingLength
            }

            if (totalExpectedBytes > MAX_APK_BYTES) {
                conn.disconnect()
                error("APK exceeds maximum supported size (250 MB).")
            }

            // 5. Check available device storage space
            val stat = StatFs(context.cacheDir.path)
            val availableSpace = stat.availableBytes
            val neededMore = (totalExpectedBytes - existingBytes).coerceAtLeast(0L)
            if (neededMore > 0L && availableSpace < neededMore + (50L * 1024L * 1024L)) {
                conn.disconnect()
                error("Insufficient device storage to download update.")
            }

            // 6. Stream download chunk-by-chunk directly to disk (append if HTTP 206)
            var downloadedBytes = existingBytes
            if (totalExpectedBytes > 0L && downloadedBytes > 0L) {
                onProgress(
                    (downloadedBytes.toFloat() / totalExpectedBytes.toFloat()).coerceIn(0f, 1f),
                    downloadedBytes,
                    totalExpectedBytes
                )
            }

            val inputStream: InputStream = conn.inputStream
            val outputStream = FileOutputStream(tempFile, isResuming)

            try {
                val buffer = ByteArray(32_768)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    if (!coroutineContext.isActive) {
                        // Keep tempFile on cancellation so HTTP Range can resume later!
                        error("Download paused.")
                    }
                    outputStream.write(buffer, 0, bytesRead)
                    downloadedBytes += bytesRead
                    if (downloadedBytes > MAX_APK_BYTES) {
                        tempFile.delete()
                        error("Downloaded APK exceeded 250 MB safety limit.")
                    }

                    val fraction = if (totalExpectedBytes > 0L) {
                        (downloadedBytes.toFloat() / totalExpectedBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    onProgress(fraction, downloadedBytes, totalExpectedBytes)
                }
                outputStream.flush()
            } finally {
                outputStream.close()
                inputStream.close()
                conn.disconnect()
            }

            if (destinationFile.exists()) {
                destinationFile.delete()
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
            val keepApk = keepVersionCode != null &&
                (file.name == "telegrive_v$keepVersionCode.apk" || file.name == "kiloodrive_v$keepVersionCode.apk")
            val keepTmp = keepVersionCode != null &&
                (file.name == "telegrive_v$keepVersionCode.apk.tmp" || file.name == "kiloodrive_v$keepVersionCode.apk.tmp")
            if (!keepApk && !keepTmp) {
                runCatching { file.delete() }
            }
        }
    }
}
