package com.tufein.valkyr.data.local

import com.tufein.valkyr.data.model.DebridProvider
import com.tufein.valkyr.util.TorrentConstants
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tufein.valkyr.util.Constants
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

val Context.dataStore by preferencesDataStore(
    name = Constants.SETTINGS_DATASTORE_NAME,
    produceMigrations = { listOf(SettingsTypeMigration()) }
)

object SettingsKeys {
    val DOWNLOAD_DIRECTORY = stringPreferencesKey("download_directory")
    val SEPARATE_BY_CONSOLE = booleanPreferencesKey("separate_by_console")
    val LIMIT_SPEED = floatPreferencesKey("limit_speed")
    val AUTO_UNZIP = booleanPreferencesKey("auto_unzip")
    val CONCURRENT_DOWNLOADS = intPreferencesKey("concurrent_downloads")
    val METADATA_TIMEOUT_S = intPreferencesKey("metadata_timeout_s")
    /** Rows per search in the library; 0 = no limit. */
    val MAX_SEARCH_RESULTS = intPreferencesKey("max_search_results")
    val CONSOLE_DOWNLOAD_DIRECTORIES = stringSetPreferencesKey("console_download_directories")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    /** A [com.tufein.valkyr.ui.common.GamepadLayout] name: how the pad's buttons are labelled. */
    val GAMEPAD_LAYOUT = stringPreferencesKey("gamepad_layout")
    /** The pad reports its face buttons the other way round: act on A/B and X/Y swapped. */
    val SWAP_FACE_BUTTONS = booleanPreferencesKey("swap_face_buttons")
    val ACCENT_COLOR = stringPreferencesKey("accent_color")
    val FAVORITE_LANGUAGES = stringSetPreferencesKey("favorite_languages")
    val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    /** Legacy toggle (before [DEBRID_PROVIDER]); still read so an old "on" maps to TorBox. */
    val TORBOX_ENABLED = booleanPreferencesKey("torbox_enabled")
    /** A [DebridProvider] name. */
    val DEBRID_PROVIDER = stringPreferencesKey("debrid_provider")
    val TORBOX_API_KEY = stringPreferencesKey("torbox_api_key")
    val REAL_DEBRID_API_KEY = stringPreferencesKey("realdebrid_api_key")
    /** SAF tree URI of the ES-DE application data directory ("Configure ES-DE" in Settings). */
    val ESDE_DIRECTORY = stringPreferencesKey("esde_directory")
    /** SAF tree URI of iiSU's `iiSULauncher` data directory ("Configure iiSU" in Settings). */
    val IISU_DIRECTORY = stringPreferencesKey("iisu_directory")
    /** Master switch "Use RomM" (default on): off = no RomM network call anywhere, the URL and token stay saved. */
    val ROMM_ENABLED = booleanPreferencesKey("romm_enabled")
    val ROMM_URL = stringPreferencesKey("romm_url")
    val ROMM_TOKEN = stringPreferencesKey("romm_token")
    val ROMM_AUTO_UPLOAD = booleanPreferencesKey("romm_auto_upload")
    /** `consoleId:platformId` entries, like [CONSOLE_DOWNLOAD_DIRECTORIES]. */
    val ROMM_PLATFORM_MAP = stringSetPreferencesKey("romm_platform_map")
    /** SAF tree URI of the emulator saves folder synced with RomM (RetroArch: `saves`). */
    val SAVE_SYNC_SAVES_DIR = stringPreferencesKey("save_sync_saves_dir")
    /** SAF tree URI of the emulator save-states folder synced with RomM (RetroArch: `states`). */
    val SAVE_SYNC_STATES_DIR = stringPreferencesKey("save_sync_states_dir")
    /** Sync saves and states when the app opens or comes back to the front. */
    val SAVE_SYNC_AUTO = booleanPreferencesKey("save_sync_auto")
    /** `consoleId:epochMillis` of the last finished source scan per console (library overview). */
    val CONSOLE_SCANNED_AT = stringSetPreferencesKey("console_scanned_at")
    /** SHA-256 (hex) of the RomM server certificate the user chose to trust (self-signed HTTPS). */
    val ROMM_TRUST_FINGERPRINT = stringPreferencesKey("romm_trust_fingerprint")
    /** Mark games that are already on the RomM server in the library. */
    val ROMM_MARK_GAMES = booleanPreferencesKey("romm_mark_games")
    /** Also sync deletions of saves (a save removed on one side is removed on the other). */
    val SAVE_SYNC_DELETIONS = booleanPreferencesKey("save_sync_deletions")
    /** Sync saves in the background (periodic job) without opening the app. */
    val SAVE_SYNC_BACKGROUND = booleanPreferencesKey("save_sync_background")
    val SAVE_SYNC_BG_INTERVAL_H = intPreferencesKey("save_sync_bg_interval_h")
    val SAVE_SYNC_BG_WIFI_ONLY = booleanPreferencesKey("save_sync_bg_wifi_only")
    val SAVE_SYNC_BG_CHARGING = booleanPreferencesKey("save_sync_bg_charging")
    /** Downloads wait for Wi-Fi / the charger / the night window. */
    val DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
    val DOWNLOAD_CHARGING_ONLY = booleanPreferencesKey("download_charging_only")
    val DOWNLOAD_NIGHT_ONLY = booleanPreferencesKey("download_night_only")
    /** Night window as minutes after midnight. */
    val DOWNLOAD_NIGHT_START = intPreferencesKey("download_night_start")
    val DOWNLOAD_NIGHT_END = intPreferencesKey("download_night_end")
    /** The update check also offers pre-releases (alpha / beta). */
    val UPDATE_PRE_RELEASES = booleanPreferencesKey("update_pre_releases")
}

