package com.example.data.repository

import com.example.data.local.PricingTierDao
import com.example.data.local.PricingTierEntity
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.LicenseStatus
import com.example.domain.model.PricingTier
import com.example.domain.model.SignedLicenseCertificate
import com.example.domain.model.SignedRevocationList
import com.example.security.Ed25519LicenseVerifier
import com.example.security.SecureVaultStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class LicenseRepository(private val vault: SecureVaultStorage) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _currentCertificate = MutableStateFlow<SignedLicenseCertificate?>(loadStoredCertificate())
    val currentCertificate: StateFlow<SignedLicenseCertificate?> = _currentCertificate.asStateFlow()

    private val _revokedIds = MutableStateFlow<Set<String>>(loadStoredRevokedIds())
    val revokedIds: StateFlow<Set<String>> = _revokedIds.asStateFlow()

    private val _history = MutableStateFlow<List<SignedLicenseCertificate>>(loadHistory())
    val history: StateFlow<List<SignedLicenseCertificate>> = _history.asStateFlow()

    private var customPublicKeyOverride: String? = null

    fun setPublicKeyForTesting(spkiBase64: String?) {
        customPublicKeyOverride = spkiBase64
    }

    private fun activePublicKey(): String =
        customPublicKeyOverride ?: Ed25519LicenseVerifier.configuredPublicKeyBase64()

    fun evaluateForUser(
        authenticatedUserId: Long?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): LicenseEvaluation {
        return Ed25519LicenseVerifier.evaluateLicense(
            certificate = _currentCertificate.value,
            authenticatedTelegramUserId = authenticatedUserId,
            revokedLicenseIds = _revokedIds.value,
            nowEpochMs = nowEpochMs,
            publicKeySpkiBase64 = activePublicKey()
        )
    }

    fun activateLicense(
        rawInput: String,
        authenticatedUserId: Long?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Result<LicenseEvaluation> {
        val parsed = Ed25519LicenseVerifier.parseCertificate(rawInput).getOrElse {
            return Result.failure(IllegalArgumentException("Invalid license format. Paste the full TGV1 token or signed JSON certificate."))
        }

        val evaluation = Ed25519LicenseVerifier.evaluateLicense(
            certificate = parsed,
            authenticatedTelegramUserId = authenticatedUserId,
            revokedLicenseIds = _revokedIds.value,
            nowEpochMs = nowEpochMs,
            publicKeySpkiBase64 = activePublicKey()
        )

        return when (evaluation.status) {
            LicenseStatus.INVALID -> Result.failure(
                SecurityException(evaluation.errorDetail ?: "License signature or account binding verification failed.")
            )
            LicenseStatus.REVOKED -> Result.failure(
                SecurityException(evaluation.errorDetail ?: "License has been revoked.")
            )
            LicenseStatus.EXPIRED -> {
                // Save expired cert for display on locked screen, but report expired state
                persistActiveCertificate(parsed)
                Result.success(evaluation)
            }
            LicenseStatus.ACTIVE, LicenseStatus.EXPIRING_SOON -> {
                persistActiveCertificate(parsed)
                appendToHistory(parsed)
                Result.success(evaluation)
            }
            LicenseStatus.UNLICENSED -> Result.failure(IllegalStateException("No license parsed"))
        }
    }

    fun importSignedRevocationList(rawJson: String): Result<Int> {
        val signed = runCatching {
            json.decodeFromString<SignedRevocationList>(rawJson.trim())
        }.getOrElse {
            return Result.failure(IllegalArgumentException("Malformed revocation list JSON."))
        }
        if (!Ed25519LicenseVerifier.verifyRevocationList(signed, activePublicKey())) {
            return Result.failure(SecurityException("Revocation list signature verification failed."))
        }
        val merged = (_revokedIds.value + signed.payload.revokedLicenseIds).toSet()
        _revokedIds.value = merged
        vault.saveRevocationListJson(json.encodeToString(signed))
        return Result.success(signed.payload.revokedLicenseIds.size)
    }

    fun restoreFromHistory(licenseId: String, authenticatedUserId: Long?): Result<LicenseEvaluation> {
        val match = _history.value.firstOrNull { it.payload.licenseId == licenseId }
            ?: return Result.failure(IllegalArgumentException("License $licenseId not found in local history."))
        val token = Ed25519LicenseVerifier.encodeCertificateToken(match)
        return activateLicense(token, authenticatedUserId)
    }

    fun clearLocalLicenseBinding() {
        _currentCertificate.value = null
        vault.saveLicenseJson(null)
    }

    fun markLicenseRevokedRemotely(licenseId: String) {
        if (licenseId.isBlank()) return
        _revokedIds.value = _revokedIds.value + licenseId
    }

    fun unmarkLicenseRevokedRemotely(licenseId: String) {
        if (licenseId.isBlank()) return
        _revokedIds.value = _revokedIds.value - licenseId
    }

    private fun persistActiveCertificate(cert: SignedLicenseCertificate) {
        _currentCertificate.value = cert
        vault.saveLicenseJson(json.encodeToString(cert))
    }

    private fun appendToHistory(cert: SignedLicenseCertificate) {
        val updated = (_history.value.filterNot { it.payload.licenseId == cert.payload.licenseId } + cert)
            .sortedByDescending { it.payload.issuedAtEpochMs }
        _history.value = updated
        vault.saveLicenseHistoryJson(json.encodeToString(updated))
    }

    private fun loadStoredCertificate(): SignedLicenseCertificate? {
        val raw = vault.loadLicenseJson() ?: return null
        return runCatching { json.decodeFromString<SignedLicenseCertificate>(raw) }.getOrNull()
    }

    private fun loadStoredRevokedIds(): Set<String> {
        val raw = vault.loadRevocationListJson() ?: return emptySet()
        return runCatching {
            json.decodeFromString<SignedRevocationList>(raw).payload.revokedLicenseIds.toSet()
        }.getOrDefault(emptySet())
    }

    private fun loadHistory(): List<SignedLicenseCertificate> {
        val raw = vault.loadLicenseHistoryJson() ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<SignedLicenseCertificate>>(raw)
        }.getOrDefault(emptyList())
    }
}

