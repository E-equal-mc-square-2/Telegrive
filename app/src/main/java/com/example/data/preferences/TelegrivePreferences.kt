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
import com.example.domain.model.PriceAnnouncement
import com.example.domain.model.ViewLayoutMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.telegriveDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "telegrive_settings"
)

data class UserPreferencesState(
    val darkTheme: Boolean = true,
    val wifiOnlyUploads: Boolean = false,
    val wifiOnlyBackup: Boolean = true,
    val chargingOnlyBackup: Boolean = false,
    val autoBackupEnabled: Boolean = false,
    val backupVideos: Boolean = true,
    val autoBackupAllDeviceMedia: Boolean = true,
    val lastBackupRunMs: Long = 0L,
    val appLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = true,
    val autoLockTimeoutSeconds: Int = 60,
    val privateSpaceClientEncryption: Boolean = true,
    val viewLayoutMode: ViewLayoutMode = ViewLayoutMode.LIST,
    val autoDownloadPreviews: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val lastUpdateCheckEpochMs: Long = 0L,
    val updateChannelId: Long = 0L,
    val backendBaseUrl: String = BuildConfig.TELEGRIVE_BACKEND_BASE_URL
        .ifBlank { "https://asia-southeast1-gen-lang-client-0505668027.cloudfunctions.net" },
    val latestPriceAnnouncement: PriceAnnouncement? = null,
    val dismissedAnnouncementId: String = "",
    val performanceMode: Boolean = false,
    val updateChannel: String = "STABLE", // "STABLE" or "BETA"
    val updateManifestUrlStable: String = "",
    val updateManifestUrlBeta: String = "",
    val wifiOnlyUpdates: Boolean = false,
    val lastSeenVersionCode: Int = 0,
    val lastInstalledChangelog: String = "",
    val pendingCrashRollbackVersion: String = "",
    val shareBotUsername: String = "KilooDriveBot",
    val shareWebBaseUrl: String = "",
    val filesSortField: String = "CAPTURED_AT",
    val filesSortDirection: String = "DESC",
    val libraryResortedNoticeShown: Boolean = false,
    val appThemeStyle: String = "CLEAN_ORIGINAL", // "CLEAN_ORIGINAL" (default, no-lag) or "VIOLET_LIQUID_GLASS"
    val deVantaApiBaseUrl: String = "https://kiloo-ai.kilometresscp.workers.dev/v1",
    val deVantaSelectedModel: String = "charlotte-ai",
    val deVantaPermissionScope: String = "READ_ONLY", // OFF, READ_ONLY, READ_WRITE, FULL_WITH_CONFIRM
    val deVantaEnabled: Boolean = false
)

