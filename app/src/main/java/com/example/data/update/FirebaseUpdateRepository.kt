package com.example.data.update

import com.example.data.remote.BackendFunctionsClient
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Fetches active update metadata and short-lived download tickets from Telegrive's Firebase backend,
 * falling back cleanly to GitHub Releases if backend updates are not yet published.
 */
class FirebaseUpdateRepository(
    private val backendClient: BackendFunctionsClient?,
    private val gitHubFallback: GitHubReleaseRepository = GitHubReleaseRepository()
) {
    suspend fun fetchLatestMetadata(): Result<UpdateMetadata> {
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
                            releaseName = "Telegrive",
                            releaseNotes = "",
                            updatesEnabled = false
                        )
                    )
                }
                return Result.success(
                    UpdateMetadata(
                        releaseId = obj["releaseId"]?.jsonPrimitive?.content.orEmpty(),
                        version = obj["version"]?.jsonPrimitive?.content ?: "1.0.0",
                        versionCode = versionCode,
                        releaseName = obj["releaseName"]?.jsonPrimitive?.content ?: "Telegrive Update",
                        releaseNotes = obj["releaseNotes"]?.jsonPrimitive?.content.orEmpty(),
                        downloadUrl = "",
                        sha256 = obj["sha256"]?.jsonPrimitive?.content.orEmpty(),
                        apkSizeBytes = obj["apkSizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                        mandatoryUpdate = obj["mandatoryUpdate"]?.jsonPrimitive?.booleanOrNull ?: false,
                        minimumSupportedVersionCode = obj["minimumSupportedVersionCode"]?.jsonPrimitive?.intOrNull ?: 1,
                        publishedAt = obj["publishedAt"]?.jsonPrimitive?.content.orEmpty(),
                        updatesEnabled = true
                    )
                )
            }
        }
        return gitHubFallback.fetchLatestMetadata()
    }

    suspend fun resolveDownloadUrl(metadata: UpdateMetadata): Result<String> {
        if (metadata.releaseId.isBlank()) {
            return if (metadata.downloadUrl.isNotBlank()) {
                Result.success(metadata.downloadUrl)
            } else {
                Result.failure(IllegalStateException("Missing download URL for release."))
            }
        }
        val client = backendClient
            ?: return Result.failure(IllegalStateException("Backend client unavailable for ticket generation."))

        val payload = buildJsonObject {
            put("releaseId", metadata.releaseId)
            put("packageName", "com.telegrive.mm.app")
        }
        return client.postPublicJson("createDownloadTicket", payload).mapCatching { obj ->
            obj["relayDownloadUrl"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                ?: error("Download ticket response missing relayDownloadUrl.")
        }
    }
}
