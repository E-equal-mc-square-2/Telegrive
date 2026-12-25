package com.example.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Manages App Lock (Biometric + PIN fallback), automatic lock timeout,
 * Android Keystore-backed encrypted storage for owner Ed25519 signing keys,
 * active signed license, activation metadata, local duplicate-activation registry,
 * revocation list, and secure clipboard handling.
 */
class SecureVaultStorage(private val context: Context) {

    companion object {
        private const val PREFS_FILE = "telegrive_secure_vault"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEYSTORE_SIGNING_WRAP_ALIAS = "kiloodrive_owner_signing_wrap_v1"
        private const val WRAPPED_PRIV_PREFIX = "KSWRAP1."

        private const val KEY_PIN_HASH = "pin_hash_v1"
        private const val KEY_PIN_SALT = "pin_salt_v1"
        private const val KEY_LICENSE_JSON = "active_license_json"
        private const val KEY_LICENSE_STATUS_LABEL = "active_license_status_v1"
        private const val KEY_LICENSE_ACTIVATED_AT = "active_license_activated_at_v1"
        private const val KEY_REVOCATION_JSON = "revocation_list_json"
        private const val KEY_PURCHASE_HISTORY_JSON = "license_history_json"
        private const val KEY_LOCAL_ACTIVATIONS_JSON = "local_activation_registry_v1"
        private const val KEY_STORAGE_CHANNEL_ID = "storage_channel_id"
        private const val KEY_LAST_ACTIVE_USER_ID = "last_telegram_user_id"
        private const val KEY_LAST_ACTIVE_PHONE = "last_telegram_phone_v1"
        private const val KEY_INSTALLATION_ID = "device_installation_id_v1"
        private const val KEY_OWNER_OFFLINE_PRIV = "owner_offline_ed25519_priv_v1"
        private const val KEY_OWNER_OFFLINE_PUB = "owner_offline_ed25519_pub_v1"
        private const val KEY_OFFLINE_LEDGER_JSON = "owner_offline_ledger_v1"
        private const val KEY_OFFLINE_REVOKED_JSON = "offline_revoked_ids_v1"
        private const val KEY_CHARLOTTE_PAIR_CODE = "owner_charlotte_pair_code_v2"
        private const val KEY_CHARLOTTE_DEVICE_ID = "owner_charlotte_device_id_v2"
        private const val KEY_CHARLOTTE_DEVICE_LABEL = "owner_charlotte_device_label_v2"
        private const val KEY_CHARLOTTE_ENABLED = "owner_charlotte_enabled_v2"
        private const val KEY_CHARLOTTE_ACTION_LOG = "owner_charlotte_action_log_v2"
        private const val KEY_DEVANTA_API_KEY = "user_devanta_api_key_v1"
        private const val KEY_DEVANTA_MODELS_CACHE_JSON = "user_devanta_models_cache_v1"
        private const val KEY_DEVANTA_ACTION_LOG_JSON = "user_devanta_action_log_v1"
    }

    @Volatile
    private var usingEncryptedPrefs: Boolean = false

    @Volatile
    private var usingHardwareKeystoreWrap: Boolean = false

