package com.example.data.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.example.data.preferences.TelegrivePreferences
import com.example.data.remote.BackendFunctionsClient
import com.example.domain.telegram.TelegramGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class UpdateManager(
    private val context: Context,
    private val preferences: TelegrivePreferences,
    private val backendClient: BackendFunctionsClient? = null,
    private val telegramGateway: TelegramGateway? = null,
    private val releaseRepo: FirebaseUpdateRepository = FirebaseUpdateRepository(
        backendClient = backendClient,
        telegramGateway = telegramGateway,
        updateChannelIdProvider = { preferences.state.first().updateChannelId },
        customManifestUrlProvider = { channel ->
            val p = preferences.state.first()
            if (channel == "BETA") p.updateManifestUrlBeta.ifBlank { p.updateManifestUrlStable }
            else p.updateManifestUrlStable
        },
        appVersionNameProvider = {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
            }.getOrDefault("1.0.0")
        }
    ),
    private val verifier: ApkChecksumVerifier = ApkChecksumVerifier(context),
    private val downloader: ApkDownloader = ApkDownloader(
        context = context,
        verifier = verifier,
        ticketResolver = { meta -> releaseRepo.resolveDownloadUrl(meta) }
    ),
    private val installer: ApkInstaller = ApkInstaller(context)
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    private val _latestMetadata = MutableStateFlow<UpdateMetadata?>(null)
    val latestMetadata: StateFlow<UpdateMetadata?> = _latestMetadata.asStateFlow()

    private val _whatsNewNotes = MutableStateFlow<String?>(null)
    val whatsNewNotes: StateFlow<String?> = _whatsNewNotes.asStateFlow()

    private var downloadJob: Job? = null
    private var stagedApkFile: File? = null
    private var lastProgressUiEmitMs: Long = 0L

    init {
        scope.launch {
            InstallResultBus.events.collect { event ->
                when (event) {
                    is PackageInstallEvent.Succeeded -> {
                        stagedApkFile?.let { runCatching { it.delete() } }
                        _updateState.value = UpdateState.UpToDate
                    }
                    is PackageInstallEvent.Failed -> {
                        if (_updateState.value is UpdateState.InstallationPending) {
                            _updateState.value = UpdateState.Failed(
                                errorMessage = event.message,
                                canRetry = true
                            )
                        }
                    }
                }
            }
        }
        scope.launch {
            val prefs = preferences.state.first()
            if (prefs.lastSeenVersionCode in 1 until currentVersionCode) {
                val notes = prefs.lastInstalledChangelog.ifBlank {
                    "KilooDrive updated to v$currentVersionName. All your files, accounts, and settings have been preserved."
                }
                _whatsNewNotes.value = notes
            } else if (prefs.lastSeenVersionCode == 0) {
                preferences.setLastSeenVersionCode(currentVersionCode)
            }
        }
    }

    val currentVersionCode: Int by lazy {
        try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pInfo.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                pInfo.versionCode
            }
        } catch (_: Exception) {
            1
        }
    }

    val currentVersionName: String by lazy {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    fun dismissWhatsNew() {
        _whatsNewNotes.value = null
        scope.launch {
            preferences.setLastSeenVersionCode(currentVersionCode)
            preferences.setPendingCrashRollbackVersion("")
        }
    }

    fun getRollbackApk(): File? = installer.getRollbackApk()

    fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun checkForUpdatesIfDue(minIntervalMs: Long = 6L * 60L * 60L * 1000L) {
        scope.launch {
            val prefsNow = preferences.state.first()
            if (!prefsNow.autoCheckUpdates) return@launch
            val elapsed = System.currentTimeMillis() - prefsNow.lastUpdateCheckEpochMs
            if (prefsNow.lastUpdateCheckEpochMs == 0L || elapsed >= minIntervalMs) {
                checkForUpdates(manual = false)
            }
        }
    }

    fun checkForUpdates(manual: Boolean = false) {
        if (_updateState.value is UpdateState.Checking || _updateState.value is UpdateState.Downloading) {
            return
        }

        if (manual) {
            _updateState.value = UpdateState.Checking
        }
        scope.launch {
            val prefs = preferences.state.first()
            val now = System.currentTimeMillis()
            preferences.setLastUpdateCheckEpochMs(now)

            releaseRepo.fetchLatestMetadata(channel = prefs.updateChannel).fold(
                onSuccess = { metadata ->
                    _latestMetadata.value = metadata
                    val isNewer = metadata.updatesEnabled && metadata.versionCode > currentVersionCode
                    val isMandatory = metadata.mandatoryUpdate ||
                        (metadata.updatesEnabled && metadata.versionCode > currentVersionCode &&
                            currentVersionCode < metadata.minimumSupportedVersionCode)

                    if (isNewer) {
                        _updateState.value = UpdateState.UpdateAvailable(
                            metadata.copy(mandatoryUpdate = isMandatory)
                        )
                    } else if (manual) {
                        _updateState.value = UpdateState.UpToDate
                    } else {
                        _updateState.value = UpdateState.Idle
                    }
                },
                onFailure = { error ->
                    if (manual) {
                        _updateState.value = UpdateState.Failed(
                            errorMessage = error.localizedMessage ?: "Failed to check for updates.",
                            canRetry = true
                        )
                    } else {
                        _updateState.value = UpdateState.Idle
                    }
                }
            )
        }
    }

    fun startDownload(bypassWifiOnly: Boolean = false) {
        val currentMeta = _latestMetadata.value ?: return
        val mandatory = currentMeta.mandatoryUpdate || currentVersionCode < currentMeta.minimumSupportedVersionCode
        val metadata = currentMeta.copy(mandatoryUpdate = mandatory)
        if (downloadJob?.isActive == true) return

        downloadJob = scope.launch {
            val prefs = preferences.state.first()
            if (prefs.wifiOnlyUpdates && !bypassWifiOnly && !isOnWifi()) {
                _updateState.value = UpdateState.Failed(
                    errorMessage = "Wi-Fi-only updates is enabled. Connect to Wi-Fi or turn off the Wi-Fi-only toggle in Settings.",
                    canRetry = true
                )
                return@launch
            }

            _updateState.value = UpdateState.Downloading(metadata, 0f, 0L, metadata.apkSizeBytes, isPaused = false)

            val gw = telegramGateway
            val downloadResult = if (gw != null &&
                (metadata.telegramFileId > 0 || metadata.telegramRemoteFileId.isNotBlank())
            ) {
                val updatesDir = File(context.cacheDir, "telegrive_updates").apply { mkdirs() }
                val dest = File(updatesDir, "kiloodrive_v${metadata.versionCode}.apk")
                val totalSize = metadata.apkSizeBytes.coerceAtLeast(1L)
                gw.downloadFile(
                    telegramFileId = metadata.telegramFileId.takeIf { it > 0 },
                    telegramRemoteFileId = metadata.telegramRemoteFileId.takeIf { it.isNotBlank() },
                    destinationFile = dest,
                    onProgress = { pct ->
                        val nowMs = System.currentTimeMillis()
                        if (pct >= 100 || nowMs - lastProgressUiEmitMs >= 200L) {
                            lastProgressUiEmitMs = nowMs
                            val frac = (pct.coerceIn(0, 100)) / 100f
                            _updateState.value = UpdateState.Downloading(
                                metadata = metadata,
                                progress = frac,
                                downloadedBytes = (totalSize * frac).toLong(),
                                totalBytes = metadata.apkSizeBytes,
                                isPaused = false
                            )
                        }
                    }
                )
            } else {
                downloader.downloadApk(metadata) { progress, downloaded, total ->
                    val nowMs = System.currentTimeMillis()
                    if (progress >= 1f || nowMs - lastProgressUiEmitMs >= 200L) {
                        lastProgressUiEmitMs = nowMs
                        _updateState.value = UpdateState.Downloading(
                            metadata = metadata,
                            progress = progress,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            isPaused = false
                        )
                    }
                }
            }

            downloadResult.fold(
                onSuccess = { apkFile ->
                    stagedApkFile = apkFile
                    _updateState.value = UpdateState.Verifying

                    val verificationResult = withContext(Dispatchers.IO) {
                        verifier.verifyApk(apkFile, metadata, currentVersionCode)
                    }
                    verificationResult.fold(
                        onSuccess = {
                            if (!installer.isDeviceOwnerSilentInstallCapable() && !installer.canInstallPackages()) {
                                _updateState.value = UpdateState.NeedsInstallPermission(metadata, apkFile)
                            } else {
                                _updateState.value = UpdateState.ReadyToInstall(metadata, apkFile)
                            }
                        },
                        onFailure = { vErr ->
                            runCatching { apkFile.delete() }
                            stagedApkFile = null
                            _updateState.value = UpdateState.Failed(
                                errorMessage = "Verification failed (file deleted): ${vErr.localizedMessage}",
                                canRetry = true
                            )
                        }
                    )
                },
                onFailure = { dErr ->
                    val currentState = _updateState.value
                    if (currentState is UpdateState.Downloading && currentState.isPaused) {
                        // Preserve paused state cleanly so user can tap Resume
                        return@fold
                    }
                    _updateState.value = UpdateState.Failed(
                        errorMessage = dErr.localizedMessage ?: "Download failed.",
                        canRetry = true
                    )
                }
            )
        }
    }

    fun pauseDownload() {
        val current = _updateState.value as? UpdateState.Downloading ?: return
        _updateState.value = current.copy(isPaused = true)
        downloadJob?.cancel()
        downloadJob = null
    }

    fun resumeDownload() {
        startDownload()
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        val meta = _latestMetadata.value
        _updateState.value = if (meta != null && meta.versionCode > currentVersionCode) {
            UpdateState.UpdateAvailable(meta)
        } else {
            UpdateState.Idle
        }
    }

    fun openInstallUnknownAppsSettings() {
        installer.promptInstallPermission()
    }

    fun recheckInstallPermission() {
        val current = _updateState.value
        if (current is UpdateState.NeedsInstallPermission) {
            if (installer.isDeviceOwnerSilentInstallCapable() || installer.canInstallPackages()) {
                _updateState.value = UpdateState.ReadyToInstall(current.metadata, current.apkFile)
            }
        }
    }

    fun installUpdate() {
        val file = stagedApkFile
        val meta = _latestMetadata.value
        if (file == null || !file.exists()) {
            _updateState.value = UpdateState.Failed("Update file not ready for installation.", canRetry = true)
            return
        }

        if (!installer.isDeviceOwnerSilentInstallCapable() && !installer.canInstallPackages()) {
            if (meta != null) {
                _updateState.value = UpdateState.NeedsInstallPermission(meta, file)
            }
            return
        }

        scope.launch {
            if (meta != null) {
                preferences.setLastInstalledChangelog(meta.releaseNotes)
                preferences.setPendingCrashRollbackVersion(currentVersionName)
            }
            val installRes = withContext(Dispatchers.IO) {
                installer.archiveInstalledApkForRollback(currentVersionName, currentVersionCode)
                installer.startInstallation(file)
            }
            installRes.fold(
                onSuccess = {
                    _updateState.value = UpdateState.InstallationPending
                },
                onFailure = { err ->
                    _updateState.value = UpdateState.Failed(
                        errorMessage = err.localizedMessage ?: "Failed to launch installer.",
                        canRetry = true
                    )
                }
            )
        }
    }

    fun dismissUpdate() {
        val meta = _latestMetadata.value
        val isMandatory = meta?.mandatoryUpdate == true ||
            (meta != null && meta.updatesEnabled && meta.versionCode > currentVersionCode &&
                currentVersionCode < meta.minimumSupportedVersionCode)
        if (isMandatory) {
            return
        }
        _updateState.value = UpdateState.Idle
    }
}