class TelegrivePreferences(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val WIFI_ONLY_UPLOADS = booleanPreferencesKey("wifi_only_uploads")
        val WIFI_ONLY_BACKUP = booleanPreferencesKey("wifi_only_backup")
        val CHARGING_ONLY_BACKUP = booleanPreferencesKey("charging_only_backup")
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val BACKUP_VIDEOS = booleanPreferencesKey("backup_videos")
        val AUTO_BACKUP_ALL_DEVICE_MEDIA = booleanPreferencesKey("auto_backup_all_device_media")
        val LAST_BACKUP_RUN_MS = longPreferencesKey("last_backup_run_ms")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val AUTO_LOCK_TIMEOUT_SECONDS = intPreferencesKey("auto_lock_timeout_seconds")
        val PRIVATE_SPACE_CLIENT_ENCRYPTION = booleanPreferencesKey("private_space_client_encryption")
        val VIEW_LAYOUT_MODE = stringPreferencesKey("view_layout_mode")
        val AUTO_DOWNLOAD_PREVIEWS = booleanPreferencesKey("auto_download_previews")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val LAST_UPDATE_CHECK_EPOCH_MS = longPreferencesKey("last_update_check_epoch_ms")
        val UPDATE_CHANNEL_ID = longPreferencesKey("update_channel_id")
        val BACKEND_BASE_URL = stringPreferencesKey("backend_base_url")
        val LATEST_PRICE_ANNOUNCEMENT_JSON = stringPreferencesKey("latest_price_announcement_json")
        val DISMISSED_ANNOUNCEMENT_ID = stringPreferencesKey("dismissed_announcement_id")
        val PERFORMANCE_MODE = booleanPreferencesKey("performance_mode")
        val UPDATE_CHANNEL = stringPreferencesKey("update_channel")
        val UPDATE_MANIFEST_URL_STABLE = stringPreferencesKey("update_manifest_url_stable")
        val UPDATE_MANIFEST_URL_BETA = stringPreferencesKey("update_manifest_url_beta")
        val WIFI_ONLY_UPDATES = booleanPreferencesKey("wifi_only_updates")
        val LAST_SEEN_VERSION_CODE = intPreferencesKey("last_seen_version_code")
        val LAST_INSTALLED_CHANGELOG = stringPreferencesKey("last_installed_changelog")
        val PENDING_CRASH_ROLLBACK_VERSION = stringPreferencesKey("pending_crash_rollback_version")
        val SHARE_BOT_USERNAME = stringPreferencesKey("share_bot_username")
        val SHARE_WEB_BASE_URL = stringPreferencesKey("share_web_base_url")
        val FILES_SORT_FIELD = stringPreferencesKey("files_sort_field")
        val FILES_SORT_DIRECTION = stringPreferencesKey("files_sort_direction")
        val LIBRARY_RESORTED_NOTICE_SHOWN = booleanPreferencesKey("library_resorted_notice_shown")
        val APP_THEME_STYLE = stringPreferencesKey("app_theme_style")
        val DEVANTA_API_BASE_URL = stringPreferencesKey("devanta_api_base_url")
        val DEVANTA_SELECTED_MODEL = stringPreferencesKey("devanta_selected_model")
        val DEVANTA_PERMISSION_SCOPE = stringPreferencesKey("devanta_permission_scope")
        val DEVANTA_ENABLED = booleanPreferencesKey("devanta_enabled")
    }

    private val announcementJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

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
            backupVideos = prefs[Keys.BACKUP_VIDEOS] ?: true,
            autoBackupAllDeviceMedia = prefs[Keys.AUTO_BACKUP_ALL_DEVICE_MEDIA] ?: true,
            lastBackupRunMs = prefs[Keys.LAST_BACKUP_RUN_MS] ?: 0L,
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
            updateChannelId = prefs[Keys.UPDATE_CHANNEL_ID] ?: 0L,
            backendBaseUrl = prefs[Keys.BACKEND_BASE_URL]?.takeIf { it.isNotBlank() } ?: defaultBackendBaseUrl,
            latestPriceAnnouncement = prefs[Keys.LATEST_PRICE_ANNOUNCEMENT_JSON]?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { announcementJson.decodeFromString<PriceAnnouncement>(raw) }.getOrNull()
            },
            dismissedAnnouncementId = prefs[Keys.DISMISSED_ANNOUNCEMENT_ID] ?: "",
            performanceMode = prefs[Keys.PERFORMANCE_MODE] ?: false,
            updateChannel = prefs[Keys.UPDATE_CHANNEL]?.takeIf { it == "BETA" || it == "STABLE" } ?: "STABLE",
            updateManifestUrlStable = prefs[Keys.UPDATE_MANIFEST_URL_STABLE] ?: "",
            updateManifestUrlBeta = prefs[Keys.UPDATE_MANIFEST_URL_BETA] ?: "",
            wifiOnlyUpdates = prefs[Keys.WIFI_ONLY_UPDATES] ?: false,
            lastSeenVersionCode = prefs[Keys.LAST_SEEN_VERSION_CODE] ?: 0,
            lastInstalledChangelog = prefs[Keys.LAST_INSTALLED_CHANGELOG] ?: "",
            pendingCrashRollbackVersion = prefs[Keys.PENDING_CRASH_ROLLBACK_VERSION] ?: "",
            shareBotUsername = prefs[Keys.SHARE_BOT_USERNAME]?.takeIf { it.isNotBlank() } ?: "KilooDriveBot",
            shareWebBaseUrl = prefs[Keys.SHARE_WEB_BASE_URL] ?: "",
            filesSortField = prefs[Keys.FILES_SORT_FIELD]?.takeIf { it.isNotBlank() } ?: "CAPTURED_AT",
            filesSortDirection = prefs[Keys.FILES_SORT_DIRECTION]?.takeIf { it == "ASC" || it == "DESC" } ?: "DESC",
            libraryResortedNoticeShown = prefs[Keys.LIBRARY_RESORTED_NOTICE_SHOWN] ?: false,
            appThemeStyle = prefs[Keys.APP_THEME_STYLE]?.takeIf {
                it == "CLEAN_ORIGINAL" || it == "VIOLET_LIQUID_GLASS"
            } ?: "CLEAN_ORIGINAL",
            deVantaApiBaseUrl = prefs[Keys.DEVANTA_API_BASE_URL]?.takeIf { it.isNotBlank() }
                ?: "https://kiloo-ai.kilometresscp.workers.dev/v1",
            deVantaSelectedModel = prefs[Keys.DEVANTA_SELECTED_MODEL]?.takeIf { it.isNotBlank() }
                ?: "charlotte-ai",
            deVantaPermissionScope = prefs[Keys.DEVANTA_PERMISSION_SCOPE]?.takeIf {
                it == "OFF" || it == "READ_ONLY" || it == "READ_WRITE" || it == "FULL_WITH_CONFIRM"
            } ?: "READ_ONLY",
            deVantaEnabled = prefs[Keys.DEVANTA_ENABLED] ?: false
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

    suspend fun setAutoBackupAllDeviceMedia(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.AUTO_BACKUP_ALL_DEVICE_MEDIA] = enabled }
    }

    suspend fun setLastBackupRunMs(epochMs: Long) {
        context.telegriveDataStore.edit { it[Keys.LAST_BACKUP_RUN_MS] = epochMs }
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

    suspend fun setUpdateChannelId(channelId: Long) {
        context.telegriveDataStore.edit { it[Keys.UPDATE_CHANNEL_ID] = channelId }
    }

    suspend fun setBackendBaseUrl(url: String) {
        context.telegriveDataStore.edit {
            it[Keys.BACKEND_BASE_URL] = url.trim().trimEnd('/')
        }
    }

    suspend fun setLatestPriceAnnouncement(announcement: PriceAnnouncement?) {
        context.telegriveDataStore.edit { prefs ->
            if (announcement == null) {
                prefs.remove(Keys.LATEST_PRICE_ANNOUNCEMENT_JSON)
            } else {
                prefs[Keys.LATEST_PRICE_ANNOUNCEMENT_JSON] = announcementJson.encodeToString(announcement)
            }
        }
    }

    suspend fun dismissPriceAnnouncement(announcementId: String) {
        if (announcementId.isBlank()) return
        context.telegriveDataStore.edit {
            it[Keys.DISMISSED_ANNOUNCEMENT_ID] = announcementId
        }
    }

    suspend fun setPerformanceMode(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.PERFORMANCE_MODE] = enabled }
    }

    suspend fun setUpdateChannel(channel: String) {
        val normalized = if (channel.equals("BETA", ignoreCase = true)) "BETA" else "STABLE"
        context.telegriveDataStore.edit { it[Keys.UPDATE_CHANNEL] = normalized }
    }

    suspend fun setUpdateManifestUrlStable(url: String) {
        context.telegriveDataStore.edit { it[Keys.UPDATE_MANIFEST_URL_STABLE] = url.trim() }
    }

    suspend fun setUpdateManifestUrlBeta(url: String) {
        context.telegriveDataStore.edit { it[Keys.UPDATE_MANIFEST_URL_BETA] = url.trim() }
    }

    suspend fun setWifiOnlyUpdates(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.WIFI_ONLY_UPDATES] = enabled }
    }

    suspend fun setLastSeenVersionCode(versionCode: Int) {
        context.telegriveDataStore.edit { it[Keys.LAST_SEEN_VERSION_CODE] = versionCode }
    }

    suspend fun setLastInstalledChangelog(changelog: String) {
        context.telegriveDataStore.edit { it[Keys.LAST_INSTALLED_CHANGELOG] = changelog }
    }

    suspend fun setPendingCrashRollbackVersion(versionLabel: String) {
        context.telegriveDataStore.edit { it[Keys.PENDING_CRASH_ROLLBACK_VERSION] = versionLabel }
    }

    suspend fun setShareEndpoints(botUsername: String, webBaseUrl: String) {
        context.telegriveDataStore.edit {
            it[Keys.SHARE_BOT_USERNAME] = botUsername.trim().removePrefix("@").ifBlank { "KilooDriveBot" }
            it[Keys.SHARE_WEB_BASE_URL] = webBaseUrl.trim().trimEnd('/')
        }
    }

    suspend fun setFilesSort(field: String, direction: String) {
        context.telegriveDataStore.edit {
            it[Keys.FILES_SORT_FIELD] = field
            it[Keys.FILES_SORT_DIRECTION] = if (direction.equals("ASC", ignoreCase = true)) "ASC" else "DESC"
        }
    }

    suspend fun setLibraryResortedNoticeShown(shown: Boolean) {
        context.telegriveDataStore.edit { it[Keys.LIBRARY_RESORTED_NOTICE_SHOWN] = shown }
    }

    suspend fun setAppThemeStyle(style: String) {
        val normalized = if (style == "VIOLET_LIQUID_GLASS") "VIOLET_LIQUID_GLASS" else "CLEAN_ORIGINAL"
        context.telegriveDataStore.edit { it[Keys.APP_THEME_STYLE] = normalized }
    }

    suspend fun setDeVantaConfig(baseUrl: String, selectedModel: String, scope: String, enabled: Boolean) {
        context.telegriveDataStore.edit {
            it[Keys.DEVANTA_API_BASE_URL] = baseUrl.trim().trimEnd('/').ifBlank { "https://kiloo-ai.kilometresscp.workers.dev/v1" }
            it[Keys.DEVANTA_SELECTED_MODEL] = selectedModel.trim().ifBlank { "charlotte-ai" }
            it[Keys.DEVANTA_PERMISSION_SCOPE] = when (scope) {
                "OFF", "READ_ONLY", "READ_WRITE", "FULL_WITH_CONFIRM" -> scope
                else -> "READ_ONLY"
            }
            it[Keys.DEVANTA_ENABLED] = enabled
        }
    }

    suspend fun setDeVantaEnabled(enabled: Boolean) {
        context.telegriveDataStore.edit { it[Keys.DEVANTA_ENABLED] = enabled }
    }

    suspend fun setDeVantaModel(model: String) {
        context.telegriveDataStore.edit { it[Keys.DEVANTA_SELECTED_MODEL] = model.trim().ifBlank { "charlotte-ai" } }
    }

    suspend fun setDeVantaScope(scope: String) {
        val normalized = when (scope) {
            "OFF", "READ_ONLY", "READ_WRITE", "FULL_WITH_CONFIRM" -> scope
            else -> "READ_ONLY"
        }
        context.telegriveDataStore.edit { it[Keys.DEVANTA_PERMISSION_SCOPE] = normalized }
    }
}