    private val prefs by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val encrypted = EncryptedSharedPreferences.create(
                context,
                PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            usingEncryptedPrefs = true
            encrypted
        } catch (_: Throwable) {
            usingEncryptedPrefs = false
            context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        }
    }

    /**
     * Ensures prefs lazy init has run and checks whether Android Keystore protection is active.
     */
    fun isKeystoreBacked(): Boolean {
        prefs
        return usingEncryptedPrefs || usingHardwareKeystoreWrap
    }

    fun getOrCreateInstallationId(): String {
        val existing = prefs.getString(KEY_INSTALLATION_ID, null)?.trim()
        if (!existing.isNullOrBlank()) return existing
        val generated = "tgv_inst_" + java.util.UUID.randomUUID().toString().replace("-", "")
        prefs.edit().putString(KEY_INSTALLATION_ID, generated).apply()
        return generated
    }

    fun hasPinConfigured(): Boolean = !prefs.getString(KEY_PIN_HASH, null).isNullOrBlank()

    fun setPin(pin: String) {
        require(pin.length >= 4) { "PIN must be at least 4 digits" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashPin(pin, salt)
        prefs.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .apply()
    }

    fun verifyPin(pin: String): Boolean {
        val saltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val hashB64 = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expected = Base64.decode(hashB64, Base64.NO_WRAP)
        val actual = hashPin(pin, salt)
        return MessageDigest.isEqual(expected, actual)
    }

    fun clearPin() {
        prefs.edit().remove(KEY_PIN_HASH).remove(KEY_PIN_SALT).apply()
    }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 65_536, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun saveLicenseJson(json: String?) {
        prefs.edit().apply {
            if (json == null) remove(KEY_LICENSE_JSON) else putString(KEY_LICENSE_JSON, json)
        }.apply()
    }

    fun loadLicenseJson(): String? = prefs.getString(KEY_LICENSE_JSON, null)

    fun saveActiveLicenseMetadata(statusLabel: String, activatedAtEpochMs: Long) {
        prefs.edit()
            .putString(KEY_LICENSE_STATUS_LABEL, statusLabel)
            .putLong(KEY_LICENSE_ACTIVATED_AT, activatedAtEpochMs)
            .apply()
    }

    fun loadLastLicenseStatusLabel(): String? = prefs.getString(KEY_LICENSE_STATUS_LABEL, null)

    fun loadLastActivationTimestamp(): Long = prefs.getLong(KEY_LICENSE_ACTIVATED_AT, 0L)

    fun saveLocalActivationsJson(json: String) {
        prefs.edit().putString(KEY_LOCAL_ACTIVATIONS_JSON, json).apply()
    }

    fun loadLocalActivationsJson(): String? = prefs.getString(KEY_LOCAL_ACTIVATIONS_JSON, null)

    fun saveRevocationListJson(json: String?) {
        prefs.edit().apply {
            if (json == null) remove(KEY_REVOCATION_JSON) else putString(KEY_REVOCATION_JSON, json)
        }.apply()
    }

    fun loadRevocationListJson(): String? = prefs.getString(KEY_REVOCATION_JSON, null)

    fun saveLicenseHistoryJson(json: String) {
        prefs.edit().putString(KEY_PURCHASE_HISTORY_JSON, json).apply()
    }

    fun loadLicenseHistoryJson(): String? = prefs.getString(KEY_PURCHASE_HISTORY_JSON, null)

    fun saveStorageChannelId(userId: Long, channelId: Long) {
        prefs.edit().putLong("${KEY_STORAGE_CHANNEL_ID}_$userId", channelId).apply()
    }

    fun loadStorageChannelId(userId: Long): Long {
        return prefs.getLong("${KEY_STORAGE_CHANNEL_ID}_$userId", 0L)
    }

    fun saveLastTelegramUserId(userId: Long) {
        prefs.edit().putLong(KEY_LAST_ACTIVE_USER_ID, userId).apply()
    }

    fun loadLastTelegramUserId(): Long = prefs.getLong(KEY_LAST_ACTIVE_USER_ID, 0L)

    fun saveLastTelegramPhone(phone: String?) {
        prefs.edit().apply {
            if (phone.isNullOrBlank()) remove(KEY_LAST_ACTIVE_PHONE) else putString(KEY_LAST_ACTIVE_PHONE, phone.trim())
        }.apply()
    }

    fun loadLastTelegramPhone(): String? = prefs.getString(KEY_LAST_ACTIVE_PHONE, null)

    fun saveOwnerOfflineSigningKeypair(privateKeyPkcs8Base64: String, publicKeySpkiBase64: String) {
        val cleanPriv = privateKeyPkcs8Base64.trim()
        val wrapped = wrapWithAndroidKeystore(cleanPriv)
        if (wrapped == null) {
            Log.w("SecureVaultStorage", "AndroidKeyStore wrap unavailable; falling back to preferences storage.")
        }
        val storedPriv = wrapped ?: cleanPriv
        prefs.edit()
            .putString(KEY_OWNER_OFFLINE_PRIV, storedPriv)
            .putString(KEY_OWNER_OFFLINE_PUB, publicKeySpkiBase64.trim())
            .apply()
    }

    fun loadOwnerOfflinePrivateKey(): String? {
        val stored = prefs.getString(KEY_OWNER_OFFLINE_PRIV, null) ?: return null
        return if (stored.startsWith(WRAPPED_PRIV_PREFIX)) {
            unwrapWithAndroidKeystore(stored)
        } else {
            stored
        }
    }

    fun loadOwnerOfflinePublicKey(): String? = prefs.getString(KEY_OWNER_OFFLINE_PUB, null)

    fun clearOwnerOfflineSigningKeypair() {
        prefs.edit()
            .remove(KEY_OWNER_OFFLINE_PRIV)
            .remove(KEY_OWNER_OFFLINE_PUB)
            .apply()
    }

    fun saveOfflineIssuedLedgerJson(json: String) {
        prefs.edit().putString(KEY_OFFLINE_LEDGER_JSON, json).apply()
    }

    fun loadOfflineIssuedLedgerJson(): String? = prefs.getString(KEY_OFFLINE_LEDGER_JSON, null)

    fun saveOfflineRevokedIdsJson(json: String) {
        prefs.edit().putString(KEY_OFFLINE_REVOKED_JSON, json).apply()
    }

    fun loadOfflineRevokedIdsJson(): String? = prefs.getString(KEY_OFFLINE_REVOKED_JSON, null)

    fun saveCharlottePairing(deviceId: String, deviceLabel: String, pairToken: String, enabled: Boolean) {
        prefs.edit()
            .putString(KEY_CHARLOTTE_DEVICE_ID, deviceId.trim())
            .putString(KEY_CHARLOTTE_DEVICE_LABEL, deviceLabel.trim())
            .putString(KEY_CHARLOTTE_PAIR_CODE, pairToken.trim())
            .putBoolean(KEY_CHARLOTTE_ENABLED, enabled)
            .apply()
    }

    fun loadCharlotteDeviceId(): String = prefs.getString(KEY_CHARLOTTE_DEVICE_ID, "").orEmpty()

    fun loadCharlotteDeviceLabel(): String = prefs.getString(KEY_CHARLOTTE_DEVICE_LABEL, "").orEmpty()

    fun loadCharlottePairToken(): String = prefs.getString(KEY_CHARLOTTE_PAIR_CODE, "").orEmpty()

    fun isCharlotteDirectEnabled(): Boolean = prefs.getBoolean(KEY_CHARLOTTE_ENABLED, false)

    fun setCharlotteDirectEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CHARLOTTE_ENABLED, enabled).apply()
    }

    fun disconnectAndClearCharlotte() {
        prefs.edit()
            .putBoolean(KEY_CHARLOTTE_ENABLED, false)
            .remove(KEY_CHARLOTTE_PAIR_CODE)
            .remove(KEY_CHARLOTTE_DEVICE_ID)
            .remove(KEY_CHARLOTTE_DEVICE_LABEL)
            .apply()
    }

    fun saveCharlotteActionLogJson(json: String) {
        prefs.edit().putString(KEY_CHARLOTTE_ACTION_LOG, json).apply()
    }

    fun loadCharlotteActionLogJson(): String? = prefs.getString(KEY_CHARLOTTE_ACTION_LOG, null)

    fun saveDeVantaApiKey(apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) {
            deleteDeVantaApiKey()
            return
        }
        val wrapped = wrapWithAndroidKeystore(clean)
        prefs.edit().putString(KEY_DEVANTA_API_KEY, wrapped ?: clean).apply()
    }

    fun loadDeVantaApiKey(): String? {
        val stored = prefs.getString(KEY_DEVANTA_API_KEY, null) ?: return null
        return if (stored.startsWith(WRAPPED_PRIV_PREFIX)) {
            unwrapWithAndroidKeystore(stored)
        } else {
            stored
        }
    }

    fun hasDeVantaApiKey(): Boolean = !loadDeVantaApiKey().isNullOrBlank()

    fun deleteDeVantaApiKey() {
        prefs.edit().remove(KEY_DEVANTA_API_KEY).apply()
    }

    fun saveDeVantaModelsCacheJson(json: String) {
        prefs.edit().putString(KEY_DEVANTA_MODELS_CACHE_JSON, json).apply()
    }

    fun loadDeVantaModelsCacheJson(): String? = prefs.getString(KEY_DEVANTA_MODELS_CACHE_JSON, null)

    fun saveDeVantaActionLogJson(json: String) {
        prefs.edit().putString(KEY_DEVANTA_ACTION_LOG_JSON, json).apply()
    }

    fun loadDeVantaActionLogJson(): String? = prefs.getString(KEY_DEVANTA_ACTION_LOG_JSON, null)

    fun clearSessionBindings() {
        prefs.edit()
            .remove(KEY_LAST_ACTIVE_USER_ID)
            .remove(KEY_LAST_ACTIVE_PHONE)
            .apply()
    }

    private fun getOrCreateKeystoreWrapKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = ks.getKey(KEYSTORE_SIGNING_WRAP_ALIAS, null) as? SecretKey
            if (existing != null) {
                usingHardwareKeystoreWrap = true
                return existing
            }
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_SIGNING_WRAP_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            usingHardwareKeystoreWrap = true
            keyGenerator.generateKey()
        } catch (_: Throwable) {
            null
        }
    }

    private fun wrapWithAndroidKeystore(plaintext: String): String? {
        return try {
            val key = getOrCreateKeystoreWrapKey() ?: return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val plainBytes = plaintext.toByteArray(StandardCharsets.UTF_8)
            val ct = cipher.doFinal(plainBytes)
            plainBytes.fill(0)
            val combined = ByteArray(1 + iv.size + ct.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(ct, 0, combined, 1 + iv.size, ct.size)
            WRAPPED_PRIV_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Throwable) {
            null
        }
    }

    private fun unwrapWithAndroidKeystore(wrapped: String): String? {
        return try {
            val key = getOrCreateKeystoreWrapKey() ?: return null
            val encoded = wrapped.removePrefix(WRAPPED_PRIV_PREFIX)
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 14) return null
            val ivLen = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLen) return null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ct = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plainBytes = cipher.doFinal(ct)
            val result = String(plainBytes, StandardCharsets.UTF_8)
            plainBytes.fill(0)
            result
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Copies sensitive data (license tokens, public keys) with Android 13+ IS_SENSITIVE
     * clipboard flag so the OS hides it from clipboard previews.
     */
    fun copySensitiveToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        clipboard.setPrimaryClip(clip)
    }
}

object BiometricHelper {
    fun canAuthenticate(context: Context): Boolean {
        val mgr = BiometricManager.from(context)
        val result = mgr.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
        )
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun prompt(
        activity: FragmentActivity,
        title: String = "Unlock KilooDrive",
        subtitle: String = "Confirm your identity to access your private cloud",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val biometricPrompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString())
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .build()
        biometricPrompt.authenticate(promptInfo)
    }
}
