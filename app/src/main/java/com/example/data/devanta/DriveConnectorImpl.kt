package com.example.data.devanta

import com.example.security.SecureVaultStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Callback bridge supplied by the app layer so DriveConnectorImpl remains unit-testable
 * without Android Context or Room dependencies.
 */
interface DriveConnectorBackend {
    suspend fun searchFiles(query: String, limit: Int = 20): List<Pair<String, String>>
    suspend fun listRecentFiles(limit: Int = 15): List<Pair<String, String>>
    suspend fun getFileInfo(fileIdOrName: String): String?
    suspend fun getStorageStatsSummary(): String
    suspend fun findDuplicates(): List<String>
    suspend fun organizeSuggestions(): List<String>
    suspend fun renameFile(fileId: String, newName: String): Result<String>
    suspend fun moveFile(fileId: String, targetFolderId: String): Result<String>
    suspend fun createShareLink(fileId: String): Result<String>
    suspend fun revokeShareLink(linkId: String): Result<String>
    suspend fun retryFailedTransfers(): Result<String>
    suspend fun startBackupNow(): Result<String>
    suspend fun resolveFileNames(fileIds: List<String>): List<String>
    suspend fun moveToTrash(fileIds: List<String>): Result<String>
}

interface ActionLogStore {
    fun loadJson(): String?
    fun saveJson(json: String)
}

class VaultActionLogStore(private val vault: SecureVaultStorage) : ActionLogStore {
    override fun loadJson(): String? = vault.loadDeVantaActionLogJson()
    override fun saveJson(json: String) = vault.saveDeVantaActionLogJson(json)
}

/**
 * Enforces permission scopes (OFF, READ_ONLY default, READ_WRITE, FULL_WITH_CONFIRM),
 * requires explicit confirmation for destructive actions even in FULL_WITH_CONFIRM,
 * redacts secret strings from persisted action logs, and keeps a capped history of 100 entries.
 */
