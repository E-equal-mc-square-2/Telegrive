package com.telegrive.licensegen

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.crypto.util.PrivateKeyInfoFactory
import org.bouncycastle.crypto.util.SubjectPublicKeyInfoFactory
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
enum class PlanType { MONTHLY, YEARLY, CUSTOM }

@Serializable
data class LicensePayload(
    val licenseId: String,
    val telegramUserId: Long,
    val quotaBytes: Long,
    val planName: String,
    val planType: PlanType,
    val issuedAtEpochMs: Long,
    val activatedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val version: Int = 1,
    val note: String = ""
) {
    fun canonicalSigningString(): String = listOf(
        "v=$version",
        "id=$licenseId",
        "uid=$telegramUserId",
        "quota=$quotaBytes",
        "plan=$planName",
        "type=${planType.name}",
        "iat=$issuedAtEpochMs",
        "act=$activatedAtEpochMs",
        "exp=$expiresAtEpochMs"
    ).joinToString("|")
}

@Serializable
data class SignedLicenseCertificate(
    val payload: LicensePayload,
    val signatureBase64: String
)

@Serializable
data class RevocationListPayload(
    val issuedAtEpochMs: Long,
    val revokedLicenseIds: List<String>,
    val version: Int = 1
) {
    fun canonicalSigningString(): String {
        val sortedIds = revokedLicenseIds.sorted().joinToString(",")
        return "rev_v=$version|iat=$issuedAtEpochMs|ids=$sortedIds"
    }
}

@Serializable
data class SignedRevocationList(
    val payload: RevocationListPayload,
    val signatureBase64: String
)

@Serializable
data class OwnerIssuedRecord(
    val certificate: SignedLicenseCertificate,
    val paymentAmountMmk: Long,
    val paymentReference: String,
    val customerTelegramHandle: String = "",
    val revoked: Boolean = false
)

@Serializable
data class OwnerKeyBundle(
    val privateKeyPkcs8Base64: String,
    val publicKeySpkiBase64: String
)

@Serializable
data class OwnerLedger(
    val records: List<OwnerIssuedRecord> = emptyList()
)