/** Language tags are upper-cased ISO codes ("EN", "ES"), matching how files are tagged. */
fun defaultFavoriteLanguages(): Set<String> =
    setOf(Locale.getDefault().language.uppercase(Locale.ROOT), "EN").filter { it.length in 2..3 }.toSet()

@Singleton
class SettingsDataStore @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    val downloadDirectory: Flow<String> = context.dataStore.data.map { 
        it[SettingsKeys.DOWNLOAD_DIRECTORY] ?: "" 
    }
    val separateByConsole: Flow<Boolean> = context.dataStore.data.map { 
        it[SettingsKeys.SEPARATE_BY_CONSOLE] ?: true 
    }
    val limitSpeed: Flow<Float> = context.dataStore.data.map { 
        it[SettingsKeys.LIMIT_SPEED] ?: Float.POSITIVE_INFINITY 
    }
    val autoUnzip: Flow<Boolean> = context.dataStore.data.map { 
        it[SettingsKeys.AUTO_UNZIP] ?: true 
    }
    /** Seconds to wait for a magnet's metadata (rescan and direct torrent download) before giving up. */
    val metadataTimeoutSeconds: Flow<Int> = context.dataStore.data.map {
        it[SettingsKeys.METADATA_TIMEOUT_S] ?: TorrentConstants.DEFAULT_METADATA_TIMEOUT_S
    }
    val concurrentDownloads: Flow<Int> = context.dataStore.data.map { 
        it[SettingsKeys.CONCURRENT_DOWNLOADS] ?: Constants.DEFAULT_CONCURRENT_DOWNLOADS 
    }
    /** Rows a library search returns before "Load more"; 0 = no limit. */
    val maxSearchResults: Flow<Int> = context.dataStore.data.map {
        it[SettingsKeys.MAX_SEARCH_RESULTS] ?: Constants.DEFAULT_MAX_SEARCH_RESULTS
    }
    val themeMode: Flow<String> = context.dataStore.data.map { it[SettingsKeys.THEME_MODE] ?: "SYSTEM" }
    val gamepadLayout: Flow<String> = context.dataStore.data.map { it[SettingsKeys.GAMEPAD_LAYOUT] ?: "" }
    val swapFaceButtons: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.SWAP_FACE_BUTTONS] ?: false }
    val accentColor: Flow<String> = context.dataStore.data.map { it[SettingsKeys.ACCENT_COLOR] ?: "" }
    /** Language tags shown first in the filter; defaults to the device language plus English. */
    val favoriteLanguages: Flow<Set<String>> = context.dataStore.data.map {
        it[stringSetPreferencesKey(PersonalPreferences.prefix(it) + "favorite_languages")] ?: defaultFavoriteLanguages()
    }
    /** Null until DataStore has been read, so the shell is not flashed before the onboarding decision. */
    val onboardingDone: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.ONBOARDING_DONE] ?: false }
    /** Torrent downloads go through this debrid service instead of libtorrent (NONE = direct). */
    val debridProvider: Flow<DebridProvider> = context.dataStore.data.map {
        it[SettingsKeys.DEBRID_PROVIDER]?.let(DebridProvider::fromName)
            ?: if (it[SettingsKeys.TORBOX_ENABLED] == true) DebridProvider.TORBOX else DebridProvider.NONE
    }
    val torboxApiKey: Flow<String> = context.dataStore.data.map { it[SettingsKeys.TORBOX_API_KEY] ?: "" }
    val realDebridApiKey: Flow<String> = context.dataStore.data.map { it[SettingsKeys.REAL_DEBRID_API_KEY] ?: "" }
    val esdeDirectory: Flow<String> = context.dataStore.data.map { it[SettingsKeys.ESDE_DIRECTORY] ?: "" }
    val iisuDirectory: Flow<String> = context.dataStore.data.map { it[SettingsKeys.IISU_DIRECTORY] ?: "" }
    val rommEnabled: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.ROMM_ENABLED] ?: true }
    /** The saved address, whatever the switch says (see [com.tufein.valkyr.util.RommSwitch]). */
    val rommUrl: Flow<String> = context.dataStore.data.map { it[SettingsKeys.ROMM_URL] ?: "" }
    val rommToken: Flow<String> = context.dataStore.data.map { it[SettingsKeys.ROMM_TOKEN] ?: "" }
    val rommAutoUpload: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.ROMM_AUTO_UPLOAD] ?: false }
    val saveSyncSavesDir: Flow<String> = context.dataStore.data.map { it[SettingsKeys.SAVE_SYNC_SAVES_DIR] ?: "" }
    val saveSyncStatesDir: Flow<String> = context.dataStore.data.map { it[SettingsKeys.SAVE_SYNC_STATES_DIR] ?: "" }
    val saveSyncAuto: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.SAVE_SYNC_AUTO] ?: false }
    val rommTrustFingerprint: Flow<String> = context.dataStore.data.map { it[SettingsKeys.ROMM_TRUST_FINGERPRINT] ?: "" }
    val rommMarkGames: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.ROMM_MARK_GAMES] ?: true }
    val saveSyncDeletions: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.SAVE_SYNC_DELETIONS] ?: false }
    val saveSyncBackground: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.SAVE_SYNC_BACKGROUND] ?: false }
    val saveSyncBgIntervalHours: Flow<Int> = context.dataStore.data.map { it[SettingsKeys.SAVE_SYNC_BG_INTERVAL_H] ?: 6 }
    val saveSyncBgWifiOnly: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.SAVE_SYNC_BG_WIFI_ONLY] ?: true }
    val saveSyncBgCharging: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.SAVE_SYNC_BG_CHARGING] ?: false }
    val downloadWifiOnly: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.DOWNLOAD_WIFI_ONLY] ?: false }
    val downloadChargingOnly: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.DOWNLOAD_CHARGING_ONLY] ?: false }
    val downloadNightOnly: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.DOWNLOAD_NIGHT_ONLY] ?: false }
    val downloadNightStart: Flow<Int> = context.dataStore.data.map { it[SettingsKeys.DOWNLOAD_NIGHT_START] ?: 23 * 60 }
    val downloadNightEnd: Flow<Int> = context.dataStore.data.map { it[SettingsKeys.DOWNLOAD_NIGHT_END] ?: 7 * 60 }
    val updatePreReleases: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.UPDATE_PRE_RELEASES] ?: false }
    /** consoleId → RomM platform id. */
    val rommPlatformMap: Flow<Map<String, Int>> = context.dataStore.data.map { preferences ->
        (preferences[SettingsKeys.ROMM_PLATFORM_MAP] ?: emptySet()).mapNotNull {
            val parts = it.split(":", limit = 2).takeIf { parts -> parts.size == 2 } ?: return@mapNotNull null
            parts[1].toIntOrNull()?.let { id -> parts[0] to id }
        }.toMap()
    }
    /** consoleId → epoch millis of its last source scan. */
    val consoleScannedAt: Flow<Map<String, Long>> = context.dataStore.data.map { preferences ->
        (preferences[SettingsKeys.CONSOLE_SCANNED_AT] ?: emptySet()).mapNotNull {
            val (key, value) = it.split(":", limit = 2).takeIf { parts -> parts.size == 2 } ?: return@mapNotNull null
            value.toLongOrNull()?.let { millis -> key to millis }
        }.toMap()
    }
    val consoleDownloadDirectories: Flow<Map<String, String>> = context.dataStore.data.map { preferences ->
        (preferences[SettingsKeys.CONSOLE_DOWNLOAD_DIRECTORIES] ?: emptySet()).mapNotNull {
            val parts = it.split(":", limit = 2).takeIf { parts -> parts.size == 2 } ?: return@mapNotNull null
            parts[0] to parts[1]
        }.toMap()
    }

    suspend fun updateDownloadDirectory(path: String) = context.dataStore.edit { it[SettingsKeys.DOWNLOAD_DIRECTORY] = path }
    suspend fun setSeparateByConsole(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.SEPARATE_BY_CONSOLE] = enabled }
    suspend fun setLimitSpeed(limit: Float) = context.dataStore.edit { it[SettingsKeys.LIMIT_SPEED] = limit}
    suspend fun setAutoUnzip(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.AUTO_UNZIP] = enabled }
    suspend fun setMetadataTimeoutSeconds(seconds: Int) = context.dataStore.edit { it[SettingsKeys.METADATA_TIMEOUT_S] = seconds }
    suspend fun setConcurrentDownloads(count: Int) = context.dataStore.edit { it[SettingsKeys.CONCURRENT_DOWNLOADS] = count }
    suspend fun setMaxSearchResults(max: Int) = context.dataStore.edit { it[SettingsKeys.MAX_SEARCH_RESULTS] = max }
    suspend fun setThemeMode(mode: String) = context.dataStore.edit { it[SettingsKeys.THEME_MODE] = mode }
    suspend fun setGamepadLayout(layout: String) = context.dataStore.edit { it[SettingsKeys.GAMEPAD_LAYOUT] = layout }
    suspend fun setSwapFaceButtons(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.SWAP_FACE_BUTTONS] = enabled }
    suspend fun setAccentColor(hex: String) = context.dataStore.edit { it[SettingsKeys.ACCENT_COLOR] = hex }
    suspend fun setFavoriteLanguages(tags: Set<String>) = context.dataStore.edit { it[stringSetPreferencesKey(PersonalPreferences.prefix(it) + "favorite_languages")] = tags }
    suspend fun setOnboardingDone(done: Boolean) = context.dataStore.edit { it[SettingsKeys.ONBOARDING_DONE] = done }
    suspend fun setDebridProvider(provider: DebridProvider) = context.dataStore.edit { it[SettingsKeys.DEBRID_PROVIDER] = provider.name }
    suspend fun setTorboxApiKey(key: String) = context.dataStore.edit { it[SettingsKeys.TORBOX_API_KEY] = key.trim() }
    suspend fun setRealDebridApiKey(key: String) = context.dataStore.edit { it[SettingsKeys.REAL_DEBRID_API_KEY] = key.trim() }
    suspend fun setEsdeDirectory(uri: String) = context.dataStore.edit { it[SettingsKeys.ESDE_DIRECTORY] = uri }
    suspend fun setIisuDirectory(uri: String) = context.dataStore.edit { it[SettingsKeys.IISU_DIRECTORY] = uri }
    suspend fun setRommEnabled(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.ROMM_ENABLED] = enabled }
    suspend fun setRommUrl(url: String) = context.dataStore.edit { it[SettingsKeys.ROMM_URL] = url.trim().trimEnd('/') }
    suspend fun setRommToken(token: String) = context.dataStore.edit { it[SettingsKeys.ROMM_TOKEN] = token.trim() }
    suspend fun setRommAutoUpload(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.ROMM_AUTO_UPLOAD] = enabled }
    suspend fun setSaveSyncSavesDir(uri: String) = context.dataStore.edit { it[SettingsKeys.SAVE_SYNC_SAVES_DIR] = uri }
    suspend fun setSaveSyncStatesDir(uri: String) = context.dataStore.edit { it[SettingsKeys.SAVE_SYNC_STATES_DIR] = uri }
    suspend fun setSaveSyncAuto(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.SAVE_SYNC_AUTO] = enabled }
    suspend fun setRommTrustFingerprint(hex: String) = context.dataStore.edit { it[SettingsKeys.ROMM_TRUST_FINGERPRINT] = hex.trim().lowercase() }
    suspend fun setRommMarkGames(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.ROMM_MARK_GAMES] = enabled }
    suspend fun setSaveSyncDeletions(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.SAVE_SYNC_DELETIONS] = enabled }
    suspend fun setSaveSyncBackground(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.SAVE_SYNC_BACKGROUND] = enabled }
    suspend fun setSaveSyncBgIntervalHours(hours: Int) = context.dataStore.edit { it[SettingsKeys.SAVE_SYNC_BG_INTERVAL_H] = hours }
    suspend fun setSaveSyncBgWifiOnly(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.SAVE_SYNC_BG_WIFI_ONLY] = enabled }
    suspend fun setSaveSyncBgCharging(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.SAVE_SYNC_BG_CHARGING] = enabled }
    suspend fun setDownloadWifiOnly(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.DOWNLOAD_WIFI_ONLY] = enabled }
    suspend fun setDownloadChargingOnly(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.DOWNLOAD_CHARGING_ONLY] = enabled }
    suspend fun setDownloadNightOnly(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.DOWNLOAD_NIGHT_ONLY] = enabled }
    suspend fun setDownloadNightWindow(startMinutes: Int, endMinutes: Int) = context.dataStore.edit {
        it[SettingsKeys.DOWNLOAD_NIGHT_START] = startMinutes.coerceIn(0, 1439)
        it[SettingsKeys.DOWNLOAD_NIGHT_END] = endMinutes.coerceIn(0, 1439)
    }
    suspend fun setUpdatePreReleases(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.UPDATE_PRE_RELEASES] = enabled }
    /** [platformId] null removes the mapping. */
    suspend fun updateRommPlatform(consoleId: String, platformId: Int?) {
        context.dataStore.edit { settings ->
            val current = settings[SettingsKeys.ROMM_PLATFORM_MAP] ?: emptySet()
            val next = current.filterNot { it.startsWith("$consoleId:") }.toMutableSet()
            if (platformId != null) next.add("$consoleId:$platformId")
            settings[SettingsKeys.ROMM_PLATFORM_MAP] = next
        }
    }
    suspend fun markConsoleScanned(consoleId: String, at: Long) {
        context.dataStore.edit { settings ->
            val current = settings[SettingsKeys.CONSOLE_SCANNED_AT] ?: emptySet()
            settings[SettingsKeys.CONSOLE_SCANNED_AT] = current.filterNot { it.startsWith("$consoleId:") }.toSet() + "$consoleId:$at"
        }
    }
    suspend fun updateConsoleDownloadDirectory(consoleId: String, path: String) {
        context.dataStore.edit { settings ->
            val currentDirs = settings[SettingsKeys.CONSOLE_DOWNLOAD_DIRECTORIES] ?: emptySet()
            val newDirs = currentDirs.filterNot { it.startsWith("$consoleId:") }.toMutableSet()
            if (path.isNotEmpty()) {
                newDirs.add("$consoleId:$path")
            }
            settings[SettingsKeys.CONSOLE_DOWNLOAD_DIRECTORIES] = newDirs
        }
    }
}
