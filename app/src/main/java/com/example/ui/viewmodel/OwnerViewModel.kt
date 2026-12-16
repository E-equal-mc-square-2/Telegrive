package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.remote.AppConfigDoc
import com.example.data.remote.AuditLogDoc
import com.example.data.remote.CustomerDoc
import com.example.data.remote.DashboardStatsDto
import com.example.data.remote.GenerateKeysResultDto
import com.example.data.remote.LicenseDoc
import com.example.data.remote.OwnerRepository
import com.example.data.remote.ParsedApkMetadata
import com.example.data.remote.ReleaseDoc
import com.example.data.remote.ReleaseJobDoc
import com.example.data.remote.SystemHealthDto
import com.example.data.remote.TelegramConnectionDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface OwnerAccessUiState {
    data object SignedOut : OwnerAccessUiState
    data object Verifying : OwnerAccessUiState
    data class Verified(val uid: String, val email: String, val expiresAtEpochMs: Long) : OwnerAccessUiState
    data class Denied(val message: String) : OwnerAccessUiState
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class OwnerViewModel(
    private val ownerRepo: OwnerRepository,
    val currentUid: String,
    val currentEmail: String
) : ViewModel() {

    private val _accessState = MutableStateFlow<OwnerAccessUiState>(
        if (currentUid.isBlank()) OwnerAccessUiState.SignedOut else OwnerAccessUiState.Verifying
    )
    val accessState: StateFlow<OwnerAccessUiState> = _accessState.asStateFlow()

    private val _ownerVerified = MutableStateFlow(false)

    val appConfig: StateFlow<AppConfigDoc?> = _ownerVerified
        .flatMapLatest { ok -> if (ok) ownerRepo.observeAppConfig().catch { emit(null) } else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val releases: StateFlow<List<ReleaseDoc>> = _ownerVerified
        .flatMapLatest { ok -> if (ok) ownerRepo.observeReleases().catch { emit(emptyList()) } else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val licenses: StateFlow<List<LicenseDoc>> = _ownerVerified
        .flatMapLatest { ok -> if (ok) ownerRepo.observeLicenses().catch { emit(emptyList()) } else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customers: StateFlow<List<CustomerDoc>> = _ownerVerified
        .flatMapLatest { ok -> if (ok) ownerRepo.observeCustomers().catch { emit(emptyList()) } else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val releaseJobs: StateFlow<List<ReleaseJobDoc>> = _ownerVerified
        .flatMapLatest { ok -> if (ok) ownerRepo.observeReleaseJobs().catch { emit(emptyList()) } else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLogs: StateFlow<List<AuditLogDoc>> = _ownerVerified
        .flatMapLatest { ok -> if (ok) ownerRepo.observeAuditLogs().catch { emit(emptyList()) } else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _dashboardStats = MutableStateFlow<DashboardStatsDto?>(null)
    val dashboardStats: StateFlow<DashboardStatsDto?> = _dashboardStats.asStateFlow()

    private val _systemHealth = MutableStateFlow<SystemHealthDto?>(null)
    val systemHealth: StateFlow<SystemHealthDto?> = _systemHealth.asStateFlow()

    private val _telegramConnection = MutableStateFlow<TelegramConnectionDto?>(null)
    val telegramConnection: StateFlow<TelegramConnectionDto?> = _telegramConnection.asStateFlow()

    private val _parsedApk = MutableStateFlow<ParsedApkMetadata?>(null)
    val parsedApk: StateFlow<ParsedApkMetadata?> = _parsedApk.asStateFlow()

    private val _uploadProgress = MutableStateFlow<Float?>(null)
    val uploadProgress: StateFlow<Float?> = _uploadProgress.asStateFlow()

    private val _generatedKeysBatch = MutableStateFlow<GenerateKeysResultDto?>(null)
    val generatedKeysBatch: StateFlow<GenerateKeysResultDto?> = _generatedKeysBatch.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    init {
        if (currentUid.isNotBlank()) {
            verifyOwnerSession()
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun clearGeneratedKeysBatch() {
        _generatedKeysBatch.value = null
    }

    fun clearParsedApk() {
        _parsedApk.value = null
        _uploadProgress.value = null
    }

    fun verifyOwnerSession() {
        if (currentUid.isBlank()) {
            _ownerVerified.value = false
            _accessState.value = OwnerAccessUiState.SignedOut
            return
        }
        viewModelScope.launch {
            _accessState.value = OwnerAccessUiState.Verifying
            ownerRepo.verifyOwnerAccess().onSuccess { access ->
                if (access.isOwner) {
                    _ownerVerified.value = true
                    _accessState.value = OwnerAccessUiState.Verified(
                        uid = access.uid,
                        email = access.email.ifBlank { currentEmail },
                        expiresAtEpochMs = access.expiresAtEpochMs
                    )
                    refreshOperationalMetrics()
                } else {
                    _ownerVerified.value = false
                    _accessState.value = OwnerAccessUiState.Denied("Account lacks Owner privileges.")
                }
            }.onFailure { err ->
                _ownerVerified.value = false
                _accessState.value = OwnerAccessUiState.Denied(
                    err.localizedMessage ?: "Owner verification denied."
                )
            }
        }
    }

    fun bootstrapOwner(secret: String) {
        viewModelScope.launch {
            _isBusy.value = true
            ownerRepo.bootstrapOwner(secret).onSuccess {
                _statusBanner.value = "Owner claim provisioned cleanly."
                verifyOwnerSession()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Bootstrap rejected."
            }
            _isBusy.value = false
        }
    }

    fun refreshOperationalMetrics() {
        if (!_ownerVerified.value) return
        viewModelScope.launch {
            ownerRepo.fetchDashboardStats().onSuccess { _dashboardStats.value = it }
            ownerRepo.fetchSystemHealth().onSuccess { _systemHealth.value = it }
        }
    }

    fun checkTelegramConnection() {
        viewModelScope.launch {
            _isBusy.value = true
            ownerRepo.checkTelegramConnection().onSuccess {
                _telegramConnection.value = it
                _statusBanner.value = if (it.connected && it.channelReachable) {
                    "Connected to @${it.botUsername} & update channel."
                } else {
                    it.error ?: "Telegram bot/channel check completed with warnings."
                }
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Telegram check failed."
            }
            _isBusy.value = false
        }
    }

    fun inspectApkUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            ownerRepo.inspectAndValidateApk(uri).onSuccess { meta ->
                _parsedApk.value = meta
                _statusBanner.value = "Verified APK v${meta.versionName} (${meta.versionCode})."
            }.onFailure { err ->
                _parsedApk.value = null
                _statusBanner.value = err.localizedMessage ?: "APK inspection failed."
            }
            _isBusy.value = false
        }
    }

    fun uploadApkRelease(
        uri: Uri,
        releaseName: String,
        releaseNotes: String,
        channel: String,
        mandatoryUpdate: Boolean,
        minSupportedVersionCode: Int,
        autoPublish: Boolean
    ) {
        val meta = _parsedApk.value ?: run {
            _statusBanner.value = "Select and verify an APK file first."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _uploadProgress.value = 0f
            ownerRepo.uploadApkDraftAndQueueTransfer(
                apkUri = uri,
                apkMeta = meta,
                releaseName = releaseName,
                releaseNotes = releaseNotes,
                channel = channel,
                mandatoryUpdate = mandatoryUpdate,
                minimumSupportedVersionCode = minSupportedVersionCode,
                autoPublish = autoPublish,
                onUploadProgress = { p -> _uploadProgress.value = p }
            ).onSuccess { releaseId ->
                _statusBanner.value = "Release $releaseId uploaded and queued for Telegram storage."
                _parsedApk.value = null
                _uploadProgress.value = null
                refreshOperationalMetrics()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Release upload failed."
                _uploadProgress.value = null
            }
            _isBusy.value = false
        }
    }

    fun publishRelease(releaseId: String, mandatory: Boolean?, minCode: Int?) {
        runAction("Release published as active update.") {
            ownerRepo.publishRelease(releaseId, mandatory, minCode)
        }
    }

    fun disableRelease(releaseId: String) {
        runAction("Release disabled.") {
            ownerRepo.disableRelease(releaseId)
        }
    }

    fun setLatestRelease(releaseId: String, mandatory: Boolean?, minCode: Int?) {
        runAction("Latest release pointer updated.") {
            ownerRepo.setLatestRelease(releaseId, mandatory, minCode)
        }
    }

    fun processTelegramApk(releaseId: String) {
        runAction("Triggered Telegram APK validation & SHA-256 verification.") {
            ownerRepo.processTelegramApk(releaseId)
        }
    }

    fun retryReleaseJob(jobId: String) {
        runAction("Retried Telegram transfer job.") {
            ownerRepo.retryReleaseJob(jobId)
        }
    }

    fun generateLicenseKeys(
        quantity: Int,
        planId: String,
        planName: String,
        planType: String,
        quotaBytes: Long,
        durationDays: Int,
        fixedExpiresAtEpochMs: Long,
        paymentStatus: String,
        paymentAmountMmk: Long,
        note: String
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            ownerRepo.generateLicenseKeys(
                quantity = quantity,
                planId = planId,
                planName = planName,
                planType = planType,
                quotaBytes = quotaBytes,
                durationDays = durationDays,
                fixedExpiresAtEpochMs = fixedExpiresAtEpochMs,
                paymentStatus = paymentStatus,
                paymentAmountMmk = paymentAmountMmk,
                note = note
            ).onSuccess { batch ->
                _generatedKeysBatch.value = batch
                _statusBanner.value = "Generated ${batch.count} key(s) cleanly."
                refreshOperationalMetrics()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Key generation failed."
            }
            _isBusy.value = false
        }
    }

    fun revokeLicense(licenseId: String, reason: String, lockOnly: Boolean) {
        runAction(if (lockOnly) "License locked." else "License revoked.") {
            ownerRepo.revokeLicense(licenseId, reason, lockOnly)
        }
    }

    fun extendLicense(licenseId: String, days: Int) {
        runAction("Extended license by $days day(s).") {
            ownerRepo.extendLicense(licenseId, days)
        }
    }

    fun renewLicense(licenseId: String, days: Int, amountMmk: Long) {
        runAction("Renewed license for $days day(s).") {
            ownerRepo.renewLicense(licenseId, days, amountMmk)
        }
    }

    fun resetBinding(licenseId: String, clearTelegram: Boolean) {
        runAction("Reset binding on license.") {
            ownerRepo.resetLicenseBinding(licenseId, clearTelegram)
        }
    }

    fun updatePaymentStatus(
        customerId: String?,
        licenseId: String?,
        paymentStatus: String,
        amountMmk: Long?,
        notes: String?
    ) {
        runAction("Payment status updated to $paymentStatus.") {
            ownerRepo.updatePaymentStatus(customerId, licenseId, paymentStatus, amountMmk, notes)
        }
    }

    fun saveAppConfig(
        updatesEnabled: Boolean,
        mandatoryUpdate: Boolean,
        minSupportedCode: Int,
        relayBaseUrl: String,
        channelId: String,
        ticketTtlSec: Int
    ) {
        runAction("System update configuration saved.") {
            ownerRepo.updateAppConfig(
                updatesEnabled = updatesEnabled,
                mandatoryUpdate = mandatoryUpdate,
                minimumSupportedVersionCode = minSupportedCode,
                relayBaseUrl = relayBaseUrl,
                telegramChannelId = channelId,
                ticketTtlSeconds = ticketTtlSec
            )
        }
    }

    private fun runAction(successMessage: String, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            _isBusy.value = true
            block().onSuccess {
                _statusBanner.value = successMessage
                refreshOperationalMetrics()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Action failed."
            }
            _isBusy.value = false
        }
    }
}
