package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.domain.model.ViewLayoutMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.telegriveDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "telegrive_settings"
)

data class UserPreferencesState(
    val darkTheme: Boolean = true,
    val wifiOnlyUploads: Boolean = false,
    val wifiOnlyBackup: Boolean = true,
    val chargingOnlyBackup: Boolean = false,
    val autoBackupEnabled: Boolean = false,
    val backupVideos: Boolean = false,
    val appLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = true,
    val autoLockTimeoutSeconds: Int = 60,
    val privateSpaceClientEncryption: Boolean = true,
    val viewLayoutMode: ViewLayoutMode = ViewLayoutMode.LIST,
    val autoDownloadPreviews: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val lastUpdateCheckEpochMs: Long = 0L,
    val backendBaseUrl: String = BuildConfig.TELEGRIVE_BACKEND_BASE_URL
        .ifBlank { "https://asia-southeast1-gen-lang-client-0505668027.cloudfunctions.net" }
)

class TelegrivePreferences(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val WIFI_ONLY_UPLOADS = booleanPreferencesKey("wifi_only_uploads")
        val WIFI_ONLY_BACKUP = booleanPreferencesKey("wifi_only_backup")
        val CHARGING_ONLY_BACKUP = booleanPreferencesKey("charging_only_backup")
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val BACKUP_VIDEOS = booleanPreferencesKey("backup_videos")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val AUTO_LOCK_TIMEOUT_SECONDS = intPreferencesKey("auto_lock_timeout_seconds")
        val PRIVATE_SPACE_CLIENT_ENCRYPTION = booleanPreferencesKey("private_space_client_encryption")
        val VIEW_LAYOUT_MODE = stringPreferencesKey("view_layout_mode")
        val AUTO_DOWNLOAD_PREVIEWS = booleanPreferencesKey("auto_download_previews")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val LAST_UPDATE_CHECK_EPOCH_MS = longPreferencesKey("last_update_check_epoch_ms")
        val BACKEND_BASE_URL = stringPreferencesKey("backend_base_url")
    }

    private val defaultBackendBaseUrl: String
        get() = BuildConfig.TELEGRIVE_BACKEND_BASE_URL
            .ifBlank { "https://asia-southeast1-gen-lang-client-0505668027.cloudfunctions.net" }

    val state: Flow<UserPreferencesState> = context.telegriveDataStore.data.map { prefs ->
        UserPreferencesState(
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            wifiOnlyUploads = prefs[Keys.WIFI_ONLY_UPLOADS] ?: false,
            wifiOnlyBackup = prefs[Keys.WIFI_ONLY_BACKUP] ?: true,
            chargingOnlyBackup = prefs[Keys.CHARGING_ONLY_BACKUP] ?: false,
            autoBackupEnabled = prefs[Keys.AUTO_BACKUP_ENABLED] ?: false,
            backupVideos = prefs[Keys.BACKUP_VIDEOS] ?: false,
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: true,
            autoLockTimeoutSeconds = prefs[Keys.AUTO_LOCK_TIMEOUT_SECONDS] ?: 60,
            privateSpaceClientEncryption = prefs[Keys.PRIVATE_SPACE_CLIENT_ENCRYPTION] ?: true,
            viewLayoutMode = prefs[Keys.VIEW_LAYOUT_MODE]?.let {
                runCatching { ViewLayoutMode.valueOf(it) }.getOrNull()
            } ?: ViewLayoutMode.LIST,
            autoDownloadPreviews = prefs[Keys.AUTO_DOWNLOAD_PREVIEWS] ?: true,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            lastUpdateCheckEpochMs = prefs[Keys.LAST_UPDATE_CHECK_EPOCH_MS] ?: 0L,
            backendBaseUrl = prefs[Keys.BACKEND_BASE_URL]?.takeIf { it.isNotBlank() } ?: defaultBackendBaseUrl
        )
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setWifiOnlyUploads(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.WIFI_ONLY_UPLOADS] = enabled }
    }

    suspend fun setWifiOnlyBackup(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.WIFI_ONLY_BACKUP] = enabled }
    }

    suspend fun setChargingOnlyBackup(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.CHARGING_ONLY_BACKUP] = enabled }
    }

    suspend fun setAutoBackupEnabled(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.AUTO_BACKUP_ENABLED] = enabled }
    }

    suspend fun setBackupVideos(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.BACKUP_VIDEOS] = enabled }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setAutoLockTimeoutSeconds(seconds: Int) {
        context.telegriveDataStore.edit { it[Keys.AUTO_LOCK_TIMEOUT_SECONDS] = seconds }
    }

    suspend fun setPrivateSpaceClientEncryption(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.PRIVATE_SPACE_CLIENT_ENCRYPTION] = enabled }
    }

    suspend fun setViewLayoutMode(mode: ViewLayoutMode) {
        context.telegriveDataStore.edit { it[Keys.VIEW_LAYOUT_MODE] = mode.name }
    }

    suspend fun setAutoDownloadPreviews(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.AUTO_DOWNLOAD_PREVIEWS] = enabled }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setLastUpdateCheckEpochMs(epochMs: Long) {
        context.telegriveDataStore.edit { it[Keys.LAST_UPDATE_CHECK_EPOCH_MS] = epochMs }
    }

    suspend fun setBackendBaseUrl(url: String) {
        context.telegriveDataStore.edit {
            it[Keys.BACKEND_BASE_URL] = url.trim().trimEnd('/')
        }
    }
}
