package com.example.data.update

import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class UpdateMetadata(
    val version: String,
    val versionCode: Int,
    val releaseName: String,
    val releaseNotes: String,
    val downloadUrl: String = "",
    val sha256: String = "",
    val mandatoryUpdate: Boolean = false,
    val minimumSupportedVersionCode: Int = 1,
    val publishedAt: String = "",
    val releaseId: String = "",
    val apkSizeBytes: Long = 0L,
    val updatesEnabled: Boolean = true,
    val telegramChannelId: Long = 0L,
    val telegramMessageId: Long = 0L,
    val telegramFileId: Int = 0,
    val telegramRemoteFileId: String = "",
    val sourceType: String = "telegram_channel",
    val channel: String = "STABLE"
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class UpdateAvailable(val metadata: UpdateMetadata) : UpdateState
    data class Downloading(
        val metadata: UpdateMetadata,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val isPaused: Boolean = false
    ) : UpdateState
    data object Verifying : UpdateState
    data class ReadyToInstall(
        val metadata: UpdateMetadata,
        val apkFile: File
    ) : UpdateState
    data class NeedsInstallPermission(
        val metadata: UpdateMetadata,
        val apkFile: File
    ) : UpdateState
    data object InstallationPending : UpdateState
    data class Failed(
        val errorMessage: String,
        val canRetry: Boolean = true
    ) : UpdateState
}

/**
 * Privacy-minimal manifest parser accepting both KilooDrive's existing `latest.json` keys
 * and the compact manifest schema (`versionName`, `apkUrl`, `changelog`, `mandatory`, `minSupportedVersion`).
 */
object UpdateManifestParser {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(rawJson: String, channel: String = "STABLE", sourceType: String = "custom_manifest"): Result<UpdateMetadata> = runCatching {
        val obj = json.parseToJsonElement(rawJson) as? kotlinx.serialization.json.JsonObject
            ?: error("Update manifest must be a JSON object.")
        fun str(vararg keys: String): String =
            keys.firstNotNullOfOrNull { k ->
                (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            }.orEmpty()
        fun intVal(vararg keys: String): Int =
            keys.firstNotNullOfOrNull { k ->
                (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
            } ?: 0
        fun longVal(vararg keys: String): Long =
            keys.firstNotNullOfOrNull { k ->
                (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
            } ?: 0L
        fun boolVal(defaultValue: Boolean, vararg keys: String): Boolean =
            keys.firstNotNullOfOrNull { k ->
                val raw = (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.lowercase()
                when (raw) {
                    "true" -> true
                    "false" -> false
                    else -> null
                }
            } ?: defaultValue

        val versionCode = intVal("versionCode")
        require(versionCode > 0) { "Manifest missing valid positive versionCode." }
        val versionName = str("versionName", "version").ifBlank { versionCode.toString() }
        val apkUrl = str("apkUrl", "downloadUrl")
        val sha256 = str("sha256")
        require(apkUrl.isNotBlank() && apkUrl.startsWith("https://", ignoreCase = true)) {
            "Update APK URL must use HTTPS."
        }
        require(sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            "Update manifest must include a valid 64-character SHA-256 checksum."
        }

        UpdateMetadata(
            version = versionName,
            versionCode = versionCode,
            releaseName = str("releaseName").ifBlank { "KilooDrive v$versionName" },
            releaseNotes = str("changelog", "releaseNotes"),
            downloadUrl = apkUrl,
            sha256 = sha256.lowercase(),
            mandatoryUpdate = boolVal(false, "mandatory", "mandatoryUpdate"),
            minimumSupportedVersionCode = intVal("minSupportedVersion", "minimumSupportedVersionCode").coerceAtLeast(1),
            publishedAt = str("publishedAt"),
            apkSizeBytes = longVal("apkSizeBytes", "sizeBytes"),
            updatesEnabled = boolVal(true, "updatesEnabled"),
            sourceType = sourceType,
            channel = str("channel").ifBlank { channel }
        )
    }
}