class DriveConnectorImpl(
    private val backend: DriveConnectorBackend,
    private val logStore: ActionLogStore,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : DriveConnector {

    private val maxLogEntries = 100

    private val _actionLog = MutableStateFlow(loadPersistedLog())
    val actionLog: StateFlow<List<AiActionLogEntry>> = _actionLog.asStateFlow()

    override fun listTools(): List<DriveToolDefinition> = ALL_TOOLS

    override suspend fun executeTool(
        toolName: String,
        args: Map<String, String>,
        scope: AiPermissionScope,
        confirmedDestructive: Boolean
    ): DriveToolResult {
        val definition = ALL_TOOLS.firstOrNull { it.name == toolName }
            ?: return recordAndReturn(
                toolName,
                args,
                "BLOCKED",
                DriveToolResult(false, "Unknown tool '$toolName'.")
            )

        if (scope == AiPermissionScope.OFF) {
            return recordAndReturn(
                toolName,
                args,
                "BLOCKED",
                DriveToolResult(false, "AI connector is turned Off. Enable Read only or higher to run '$toolName'.")
            )
        }

        val required = AiPermissionScope.fromWire(definition.requiredScope)
        if (!scopeAllows(scope, required)) {
            return recordAndReturn(
                toolName,
                args,
                "BLOCKED",
                DriveToolResult(
                    ok = false,
                    summary = "Permission '${scope.label}' blocks '$toolName' (requires '${required.label}')."
                )
            )
        }

        // Destructive actions ALWAYS require explicit confirmation, even in FULL_WITH_CONFIRM.
        if (definition.isDestructive && !confirmedDestructive) {
            val fileIds = extractIds(args)
            val resolvedNames = if (fileIds.isEmpty()) emptyList() else backend.resolveFileNames(fileIds)
            val pending = PendingDestructiveAction(
                id = "ai_act_${UUID.randomUUID().toString().take(8)}",
                toolName = toolName,
                args = args,
                title = "Confirm Move to Trash",
                affectedFileNames = resolvedNames.ifEmpty { fileIds },
                summary = if (resolvedNames.isEmpty()) {
                    "No matching files found for deletion."
                } else {
                    "De Vanta AI requests moving ${resolvedNames.size} file(s) to Trash."
                }
            )
            return recordAndReturn(
                toolName,
                args,
                "CONFIRM_REQUIRED",
                DriveToolResult(
                    ok = false,
                    summary = "Confirmation required before executing '$toolName'.",
                    needsConfirmation = true,
                    pendingAction = pending
                )
            )
        }

        return try {
            val result = dispatch(toolName, args)
            val outcome = if (definition.isDestructive && confirmedDestructive) {
                "CONFIRMED"
            } else if (result.ok) {
                "ALLOWED"
            } else {
                "ERROR"
            }
            recordAndReturn(toolName, args, outcome, result)
        } catch (e: Exception) {
            recordAndReturn(
                toolName,
                args,
                "ERROR",
                DriveToolResult(false, "Tool '$toolName' failed: ${AiSecretRedactor.redact(e.localizedMessage ?: "error")}")
            )
        }
    }

    fun recordUserCancellation(toolName: String, args: Map<String, String>) {
        appendLog(
            AiActionLogEntry(
                id = UUID.randomUUID().toString().take(10),
                timestampMs = System.currentTimeMillis(),
                toolName = toolName,
                argumentsSummary = summarizeArgs(args),
                outcome = "CANCELLED",
                message = "User cancelled destructive action."
            )
        )
    }

    fun clearActionLog() {
        _actionLog.value = emptyList()
        logStore.saveJson("[]")
    }

    private suspend fun dispatch(toolName: String, args: Map<String, String>): DriveToolResult {
        return when (toolName) {
            "search_files" -> {
                val query = args["query"].orEmpty().trim()
                val hits = backend.searchFiles(query)
                if (hits.isEmpty()) {
                    DriveToolResult(true, "No files matched \"$query\".")
                } else {
                    DriveToolResult(true, "Found ${hits.size} file(s): " + hits.joinToString(", ") { it.second })
                }
            }
            "list_recent" -> {
                val limit = args["limit"]?.toIntOrNull()?.coerceIn(1, 30) ?: 10
                val recent = backend.listRecentFiles(limit)
                if (recent.isEmpty()) {
                    DriveToolResult(true, "No recent files yet.")
                } else {
                    DriveToolResult(true, "Recent files (${recent.size}): " + recent.joinToString(", ") { it.second })
                }
            }
            "file_info" -> {
                val target = args["fileId"] ?: args["name"].orEmpty()
                val info = backend.getFileInfo(target)
                if (info == null) DriveToolResult(false, "File not found.") else DriveToolResult(true, info)
            }
            "storage_stats" -> DriveToolResult(true, backend.getStorageStatsSummary())
            "find_duplicates" -> {
                val dupes = backend.findDuplicates()
                if (dupes.isEmpty()) {
                    DriveToolResult(true, "No duplicate files detected.")
                } else {
                    DriveToolResult(true, "Possible duplicates (${dupes.size}): " + dupes.joinToString("; "))
                }
            }
            "organize_suggest" -> {
                val tips = backend.organizeSuggestions()
                DriveToolResult(true, tips.joinToString("\n").ifBlank { "Your folders already look tidy." })
            }
            "rename_file" -> {
                val id = args["fileId"].orEmpty()
                val newName = args["newName"].orEmpty().trim()
                if (id.isBlank() || newName.isBlank()) {
                    DriveToolResult(false, "fileId and newName are required.")
                } else {
                    backend.renameFile(id, newName).fold(
                        onSuccess = { DriveToolResult(true, it) },
                        onFailure = { DriveToolResult(false, it.localizedMessage ?: "Rename failed.") }
                    )
                }
            }
            "move_file" -> {
                val id = args["fileId"].orEmpty()
                val folderId = args["folderId"].orEmpty()
                if (id.isBlank() || folderId.isBlank()) {
                    DriveToolResult(false, "fileId and folderId are required.")
                } else {
                    backend.moveFile(id, folderId).fold(
                        onSuccess = { DriveToolResult(true, it) },
                        onFailure = { DriveToolResult(false, it.localizedMessage ?: "Move failed.") }
                    )
                }
            }
            "create_share_link" -> {
                val id = args["fileId"].orEmpty()
                if (id.isBlank()) {
                    DriveToolResult(false, "fileId is required.")
                } else {
                    backend.createShareLink(id).fold(
                        onSuccess = { DriveToolResult(true, it) },
                        onFailure = { DriveToolResult(false, it.localizedMessage ?: "Could not create share link.") }
                    )
                }
            }
            "revoke_share_link" -> {
                val linkId = args["linkId"].orEmpty()
                if (linkId.isBlank()) {
                    DriveToolResult(false, "linkId is required.")
                } else {
                    backend.revokeShareLink(linkId).fold(
                        onSuccess = { DriveToolResult(true, it) },
                        onFailure = { DriveToolResult(false, it.localizedMessage ?: "Could not revoke share link.") }
                    )
                }
            }
            "retry_transfers" -> backend.retryFailedTransfers().fold(
                onSuccess = { DriveToolResult(true, it) },
                onFailure = { DriveToolResult(false, it.localizedMessage ?: "Retry failed.") }
            )
            "backup_now" -> backend.startBackupNow().fold(
                onSuccess = { DriveToolResult(true, it) },
                onFailure = { DriveToolResult(false, it.localizedMessage ?: "Could not start backup.") }
            )
            "delete_to_trash" -> {
                val ids = extractIds(args)
                if (ids.isEmpty()) {
                    DriveToolResult(false, "No file IDs provided.")
                } else {
                    backend.moveToTrash(ids).fold(
                        onSuccess = { DriveToolResult(true, it) },
                        onFailure = { DriveToolResult(false, it.localizedMessage ?: "Trash move failed.") }
                    )
                }
            }
            else -> DriveToolResult(false, "Unsupported tool '$toolName'.")
        }
    }

    private fun scopeAllows(actual: AiPermissionScope, required: AiPermissionScope): Boolean {
        val rank = when (actual) {
            AiPermissionScope.OFF -> 0
            AiPermissionScope.READ_ONLY -> 1
            AiPermissionScope.READ_WRITE -> 2
            AiPermissionScope.FULL_WITH_CONFIRM -> 3
        }
        val reqRank = when (required) {
            AiPermissionScope.OFF -> 0
            AiPermissionScope.READ_ONLY -> 1
            AiPermissionScope.READ_WRITE -> 2
            AiPermissionScope.FULL_WITH_CONFIRM -> 3
        }
        return rank >= reqRank
    }

    private fun extractIds(args: Map<String, String>): List<String> {
        val raw = args["fileIds"] ?: args["fileId"].orEmpty()
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun summarizeArgs(args: Map<String, String>): String {
        if (args.isEmpty()) return "none"
        return AiSecretRedactor.redact(
            args.entries.joinToString(", ") { (k, v) ->
                if (k.contains("key", true) || k.contains("token", true) || k.contains("secret", true) || k.contains("password", true)) {
                    "$k=[REDACTED]"
                } else {
                    "$k=$v"
                }
            }
        )
    }

    private fun recordAndReturn(
        toolName: String,
        args: Map<String, String>,
        outcome: String,
        result: DriveToolResult
    ): DriveToolResult {
        appendLog(
            AiActionLogEntry(
                id = UUID.randomUUID().toString().take(10),
                timestampMs = System.currentTimeMillis(),
                toolName = toolName,
                argumentsSummary = summarizeArgs(args),
                outcome = outcome,
                message = AiSecretRedactor.redact(result.summary)
            )
        )
        return result
    }

    private fun appendLog(entry: AiActionLogEntry) {
        val updated = (listOf(entry) + _actionLog.value).take(maxLogEntries)
        _actionLog.value = updated
        runCatching { logStore.saveJson(json.encodeToString(updated)) }
    }

    private fun loadPersistedLog(): List<AiActionLogEntry> {
        val raw = logStore.loadJson().orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<AiActionLogEntry>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        val ALL_TOOLS: List<DriveToolDefinition> = listOf(
            DriveToolDefinition("search_files", "Search files by name", "READ_ONLY", parameters = listOf("query")),
            DriveToolDefinition("list_recent", "List recently uploaded files", "READ_ONLY", parameters = listOf("limit")),
            DriveToolDefinition("file_info", "Inspect size, date, and checksum info", "READ_ONLY", parameters = listOf("fileId")),
            DriveToolDefinition("storage_stats", "Summarize channel file counts and categories", "READ_ONLY"),
            DriveToolDefinition("find_duplicates", "Find duplicate filenames or checksums", "READ_ONLY"),
            DriveToolDefinition("organize_suggest", "Suggest clean folder organization", "READ_ONLY"),
            DriveToolDefinition("rename_file", "Rename a file", "READ_WRITE", parameters = listOf("fileId", "newName")),
            DriveToolDefinition("move_file", "Move a file to another folder", "READ_WRITE", parameters = listOf("fileId", "folderId")),
            DriveToolDefinition("create_share_link", "Create a share link for a public file", "READ_WRITE", parameters = listOf("fileId")),
            DriveToolDefinition("revoke_share_link", "Revoke an existing share link", "READ_WRITE", parameters = listOf("linkId")),
            DriveToolDefinition("retry_transfers", "Retry failed uploads/downloads", "READ_WRITE"),
            DriveToolDefinition("backup_now", "Start an incremental photo/video backup", "READ_WRITE"),
            DriveToolDefinition("delete_to_trash", "Move selected files to Trash (always asks first)", "FULL_WITH_CONFIRM", isDestructive = true, parameters = listOf("fileIds"))
        )
    }
}
