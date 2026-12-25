package com.example.data.remote

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.data.update.ApkChecksumVerifier
import com.example.domain.model.PriceAnnouncement
import com.example.domain.model.PricingTier
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

class OwnerRepository(
    private val context: Context,
    private val firestoreProvider: () -> FirebaseFirestore?,
    private val authProvider: () -> FirebaseAuth?,
    private val backendClient: BackendFunctionsClient
) {
    companion object {
        const val MAX_APK_BYTES = 262_144_000L // 250 MB hard limit
        const val EXPECTED_PACKAGE = "com.kiloodrive.mm.app"
    }

    private val storageHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    fun hasSignedInUser(): Boolean = authProvider()?.currentUser != null

    private fun requireUid(): String {
        return authProvider()?.currentUser?.uid
            ?: throw SecurityException("Owner authentication required.")
    }

    private fun requireDb(): FirebaseFirestore {
        return firestoreProvider()
            ?: throw IllegalStateException("Firestore database is not initialized.")
    }

    // --- Real-time Owner Listeners (Auth & Owner Gated) ---

    fun observeAppConfig(): Flow<AppConfigDoc?> = callbackFlow {
        val db = runCatching { requireUid(); requireDb() }.getOrElse {
            trySend(null)
            close()
            return@callbackFlow
        }
        val docRef = db.collection("appConfig").document("current")
        val sub = docRef.addSnapshotListener { snap, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            val parsed = snap?.toObject(AppConfigDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            trySend(parsed)
        }
        awaitClose { sub.remove() }
    }

    fun observeReleases(): Flow<List<ReleaseDoc>> = callbackFlow {
        val db = runCatching { requireUid(); requireDb() }.getOrElse {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val sub = db.collection("releases")
            .orderBy("versionCode", Query.Direction.DESCENDING)
            .limit(40)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(ReleaseDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.orEmpty()
                trySend(list)
            }
        awaitClose { sub.remove() }
    }

    fun observeLicenses(): Flow<List<LicenseDoc>> = callbackFlow {
        val db = runCatching { requireUid(); requireDb() }.getOrElse {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val sub = db.collection("licenses")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(120)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(LicenseDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.orEmpty()
                trySend(list)
            }
        awaitClose { sub.remove() }
    }

    fun observeCustomers(): Flow<List<CustomerDoc>> = callbackFlow {
        val db = runCatching { requireUid(); requireDb() }.getOrElse {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val sub = db.collection("customers")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(120)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(CustomerDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.orEmpty()
                trySend(list)
            }
        awaitClose { sub.remove() }
    }

    fun observeReleaseJobs(): Flow<List<ReleaseJobDoc>> = callbackFlow {
        val db = runCatching { requireUid(); requireDb() }.getOrElse {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val sub = db.collection("releaseJobs")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(50)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(ReleaseJobDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.orEmpty()
                trySend(list)
            }
        awaitClose { sub.remove() }
    }

    fun observeAuditLogs(): Flow<List<AuditLogDoc>> = callbackFlow {
        val db = runCatching { requireUid(); requireDb() }.getOrElse {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val sub = db.collection("auditLogs")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(AuditLogDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.orEmpty()
                trySend(list)
            }
        awaitClose { sub.remove() }
    }

    // --- Owner Auth & Session ---

    suspend fun verifyOwnerAccess(): Result<OwnerAccessDto> {
        return backendClient.callFunction("verifyOwnerAccess", forceTokenRefresh = true).map { el ->
            BackendFunctionsClient.json.decodeFromJsonElement<OwnerAccessDto>(el)
        }
    }

    suspend fun bootstrapOwner(bootstrapSecret: String): Result<OwnerAccessDto> {
        val payload = buildJsonObject {
            if (bootstrapSecret.isNotBlank()) {
                put("bootstrapSecret", bootstrapSecret.trim())
            }
        }
        val res = backendClient.callFunction("bootstrapOwner", payload)
        if (res.isSuccess) {
            runCatching { authProvider()?.currentUser?.getIdToken(true)?.await() }
        }
        return res.map { el ->
            BackendFunctionsClient.json.decodeFromJsonElement<OwnerAccessDto>(el)
        }
    }

    // --- Dashboard & System Health ---

    suspend fun fetchDashboardStats(): Result<DashboardStatsDto> {
        return backendClient.callFunction("getDashboardStats").map { el ->
            BackendFunctionsClient.json.decodeFromJsonElement<DashboardStatsDto>(el)
        }
    }

    suspend fun fetchSystemHealth(): Result<SystemHealthDto> {
        return backendClient.callFunction("getSystemHealth").map { el ->
            BackendFunctionsClient.json.decodeFromJsonElement<SystemHealthDto>(el)
        }
    }

    suspend fun checkTelegramConnection(): Result<TelegramConnectionDto> {
        return backendClient.callFunction("checkTelegramConnection").map { el ->
            BackendFunctionsClient.json.decodeFromJsonElement<TelegramConnectionDto>(el)
        }
    }

    suspend fun updateAppConfig(
        updatesEnabled: Boolean,
        mandatoryUpdate: Boolean,
        minimumSupportedVersionCode: Int,
        relayBaseUrl: String,
        telegramChannelId: String,
        ticketTtlSeconds: Int
    ): Result<Unit> {
        val payload = buildJsonObject {
            put("updatesEnabled", updatesEnabled)
            put("mandatoryUpdate", mandatoryUpdate)
            put("minimumSupportedVersionCode", minimumSupportedVersionCode.coerceAtLeast(1))
            put("relayBaseUrl", relayBaseUrl.trim())
            put("telegramChannelId", telegramChannelId.trim())
            put("ticketTtlSeconds", ticketTtlSeconds.coerceIn(30, 900))
        }
        return backendClient.callFunction("updateAppConfig", payload).map { Unit }
    }

    // --- Method A: Android App SAF APK Inspection, Staging Upload & Telegram Transfer ---

    suspend fun inspectAndValidateApk(uri: Uri): Result<ParsedApkMetadata> = withContext(Dispatchers.IO) {
        try {
            val fileName = queryDisplayName(uri)
            if (!fileName.endsWith(".apk", ignoreCase = true)) {
                return@withContext Result.failure(IllegalArgumentException("Selected file must be an .apk package."))
            }

            val stageDir = File(context.cacheDir, "owner_apk_inspect").apply { mkdirs() }
            val tempFile = File(stageDir, "inspect_${UUID.randomUUID()}.apk")

            try {
                val digest = MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().use { output ->
                        val buf = ByteArray(32_768)
                        var n: Int
                        while (input.read(buf).also { n = it } != -1) {
                            totalBytes += n
                            if (totalBytes > MAX_APK_BYTES) {
                                error("APK exceeds the 250 MB maximum allowed release size.")
                            }
                            output.write(buf, 0, n)
                            digest.update(buf, 0, n)
                        }
                    }
                } ?: error("Unable to read selected APK file.")

                if (totalBytes <= 0L) {
                    error("Selected APK file is empty.")
                }

                val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
                val pm = context.packageManager
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    PackageManager.GET_SIGNING_CERTIFICATES
                } else {
                    @Suppress("DEPRECATION")
                    PackageManager.GET_SIGNATURES
                }
                val pkgInfo = pm.getPackageArchiveInfo(tempFile.absolutePath, flags)
                    ?: error("Selected file is not a valid Android APK package.")

                if (pkgInfo.packageName != EXPECTED_PACKAGE) {
                    error("Invalid package name '${pkgInfo.packageName}'. Expected '$EXPECTED_PACKAGE'.")
                }

                val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode.toInt()
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode
                }
                if (versionCode <= 0) {
                    error("Invalid APK versionCode ($versionCode).")
                }
                val versionName = pkgInfo.versionName ?: "1.0.0"
                val certSha256 = ApkChecksumVerifier(context).extractSigningCertSha256(pkgInfo)

                Result.success(
                    ParsedApkMetadata(
                        fileName = fileName,
                        sizeBytes = totalBytes,
                        sha256 = sha256,
                        packageName = pkgInfo.packageName,
                        versionName = versionName,
                        versionCode = versionCode,
                        signingCertSha256 = certSha256
                    )
                )
            } finally {
                runCatching { tempFile.delete() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadApkDraftAndQueueTransfer(
        apkUri: Uri,
        apkMeta: ParsedApkMetadata,
        releaseName: String,
        releaseNotes: String,
        channel: String,
        mandatoryUpdate: Boolean,
        minimumSupportedVersionCode: Int,
        autoPublish: Boolean,
        onUploadProgress: (Float) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val idempotencyKey = "app_${apkMeta.versionCode}_${apkMeta.sha256.take(12)}"
            val draftPayload = buildJsonObject {
                put("versionName", apkMeta.versionName)
                put("versionCode", apkMeta.versionCode)
                put("releaseName", releaseName.ifBlank { "Telegrive v${apkMeta.versionName}" })
                put("releaseNotes", releaseNotes)
                put("channel", if (channel == "beta") "beta" else "production")
                put("apkFileName", apkMeta.fileName)
                put("apkSizeBytes", apkMeta.sizeBytes)
                put("apkSha256", apkMeta.sha256)
                put("signingCertSha256", apkMeta.signingCertSha256)
                put("mandatoryUpdate", mandatoryUpdate)
                put("minimumSupportedVersionCode", minimumSupportedVersionCode.coerceAtLeast(1))
                put("idempotencyKey", idempotencyKey)
            }

            val draftObj = backendClient.callFunction("createReleaseDraft", draftPayload)
                .getOrThrow().jsonObject
            val releaseId = draftObj["releaseId"]?.jsonPrimitive?.content
                ?: error("createReleaseDraft did not return releaseId.")
            val stagingPath = draftObj["stagingStoragePath"]?.jsonPrimitive?.content
                ?: error("createReleaseDraft did not return stagingStoragePath.")

            // Upload APK bytes directly via Firebase Storage JSON API resumable upload (streamed in chunks, zero full-APK RAM buffer)
            uploadUriToFirebaseStorageResumable(
                uri = apkUri,
                storageObjectPath = stagingPath,
                totalSize = apkMeta.sizeBytes,
                onProgress = onUploadProgress
            )

            val finalizePayload = buildJsonObject {
                put("releaseId", releaseId)
                put("autoPublish", autoPublish)
            }
            backendClient.callFunction("finalizeReleaseUpload", finalizePayload).getOrThrow()

            Result.success(releaseId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun uploadUriToFirebaseStorageResumable(
        uri: Uri,
        storageObjectPath: String,
        totalSize: Long,
        onProgress: (Float) -> Unit
    ) {
        val bucket = FirebaseApp.getInstance().options.storageBucket
            ?.takeIf { it.isNotBlank() }
            ?: error("Firebase Storage bucket is not configured in google-services.json.")
        val idToken = authProvider()?.currentUser?.getIdToken(false)?.await()?.token
            ?: error("Owner Firebase Auth token missing.")

        val encodedObject = java.net.URLEncoder.encode(storageObjectPath, "UTF-8")
        val initUrl = "https://firebasestorage.googleapis.com/v0/b/$bucket/o?uploadType=resumable&name=$encodedObject"

        val initReq = Request.Builder()
            .url(initUrl)
            .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Authorization", "Firebase $idToken")
            .header("X-Upload-Content-Type", "application/vnd.android.package-archive")
            .header("X-Upload-Content-Length", totalSize.toString())
            .build()

        val uploadSessionUrl = storageHttpClient.newCall(initReq).execute().use { res ->
            if (!res.isSuccessful) {
                val msg = res.body?.string().orEmpty()
                error("Storage staging init failed (HTTP ${res.code}). Ensure Firebase Blaze & Storage are enabled. $msg")
            }
            res.header("Location") ?: error("Firebase Storage did not return resumable upload Location.")
        }

        val streamingBody = object : RequestBody() {
            override fun contentType() = "application/vnd.android.package-archive".toMediaType()
            override fun contentLength(): Long = totalSize
            override fun writeTo(sink: BufferedSink) {
                val input = context.contentResolver.openInputStream(uri)
                    ?: error("Failed to reopen APK URI for streaming upload.")
                input.use { stream ->
                    val buffer = ByteArray(65_536)
                    var uploaded = 0L
                    var read: Int
                    while (stream.read(buffer).also { read = it } != -1) {
                        sink.write(buffer, 0, read)
                        uploaded += read
                        onProgress((uploaded.toFloat() / totalSize.toFloat()).coerceIn(0f, 1f))
                    }
                    sink.flush()
                }
            }
        }

        val putReq = Request.Builder()
            .url(uploadSessionUrl)
            .put(streamingBody)
            .header("Authorization", "Firebase $idToken")
            .build()

        storageHttpClient.newCall(putReq).execute().use { res ->
            if (!res.isSuccessful) {
                val errBody = res.body?.string().orEmpty()
                error("Storage APK upload failed (HTTP ${res.code}): $errBody")
            }
        }
        onProgress(1f)
    }

    private fun queryDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx) ?: "Telegrive.apk"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Telegrive.apk"
    }

    // --- Release Lifecycle Actions ---

    suspend fun publishRelease(
        releaseId: String,
        mandatoryUpdate: Boolean? = null,
        minimumSupportedVersionCode: Int? = null
    ): Result<Unit> {
        val payload = buildJsonObject {
            put("releaseId", releaseId)
            if (mandatoryUpdate != null) put("mandatoryUpdate", mandatoryUpdate)
            if (minimumSupportedVersionCode != null) put("minimumSupportedVersionCode", minimumSupportedVersionCode)
        }
        return backendClient.callFunction("publishRelease", payload).map { Unit }
    }

    suspend fun disableRelease(releaseId: String): Result<Unit> {
        return backendClient.callFunction("disableRelease", buildJsonObject { put("releaseId", releaseId) }).map { Unit }
    }

    suspend fun setLatestRelease(
        releaseId: String,
        mandatoryUpdate: Boolean? = null,
        minimumSupportedVersionCode: Int? = null
    ): Result<Unit> {
        val payload = buildJsonObject {
            put("releaseId", releaseId)
            if (mandatoryUpdate != null) put("mandatoryUpdate", mandatoryUpdate)
            if (minimumSupportedVersionCode != null) put("minimumSupportedVersionCode", minimumSupportedVersionCode)
        }
        return backendClient.callFunction("setLatestRelease", payload).map { Unit }
    }

    suspend fun processTelegramApk(releaseId: String): Result<Unit> {
        return backendClient.callFunction("processTelegramApk", buildJsonObject { put("releaseId", releaseId) }).map { Unit }
    }

    suspend fun retryReleaseJob(jobId: String): Result<Unit> {
        return backendClient.callFunction("processReleaseJob", buildJsonObject { put("jobId", jobId) }).map { Unit }
    }

    // --- License Key Generation & Customer Management ---

    suspend fun generateLicenseKeys(
        quantity: Int,
        planId: String,
        planName: String,
        planType: String,
        quotaBytes: Long,
        durationDays: Int,
        fixedExpiresAtEpochMs: Long = 0L,
        paymentStatus: String = "paid",
        paymentAmountMmk: Long = 0L,
        note: String = ""
    ): Result<GenerateKeysResultDto> {
        val payload = buildJsonObject {
            put("quantity", quantity.coerceIn(1, 100))
            put("planId", planId)
            put("planName", planName)
            put("planType", planType)
            put("quotaBytes", quotaBytes)
            put("durationDays", durationDays)
            put("fixedExpiresAtEpochMs", fixedExpiresAtEpochMs)
            put("paymentStatus", paymentStatus)
            put("paymentAmountMmk", paymentAmountMmk.coerceAtLeast(0L))
            put("note", note.trim())
        }
        return backendClient.callFunction("generateLicenseKeys", payload).map { el ->
            BackendFunctionsClient.json.decodeFromJsonElement<GenerateKeysResultDto>(el)
        }
    }

    suspend fun revokeLicense(licenseId: String, reason: String, lockOnly: Boolean): Result<Unit> {
        val payload = buildJsonObject {
            put("licenseId", licenseId)
            put("reason", reason)
            put("lockOnly", lockOnly)
        }
        return backendClient.callFunction("revokeLicense", payload).map { Unit }
    }

    suspend fun extendLicense(licenseId: String, additionalDays: Int): Result<Unit> {
        val payload = buildJsonObject {
            put("licenseId", licenseId)
            put("additionalDays", additionalDays)
        }
        return backendClient.callFunction("extendLicense", payload).map { Unit }
    }

    suspend fun renewLicense(licenseId: String, durationDays: Int, paymentAmountMmk: Long): Result<Unit> {
        val payload = buildJsonObject {
            put("licenseId", licenseId)
            put("durationDays", durationDays)
            put("paymentAmountMmk", paymentAmountMmk)
        }
        return backendClient.callFunction("renewLicense", payload).map { Unit }
    }

    suspend fun resetLicenseBinding(licenseId: String, clearTelegramBinding: Boolean): Result<Unit> {
        val payload = buildJsonObject {
            put("licenseId", licenseId)
            put("clearTelegramBinding", clearTelegramBinding)
        }
        return backendClient.callFunction("resetLicenseBinding", payload).map { Unit }
    }

    suspend fun updatePaymentStatus(
        customerId: String?,
        licenseId: String?,
        paymentStatus: String,
        totalPaidMmk: Long? = null,
        notes: String? = null
    ): Result<Unit> {
        val payload = buildJsonObject {
            if (!customerId.isNullOrBlank()) put("customerId", customerId)
            if (!licenseId.isNullOrBlank()) put("licenseId", licenseId)
            put("paymentStatus", paymentStatus)
            if (totalPaidMmk != null) put("totalPaidMmk", totalPaidMmk)
            if (notes != null) put("notes", notes)
        }
        return backendClient.callFunction("updatePaymentStatus", payload).map { Unit }
    }

    // --- Customer License Redemption & Status Sync ---

    suspend fun activateCloudLicenseKey(
        rawKey: String,
        telegramUserId: Long,
        telegramUsername: String?,
        displayName: String?,
        installationId: String
    ): Result<ActivationResultDto> {
        val payload = buildJsonObject {
            put("licenseKey", rawKey.trim())
            put("telegramUserId", telegramUserId)
            put("telegramUsername", telegramUsername.orEmpty())
            put("displayName", displayName.orEmpty())
            put("installationId", installationId)
        }
        return backendClient.callFunction("activateLicense", payload).map { el ->
            BackendFunctionsClient.json.decodeFromJsonElement<ActivationResultDto>(el)
        }
    }

    suspend fun validateCloudLicense(issuedCertificateId: String): Result<ValidateLicenseResultDto> {
        val payload = buildJsonObject {
            put("issuedCertificateId", issuedCertificateId)
        }
        return backendClient.callFunction("validateLicense", payload).map { el ->
            BackendFunctionsClient.json.decodeFromJsonElement<ValidateLicenseResultDto>(el)
        }
    }

    // --- Global Pricing Catalog & AI Price-Change Announcements ---

    fun observePricingCatalog(): Flow<PricingCatalogDoc?> = callbackFlow {
        val db = runCatching { requireUid(); requireDb() }.getOrElse {
            trySend(null)
            close()
            return@callbackFlow
        }
        val docRef = db.collection("pricingCatalog").document("current")
        val sub = docRef.addSnapshotListener { snap, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            val parsed = snap?.toObject(PricingCatalogDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            trySend(parsed)
        }
        awaitClose { sub.remove() }
    }

    suspend fun publishPricingCatalog(
        tiers: List<PricingTier>,
        announcement: PriceAnnouncement
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val uid = requireUid()
            val db = requireDb()
            val doc = PricingCatalogDoc(
                catalogVersion = 1,
                tiers = tiers.take(25).map { PricingTierFirestoreItem.fromDomain(it) },
                announcementId = announcement.id.take(80),
                announcementTitle = announcement.title.take(160),
                announcementMessage = announcement.message.take(1200),
                announcementBadge = announcement.highlightBadge.take(60),
                effectiveNote = announcement.effectiveNote.take(240),
                changedSummary = announcement.changedSummary.take(400),
                aiGenerated = announcement.aiGenerated,
                publishedAtEpochMs = announcement.publishedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                updatedByUid = uid,
                updatedAt = null
            )
            db.collection("pricingCatalog").document("current").set(doc).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
