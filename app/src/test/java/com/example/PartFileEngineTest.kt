package com.example

import com.example.data.local.PartManifestDao
import com.example.data.local.PartManifestEntity
import com.example.data.local.PartRecordEntity
import com.example.data.parts.PartFileEngine
import com.example.data.parts.PartTransport
import com.example.data.parts.UploadedPartReceipt
import com.example.domain.model.RemoteMetadataEnvelope
import com.example.domain.model.TelegriveConstants
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Random

private class InMemoryPartManifestDao : PartManifestDao {
    private val manifests = MutableStateFlow<Map<String, PartManifestEntity>>(emptyMap())
    private val parts = MutableStateFlow<Map<Pair<String, Int>, PartRecordEntity>>(emptyMap())

    override suspend fun upsertManifest(manifest: PartManifestEntity) {
        manifests.value = manifests.value + (manifest.id to manifest)
    }

    override suspend fun getManifestById(manifestId: String): PartManifestEntity? = manifests.value[manifestId]

    override suspend fun getManifestByFileId(fileId: String): PartManifestEntity? =
        manifests.value.values.firstOrNull { it.fileId == fileId }

    override suspend fun findVerifiedBySha256(sha256: String): PartManifestEntity? =
        manifests.value.values.firstOrNull { it.wholeFileSha256 == sha256 && it.status == "VERIFIED" }

    override fun observeAllManifests(): Flow<List<PartManifestEntity>> =
        manifests.map { it.values.toList() }

    override suspend fun upsertPart(part: PartRecordEntity) {
        parts.value = parts.value + ((part.manifestId to part.partIndex) to part)
    }

    override suspend fun upsertParts(parts: List<PartRecordEntity>) {
        val next = this.parts.value.toMutableMap()
        parts.forEach { next[it.manifestId to it.partIndex] = it }
        this.parts.value = next
    }

    override suspend fun getPartsForManifest(manifestId: String): List<PartRecordEntity> =
        parts.value.values.filter { it.manifestId == manifestId }.sortedBy { it.partIndex }

    override suspend fun deletePartsForManifest(manifestId: String) {
        parts.value = parts.value.filterKeys { it.first != manifestId }
    }

    override suspend fun deleteManifest(manifestId: String) {
        manifests.value = manifests.value - manifestId
    }
}

private class FakePartTransport : PartTransport {
    val uploadedParts = mutableMapOf<Long, ByteArray>()
    val uploadedManifests = mutableMapOf<Long, String>()
    val uploadCalls = mutableListOf<Int>()
    val deletedIds = mutableListOf<Long>()
    var nextMsgId = 100L
    var failOnPartCall: Int? = null
    var corruptFirstDownloadOfPart: Int? = null
    private var corruptedOnce = false

    override suspend fun uploadPart(
        partFile: File,
        partFileName: String,
        manifestId: String,
        partIndex: Int
    ): Result<UploadedPartReceipt> {
        uploadCalls.add(partIndex)
        if (failOnPartCall == partIndex) {
            failOnPartCall = null
            return Result.failure(RuntimeException("Simulated network drop on part $partIndex"))
        }
        val msgId = nextMsgId++
        uploadedParts[msgId] = partFile.readBytes()
        return Result.success(UploadedPartReceipt(msgId, "rf_$msgId"))
    }

    override suspend fun uploadManifestJson(manifestFileName: String, manifestJson: String): Result<Long> {
        val msgId = nextMsgId++
        uploadedManifests[msgId] = manifestJson
        return Result.success(msgId)
    }

    override suspend fun downloadPart(part: PartRecordEntity, targetFile: File): Result<File> {
        val msgId = part.telegramMessageId ?: return Result.failure(IllegalStateException("Missing msgId"))
        val bytes = uploadedParts[msgId]?.copyOf() ?: return Result.failure(IllegalStateException("Missing data"))
        if (corruptFirstDownloadOfPart == part.partIndex && !corruptedOnce) {
            corruptedOnce = true
            bytes[0] = (bytes[0].toInt() xor 0xFF).toByte()
        }
        targetFile.parentFile?.mkdirs()
        targetFile.writeBytes(bytes)
        return Result.success(targetFile)
    }

