package com.example.data.devanta

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

sealed class DeVantaResult<out T> {
    data class Success<T>(val data: T) : DeVantaResult<T>()
    data class Error(val message: String, val httpCode: Int? = null, val isAuthError: Boolean = false) : DeVantaResult<Nothing>()
}

/**
 * OpenAI-compatible HTTP client for the user's De Vanta AI endpoint.
 * Uses only the user-entered encrypted API key. Never embeds a developer master key,
 * and never fabricates AI answers on failure.
 */
class DeVantaAiClient(
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
) {

    fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        return if (trimmed.isBlank()) DeVantaDefaults.BASE_URL else trimmed
    }

    suspend fun fetchModels(
        baseUrl: String,
        apiKey: String
    ): DeVantaResult<List<AiModelInfo>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext DeVantaResult.Error(
                message = "Enter your De Vanta AI API key in Connector Settings to load live models.",
                isAuthError = true
            )
        }
        val endpoint = "${normalizeBaseUrl(baseUrl)}/models"
        val conn = runCatching {
            (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Authorization", "Bearer $cleanKey")
                setRequestProperty("Accept", "application/json")
            }
        }.getOrElse { err ->
            return@withContext DeVantaResult.Error("Invalid endpoint URL: ${err.localizedMessage ?: "check Base URL"}")
        }

        try {
            val code = conn.responseCode
            val body = readBody(conn, code)
            if (code in 200..299) {
                val parsed = parseModelsJson(body)
                if (parsed.isEmpty()) {
                    DeVantaResult.Success(DeVantaDefaults.fallbackModels)
                } else {
                    DeVantaResult.Success(parsed)
                }
            } else {
                DeVantaResult.Error(
                    message = mapHttpError(code, body),
                    httpCode = code,
                    isAuthError = code == 401 || code == 403
                )
            }
        } catch (e: IOException) {
            DeVantaResult.Error("Offline or server unreachable. Check your connection and try again.")
        } catch (e: Exception) {
            DeVantaResult.Error("Model lookup failed: ${e.localizedMessage ?: "unexpected error"}")
        } finally {
            conn.disconnect()
        }
    }

    suspend fun streamChatCompletion(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        messages: List<AiChatMessage>,
        systemPrompt: String,
        cancelFlag: AtomicBoolean,
        onDelta: (String) -> Unit
    ): DeVantaResult<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext DeVantaResult.Error(
                message = "No API key configured. Open Connector Settings to add your key.",
                isAuthError = true
            )
        }
        val endpoint = "${normalizeBaseUrl(baseUrl)}/chat/completions"
        val payload = buildJsonObject {
            put("model", modelId.ifBlank { DeVantaDefaults.DEFAULT_MODEL_ID })
            put("stream", true)
            put(
                "messages",
                buildJsonArray {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", systemPrompt)
                    })
                    messages.takeLast(14).forEach { msg ->
                        if (msg.role == "user" || msg.role == "assistant") {
                            add(buildJsonObject {
                                put("role", msg.role)
                                put("content", msg.content)
                            })
                        }
                    }
                }
            )
        }.toString()

        val conn = runCatching {
            (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12_000
                readTimeout = 45_000
                setRequestProperty("Authorization", "Bearer $cleanKey")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "text/event-stream, application/json")
            }
        }.getOrElse { err ->
            return@withContext DeVantaResult.Error("Invalid endpoint URL: ${err.localizedMessage ?: "check Base URL"}")
        }

        try {
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(payload)
                writer.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readBody(conn, code)
                return@withContext DeVantaResult.Error(
                    message = mapHttpError(code, errBody),
                    httpCode = code,
                    isAuthError = code == 401 || code == 403
                )
            }

            val contentType = conn.contentType.orEmpty().lowercase()
            val accumulated = StringBuilder()

            BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                if (contentType.contains("text/event-stream")) {
                    var line: String?
                    while (!cancelFlag.get()) {
                        line = reader.readLine() ?: break
                        val trimmed = line.trim()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        val delta = parseSseDelta(data)
                        if (!delta.isNullOrEmpty()) {
                            accumulated.append(delta)
                            onDelta(accumulated.toString())
                        }
                    }
                } else {
                    val raw = reader.readText()
                    val text = parseNonStreamingContent(raw)
                    accumulated.append(text)
                    onDelta(accumulated.toString())
                }
            }

            val finalText = accumulated.toString().trim()
            if (finalText.isEmpty() && !cancelFlag.get()) {
                DeVantaResult.Error("AI server returned an empty response.")
            } else {
                DeVantaResult.Success(finalText)
            }
        } catch (e: IOException) {
            if (cancelFlag.get()) {
                DeVantaResult.Success("")
            } else {
                DeVantaResult.Error("Network error while talking to AI server. Check your internet connection.")
            }
        } catch (e: Exception) {
            DeVantaResult.Error("AI request failed: ${e.localizedMessage ?: "unexpected error"}")
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseModelsJson(body: String): List<AiModelInfo> {
        return runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val dataArray: JsonArray = root["data"]?.jsonArray ?: JsonArray(emptyList())
            dataArray.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (id.isBlank()) return@mapNotNull null
                val display = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: id.split('-', '_').joinToString(" ") { part ->
                        part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                    }
                AiModelInfo(
                    id = id,
                    displayName = display,
                    description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    supportsVision = id.contains("vision", ignoreCase = true)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun parseSseDelta(dataJson: String): String? {
        return runCatching {
            val obj = json.parseToJsonElement(dataJson).jsonObject
            val choices = obj["choices"]?.jsonArray ?: return null
            val first = choices.firstOrNull()?.jsonObject ?: return null
            first["delta"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                ?: first["message"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
    }

    private fun parseNonStreamingContent(raw: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            val choices = obj["choices"]?.jsonArray ?: return ""
            val first = choices.firstOrNull()?.jsonObject ?: return ""
            first["message"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
        }.getOrDefault("")
    }

    private fun readBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
    }

    private fun mapHttpError(code: Int, body: String): String = when (code) {
        401, 403 -> "Authentication failed (HTTP $code). Verify your De Vanta API key."
        404 -> "Endpoint not found (HTTP 404). Check the Base URL (expected .../v1)."
        429 -> "Rate limited (HTTP 429). Please wait a moment and try again."
        in 500..599 -> "AI server error (HTTP $code). Please try again shortly."
        else -> {
            val snippet = AiSecretRedactor.redact(body).take(120)
            if (snippet.isNotBlank()) "AI request failed (HTTP $code): $snippet" else "AI request failed (HTTP $code)."
        }
    }
}
