package com.example.data.devanta

import kotlinx.serialization.Serializable

/**
 * Permission scope for the user-controlled De Vanta AI connector.
 * Note: This is completely separate from the hidden, owner-only Charlotte Direct panel.
 */
enum class AiPermissionScope(val wireValue: String, val label: String, val summary: String) {
    OFF("OFF", "Off", "AI cannot read or change any files."),
    READ_ONLY(
        "READ_ONLY",
        "Read only",
        "Default. Search, inspect, find duplicates, and view stats."
    ),
    READ_WRITE(
        "READ_WRITE",
        "Read & Write",
        "Also rename, move, share/revoke links, retry transfers, and start backups."
    ),
    FULL_WITH_CONFIRM(
        "FULL_WITH_CONFIRM",
        "Full (confirm delete)",
        "Same as Read & Write plus trash requests — destructive actions always ask first."
    );

    companion object {
        fun fromWire(raw: String?): AiPermissionScope =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: READ_ONLY
    }
}

@Serializable
data class AiModelInfo(
    val id: String,
    val displayName: String,
    val description: String = "",
    val supportsVision: Boolean = false
)

object DeVantaDefaults {
    const val BASE_URL = "https://kiloo-ai.kilometresscp.workers.dev/v1"
    const val DEFAULT_MODEL_ID = "charlotte-ai"

    val fallbackModels: List<AiModelInfo> = listOf(
        AiModelInfo(
            id = "charlotte-ai",
            displayName = "Charlotte AI",
            description = "Balanced assistant for English & Burmese"
        ),
        AiModelInfo(
            id = "kilometres-ai",
            displayName = "Kilometres AI",
            description = "General reasoning & file organization"
        ),
        AiModelInfo(
            id = "charlotte-ai-fast",
            displayName = "Charlotte AI Fast",
            description = "Quick responses for short commands"
        ),
        AiModelInfo(
            id = "kilometres-ai-vision",
            displayName = "Kilometres AI Vision",
            description = "Visual descriptions when supported by server",
            supportsVision = true
        )
    )
}

@Serializable
data class AiChatMessage(
    val id: String,
    val role: String, // "user" | "assistant" | "system"
    val content: String,
    val emotionTag: String? = null,
    val modelId: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
    val isError: Boolean = false
)

@Serializable
data class AiActionLogEntry(
    val id: String,
    val timestampMs: Long,
    val toolName: String,
    val argumentsSummary: String,
    val outcome: String, // "ALLOWED", "BLOCKED", "CONFIRM_REQUIRED", "CONFIRMED", "CANCELLED", "ERROR"
    val message: String
)

/**
 * MCP-ready tool definition shape so the same contract can serve in-app tool calling
 * or a future MCP bridge without refactoring drive actions.
 */
@Serializable
data class DriveToolDefinition(
    val name: String,
    val description: String,
    val requiredScope: String,
    val isDestructive: Boolean = false,
    val parameters: List<String> = emptyList()
)

data class PendingDestructiveAction(
    val id: String,
    val toolName: String,
    val args: Map<String, String>,
    val title: String,
    val affectedFileNames: List<String>,
    val summary: String
)

data class DriveToolResult(
    val ok: Boolean,
    val summary: String,
    val needsConfirmation: Boolean = false,
    val pendingAction: PendingDestructiveAction? = null
)

interface DriveConnector {
    fun listTools(): List<DriveToolDefinition>
    suspend fun executeTool(
        toolName: String,
        args: Map<String, String>,
        scope: AiPermissionScope,
        confirmedDestructive: Boolean = false
    ): DriveToolResult
}

/**
 * Parses leading/inline bracketed emotion tags like [happy], [calm], [excited]
 * out of assistant output so UI can render a subtle optional mood chip.
 */
object EmotionTagParser {
    private val TAG_REGEX = Regex("""^\s*\[([a-zA-Z][a-zA-Z0-9 _-]{1,20})]\s*""")
    private val INLINE_KNOWN_TAGS = Regex(
        """\[(happy|calm|warm|curious|helpful|focused|playful|sad|worried|excited|neutral|thinking|proud|shy)]""",
        RegexOption.IGNORE_CASE
    )

    fun parse(raw: String): Pair<String, String?> {
        if (raw.isBlank()) return "" to null
        var detected: String? = null
        val leadingMatch = TAG_REGEX.find(raw)
        var cleaned = raw
        if (leadingMatch != null) {
            detected = leadingMatch.groupValues[1].trim().lowercase()
            cleaned = raw.removeRange(leadingMatch.range)
        }
        cleaned = INLINE_KNOWN_TAGS.replace(cleaned) { match ->
            if (detected == null) {
                detected = match.groupValues[1].trim().lowercase()
            }
            ""
        }
        val normalized = cleaned.replace(Regex("[ \\t]{2,}"), " ").trim()
        return normalized to detected
    }
}

/**
 * Redacts potential Bearer tokens, API keys, and long secret-looking strings
 * before persisting action logs.
 */
object AiSecretRedactor {
    private val BEARER_REGEX = Regex("""Bearer\s+[A-Za-z0-9._\-+/=]+""", RegexOption.IGNORE_CASE)
    private val KEY_REGEX = Regex("""(sk|kd|dv|tok|key)[_-][A-Za-z0-9._\-]{8,}""", RegexOption.IGNORE_CASE)

    fun redact(input: String): String {
        return input
            .replace(BEARER_REGEX, "Bearer [REDACTED]")
            .replace(KEY_REGEX, "[REDACTED_KEY]")
            .take(280)
    }
}
