package com.example.data.repository

import com.example.data.local.PricingTierDao
import com.example.data.local.PricingTierEntity
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.LicenseStatus
import com.example.domain.model.PricingTier
import com.example.domain.model.SignedLicenseCertificate
import com.example.domain.model.SignedRevocationList
import com.example.domain.model.TelegriveConstants
import com.example.security.Ed25519LicenseVerifier
import com.example.security.Ed25519OfflineKeyIssuer
import com.example.security.KeyCheckReport
import com.example.security.OfflineIssuedKeyRecord
import com.example.security.OfflineKeyIssueRequest
import com.example.security.OfflineKeypairBundle
import com.example.security.SecureVaultStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class LocalActivationRecord(
    val licenseId: String,
    val accountKey: String,
    val activatedAtEpochMs: Long,
    val deviceIdHash: String,
    val planName: String,
    val statusLabel: String
)

class LicenseRepository(private val vault: SecureVaultStorage) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _currentCertificate = MutableStateFlow<SignedLicenseCertificate?>(loadStoredCertificate())
    val currentCertificate: StateFlow<SignedLicenseCertificate?> = _currentCertificate.asStateFlow()

    private val _revokedIds = MutableStateFlow<Set<String>>(loadStoredRevokedIds() + loadOfflineRevokedIds())
    val revokedIds: StateFlow<Set<String>> = _revokedIds.asStateFlow()

    private val _history = MutableStateFlow<List<SignedLicenseCertificate>>(loadHistory())
    val history: StateFlow<List<SignedLicenseCertificate>> = _history.asStateFlow()

    private val _offlineIssuedKeys = MutableStateFlow<List<OfflineIssuedKeyRecord>>(loadOfflineLedger())
    val offlineIssuedKeys: StateFlow<List<OfflineIssuedKeyRecord>> = _offlineIssuedKeys.asStateFlow()

    private val _ownerOfflinePublicKeySpki = MutableStateFlow<String?>(vault.loadOwnerOfflinePublicKey())
    val ownerOfflinePublicKeySpki: StateFlow<String?> = _ownerOfflinePublicKeySpki.asStateFlow()

    private val _localActivations = MutableStateFlow<Map<String, LocalActivationRecord>>(loadLocalActivations())
    val localActivations: StateFlow<Map<String, LocalActivationRecord>> = _localActivations.asStateFlow()

    private var customPublicKeyOverride: String? = null
    var allowLocalVaultPublicKey: Boolean = true

    fun setPublicKeyForTesting(spkiBase64: String?) {
        customPublicKeyOverride = spkiBase64
    }

    private fun activePublicKey(): String =
        customPublicKeyOverride ?: Ed25519LicenseVerifier.configuredPublicKeyBase64()

    private fun additionalTrustedKeys(): List<String> {
        if (customPublicKeyOverride != null || !allowLocalVaultPublicKey) return emptyList()
        return listOfNotNull(_ownerOfflinePublicKeySpki.value?.takeIf { it.isNotBlank() })
    }

    fun hasOwnerOfflinePrivateKey(): Boolean = !vault.loadOwnerOfflinePrivateKey().isNullOrBlank()

    fun isKeystoreProtected(): Boolean = vault.isKeystoreBacked()

    fun activeExportablePublicKeySpki(): String =
        _ownerOfflinePublicKeySpki.value?.takeIf { it.isNotBlank() }
            ?: Ed25519LicenseVerifier.configuredPublicKeyBase64()

    fun generateOwnerOfflineKeypair(ownerUserId: Long = TelegriveConstants.OWNER_TELEGRAM_USER_ID): OfflineKeypairBundle {
        if (!TelegriveConstants.isOwnerUserId(ownerUserId)) {
            throw SecurityException("Owner keypair generation requires authenticated Owner Telegram account.")
        }
        val bundle = Ed25519OfflineKeyIssuer.generateKeypair()
        vault.saveOwnerOfflineSigningKeypair(bundle.privateKeyPkcs8Base64, bundle.publicKeySpkiBase64)
        _ownerOfflinePublicKeySpki.value = bundle.publicKeySpkiBase64
        return bundle
    }

    fun importOwnerOfflinePrivateKey(
        privateKeyPkcs8Base64: String,
        ownerUserId: Long = TelegriveConstants.OWNER_TELEGRAM_USER_ID
    ): Result<String> {
        if (!TelegriveConstants.isOwnerUserId(ownerUserId)) {
            return Result.failure(SecurityException("Owner authentication required to import private signing key."))
        }
        val spkiResult = Ed25519OfflineKeyIssuer.derivePublicKeySpki(privateKeyPkcs8Base64)
        spkiResult.onSuccess { pubSpki ->
            vault.saveOwnerOfflineSigningKeypair(privateKeyPkcs8Base64, pubSpki)
            _ownerOfflinePublicKeySpki.value = pubSpki
        }
        return spkiResult
    }

    fun exportEncryptedOwnerKeyBackup(
        passphrase: String,
        ownerUserId: Long = TelegriveConstants.OWNER_TELEGRAM_USER_ID
    ): Result<String> {
        if (!TelegriveConstants.isOwnerUserId(ownerUserId)) {
            return Result.failure(SecurityException("Owner authentication required to back up private key."))
        }
        val priv = vault.loadOwnerOfflinePrivateKey()
            ?: return Result.failure(IllegalStateException("No owner private signing key is currently stored."))
        return Ed25519OfflineKeyIssuer.exportEncryptedPrivateKeyBackup(priv, passphrase)
    }

    fun importEncryptedOwnerKeyBackup(
        backupToken: String,
        passphrase: String,
        ownerUserId: Long = TelegriveConstants.OWNER_TELEGRAM_USER_ID
    ): Result<String> {
        if (!TelegriveConstants.isOwnerUserId(ownerUserId)) {
            return Result.failure(SecurityException("Owner authentication required to restore private key backup."))
        }
        val bundleResult = Ed25519OfflineKeyIssuer.importEncryptedPrivateKeyBackup(backupToken, passphrase)
        return bundleResult.map { bundle ->
            vault.saveOwnerOfflineSigningKeypair(bundle.privateKeyPkcs8Base64, bundle.publicKeySpkiBase64)
            _ownerOfflinePublicKeySpki.value = bundle.publicKeySpkiBase64
            bundle.publicKeySpkiBase64
        }
    }

    fun issueOfflinePhoneBoundKey(
        request: OfflineKeyIssueRequest,
        ownerUserId: Long? = null
    ): Result<OfflineIssuedKeyRecord> {
        if (ownerUserId != null && !TelegriveConstants.isOwnerUserId(ownerUserId)) {
            return Result.failure(
                SecurityException("Owner authentication is required before signing licenses.")
            )
        }
        val priv = vault.loadOwnerOfflinePrivateKey()
            ?: return Result.failure(
                IllegalStateException("Private signing key is unavailable. Generate or restore an Ed25519 private key in Key Management.")
            )
        val issued = Ed25519OfflineKeyIssuer.issueOfflineLicense(priv, request)
        issued.onSuccess { record ->
            val updated = (listOf(record) + _offlineIssuedKeys.value.filterNot { it.licenseId == record.licenseId })
                .sortedByDescending { it.issuedAtEpochMs }
            _offlineIssuedKeys.value = updated
            vault.saveOfflineIssuedLedgerJson(json.encodeToString(updated))
        }
        return issued
    }

    fun inspectKeyForOwner(
        rawInput: String,
        testPhoneNumber: String?,
        testTelegramUserId: Long? = null
    ): KeyCheckReport {
        return Ed25519OfflineKeyIssuer.inspectAndVerifyKey(
            rawTokenOrBase64 = rawInput,
            testPhoneNumber = testPhoneNumber,
            revokedLicenseIds = _revokedIds.value,
            additionalTrustedPublicKeys = additionalTrustedKeys(),
            currentInstallationId = vault.getOrCreateInstallationId(),
            testTelegramUserId = testTelegramUserId
        )
    }

    fun toggleOfflineIssuedRevocation(licenseId: String, revoke: Boolean) {
        val updatedLedger = _offlineIssuedKeys.value.map { rec ->
            if (rec.licenseId == licenseId) rec.copy(revoked = revoke) else rec
        }
        _offlineIssuedKeys.value = updatedLedger
        vault.saveOfflineIssuedLedgerJson(json.encodeToString(updatedLedger))

        val offlineRevoked = loadOfflineRevokedIds().toMutableSet()
        if (revoke) offlineRevoked.add(licenseId) else offlineRevoked.remove(licenseId)
        vault.saveOfflineRevokedIdsJson(json.encodeToString(offlineRevoked.toList()))
        _revokedIds.value = loadStoredRevokedIds() + offlineRevoked
    }

    fun evaluateForUser(
        authenticatedUserId: Long?,
        nowEpochMs: Long = System.currentTimeMillis(),
        authenticatedPhoneNumber: String? = null
    ): LicenseEvaluation {
        return Ed25519LicenseVerifier.evaluateLicense(
            certificate = _currentCertificate.value,
            authenticatedTelegramUserId = authenticatedUserId,
            revokedLicenseIds = _revokedIds.value,
            nowEpochMs = nowEpochMs,
            publicKeySpkiBase64 = activePublicKey(),
            authenticatedPhoneNumber = authenticatedPhoneNumber,
            currentInstallationId = vault.getOrCreateInstallationId(),
            additionalTrustedPublicKeys = additionalTrustedKeys()
        )
    }

    fun activateLicense(
        rawInput: String,
        authenticatedUserId: Long?,
        nowEpochMs: Long = System.currentTimeMillis(),
        authenticatedPhoneNumber: String? = null
    ): Result<LicenseEvaluation> {
        val parsed = Ed25519LicenseVerifier.parseCertificate(
            rawInput = rawInput,
            requirePrefixedToken = true
        ).getOrElse { err ->
            return Result.failure(
                IllegalArgumentException(err.localizedMessage ?: "Invalid license format. Paste the full KDV1 token.")
            )
        }

        val installId = vault.getOrCreateInstallationId()
        val evaluation = Ed25519LicenseVerifier.evaluateLicense(
            certificate = parsed,
            authenticatedTelegramUserId = authenticatedUserId,
            revokedLicenseIds = _revokedIds.value,
            nowEpochMs = nowEpochMs,
            publicKeySpkiBase64 = activePublicKey(),
            authenticatedPhoneNumber = authenticatedPhoneNumber,
            currentInstallationId = installId,
            additionalTrustedPublicKeys = additionalTrustedKeys()
        )

        return when (evaluation.status) {
            LicenseStatus.INVALID_SIGNATURE,
            LicenseStatus.DEVICE_MISMATCH,
            LicenseStatus.ACCOUNT_MISMATCH,
            LicenseStatus.INVALID -> Result.failure(
                SecurityException(evaluation.errorDetail ?: evaluation.status.label)
            )
            LicenseStatus.REVOKED -> Result.failure(
                SecurityException(evaluation.errorDetail ?: "License has been revoked.")
            )
            LicenseStatus.EXPIRED -> {
                persistActiveCertificate(parsed, evaluation.status.badgeLabel, nowEpochMs)
                Result.failure(
                    SecurityException(evaluation.errorDetail ?: "This license certificate has expired.")
                )
            }
            LicenseStatus.ACTIVE, LicenseStatus.EXPIRING_SOON -> {
                val accountIdentity = buildAccountIdentity(
                    authenticatedUserId = authenticatedUserId,
                    authenticatedPhoneNumber = authenticatedPhoneNumber,
                    installationId = installId
                )
                val existingActivation = _localActivations.value[parsed.payload.licenseId]
                if (existingActivation != null && existingActivation.accountKey != accountIdentity) {
                    return Result.failure(
                        SecurityException(
                            "Duplicate activation blocked: license ${parsed.payload.licenseId} was already activated by another account on this device."
                        )
                    )
                }

                val activationRecord = LocalActivationRecord(
                    licenseId = parsed.payload.licenseId,
                    accountKey = accountIdentity,
                    activatedAtEpochMs = existingActivation?.activatedAtEpochMs ?: nowEpochMs,
                    deviceIdHash = Ed25519OfflineKeyIssuer.hashInstallationId(installId),
                    planName = parsed.payload.planName,
                    statusLabel = evaluation.status.badgeLabel
                )
                val updatedMap = _localActivations.value.toMutableMap().apply {
                    put(parsed.payload.licenseId, activationRecord)
                }
                _localActivations.value = updatedMap
                vault.saveLocalActivationsJson(json.encodeToString(updatedMap))

                persistActiveCertificate(parsed, evaluation.status.badgeLabel, activationRecord.activatedAtEpochMs)
                appendToHistory(parsed)
                Result.success(evaluation)
            }
            LicenseStatus.UNLICENSED -> Result.failure(IllegalStateException("No license parsed"))
        }
    }

    private fun buildAccountIdentity(
        authenticatedUserId: Long?,
        authenticatedPhoneNumber: String?,
        installationId: String
    ): String {
        if (authenticatedUserId != null && authenticatedUserId > 0L) {
            return "uid:$authenticatedUserId"
        }
        val phoneHash = Ed25519OfflineKeyIssuer.hashNormalizedPhone(authenticatedPhoneNumber.orEmpty())
        if (phoneHash.isNotEmpty()) {
            return "phone:$phoneHash"
        }
        return "dev:${Ed25519OfflineKeyIssuer.hashInstallationId(installationId)}"
    }

    fun importSignedRevocationList(rawJson: String): Result<Int> {
        val signed = runCatching {
            json.decodeFromString<SignedRevocationList>(rawJson.trim())
        }.getOrElse {
            return Result.failure(IllegalArgumentException("Malformed revocation list JSON."))
        }
        val verifierKeys = listOf(activePublicKey()) + additionalTrustedKeys()
        if (verifierKeys.none { Ed25519LicenseVerifier.verifyRevocationList(signed, it) }) {
            return Result.failure(SecurityException("Revocation list signature verification failed."))
        }
        val merged = (_revokedIds.value + signed.payload.revokedLicenseIds).toSet()
        _revokedIds.value = merged
        vault.saveRevocationListJson(json.encodeToString(signed))
        return Result.success(signed.payload.revokedLicenseIds.size)
    }

    fun restoreFromHistory(
        licenseId: String,
        authenticatedUserId: Long?,
        authenticatedPhoneNumber: String? = null
    ): Result<LicenseEvaluation> {
        val match = _history.value.firstOrNull { it.payload.licenseId == licenseId }
            ?: return Result.failure(IllegalArgumentException("License $licenseId not found in local history."))
        val token = Ed25519LicenseVerifier.encodeCertificateToken(match)
        return activateLicense(token, authenticatedUserId, authenticatedPhoneNumber = authenticatedPhoneNumber)
    }

    fun clearLocalLicenseBinding() {
        _currentCertificate.value = null
        vault.saveLicenseJson(null)
    }

    fun clearLocalActivationsForTesting() {
        _localActivations.value = emptyMap()
        vault.saveLocalActivationsJson("{}")
    }

    fun markLicenseRevokedRemotely(licenseId: String) {
        if (licenseId.isBlank()) return
        _revokedIds.value = _revokedIds.value + licenseId
    }

    fun unmarkLicenseRevokedRemotely(licenseId: String) {
        if (licenseId.isBlank()) return
        _revokedIds.value = _revokedIds.value - licenseId
    }

    private fun persistActiveCertificate(
        cert: SignedLicenseCertificate,
        statusLabel: String,
        activatedAtEpochMs: Long
    ) {
        _currentCertificate.value = cert
        vault.saveLicenseJson(json.encodeToString(cert))
        vault.saveActiveLicenseMetadata(statusLabel, activatedAtEpochMs)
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

    private fun loadOfflineRevokedIds(): Set<String> {
        val raw = vault.loadOfflineRevokedIdsJson() ?: return emptySet()
        return runCatching {
            json.decodeFromString<List<String>>(raw).toSet()
        }.getOrDefault(emptySet())
    }

    private fun loadHistory(): List<SignedLicenseCertificate> {
        val raw = vault.loadLicenseHistoryJson() ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<SignedLicenseCertificate>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun loadOfflineLedger(): List<OfflineIssuedKeyRecord> {
        val raw = vault.loadOfflineIssuedLedgerJson() ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<OfflineIssuedKeyRecord>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun loadLocalActivations(): Map<String, LocalActivationRecord> {
        val raw = vault.loadLocalActivationsJson() ?: return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, LocalActivationRecord>>(raw)
        }.getOrDefault(emptyMap())
    }
}

class PricingRepository(private val pricingDao: PricingTierDao) {

    val tiers: Flow<List<PricingTier>> = pricingDao.observeAllTiers().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun ensureSeeded() {
        val existing = pricingDao.getAllSnapshot()
        if (existing.isEmpty()) {
            val entities = DefaultPricingCatalog.initialTiers.mapIndexed { idx, tier ->
                tier.toEntity(sortOrder = idx)
            }
            pricingDao.upsertAll(entities)
        } else {
            val existingIds = existing.map { it.id }.toSet()
            val missing = DefaultPricingCatalog.initialTiers.mapIndexedNotNull { idx, tier ->
                if (tier.id !in existingIds) tier.toEntity(sortOrder = idx) else null
            }
            if (missing.isNotEmpty()) {
                pricingDao.upsertAll(missing)
            }
        }
    }

    suspend fun applyRemoteCatalog(tiers: List<PricingTier>) {
        if (tiers.isEmpty()) return
        val entities = tiers.mapIndexed { idx, tier ->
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
