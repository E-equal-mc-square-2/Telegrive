package com.example.data.remote

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object SupabasePrices {

    private const val PROJECT_URL = "https://lmwmsgfinuhuhfwukcbi.supabase.co"
    private const val ANON_KEY = "sb_publishable_Y2gQOoQQsUVRHCsgVI0_CQ_qF9uHPi9"
    private const val TAG = "SupabasePrices"
    private const val TIMEOUT_MS = 8000

    data class PriceItem(val id: Long, val name: String, val price: Double)

    data class SyncResult(
        val syncedCount: Int,
        val failedCount: Int,
        val errorMessage: String? = null
    ) {
        val allSucceeded: Boolean get() = syncedCount > 0 && failedCount == 0
    }

    internal sealed class UpsertAction {
        data class Update(val id: Long, val name: String, val price: Double) : UpsertAction()
        data class Insert(val name: String, val price: Double) : UpsertAction()
    }

    internal fun normalizeName(name: String): String = name.trim().lowercase()

    internal fun planUpserts(
        existing: List<PriceItem>,
        desired: List<Pair<String, Double>>
    ): List<UpsertAction> {
        val byNormalizedName = existing.associateBy { normalizeName(it.name) }
        return desired.map { (rawName, rawPrice) ->
            val cleanName = rawName.trim()
            val safePrice = rawPrice.coerceAtLeast(0.0)
            val match = byNormalizedName[normalizeName(cleanName)]
            if (match != null && match.id > 0L) {
                UpsertAction.Update(id = match.id, name = cleanName, price = safePrice)
            } else {
                UpsertAction.Insert(name = cleanName, price = safePrice)
            }
        }
    }

    internal fun isJwtKey(key: String): Boolean = key.trim().startsWith("eyJ")

    internal fun buildFetchEndpoint(baseUrl: String = PROJECT_URL): String =
        "${baseUrl.trimEnd('/')}/rest/v1/prices?select=id,product_name,price&order=id"

    internal fun buildAuthHeaders(apiKey: String = ANON_KEY): Map<String, String> {
        val cleanKey = apiKey.trim()
        return buildMap {
            put("apikey", cleanKey)
            // New sb_publishable_ keys are not JWTs; only attach Authorization Bearer for legacy JWT keys.
            if (isJwtKey(cleanKey)) {
                put("Authorization", "Bearer $cleanKey")
            }
        }
    }

    internal fun applyAuthHeaders(conn: HttpURLConnection, apiKey: String = ANON_KEY) {
        buildAuthHeaders(apiKey).forEach { (name, value) ->
            conn.setRequestProperty(name, value)
        }
    }

    private fun openConnection(endpoint: String, method: String): HttpURLConnection {
        val conn = URL(endpoint).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        conn.setRequestProperty("Accept", "application/json")
        applyAuthHeaders(conn, ANON_KEY)
        return conn
    }

    private fun readErrorSnippet(conn: HttpURLConnection): String {
        return runCatching {
            conn.errorStream?.bufferedReader()?.use { it.readText() }
                ?.trim()
                ?.take(240)
                .orEmpty()
        }.getOrDefault("")
    }

    suspend fun fetchPricesResult(): Result<List<PriceItem>> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = openConnection(buildFetchEndpoint(), "GET")
            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                val errBody = readErrorSnippet(conn)
                val msg = "HTTP $responseCode${if (errBody.isNotBlank()) ": $errBody" else ""}"
                Log.w(TAG, "Supabase fetchPrices returned $msg")
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val text = conn.inputStream.bufferedReader().use { it.readText() }.trim()
            if (text.isEmpty()) {
                return@withContext Result.success(emptyList())
            }
            val arr = JSONArray(text)
            val items = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                PriceItem(
                    id = o.optLong("id", 0L),
                    name = o.optString("product_name", "Unknown Plan"),
                    price = o.optDouble("price", 0.0)
                )
            }
            Result.success(items)
        } catch (e: IOException) {
            // Expected when device/emulator is offline or DNS is unreachable; app falls back to cached/local prices.
            Log.w(TAG, "Supabase unreachable (${e.javaClass.simpleName}: ${e.message}); using local prices")
            Result.failure(e)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse Supabase prices response (${e.javaClass.simpleName}: ${e.message})")
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun fetchPrices(): List<PriceItem> = fetchPricesResult().getOrDefault(emptyList())

    suspend fun updatePriceResult(productId: Long, newPrice: Double): Result<Unit> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = openConnection("$PROJECT_URL/rest/v1/prices?id=eq.$productId", "PATCH")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Prefer", "return=minimal")
            conn.doOutput = true

            val body = JSONObject().put("price", newPrice.coerceAtLeast(0.0)).toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readErrorSnippet(conn)
                val msg = "HTTP $code${if (errBody.isNotBlank()) ": $errBody" else ""}"
                Log.w(TAG, "Supabase updatePrice(id=$productId) failed: $msg")
                return@withContext Result.failure(IllegalStateException(msg))
            }
            Result.success(Unit)
        } catch (e: IOException) {
            Log.w(TAG, "Failed to update price in Supabase (${e.javaClass.simpleName}: ${e.message})")
            Result.failure(e)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update price in Supabase (${e.javaClass.simpleName}: ${e.message})")
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun updatePrice(productId: Long, newPrice: Double): Boolean =
        updatePriceResult(productId, newPrice).isSuccess

    suspend fun insertPriceResult(name: String, price: Double): Result<Unit> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = openConnection("$PROJECT_URL/rest/v1/prices", "POST")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Prefer", "return=minimal")
            conn.doOutput = true

            val body = JSONObject()
                .put("product_name", name.trim())
                .put("price", price.coerceAtLeast(0.0))
                .toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readErrorSnippet(conn)
                val msg = "HTTP $code${if (errBody.isNotBlank()) ": $errBody" else ""}"
                Log.w(TAG, "Supabase insertPrice(name=$name) failed: $msg")
                return@withContext Result.failure(IllegalStateException(msg))
            }
            Result.success(Unit)
        } catch (e: IOException) {
            Log.w(TAG, "Failed to insert price in Supabase (${e.javaClass.simpleName}: ${e.message})")
            Result.failure(e)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to insert price in Supabase (${e.javaClass.simpleName}: ${e.message})")
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun insertPrice(name: String, price: Double): Boolean =
        insertPriceResult(name, price).isSuccess

    /**
     * Fetches existing Supabase rows, matches by normalized product_name,
     * updates matched rows by their real DB id, and inserts missing rows.
     */
    suspend fun upsertPrices(items: List<Pair<String, Double>>): SyncResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) {
            return@withContext SyncResult(syncedCount = 0, failedCount = 0, errorMessage = null)
        }
        val existingResult = fetchPricesResult()
        if (existingResult.isFailure) {
            return@withContext SyncResult(
                syncedCount = 0,
                failedCount = items.size,
                errorMessage = existingResult.exceptionOrNull()?.localizedMessage ?: "Failed to read Supabase prices."
            )
        }
        val actions = planUpserts(existingResult.getOrDefault(emptyList()), items)
        var synced = 0
        var failed = 0
        var firstError: String? = null

        for (action in actions) {
            val res = when (action) {
                is UpsertAction.Update -> updatePriceResult(action.id, action.price)
                is UpsertAction.Insert -> insertPriceResult(action.name, action.price)
            }
            if (res.isSuccess) {
                synced++
            } else {
                failed++
                if (firstError == null) {
                    firstError = res.exceptionOrNull()?.localizedMessage
                }
            }
        }
        SyncResult(syncedCount = synced, failedCount = failed, errorMessage = firstError)
    }
}
