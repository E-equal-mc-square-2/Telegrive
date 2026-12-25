package com.example.data.remote

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class BackendApiException(
    val code: Int,
    val status: String,
    override val message: String
) : Exception(message)

/**
 * HTTP/Callable client for Telegrive Firebase Cloud Functions (Gen2 `onCall` and `onRequest`).
 * Automatically injects Firebase Auth ID Token and Firebase App Check token on authenticated calls.
 */
class BackendFunctionsClient(
    private val auth: FirebaseAuth?,
    private val baseUrlProvider: () -> String,
    private val httpClient: OkHttpClient = defaultOkHttpClient()
) {
    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
        }

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun resolvedBaseUrl(): String = baseUrlProvider().trim().trimEnd('/')

    suspend fun callFunction(
        functionName: String,
        payload: JsonObject = buildJsonObject {},
        requireAuth: Boolean = true,
        forceTokenRefresh: Boolean = false
    ): Result<JsonElement> = withContext(Dispatchers.IO) {
        try {
            val base = resolvedBaseUrl()
            if (base.isBlank()) {
                return@withContext Result.failure(
                    BackendApiException(503, "UNAVAILABLE", "Backend Cloud Functions URL is not configured.")
                )
            }

            val idToken = if (requireAuth) {
                val user = auth?.currentUser
                    ?: return@withContext Result.failure(
                        BackendApiException(401, "UNAUTHENTICATED", "Sign in with Google first.")
                    )
                user.getIdToken(forceTokenRefresh).await().token
                    ?: return@withContext Result.failure(
                        BackendApiException(401, "UNAUTHENTICATED", "Could not retrieve Firebase Auth token.")
                    )
            } else {
                null
            }

            val appCheckToken = fetchAppCheckTokenSafe(auth)

            val url = "$base/$functionName".toHttpUrlOrNull()
                ?: return@withContext Result.failure(
                    BackendApiException(400, "INVALID_ARGUMENT", "Invalid backend URL: $base")
                )

            val envelope = buildJsonObject {
                put("data", payload)
            }
            val requestBuilder = Request.Builder()
                .url(url)
                .post(json.encodeToString(envelope).toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")

            if (!idToken.isNullOrBlank()) {
                requestBuilder.header("Authorization", "Bearer $idToken")
            }
            if (!appCheckToken.isNullOrBlank()) {
                requestBuilder.header("X-Firebase-AppCheck", appCheckToken)
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val parsed = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()

                if (!response.isSuccessful) {
                    val errObj = parsed?.get("error")?.let { runCatching { it.jsonObject }.getOrNull() }
                    val status = errObj?.get("status")?.jsonPrimitive?.content ?: "HTTP_${response.code}"
                    val message = errObj?.get("message")?.jsonPrimitive?.content
                        ?: rawBody.takeIf { it.isNotBlank() }
                        ?: "Request failed (${response.code})"
                    return@withContext Result.failure(BackendApiException(response.code, status, message))
                }

                val errorBlock = parsed?.get("error")?.let { runCatching { it.jsonObject }.getOrNull() }
                if (errorBlock != null) {
                    val status = errorBlock["status"]?.jsonPrimitive?.content ?: "INTERNAL"
                    val message = errorBlock["message"]?.jsonPrimitive?.content ?: "Cloud Function error."
                    return@withContext Result.failure(BackendApiException(400, status, message))
                }

                val result = parsed?.get("result") ?: buildJsonObject {}
                Result.success(result)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                BackendApiException(0, "NETWORK_ERROR", e.localizedMessage ?: "Network request failed.")
            )
        }
    }

    suspend fun getPublicJson(endpointName: String): Result<JsonObject> = withContext(Dispatchers.IO) {
        try {
            val base = resolvedBaseUrl()
            if (base.isBlank()) {
                return@withContext Result.failure(
                    BackendApiException(503, "UNAVAILABLE", "Backend Cloud Functions URL is not configured.")
                )
            }
            val url = "$base/$endpointName".toHttpUrlOrNull()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid backend URL: $base"))

            val appCheckToken = fetchAppCheckTokenSafe(auth)
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .apply {
                    if (!appCheckToken.isNullOrBlank()) {
                        header("X-Firebase-AppCheck", appCheckToken)
                    }
                }
                .build()

            httpClient.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                if (!res.isSuccessful || obj == null) {
                    val msg = obj?.get("error")?.jsonPrimitive?.content
                        ?: body.ifBlank { "HTTP ${res.code}" }
                    return@withContext Result.failure(BackendApiException(res.code, "HTTP_${res.code}", msg))
                }
                Result.success(obj)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun postPublicJson(
        endpointName: String,
        payload: JsonObject
    ): Result<JsonObject> = withContext(Dispatchers.IO) {
        try {
            val base = resolvedBaseUrl()
            if (base.isBlank()) {
                return@withContext Result.failure(
                    BackendApiException(503, "UNAVAILABLE", "Backend Cloud Functions URL is not configured.")
                )
            }
            val url = "$base/$endpointName".toHttpUrlOrNull()
                ?: return@withContext Result.failure(
                    BackendApiException(400, "INVALID_ARGUMENT", "Invalid backend URL: $base")
                )
            val appCheckToken = fetchAppCheckTokenSafe(auth)
            val req = Request.Builder()
                .url(url)
                .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .apply {
                    if (!appCheckToken.isNullOrBlank()) {
                        header("X-Firebase-AppCheck", appCheckToken)
                    }
                }
                .build()

            httpClient.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                if (!res.isSuccessful || obj == null) {
                    val msg = obj?.get("error")?.jsonPrimitive?.content
                        ?: body.ifBlank { "HTTP ${res.code}" }
                    return@withContext Result.failure(BackendApiException(res.code, "HTTP_${res.code}", msg))
                }
                Result.success(obj)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