class PricingRepository(private val pricingDao: PricingTierDao) {

    val tiers: Flow<List<PricingTier>> = pricingDao.observeAllTiers().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun ensureSeeded() {
        val entities = DefaultPricingCatalog.initialTiers.mapIndexed { idx, tier ->
            tier.toEntity(sortOrder = idx)
        }
        pricingDao.upsertAll(entities)
    }

    suspend fun saveTier(tier: PricingTier, sortOrder: Int = 99) {
        pricingDao.upsert(tier.toEntity(sortOrder))
    }

    suspend fun resetDefaults() {
        val entities = DefaultPricingCatalog.initialTiers.mapIndexed { idx, tier ->
            tier.toEntity(sortOrder = idx)
        }
        pricingDao.upsertAll(entities)
    }

    suspend fun deleteTier(id: String) {
        pricingDao.deleteById(id)
    }

    private fun PricingTierEntity.toDomain() = PricingTier(
        id = id,
        label = label,
        quotaBytes = quotaBytes,
        monthlyPriceMmk = monthlyPriceMmk,
        yearlyDiscountPercent = yearlyDiscountPercent,
        promoLabel = promoLabel,
        promoDiscountPercent = promoDiscountPercent,
        customDurationDays = customDurationDays,
        customPriceMmk = customPriceMmk,
        isEnabled = isEnabled
    )

    private fun PricingTier.toEntity(sortOrder: Int) = PricingTierEntity(
        id = id,
        label = label,
        quotaBytes = quotaBytes,
        monthlyPriceMmk = monthlyPriceMmk,
        yearlyDiscountPercent = yearlyDiscountPercent,
        promoLabel = promoLabel,
        promoDiscountPercent = promoDiscountPercent,
        customDurationDays = customDurationDays,
        customPriceMmk = customPriceMmk,
        isEnabled = isEnabled,
        sortOrder = sortOrder
    )
}
