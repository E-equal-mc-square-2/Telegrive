package com.example.data.parts

import com.example.data.local.PartManifestDao
import com.example.data.local.PartManifestEntity
import com.example.data.local.PartRecordEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

@Serializable
data class PartManifestJson(
    val manifestId: String,
    val fileId: String,
    val originalName: String,
    val mimeType: String,
    val totalSizeBytes: Long,
    val wholeFileSha256: String,
    val partSizeBytes: Long,
    val partCount: Int,
    val parts: List<PartEntryJson>
)

@Serializable
data class PartEntryJson(
    val index: Int,
    val name: String,
    val sizeBytes: Long,
    val sha256: String,
    val telegramMessageId: Long? = null
)

data class UploadedPartReceipt(
    val telegramMessageId: Long,
    val telegramRemoteFileId: String
)

interface PartTransport {
    suspend fun uploadPart(partFile: File, partFileName: String, manifestId: String, partIndex: Int): Result<UploadedPartReceipt>
    suspend fun uploadManifestJson(manifestFileName: String, manifestJson: String): Result<Long>
    suspend fun downloadPart(part: PartRecordEntity, targetFile: File): Result<File>
    suspend fun deleteMessages(messageIds: List<Long>): Result<Unit>
}

data class PartJoinResult(
    val outputFile: File,
    val verifiedSha256: String,
    val repairedPartIndices: List<Int>
)

/**
 * Streaming .part big-file engine for KilooDrive.
 *
 * Honest capability note:
 * - No single-file size limit in KilooDrive — files larger than Telegram's safe part size
 *   (default 1.9 GB standard) are split on disk into .part001, .part002, ... without loading
 *   the file into RAM.
 * - Speed and storage still depend on your internet, phone storage, and Telegram rules.
 * - Video playback of multi-part files uses download-then-play honestly when TDLib range
 *   streaming across split parts is unavailable.
 */
