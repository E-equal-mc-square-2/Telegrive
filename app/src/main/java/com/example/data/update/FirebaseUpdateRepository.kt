package com.example.data.update

import android.os.Build
import com.example.data.remote.BackendFunctionsClient
import com.example.domain.telegram.TelegramGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

/**
 * Checks for KilooDrive app updates from:
 * 1. Custom HTTPS manifest URL (Cloudflare Worker / GitHub Release / Kiloo-controlled JSON) for the active channel (STABLE / BETA)
 * 2. Owner's Private Telegram Update Channel via TDLib
 * 3. Optional Firebase backend metadata relay when configured
 *
 * Privacy-minimal: sends only app version & Android version on HTTPS checks (never account ID, phone, or filenames).
 */
class FirebaseUpdateRepository(
    private val backendClient: BackendFunctionsClient?,
    private val telegramGateway: TelegramGateway? = null,
    private val updateChannelIdProvider: (suspend () -> Long)? = null,
    private val customManifestUrlProvider: (suspend (channel: String) -> String)? = null,
    private val appVersionNameProvider: () -> String = { "1.0.0" }
) {
    suspend fun fetchLatestMetadata(channel: String = "STABLE"): Result<UpdateMetadata> {
        val normalizedChannel = if (channel.equals("BETA", ignoreCase = true)) "BETA" else "STABLE"

        // 1. Custom HTTPS manifest URL (if configured for this channel)
        val manifestUrl = runCatching { customManifestUrlProvider?.invoke(normalizedChannel).orEmpty() }
            .getOrDefault("")
            .trim()
        if (manifestUrl.isNotBlank()) {
            fetchHttpsManifest(manifestUrl, normalizedChannel).onSuccess { return Result.success(it) }
                .onFailure { manifestErr ->
                    // If user explicitly configured a manifest URL, keep checking Telegram channel as fallback,
                    // otherwise return the error clearly.
                    val gwFallback = tryTelegramChannel(normalizedChannel)
                    if (gwFallback != null) return Result.success(gwFallback)
                    return Result.failure(manifestErr)
                }
        }

        // 2. Owner's Private Telegram Update Channel via TDLib
        tryTelegramChannel(normalizedChannel)?.let { return Result.success(it) }

        // 3. Optional Firebase backend if explicitly configured and reachable
        val client = backendClient
        if (client != null && client.resolvedBaseUrl().isNotBlank()) {
            val remoteResult = client.getPublicJson("getUpdateInfo")
            if (remoteResult.isSuccess) {
                val obj = remoteResult.getOrThrow()
                val updatesEnabled = obj["updatesEnabled"]?.jsonPrimitive?.booleanOrNull ?: true
                val versionCode = obj["versionCode"]?.jsonPrimitive?.intOrNull ?: 0
                if (!updatesEnabled || versionCode <= 0) {
                    return Result.success(
                        UpdateMetadata(
                            version = obj["version"]?.jsonPrimitive?.content ?: "1.0.0",
                            versionCode = 0,
                            releaseName = "KilooDrive",
                            releaseNotes = "",
                            updatesEnabled = false,
                            channel = normalizedChannel
                        )
                    )
                }
                return Result.success(
                    UpdateMetadata(
                        releaseId = obj["releaseId"]?.jsonPrimitive?.content.orEmpty(),
                        version = obj["version"]?.jsonPrimitive?.content ?: "1.0.0",
                        versionCode = versionCode,
                        releaseName = obj["releaseName"]?.jsonPrimitive?.content ?: "KilooDrive Update",
                        releaseNotes = obj["releaseNotes"]?.jsonPrimitive?.content.orEmpty(),
                        downloadUrl = "",
                        sha256 = obj["sha256"]?.jsonPrimitive?.content.orEmpty(),
                        apkSizeBytes = obj["apkSizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                        mandatoryUpdate = obj["mandatoryUpdate"]?.jsonPrimitive?.booleanOrNull ?: false,
                        minimumSupportedVersionCode = obj["minimumSupportedVersionCode"]?.jsonPrimitive?.intOrNull ?: 1,
                        publishedAt = obj["publishedAt"]?.jsonPrimitive?.content.orEmpty(),
                        updatesEnabled = true,
                        sourceType = "firebase_relay",
                        channel = normalizedChannel
                    )
                )
            }
        }

        return Result.failure(
            IllegalStateException("No published $normalizedChannel updates found. Configure an HTTPS manifest URL or publish to the Telegram Update Channel.")
        )
    }

    private suspend fun tryTelegramChannel(channel: String): UpdateMetadata? {
        val gw = telegramGateway ?: return null
        val preferredId = runCatching { updateChannelIdProvider?.invoke() ?: 0L }.getOrDefault(0L)
        val resolvedChannelId = gw.findAppUpdateChannel(preferredId).getOrNull() ?: preferredId
        if (resolvedChannelId == 0L) return null
        val channelUpdates = gw.fetchChannelAppUpdates(resolvedChannelId).getOrNull().orEmpty()
        val matching = channelUpdates.firstOrNull { update ->
            val ch = update.envelope.channel.uppercase(Locale.US)
            val channelMatches = if (channel == "BETA") {
                ch == "BETA" || ch == "PRODUCTION" || ch == "STABLE"
            } else {
                ch != "BETA"
            }
            update.envelope.updatesEnabled && update.envelope.versionCode > 0 && channelMatches
        } ?: return null

        val env = matching.envelope
        val publishedLabel = if (env.publishedAtEpochMs > 0L) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(env.publishedAtEpochMs))
        } else ""
        return UpdateMetadata(
            version = env.version,
            versionCode = env.versionCode,
            releaseName = env.releaseName,
            releaseNotes = env.releaseNotes,
            downloadUrl = "",
            sha256 = env.sha256,
            mandatoryUpdate = env.mandatoryUpdate,
            minimumSupportedVersionCode = env.minimumSupportedVersionCode,
            publishedAt = publishedLabel,
            releaseId = "",
            apkSizeBytes = env.apkSizeBytes,
            updatesEnabled = env.updatesEnabled,
            telegramChannelId = matching.channelId,
            telegramMessageId = matching.messageId,
            telegramFileId = matching.telegramFileId,
            telegramRemoteFileId = matching.telegramRemoteFileId,
            sourceType = "telegram_channel",
            channel = channel
        )
    }

    /**
     * Fetches a Kiloo-controlled HTTPS manifest URL sending only app version and Android OS version.
     */
    suspend fun fetchHttpsManifest(
        rawUrl: String,
        channel: String
    ): Result<UpdateMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawUrl.trim()
            require(trimmed.startsWith("https://", ignoreCase = true)) {
                "Update manifest URL must use HTTPS."
            }
            var currentUrl = trimmed
            var redirectCount = 0
            var connection: HttpsURLConnection? = null
            while (redirectCount < 5) {
                val url = URL(currentUrl)
                require(url.protocol.equals("https", ignoreCase = true)) {
                    "Insecure update manifest redirect blocked (HTTPS required)."
                }
                connection = (url.openConnection() as HttpsURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 15_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "KilooDrive/${appVersionNameProvider()} (Android ${Build.VERSION.RELEASE})")
                    setRequestProperty("Accept", "application/json")
                }
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: error("Manifest redirect missing Location header.")
                    currentUrl = URL(url, location).toString()
                    redirectCount++
                    connection.disconnect()
                    continue
                }
                if (code !in 200..299) {
                    error("Manifest server returned HTTP $code.")
                }
                break
            }
            val conn = connection ?: error("Unable to open HTTPS manifest connection.")
            val body = conn.inputStream.use { stream ->
                BufferedReader(InputStreamReader(stream)).use { it.readText() }
            }
            conn.disconnect()
            UpdateManifestParser.parse(body, channel = channel, sourceType = "https_manifest").getOrThrow()
        }
    }

    suspend fun resolveDownloadUrl(metadata: UpdateMetadata): Result<String> {
        if (metadata.releaseId.isBlank()) {
            return if (metadata.downloadUrl.isNotBlank() && metadata.downloadUrl.startsWith("https://", ignoreCase = true)) {
                Result.success(metadata.downloadUrl)
            } else {
                Result.failure(IllegalStateException("Missing HTTPS download URL for release."))
            }
        }
        val client = backendClient
            ?: return Result.failure(IllegalStateException("Backend client unavailable for ticket generation."))

        val payload = buildJsonObject {
            put("releaseId", metadata.releaseId)
            put("packageName", "com.kiloodrive.mm.app")
        }
        return client.postPublicJson("createDownloadTicket", payload).mapCatching { obj ->
            val url = obj["relayDownloadUrl"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                ?: error("Download ticket response missing relayDownloadUrl.")
            require(url.startsWith("https://", ignoreCase = true)) {
                "Download ticket URL must use HTTPS."
            }
            url
        }
    }
}