class OwnerLicenseManager(private val storageDir: File) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val compactJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val random = SecureRandom()

    private val keyFile = File(storageDir, "owner_keys.enc")
    private val ledgerFile = File(storageDir, "owner_records.enc")

    fun generateAndStoreKeyPair(passphrase: String): String {
        storageDir.mkdirs()
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(random))
        val pair = gen.generateKeyPair()
        val priv = pair.private as Ed25519PrivateKeyParameters
        val pub = pair.public as Ed25519PublicKeyParameters

        val privPkcs8 = PrivateKeyInfoFactory.createPrivateKeyInfo(priv).encoded
        val pubSpki = SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(pub).encoded

        val bundle = OwnerKeyBundle(
            privateKeyPkcs8Base64 = Base64.getEncoder().encodeToString(privPkcs8),
            publicKeySpkiBase64 = Base64.getEncoder().encodeToString(pubSpki)
        )
        writeEncrypted(keyFile, json.encodeToString(bundle), passphrase)
        return bundle.publicKeySpkiBase64
    }

    fun loadPublicKeyBase64(passphrase: String): String {
        val bundle = json.decodeFromString<OwnerKeyBundle>(readEncrypted(keyFile, passphrase))
        return bundle.publicKeySpkiBase64
    }

    fun issueLicense(
        passphrase: String,
        telegramUserId: Long,
        quotaBytes: Long,
        planName: String,
        planType: PlanType,
        durationDays: Int,
        paymentAmountMmk: Long,
        paymentReference: String,
        customerHandle: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): OwnerIssuedRecord {
        val bundle = json.decodeFromString<OwnerKeyBundle>(readEncrypted(keyFile, passphrase))
        val expiresMs = nowMs + durationDays.toLong() * 24L * 60L * 60L * 1000L
        val payload = LicensePayload(
            licenseId = "TGL-${UUID.randomUUID().toString().take(8).uppercase()}",
            telegramUserId = telegramUserId,
            quotaBytes = quotaBytes,
            planName = planName,
            planType = planType,
            issuedAtEpochMs = nowMs,
            activatedAtEpochMs = nowMs,
            expiresAtEpochMs = expiresMs
        )
        val sig = signString(payload.canonicalSigningString(), bundle.privateKeyPkcs8Base64)
        val cert = SignedLicenseCertificate(payload, sig)
        val record = OwnerIssuedRecord(
            certificate = cert,
            paymentAmountMmk = paymentAmountMmk,
            paymentReference = paymentReference,
            customerTelegramHandle = customerHandle
        )

        val currentLedger = loadLedger(passphrase)
        saveLedger(passphrase, currentLedger.copy(records = currentLedger.records + record))
        return record
    }

    fun renewLicense(
        passphrase: String,
        previousLicenseId: String,
        newQuotaBytes: Long? = null,
        newPlanName: String? = null,
        planType: PlanType,
        durationDays: Int,
        paymentAmountMmk: Long,
        paymentReference: String,
        nowMs: Long = System.currentTimeMillis()
    ): OwnerIssuedRecord {
        val ledger = loadLedger(passphrase)
        val prev = ledger.records.firstOrNull { it.certificate.payload.licenseId == previousLicenseId }
            ?: error("Previous license $previousLicenseId not found")
        val prevPayload = prev.certificate.payload

        val durationMs = durationDays.toLong() * 24L * 60L * 60L * 1000L
        // Renewal rule: before expiration -> extend existing expiration; after expiration -> start from new activation timestamp
        val newExpiresMs = if (prevPayload.expiresAtEpochMs > nowMs) {
            prevPayload.expiresAtEpochMs + durationMs
        } else {
            nowMs + durationMs
        }

        val bundle = json.decodeFromString<OwnerKeyBundle>(readEncrypted(keyFile, passphrase))
        val renewedPayload = LicensePayload(
            licenseId = "TGL-${UUID.randomUUID().toString().take(8).uppercase()}",
            telegramUserId = prevPayload.telegramUserId,
            quotaBytes = newQuotaBytes ?: prevPayload.quotaBytes,
            planName = newPlanName ?: prevPayload.planName,
            planType = planType,
            issuedAtEpochMs = nowMs,
            activatedAtEpochMs = nowMs,
            expiresAtEpochMs = newExpiresMs,
            note = "Renewal of $previousLicenseId"
        )
        val sig = signString(renewedPayload.canonicalSigningString(), bundle.privateKeyPkcs8Base64)
        val record = OwnerIssuedRecord(
            certificate = SignedLicenseCertificate(renewedPayload, sig),
            paymentAmountMmk = paymentAmountMmk,
            paymentReference = paymentReference,
            customerTelegramHandle = prev.customerTelegramHandle
        )
        saveLedger(passphrase, ledger.copy(records = ledger.records + record))
        return record
    }

    fun revokeAndExportList(
        passphrase: String,
        licenseId: String,
        nowMs: Long = System.currentTimeMillis()
    ): SignedRevocationList {
        val ledger = loadLedger(passphrase)
        val updated = ledger.records.map { rec ->
            if (rec.certificate.payload.licenseId == licenseId) rec.copy(revoked = true) else rec
        }
        saveLedger(passphrase, ledger.copy(records = updated))

        val revokedIds = updated.filter { it.revoked }.map { it.certificate.payload.licenseId }
        val payload = RevocationListPayload(issuedAtEpochMs = nowMs, revokedLicenseIds = revokedIds)
        val bundle = json.decodeFromString<OwnerKeyBundle>(readEncrypted(keyFile, passphrase))
        val sig = signString(payload.canonicalSigningString(), bundle.privateKeyPkcs8Base64)
        return SignedRevocationList(payload, sig)
    }

    fun listRecords(passphrase: String): List<OwnerIssuedRecord> = loadLedger(passphrase).records

    fun exportToken(cert: SignedLicenseCertificate): String {
        val raw = compactJson.encodeToString(cert).toByteArray(StandardCharsets.UTF_8)
        return "TGV1." + Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    fun exportBackup(passphrase: String, destination: File) {
        val raw = if (ledgerFile.exists()) readEncrypted(ledgerFile, passphrase) else json.encodeToString(OwnerLedger())
        writeEncrypted(destination, raw, passphrase)
    }

    private fun loadLedger(passphrase: String): OwnerLedger {
        if (!ledgerFile.exists()) return OwnerLedger()
        return json.decodeFromString(readEncrypted(ledgerFile, passphrase))
    }

    private fun saveLedger(passphrase: String, ledger: OwnerLedger) {
        storageDir.mkdirs()
        writeEncrypted(ledgerFile, json.encodeToString(ledger), passphrase)
    }

    private fun signString(message: String, privPkcs8Base64: String): String {
        val privBytes = Base64.getDecoder().decode(privPkcs8Base64)
        val privParams = PrivateKeyFactory.createKey(privBytes) as Ed25519PrivateKeyParameters
        val signer = Ed25519Signer()
        signer.init(true, privParams)
        val msgBytes = message.toByteArray(StandardCharsets.UTF_8)
        signer.update(msgBytes, 0, msgBytes.size)
        return Base64.getEncoder().encodeToString(signer.generateSignature())
    }

    private fun writeEncrypted(file: File, plaintext: String, passphrase: String) {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val key = deriveAesKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        file.writeBytes(salt + iv + encrypted)
    }

    private fun readEncrypted(file: File, passphrase: String): String {
        val all = file.readBytes()
        require(all.size > 28) { "Corrupted encrypted owner store" }
        val salt = all.copyOfRange(0, 16)
        val iv = all.copyOfRange(16, 28)
        val ciphertext = all.copyOfRange(28, all.size)
        val key = deriveAesKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 65_536, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }
}
