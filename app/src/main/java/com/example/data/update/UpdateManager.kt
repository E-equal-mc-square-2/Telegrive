package com.example.data.update

import android.content.Context
import android.os.Build
import com.example.data.preferences.TelegrivePreferences
import com.example.data.remote.BackendFunctionsClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class UpdateManager(
    private val context: Context,
    private val preferences: TelegrivePreferences,
    private val backendClient: BackendFunctionsClient? = null,
    private val releaseRepo: FirebaseUpdateRepository = FirebaseUpdateRepository(backendClient),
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

    private var downloadJob: Job? = null
    private var stagedApkFile: File? = null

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
            val now = System.currentTimeMillis()
            preferences.setLastUpdateCheckEpochMs(now)

            releaseRepo.fetchLatestMetadata().fold(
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

    fun startDownload() {
        val currentMeta = _latestMetadata.value ?: return
        val mandatory = currentMeta.mandatoryUpdate || currentVersionCode < currentMeta.minimumSupportedVersionCode
        val metadata = currentMeta.copy(mandatoryUpdate = mandatory)
        if (downloadJob?.isActive == true) return

        _updateState.value = UpdateState.Downloading(metadata, 0f, 0L, metadata.apkSizeBytes)

        downloadJob = scope.launch {
            val downloadResult = downloader.downloadApk(metadata) { progress, downloaded, total ->
                _updateState.value = UpdateState.Downloading(metadata, progress, downloaded, total)
            }

            downloadResult.fold(
                onSuccess = { apkFile ->
                    stagedApkFile = apkFile
                    _updateState.value = UpdateState.Verifying

                    val verificationResult = verifier.verifyApk(apkFile, metadata, currentVersionCode)
                    verificationResult.fold(
                        onSuccess = {
                            _updateState.value = UpdateState.ReadyToInstall(metadata, apkFile)
                        },
                        onFailure = { vErr ->
                            apkFile.delete()
                            _updateState.value = UpdateState.Failed(
                                errorMessage = "Verification failed: ${vErr.localizedMessage}",
                                canRetry = true
                            )
                        }
                    )
                },
                onFailure = { dErr ->
                    _updateState.value = UpdateState.Failed(
                        errorMessage = dErr.localizedMessage ?: "Download failed.",
                        canRetry = true
                    )
                }
            )
        }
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

    fun installUpdate() {
        val file = stagedApkFile
        if (file == null || !file.exists()) {
            _updateState.value = UpdateState.Failed("Update file not ready for installation.", canRetry = true)
            return
        }

        installer.startInstallation(file).fold(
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