    override suspend fun deleteMessages(messageIds: List<Long>): Result<Unit> {
        deletedIds.addAll(messageIds)
        messageIds.forEach {
            uploadedParts.remove(it)
            uploadedManifests.remove(it)
        }
        return Result.success(Unit)
    }
}

class PartFileEngineTest {

    @Test
    fun splitResumeRepairJoinAndDelete() = runBlocking {
        val tempRoot = Files.createTempDirectory("kd_parts_test").toFile()
        try {
            val source = File(tempRoot, "big_movie.mkv")
            val data = ByteArray(120 * 1024).also { Random(42L).nextBytes(it) }
            source.writeBytes(data)

            val dao = InMemoryPartManifestDao()
            val engine = PartFileEngine(dao, defaultPartSizeBytes = 32 * 1024L)
            val originalSha = engine.sha256OfFile(source)

            val manifest = engine.splitFileToParts(
                fileId = "file_big_1",
                originalName = "big_movie.mkv",
                mimeType = "video/x-matroska",
                sourceFile = source,
                workDir = File(tempRoot, "work"),
                partSizeBytes = 32 * 1024L
            ).getOrThrow()

            assertEquals(4, manifest.partCount)
            assertEquals(originalSha, manifest.wholeFileSha256)

            // Simulate upload failure on part 3, then resume — parts 1 and 2 must be skipped
            val transport = FakePartTransport().apply { failOnPartCall = 3 }
            val firstAttempt = engine.uploadPendingParts(manifest.id, transport)
            assertTrue(firstAttempt.isFailure)
            assertEquals(listOf(1, 2, 3), transport.uploadCalls)

            transport.uploadCalls.clear()
            val resumed = engine.uploadPendingParts(manifest.id, transport).getOrThrow()
            assertEquals("VERIFIED", resumed.status)
            assertEquals(listOf(3, 4), transport.uploadCalls)
            assertEquals(1, transport.uploadedManifests.size)

            // Low storage pre-check rejects before downloading
            val out = File(tempRoot, "joined/big_movie.mkv")
            val lowStorageRes = engine.downloadAndJoinParts(
                manifestId = manifest.id,
                workDir = File(tempRoot, "dl_low"),
                outputFile = out,
                availableStorageBytes = 50_000L,
                transport = transport
            )
            assertTrue(lowStorageRes.isFailure)
            assertFalse(out.exists())

            // Corrupt part 3 on first download — engine must repair only part 3 and match SHA-256
            transport.corruptFirstDownloadOfPart = 3
            val joined = engine.downloadAndJoinParts(
                manifestId = manifest.id,
                workDir = File(tempRoot, "dl_ok"),
                outputFile = out,
                availableStorageBytes = 500L * 1024L * 1024L,
                transport = transport
            ).getOrThrow()

            assertEquals(originalSha, joined.verifiedSha256)
            assertEquals(listOf(3), joined.repairedPartIndices)
            assertEquals(data.size, out.length().toInt())

            // Delete cleans manifest + all 4 part messages
            val deletedCount = engine.deleteManifestAndAllParts(manifest.id, transport).getOrThrow()
            assertEquals(5, deletedCount) // 1 manifest + 4 parts
            assertTrue(transport.uploadedParts.isEmpty())
            assertTrue(transport.uploadedManifests.isEmpty())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun encodeSafeMetadataCaptionStaysWithinTelegramLimit() {
        val json = Json { encodeDefaults = false; ignoreUnknownKeys = true }
        val veryLongName = "holiday_photo_from_yangon_bagan_inle_lake_".repeat(20) + ".jpg"
        val envelope = RemoteMetadataEnvelope(
            opId = "op_123456789012345678901234567890",
            entityType = "FILE",
            timestampMs = 1_766_600_000_000L,
            fileId = "file_very_long_caption_test",
            parentFolderId = "root",
            name = veryLongName,
            originalName = veryLongName,
            mimeType = "image/jpeg",
            sizeBytes = 4_000_000L,
            albumName = "My Super Long Album Name That Would Overflow Telegram Captions ".repeat(8),
            sha256Hash = "a".repeat(64)
        )
        val caption = TelegriveConstants.encodeSafeMetadataCaption(envelope, json)
        assertTrue("Caption length ${caption.length} exceeded 1020", caption.length <= 1020)
        assertTrue(caption.startsWith(TelegriveConstants.COMPACT_METADATA_PREFIX))
    }
}
