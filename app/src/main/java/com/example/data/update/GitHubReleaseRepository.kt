package com.example.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class GitHubReleaseRepository(
    private val repoOwner: String = "E-equal-mc-square-2",
    private val repoName: String = "Telegrive"
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    suspend fun fetchLatestMetadata(): Result<UpdateMetadata> = withContext(Dispatchers.IO) {
        val primaryUrl = "https://github.com/$repoOwner/$repoName/releases/latest/download/latest.json"
        val rawUrl = "https://raw.githubusercontent.com/$repoOwner/$repoName/main/latest.json"

        // 1. Try direct asset download (fast, no GitHub API rate limits)
        fetchFromUrl(primaryUrl).onSuccess { return@withContext Result.success(it) }

        // 2. Try raw repository main branch fallback
        fetchFromUrl(rawUrl).onSuccess { return@withContext Result.success(it) }

        // 3. Fallback to GitHub Releases API endpoint
        val apiUrl = "https://api.github.com/repos/$repoOwner/$repoName/releases/latest"
        fetchFromGitHubApi(apiUrl)
    }

    private fun fetchFromUrl(urlString: String): Result<UpdateMetadata> = runCatching {
        var currentUrl = urlString
        var redirectCount = 0
        var connection: HttpsURLConnection? = null
        val maxRedirects = 5

        while (redirectCount < maxRedirects) {
            val url = URL(currentUrl)
            connection = (url.openConnection() as HttpsURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Telegrive-Android-AutoUpdater")
                setRequestProperty("Accept", "application/json")
            }

            val status = connection.responseCode
            if (status in 300..399) {
                val newLocation = connection.getHeaderField("Location")
                    ?: error("Redirect without Location header")
                currentUrl = newLocation
                redirectCount++
                connection.disconnect()
                continue
            }

            if (status !in 200..299) {
                error("HTTP error $status fetching update metadata")
            }
            break
        }

        val conn = connection ?: error("Failed to establish connection")
        val content = conn.inputStream.use { stream ->
            BufferedReader(InputStreamReader(stream)).readText()
        }
        json.decodeFromString<UpdateMetadata>(content)
    }

    private fun fetchFromGitHubApi(apiUrlString: String): Result<UpdateMetadata> = runCatching {
        val url = URL(apiUrlString)
        val connection = (url.openConnection() as HttpsURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "Telegrive-Android-AutoUpdater")
            setRequestProperty("Accept", "application/vnd.github.v3+json")
        }

        val status = connection.responseCode
        if (status == 404) {
            error("No GitHub release found for $repoOwner/$repoName")
        }
        if (status == 403) {
            error("GitHub API rate limit exceeded. Please try again later.")
        }
        if (status !in 200..299) {
            error("GitHub API error ($status)")
        }

        val content = connection.inputStream.use { stream ->
            BufferedReader(InputStreamReader(stream)).readText()
        }
        val releaseObj = json.parseToJsonElement(content).jsonObject

        val tagName = releaseObj["tag_name"]?.jsonPrimitive?.content ?: ""
        val versionClean = tagName.removePrefix("v").ifBlank { "1.0.0" }
        val releaseName = releaseObj["name"]?.jsonPrimitive?.content ?: "Telegrive $versionClean"
        val body = releaseObj["body"]?.jsonPrimitive?.content ?: "Update available on GitHub Releases."
        val publishedAt = releaseObj["published_at"]?.jsonPrimitive?.content ?: ""

        // Locate apk asset url
        var apkDownloadUrl = ""
        val assets = releaseObj["assets"]?.let { runCatching { it as kotlinx.serialization.json.JsonArray }.getOrNull() }
        assets?.forEach { assetEl ->
            val asset = assetEl.jsonObject
            val name = asset["name"]?.jsonPrimitive?.content ?: ""
            if (name.endsWith(".apk", ignoreCase = true)) {
                apkDownloadUrl = asset["browser_download_url"]?.jsonPrimitive?.content ?: ""
            }
        }

        if (apkDownloadUrl.isBlank()) {
            error("No APK asset found in latest GitHub release.")
        }

        // Guess or parse version code from tag if metadata json was absent
        val estimatedCode = versionClean.split(".").mapNotNull { it.toIntOrNull() }
            .fold(0) { acc, part -> acc * 100 + part }
            .coerceAtLeast(1)

        UpdateMetadata(
            version = versionClean,
            versionCode = estimatedCode,
            releaseName = releaseName,
            releaseNotes = body,
            downloadUrl = apkDownloadUrl,
            sha256 = "", // Will rely on signature verification if API didn't provide latest.json
            mandatoryUpdate = false,
            minimumSupportedVersionCode = 1,
            publishedAt = publishedAt
        )
    }
}
