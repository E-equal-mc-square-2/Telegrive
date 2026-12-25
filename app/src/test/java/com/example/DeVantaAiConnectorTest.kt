package com.example

import com.example.data.devanta.ActionLogStore
import com.example.data.devanta.AiPermissionScope
import com.example.data.devanta.AiSecretRedactor
import com.example.data.devanta.DeVantaDefaults
import com.example.data.devanta.DriveConnectorBackend
import com.example.data.devanta.DriveConnectorImpl
import com.example.data.devanta.EmotionTagParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryActionLogStore : ActionLogStore {
    var stored: String? = null
    override fun loadJson(): String? = stored
    override fun saveJson(json: String) {
        stored = json
    }
}

private class FakeDriveBackend : DriveConnectorBackend {
    var trashCalls = 0
    var renameCalls = 0

    override suspend fun searchFiles(query: String, limit: Int) = listOf("f1" to "photo.jpg")
    override suspend fun listRecentFiles(limit: Int) = listOf("f1" to "photo.jpg")
    override suspend fun getFileInfo(fileIdOrName: String) = "photo.jpg • 1234 bytes"
    override suspend fun getStorageStatsSummary() = "1 file in your private channel"
    override suspend fun findDuplicates() = listOf("dup.jpg (2 copies)")
    override suspend fun organizeSuggestions() = listOf("Looks tidy")
    override suspend fun renameFile(fileId: String, newName: String): Result<String> {
        renameCalls++
        return Result.success("Renamed to $newName")
    }
    override suspend fun moveFile(fileId: String, targetFolderId: String) = Result.success("Moved")
    override suspend fun createShareLink(fileId: String) = Result.success("https://share.example/abc")
    override suspend fun revokeShareLink(linkId: String) = Result.success("Revoked")
    override suspend fun retryFailedTransfers() = Result.success("Retried")
    override suspend fun startBackupNow() = Result.success("Backup started")
    override suspend fun resolveFileNames(fileIds: List<String>) = fileIds.map { "secret_doc_$it.pdf" }
    override suspend fun moveToTrash(fileIds: List<String>): Result<String> {
        trashCalls++
        return Result.success("Trashed ${fileIds.size}")
    }
}

class DeVantaAiConnectorTest {

    @Test
    fun emotionTagParserStripsMoodTagsCleanly() {
        val (text1, mood1) = EmotionTagParser.parse("[happy] Hello! Your backup finished.")
        assertEquals("Hello! Your backup finished.", text1)
        assertEquals("happy", mood1)

        val (text2, mood2) = EmotionTagParser.parse("Everything looks fine.")
        assertEquals("Everything looks fine.", text2)
        assertNull(mood2)

        val (text3, mood3) = EmotionTagParser.parse("Checking files [focused] right now.")
        assertEquals("Checking files right now.", text3)
        assertEquals("focused", mood3)
    }

    @Test
    fun fallbackModelsIncludeExpectedDefaults() {
        val ids = DeVantaDefaults.fallbackModels.map { it.id }
        assertTrue(ids.contains("charlotte-ai"))
        assertTrue(ids.contains("kilometres-ai"))
        assertTrue(ids.contains("charlotte-ai-fast"))
        assertTrue(ids.contains("kilometres-ai-vision"))
    }

    @Test
    fun permissionScopesEnforcedAndDestructiveAlwaysConfirms() = runBlocking {
        val backend = FakeDriveBackend()
        val store = InMemoryActionLogStore()
        val connector = DriveConnectorImpl(backend, store)

        // OFF blocks even read-only
        val offRes = connector.executeTool("search_files", mapOf("query" to "photo"), AiPermissionScope.OFF)
        assertFalse(offRes.ok)

        // READ_ONLY allows search/stats/info, blocks rename & delete
        assertTrue(connector.executeTool("storage_stats", emptyMap(), AiPermissionScope.READ_ONLY).ok)
        assertFalse(connector.executeTool("rename_file", mapOf("fileId" to "f1", "newName" to "x.jpg"), AiPermissionScope.READ_ONLY).ok)
        assertEquals(0, backend.renameCalls)
        assertFalse(connector.executeTool("delete_to_trash", mapOf("fileIds" to "f1"), AiPermissionScope.READ_ONLY).ok)

        // READ_WRITE allows rename, still blocks delete
        assertTrue(connector.executeTool("rename_file", mapOf("fileId" to "f1", "newName" to "x.jpg"), AiPermissionScope.READ_WRITE).ok)
        assertEquals(1, backend.renameCalls)
        assertFalse(connector.executeTool("delete_to_trash", mapOf("fileIds" to "f1"), AiPermissionScope.READ_WRITE).ok)

        // FULL_WITH_CONFIRM STILL requires explicit confirmation before destructive action runs
        val needConfirm = connector.executeTool("delete_to_trash", mapOf("fileIds" to "f1,f2"), AiPermissionScope.FULL_WITH_CONFIRM)
        assertFalse(needConfirm.ok)
        assertTrue(needConfirm.needsConfirmation)
        assertEquals(listOf("secret_doc_f1.pdf", "secret_doc_f2.pdf"), needConfirm.pendingAction?.affectedFileNames)
        assertEquals(0, backend.trashCalls)

        // Confirmed destructive executes
        val confirmed = connector.executeTool(
            "delete_to_trash",
            mapOf("fileIds" to "f1,f2"),
            AiPermissionScope.FULL_WITH_CONFIRM,
            confirmedDestructive = true
        )
        assertTrue(confirmed.ok)
        assertEquals(1, backend.trashCalls)
    }

    @Test
    fun secretRedactorScrubsBearerTokensAndApiKeys() {
        val raw = "Failed with Authorization: Bearer superSecretToken12345 and key sk_live_abcdef123456"
        val redacted = AiSecretRedactor.redact(raw)
        assertFalse(redacted.contains("superSecretToken12345"))
        assertFalse(redacted.contains("abcdef123456"))
        assertTrue(redacted.contains("[REDACTED]"))
    }
}