class PartFileEngine(
    private val partManifestDao: PartManifestDao,
    private val defaultPartSizeBytes: Long = SAFE_STANDARD_PART_BYTES
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun needsSplitting(fileSizeBytes: Long, customPartSizeBytes: Long = defaultPartSizeBytes): Boolean {
        return fileSizeBytes > customPartSizeBytes
    }

    /**
     * Streams a large source file into chunked .partNNN files on disk, computes per-part
     * and whole-file SHA-256 digests, and stores the manifest in Room.
     */
    suspend fun splitFileToParts(
        fileId: String,
        originalName: String,
        mimeType: String,
        sourceFile: File,
        workDir: File,
        partSizeBytes: Long = defaultPartSizeBytes
    ): Result<PartManifestEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceFile.exists() && sourceFile.isFile) { "Source file does not exist." }
            require(partSizeBytes > 0L) { "Part size must be positive." }
            val totalSize = sourceFile.length()
            require(totalSize > 0L) { "Cannot split an empty file." }

            val manifestId = "pm_${UUID.randomUUID()}"
            val chunkDir = File(workDir, manifestId).apply { mkdirs() }
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            val wholeDigest = MessageDigest.getInstance("SHA-256")
            val partRecords = mutableListOf<PartRecordEntity>()

            BufferedInputStream(FileInputStream(sourceFile), STREAM_BUFFER_BYTES).use { input ->
                var partIndex = 1
                var remainingInFile = totalSize
                while (remainingInFile > 0L) {
                    val partFileName = String.format(Locale.US, "%s.part%03d", originalName, partIndex)
                    val outFile = File(chunkDir, String.format(Locale.US, "part_%03d.bin", partIndex))
                    val partDigest = MessageDigest.getInstance("SHA-256")
                    var writtenThisPart = 0L

                    BufferedOutputStream(FileOutputStream(outFile), STREAM_BUFFER_BYTES).use { output ->
                        while (writtenThisPart < partSizeBytes && remainingInFile > 0L) {
                            val toRead = minOf(
                                buffer.size.toLong(),
                                partSizeBytes - writtenThisPart,
                                remainingInFile
                            ).toInt()
                            val read = input.read(buffer, 0, toRead)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            partDigest.update(buffer, 0, read)
                            wholeDigest.update(buffer, 0, read)
                            writtenThisPart += read
                            remainingInFile -= read
                        }
                    }

                    partRecords.add(
                        PartRecordEntity(
                            manifestId = manifestId,
                            partIndex = partIndex,
                            partFileName = partFileName,
                            sizeBytes = writtenThisPart,
                            sha256 = partDigest.digest().toHex(),
                            localTempPath = outFile.absolutePath,
                            status = "PENDING"
                        )
                    )
                    partIndex++
                }
            }

            val manifest = PartManifestEntity(
                id = manifestId,
                fileId = fileId,
                originalName = originalName,
                mimeType = mimeType,
                totalSizeBytes = totalSize,
                wholeFileSha256 = wholeDigest.digest().toHex(),
                partSizeBytes = partSizeBytes,
                partCount = partRecords.size,
                status = "PENDING"
            )
            partManifestDao.upsertManifest(manifest)
            partManifestDao.upsertParts(partRecords)
            manifest
        }
    }

    /**
     * Uploads only missing/failed parts (true resume after kill/network drop), then uploads
     * the JSON manifest record so the file can be restored across devices.
     */
    suspend fun uploadPendingParts(
        manifestId: String,
        transport: PartTransport,
        onProgress: ((completedParts: Int, totalParts: Int) -> Unit)? = null
    ): Result<PartManifestEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val manifest = partManifestDao.getManifestById(manifestId)
                ?: error("Part manifest not found: $manifestId")
            val parts = partManifestDao.getPartsForManifest(manifestId)
            require(parts.isNotEmpty()) { "Manifest has no part records." }

            partManifestDao.upsertManifest(manifest.copy(status = "UPLOADING", updatedAtMs = System.currentTimeMillis()))

            var doneCount = parts.count { it.status == "UPLOADED" && it.telegramMessageId != null }
            onProgress?.invoke(doneCount, parts.size)

            for (part in parts) {
                if (part.status == "UPLOADED" && part.telegramMessageId != null) {
                    continue // Resume skips already uploaded parts
                }
                val partFile = part.localTempPath?.let(::File)
                    ?: error("Missing local temp file for part ${part.partIndex}")
                require(partFile.exists()) { "Local temp part missing: ${part.partFileName}" }

                // Verify local part integrity before upload
                val actualHash = sha256OfFile(partFile)
                if (actualHash != part.sha256) {
                    partManifestDao.upsertPart(part.copy(status = "CORRUPTED", lastError = "Local part checksum mismatch"))
                    error("Part ${part.partIndex} is corrupted locally; aborting upload.")
                }

                val receipt = transport.uploadPart(partFile, part.partFileName, manifestId, part.partIndex)
                    .getOrElse { err ->
                        partManifestDao.upsertPart(
                            part.copy(
                                status = "FAILED",
                                retryCount = part.retryCount + 1,
                                lastError = err.localizedMessage ?: "Part upload failed"
                            )
                        )
                        partManifestDao.upsertManifest(manifest.copy(status = "FAILED", updatedAtMs = System.currentTimeMillis()))
                        throw err
                    }

                partManifestDao.upsertPart(
                    part.copy(
                        telegramMessageId = receipt.telegramMessageId,
                        telegramRemoteFileId = receipt.telegramRemoteFileId,
                        status = "UPLOADED",
                        lastError = null
                    )
                )
                doneCount++
                onProgress?.invoke(doneCount, parts.size)
            }

            val updatedParts = partManifestDao.getPartsForManifest(manifestId)
            val manifestJson = buildManifestJson(manifest, updatedParts)
            val manifestMsgId = transport.uploadManifestJson("${manifest.originalName}.kdmanifest.json", manifestJson)
                .getOrThrow()

            val verified = manifest.copy(
                manifestTelegramMessageId = manifestMsgId,
                status = "VERIFIED",
                updatedAtMs = System.currentTimeMillis()
            )
            partManifestDao.upsertManifest(verified)
            verified
        }
    }

    /**
     * Downloads missing/corrupted parts, verifies every part SHA-256 (auto-re-downloading only
     * corrupted parts once), joins streaming to destinationFile, and verifies whole-file SHA-256.
     */
    suspend fun downloadAndJoinParts(
        manifestId: String,
        workDir: File,
        outputFile: File,
        availableStorageBytes: Long,
        transport: PartTransport,
        onProgress: ((completedParts: Int, totalParts: Int) -> Unit)? = null
    ): Result<PartJoinResult> = withContext(Dispatchers.IO) {
        runCatching {
            val manifest = partManifestDao.getManifestById(manifestId)
                ?: error("Part manifest not found.")
            // Honest low-storage check before download
            val requiredBytes = manifest.totalSizeBytes + (10L * 1024L * 1024L)
            if (availableStorageBytes in 1L until requiredBytes) {
                error("Not enough phone storage to download & join ${manifest.originalName}.")
            }

            val parts = partManifestDao.getPartsForManifest(manifestId).sortedBy { it.partIndex }
            require(parts.isNotEmpty()) { "No parts listed in manifest." }

            val dlDir = File(workDir, "${manifestId}_dl").apply { mkdirs() }
            val repaired = mutableListOf<Int>()
            val resolvedPartFiles = mutableListOf<File>()

            parts.forEachIndexed { idx, part ->
                val targetFile = File(dlDir, String.format(Locale.US, "dl_part_%03d.bin", part.partIndex))
                var valid = targetFile.exists() && sha256OfFile(targetFile) == part.sha256

                if (!valid) {
                    val downloaded = transport.downloadPart(part, targetFile).getOrThrow()
                    valid = sha256OfFile(downloaded) == part.sha256
                    if (!valid) {
                        // Corruption detected: mark and re-download ONLY this part once
                        downloaded.delete()
                        partManifestDao.upsertPart(part.copy(status = "CORRUPTED", lastError = "Checksum mismatch on download"))
                        val retried = transport.downloadPart(part, targetFile).getOrThrow()
                        if (sha256OfFile(retried) != part.sha256) {
                            retried.delete()
                            error("Part ${part.partIndex} failed SHA-256 verification after repair retry.")
                        }
                        repaired.add(part.partIndex)
                    }
                    partManifestDao.upsertPart(part.copy(status = "DOWNLOADED", localTempPath = targetFile.absolutePath, lastError = null))
                }
                resolvedPartFiles.add(targetFile)
                onProgress?.invoke(idx + 1, parts.size)
            }

            outputFile.parentFile?.mkdirs()
            val wholeDigest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            BufferedOutputStream(FileOutputStream(outputFile), STREAM_BUFFER_BYTES).use { out ->
                for (partFile in resolvedPartFiles) {
                    BufferedInputStream(FileInputStream(partFile), STREAM_BUFFER_BYTES).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            wholeDigest.update(buffer, 0, read)
                        }
                    }
                }
            }

            val joinedSha = wholeDigest.digest().toHex()
            if (joinedSha != manifest.wholeFileSha256) {
                outputFile.delete()
                error("Joined file checksum mismatch — corrupted download blocked.")
            }

            PartJoinResult(
                outputFile = outputFile,
                verifiedSha256 = joinedSha,
                repairedPartIndices = repaired
            )
        }
    }

    /**
     * Deletes the manifest and ALL associated Telegram part messages cleanly.
     */
    suspend fun deleteManifestAndAllParts(
        manifestId: String,
        transport: PartTransport
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val manifest = partManifestDao.getManifestById(manifestId) ?: return@runCatching 0
            val parts = partManifestDao.getPartsForManifest(manifestId)
            val msgIds = buildList {
                manifest.manifestTelegramMessageId?.takeIf { it > 0L }?.let(::add)
                parts.forEach { p -> p.telegramMessageId?.takeIf { it > 0L }?.let(::add) }
            }
            if (msgIds.isNotEmpty()) {
                transport.deleteMessages(msgIds).getOrThrow()
            }
            parts.forEach { p -> p.localTempPath?.let { runCatching { File(it).delete() } } }
            partManifestDao.deletePartsForManifest(manifestId)
            partManifestDao.deleteManifest(manifestId)
            msgIds.size
        }
    }

    fun buildManifestJson(manifest: PartManifestEntity, parts: List<PartRecordEntity>): String {
        val dto = PartManifestJson(
            manifestId = manifest.id,
            fileId = manifest.fileId,
            originalName = manifest.originalName,
            mimeType = manifest.mimeType,
            totalSizeBytes = manifest.totalSizeBytes,
            wholeFileSha256 = manifest.wholeFileSha256,
            partSizeBytes = manifest.partSizeBytes,
            partCount = parts.size,
            parts = parts.sortedBy { it.partIndex }.map {
                PartEntryJson(
                    index = it.partIndex,
                    name = it.partFileName,
                    sizeBytes = it.sizeBytes,
                    sha256 = it.sha256,
                    telegramMessageId = it.telegramMessageId
                )
            }
        )
        return json.encodeToString(dto)
    }

    suspend fun findReusableManifestBySha256(sha256: String): PartManifestEntity? {
        if (sha256.isBlank()) return null
        return partManifestDao.findVerifiedBySha256(sha256)
    }

    fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(STREAM_BUFFER_BYTES)
        BufferedInputStream(FileInputStream(file), STREAM_BUFFER_BYTES).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        const val SAFE_STANDARD_PART_BYTES = 1_900_000_000L // 1.9 GB safe under 2 GB Telegram limit
        const val STREAM_BUFFER_BYTES = 64 * 1024
        const val HONEST_PART_VIDEO_NOTE =
            "Large multi-part video: downloads parts with checksum verification before playback (true range streaming across split TDLib parts is not guaranteed)."
    }
}
