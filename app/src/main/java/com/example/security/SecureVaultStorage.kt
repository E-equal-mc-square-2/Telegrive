package com.example.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Manages App Lock (Biometric + PIN fallback), automatic lock timeout,
 * encrypted storage for active signed license & revocation list, and secure clipboard handling.
 */
class SecureVaultStorage(private val context: Context) {

    companion object {
        private const val PREFS_FILE = "telegrive_secure_vault"
        private const val KEY_PIN_HASH = "pin_hash_v1"
        private const val KEY_PIN_SALT = "pin_salt_v1"
        private const val KEY_LICENSE_JSON = "active_license_json"
        private const val KEY_REVOCATION_JSON = "revocation_list_json"
        private const val KEY_PURCHASE_HISTORY_JSON = "license_history_json"
        private const val KEY_STORAGE_CHANNEL_ID = "storage_channel_id"
        private const val KEY_LAST_ACTIVE_USER_ID = "last_telegram_user_id"
        private const val KEY_INSTALLATION_ID = "device_installation_id_v1"
    }

    private val prefs by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Throwable) {
            context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        }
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

    fun clearSessionBindings() {
        prefs.edit().remove(KEY_LAST_ACTIVE_USER_ID).apply()
    }

    /**
     * Copies sensitive data (license tokens, recovery keys) with Android 13+ IS_SENSITIVE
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
        title: String = "Unlock Telegrive",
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
