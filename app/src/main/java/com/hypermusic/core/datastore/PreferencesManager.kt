package com.hypermusic.core.datastore

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hypermusic.core.model.UserSettings
import com.hypermusic.core.utils.Logger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "user_prefs")

class PreferencesManager(private val context: Context) {

    companion object {
        const val SYNC_PREFS_NAME = "sync_theme_pref"
        const val KEY_CACHED_THEME = "cached_theme_mode"
        const val KEY_CACHED_CACHE_LIMIT_MB = "cached_media_cache_limit_mb"
        private val VALID_CACHE_LIMITS_MB = setOf(100, 200, 500, 1024)

        val THEME_MODE = stringPreferencesKey("theme_mode")
        val STREAM_QUALITY = stringPreferencesKey("stream_quality")
        val CELLULAR_STREAM_QUALITY = stringPreferencesKey("cellular_stream_quality")
        val DOWNLOAD_QUALITY = stringPreferencesKey("download_quality")
        val MEDIA_CACHE_LIMIT_MB = intPreferencesKey("media_cache_limit_mb")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val DATA_SAVER_ENABLED = booleanPreferencesKey("data_saver_enabled")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val IS_AUTOPLAY_ENABLED = booleanPreferencesKey("is_autoplay_enabled")
        val DOWNLOAD_PODCASTS_AS_VIDEO = booleanPreferencesKey("download_podcasts_as_video")
        val LIBRARY_GRID_VIEW = booleanPreferencesKey("library_grid_view")
        val LIBRARY_SORT_MODE = stringPreferencesKey("library_sort_mode")
        val ALLOW_EXPLICIT_CONTENT = booleanPreferencesKey("allow_explicit_content")
        val CONTENT_LANGUAGE = stringPreferencesKey("content_language")
        val CONTENT_REGION = stringPreferencesKey("content_region")
        val PERSISTENT_QUEUE_ENABLED = booleanPreferencesKey("persistent_queue_enabled")
        private val PODCAST_PLAYBACK_SPEED = floatPreferencesKey("podcast_playback_speed")
        val SKIP_SILENCE_ENABLED = booleanPreferencesKey("skip_silence_enabled")
        val KEEP_SCREEN_AWAKE_IN_VIDEO = booleanPreferencesKey("keep_screen_awake_in_video")
        private val COMPLETED_RECAP_KEYS = stringSetPreferencesKey("completed_recap_keys")
        private const val MAX_TRACKED_RECAP_KEYS = 48

        fun getCachedMediaCacheLimitMb(context: Context): Int {
            val syncPrefs = context.getSharedPreferences(SYNC_PREFS_NAME, Context.MODE_PRIVATE)
            val cached = syncPrefs.getInt(KEY_CACHED_CACHE_LIMIT_MB, 200)
            return if (cached in VALID_CACHE_LIMITS_MB) cached else 200
        }

        fun applyUiMode(context: Context, themeMode: String) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
                    val targetMode = when (themeMode) {
                        "dark" -> UiModeManager.MODE_NIGHT_YES
                        "light" -> UiModeManager.MODE_NIGHT_NO
                        else -> UiModeManager.MODE_NIGHT_AUTO
                    }
                    uiModeManager?.setApplicationNightMode(targetMode)
                } catch (e: Exception) {
                    Logger.w("PreferencesManager", "Failed to setApplicationNightMode", e)
                }
            }
        }
    }

    fun getInitialThemeMode(): String {
        val syncPrefs = context.getSharedPreferences(SYNC_PREFS_NAME, Context.MODE_PRIVATE)
        return syncPrefs.getString(KEY_CACHED_THEME, "system") ?: "system"
    }

    fun syncCacheIfNeeded(themeMode: String) {
        val syncPrefs = context.getSharedPreferences(SYNC_PREFS_NAME, Context.MODE_PRIVATE)
        val currentCached = syncPrefs.getString(KEY_CACHED_THEME, null)
        if (currentCached != themeMode) {
            syncPrefs.edit().putString(KEY_CACHED_THEME, themeMode).apply()
            applyUiMode(context, themeMode)
        }
    }

    val userSettingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs[THEME_MODE] ?: "system",
            streamQuality = prefs[STREAM_QUALITY] ?: "normal",
            downloadQuality = prefs[DOWNLOAD_QUALITY] ?: "normal",
            dataSaverEnabled = prefs[DATA_SAVER_ENABLED] ?: false,
            downloadOverWifiOnly = prefs[WIFI_ONLY] ?: false,
            isAutoplayEnabled = prefs[IS_AUTOPLAY_ENABLED] ?: true,
            downloadPodcastsAsVideo = prefs[DOWNLOAD_PODCASTS_AS_VIDEO] ?: true,
            allowExplicitContent = prefs[ALLOW_EXPLICIT_CONTENT] ?: true,
            contentLanguage = prefs[CONTENT_LANGUAGE] ?: "auto",
            contentRegion = prefs[CONTENT_REGION] ?: "auto",
            isPersistentQueueEnabled = prefs[PERSISTENT_QUEUE_ENABLED] ?: true,
            isSkipSilenceEnabled = prefs[SKIP_SILENCE_ENABLED] ?: false,
            keepScreenAwakeInVideo = prefs[KEEP_SCREEN_AWAKE_IN_VIDEO] ?: true,
            podcastPlaybackSpeed = prefs[PODCAST_PLAYBACK_SPEED] ?: 1f,
            cellularStreamQuality = prefs[CELLULAR_STREAM_QUALITY] ?: "same",
            mediaCacheLimitMb = (prefs[MEDIA_CACHE_LIMIT_MB] ?: 200).let { if (it in VALID_CACHE_LIMITS_MB) it else 200 },
            autoCheckUpdates = prefs[AUTO_CHECK_UPDATES] ?: true
        )
    }

    val libraryIsGridView: Flow<Boolean> = context.dataStore.data.map { it[LIBRARY_GRID_VIEW] ?: false }
    val librarySortMode: Flow<String> = context.dataStore.data.map {
        val stored = it[LIBRARY_SORT_MODE] ?: "Recently played"
        if (stored == "Recents") "Recently played" else stored
    }

    suspend fun setLibraryGridView(isGrid: Boolean) {
        context.dataStore.edit { it[LIBRARY_GRID_VIEW] = isGrid }
    }

    suspend fun setLibrarySortMode(sortMode: String) {
        context.dataStore.edit { it[LIBRARY_SORT_MODE] = sortMode }
    }

    suspend fun setThemeMode(themeMode: String) {
        val syncPrefs = context.getSharedPreferences(SYNC_PREFS_NAME, Context.MODE_PRIVATE)
        syncPrefs.edit().putString(KEY_CACHED_THEME, themeMode).apply()
        applyUiMode(context, themeMode)
        context.dataStore.edit { prefs -> prefs[THEME_MODE] = themeMode }
    }

    suspend fun setStreamQuality(quality: String) {
        context.dataStore.edit { prefs -> prefs[STREAM_QUALITY] = quality }
    }

    suspend fun setCellularStreamQuality(quality: String) {
        context.dataStore.edit { prefs -> prefs[CELLULAR_STREAM_QUALITY] = quality }
    }

    suspend fun setMediaCacheLimitMb(limitMb: Int) {
        val sanitized = if (limitMb in VALID_CACHE_LIMITS_MB) limitMb else 200
        val syncPrefs = context.getSharedPreferences(SYNC_PREFS_NAME, Context.MODE_PRIVATE)
        syncPrefs.edit().putInt(KEY_CACHED_CACHE_LIMIT_MB, sanitized).apply()
        context.dataStore.edit { prefs -> prefs[MEDIA_CACHE_LIMIT_MB] = sanitized }
    }

    suspend fun toggleAutoCheckUpdates(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setDownloadQuality(quality: String) {
        context.dataStore.edit { prefs -> prefs[DOWNLOAD_QUALITY] = quality }
    }

    suspend fun toggleDataSaver(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[DATA_SAVER_ENABLED] = enabled }
    }

    suspend fun toggleWifiOnly(wifiOnly: Boolean) {
        context.dataStore.edit { prefs -> prefs[WIFI_ONLY] = wifiOnly }
    }

    suspend fun toggleAutoplay(autoplayEnabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[IS_AUTOPLAY_ENABLED] = autoplayEnabled }
    }

    suspend fun toggleDownloadPodcastsAsVideo(downloadAsVideo: Boolean) {
        context.dataStore.edit { prefs -> prefs[DOWNLOAD_PODCASTS_AS_VIDEO] = downloadAsVideo }
    }

    suspend fun toggleExplicitContent(allow: Boolean) {
        context.dataStore.edit { prefs -> prefs[ALLOW_EXPLICIT_CONTENT] = allow }
    }

    suspend fun setContentLanguage(language: String) {
        context.dataStore.edit { prefs -> prefs[CONTENT_LANGUAGE] = language }
    }

    suspend fun setContentRegion(region: String) {
        context.dataStore.edit { prefs -> prefs[CONTENT_REGION] = region }
    }

    suspend fun togglePersistentQueue(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[PERSISTENT_QUEUE_ENABLED] = enabled }
    }

    suspend fun setPodcastPlaybackSpeed(speed: Float) {
        context.dataStore.edit { it[PODCAST_PLAYBACK_SPEED] = speed }
    }

    suspend fun toggleSkipSilence(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[SKIP_SILENCE_ENABLED] = enabled }
    }

    val completedRecapKeysFlow: Flow<Set<String>> =
        context.dataStore.data.map { it[COMPLETED_RECAP_KEYS] ?: emptySet() }

    suspend fun markRecapCompleted(eventKey: String) {
        if (eventKey.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[COMPLETED_RECAP_KEYS] ?: emptySet()).toList()
            val updated = (current.filterNot { it == eventKey } + eventKey)
                .takeLast(MAX_TRACKED_RECAP_KEYS)
                .toSet()
            prefs[COMPLETED_RECAP_KEYS] = updated
        }
    }

    suspend fun clearRecapStates() {
        context.dataStore.edit { prefs ->
            prefs.remove(COMPLETED_RECAP_KEYS)
        }
    }

    suspend fun toggleKeepScreenAwakeInVideo(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[KEEP_SCREEN_AWAKE_IN_VIDEO] = enabled }
    }
}
