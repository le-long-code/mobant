package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.core.camera.CameraStreamSettings
import com.example.core.camera.FrameOutputFormat
import com.example.core.camera.FrameSensitivity
import com.example.core.camera.StreamAspectRatio
import com.example.core.camera.StreamResolutionPreset
import com.example.core.camera.VideoQualityOption
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.ProfileFeatureKey
import com.example.core.profile.ProfileFeatureResolver
import com.example.core.profile.UserProfileLevel
import com.example.core.profile.UserProfileState
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.mobantPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "mobant_prefs")

internal class MobantPreferencesStore(private val context: Context) {

    val activeTargetFolder: Flow<String> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_ACTIVE_TARGET_FOLDER] ?: WorkspaceStorageEngine.FOLDER_CAPTURES
    }

    val darkThemePreference: Flow<Boolean?> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_DARK_THEME_OVERRIDE]
    }

    val userProfileState: Flow<UserProfileState> = context.mobantPrefsDataStore.data.map { prefs ->
        val base = UserProfileLevel.fromStored(prefs[KEY_PROFILE_BASE])
        val overrides = ProfileFeatureResolver.decodeOverrides(prefs[KEY_PROFILE_OVERRIDES])
        val sortByUsage = prefs[KEY_PROFILE_SORT_BY_USAGE] ?: false
        val pinned = ProfileFeatureResolver.decodePinned(prefs[KEY_PROFILE_PINNED_APPS])
        val counts = ProfileFeatureResolver.decodeLaunchCounts(prefs[KEY_PROFILE_LAUNCH_COUNTS])
        UserProfileState(
            baseProfile = base,
            overrides = overrides,
            features = ProfileFeatureResolver.resolve(base, overrides),
            sortByUsage = sortByUsage,
            pinnedMiniApps = pinned,
            launchCounts = counts,
        )
    }

    val githubRepoSlug: Flow<String> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_GITHUB_REPO_SLUG]?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_GITHUB_REPO
    }

    val autoCheckUpdates: Flow<Boolean> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_AUTO_CHECK_UPDATES] ?: true
    }

    val lastUpdateCheckAtMs: Flow<Long?> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_LAST_UPDATE_CHECK_MS]
    }

    val videoQualityPreference: Flow<VideoQualityOption> =
        context.mobantPrefsDataStore.data.map { prefs ->
            VideoQualityOption.fromStored(prefs[KEY_CAMERA_VIDEO_QUALITY])
        }

    val cameraStreamSettingsPreference: Flow<CameraStreamSettings> =
        context.mobantPrefsDataStore.data.map { prefs ->
            CameraStreamSettings(
                resolution = prefs[KEY_STREAM_RESOLUTION]?.let { raw ->
                    StreamResolutionPreset.entries.firstOrNull { it.name == raw }
                } ?: StreamResolutionPreset.HD_720P,
                aspectRatio = prefs[KEY_STREAM_ASPECT_RATIO]?.let { raw ->
                    StreamAspectRatio.entries.firstOrNull { it.name == raw }
                } ?: StreamAspectRatio.RATIO_16_9,
                sensitivity = FrameSensitivity.fromStored(prefs[KEY_STREAM_SENSITIVITY]),
                outputFormat = FrameOutputFormat.fromStored(prefs[KEY_STREAM_FORMAT]),
                mirrorFrontCamera = prefs[KEY_STREAM_MIRROR_FRONT] ?: true,
            )
        }

    val subjectCutoutConfigPreference: Flow<com.example.capture.SubjectCutoutConfig> =
        context.mobantPrefsDataStore.data.map { prefs ->
            com.example.capture.SubjectCutoutMath.decodeConfig(prefs[KEY_SUBJECT_CUTOUT_CONFIG])
        }

    val tilePatternPresets: Flow<List<com.example.data.browser.TilePatternPreset>> =
        context.mobantPrefsDataStore.data.map { prefs ->
            com.example.data.browser.TileComposerMath.decodePatterns(prefs[KEY_BROWSER_TILE_PATTERNS])
        }

    val activeUserIdPreference: Flow<Long> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_ACTIVE_USER_ID] ?: com.example.core.session.SessionDefaults.DEFAULT_USER_ID
    }

    val activeWorkspaceIdPreference: Flow<Long> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_ACTIVE_WORKSPACE_ID] ?: com.example.core.session.SessionDefaults.DEFAULT_WORKSPACE_ID
    }

    val lastSessionActivityMsPreference: Flow<Long> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_LAST_SESSION_ACTIVITY_MS] ?: 0L
    }

    suspend fun saveActiveSessionSelection(userId: Long, workspaceId: Long, activityMs: Long) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_ACTIVE_USER_ID] = userId
            prefs[KEY_ACTIVE_WORKSPACE_ID] = workspaceId
            prefs[KEY_LAST_SESSION_ACTIVITY_MS] = activityMs
        }
    }

    suspend fun updateLastSessionActivityMs(activityMs: Long) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_LAST_SESSION_ACTIVITY_MS] = activityMs
        }
    }

    suspend fun saveTilePatternPresets(patterns: List<com.example.data.browser.TilePatternPreset>) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_BROWSER_TILE_PATTERNS] = com.example.data.browser.TileComposerMath.encodePatterns(patterns)
        }
    }

    suspend fun isWorkspaceSeeded(): Boolean {
        return context.mobantPrefsDataStore.data.first()[KEY_WORKSPACE_SEEDED] == true
    }

    suspend fun markWorkspaceSeeded() {
        context.mobantPrefsDataStore.edit { it[KEY_WORKSPACE_SEEDED] = true }
    }

    suspend fun setActiveTargetFolderValue(safeFolderName: String) {
        context.mobantPrefsDataStore.edit { it[KEY_ACTIVE_TARGET_FOLDER] = safeFolderName }
    }

    suspend fun setDarkThemeOverride(dark: Boolean?) {
        context.mobantPrefsDataStore.edit { prefs ->
            if (dark == null) {
                prefs.remove(KEY_DARK_THEME_OVERRIDE)
            } else {
                prefs[KEY_DARK_THEME_OVERRIDE] = dark
            }
        }
    }

    suspend fun setGithubRepoSlug(slug: String) {
        context.mobantPrefsDataStore.edit { prefs ->
            if (slug.isBlank()) {
                prefs.remove(KEY_GITHUB_REPO_SLUG)
            } else {
                prefs[KEY_GITHUB_REPO_SLUG] = slug.trim()
            }
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_AUTO_CHECK_UPDATES] = enabled
        }
    }

    suspend fun setLastUpdateCheckAtMs(epochMs: Long) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_LAST_UPDATE_CHECK_MS] = epochMs
        }
    }

    suspend fun setVideoQuality(option: VideoQualityOption) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_CAMERA_VIDEO_QUALITY] = option.name
        }
    }

    suspend fun setCameraStreamSettings(settings: CameraStreamSettings) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_STREAM_RESOLUTION] = settings.resolution.name
            prefs[KEY_STREAM_ASPECT_RATIO] = settings.aspectRatio.name
            prefs[KEY_STREAM_SENSITIVITY] = settings.sensitivity.name
            prefs[KEY_STREAM_FORMAT] = settings.outputFormat.name
            prefs[KEY_STREAM_MIRROR_FRONT] = settings.mirrorFrontCamera
        }
    }

    suspend fun setSubjectCutoutConfig(config: com.example.capture.SubjectCutoutConfig) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_SUBJECT_CUTOUT_CONFIG] = com.example.capture.SubjectCutoutMath.encodeConfig(config)
        }
    }

    suspend fun setBaseProfile(level: UserProfileLevel, clearOverrides: Boolean = true) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_PROFILE_BASE] = level.name
            if (clearOverrides) {
                prefs.remove(KEY_PROFILE_OVERRIDES)
            }
        }
    }

    suspend fun restoreProfileSnapshot(
        level: UserProfileLevel,
        overrides: Map<ProfileFeatureKey, Boolean>,
    ) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_PROFILE_BASE] = level.name
            if (overrides.isEmpty()) {
                prefs.remove(KEY_PROFILE_OVERRIDES)
            } else {
                prefs[KEY_PROFILE_OVERRIDES] = ProfileFeatureResolver.encodeOverrides(overrides)
            }
        }
    }

    suspend fun setProfileOverride(key: ProfileFeatureKey, value: Boolean) {
        context.mobantPrefsDataStore.edit { prefs ->
            val base = UserProfileLevel.fromStored(prefs[KEY_PROFILE_BASE])
            val current = ProfileFeatureResolver.decodeOverrides(prefs[KEY_PROFILE_OVERRIDES]).toMutableMap()
            if (value == key.defaultFor(base)) {
                current.remove(key)
            } else {
                current[key] = value
            }
            if (current.isEmpty()) {
                prefs.remove(KEY_PROFILE_OVERRIDES)
            } else {
                prefs[KEY_PROFILE_OVERRIDES] = ProfileFeatureResolver.encodeOverrides(current)
            }
        }
    }

    suspend fun resetProfileOverrides() {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs.remove(KEY_PROFILE_OVERRIDES)
        }
    }

    suspend fun setSortMiniAppsByUsage(enabled: Boolean) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_PROFILE_SORT_BY_USAGE] = enabled
        }
    }

    suspend fun togglePinnedMiniApp(id: MiniAppId) {
        context.mobantPrefsDataStore.edit { prefs ->
            val current = ProfileFeatureResolver.decodePinned(prefs[KEY_PROFILE_PINNED_APPS]).toMutableSet()
            if (!current.add(id)) {
                current.remove(id)
            }
            if (current.isEmpty()) {
                prefs.remove(KEY_PROFILE_PINNED_APPS)
            } else {
                prefs[KEY_PROFILE_PINNED_APPS] = ProfileFeatureResolver.encodePinned(current)
            }
        }
    }

    suspend fun incrementMiniAppLaunchCount(id: MiniAppId) {
        if (id == MiniAppId.HUB || id == MiniAppId.PROFILE_SETTINGS) return
        context.mobantPrefsDataStore.edit { prefs ->
            val current = ProfileFeatureResolver.decodeLaunchCounts(prefs[KEY_PROFILE_LAUNCH_COUNTS]).toMutableMap()
            current[id] = (current[id] ?: 0) + 1
            prefs[KEY_PROFILE_LAUNCH_COUNTS] = ProfileFeatureResolver.encodeLaunchCounts(current)
        }
    }

    companion object {
        private val KEY_WORKSPACE_SEEDED = booleanPreferencesKey("workspace_seeded_v1")
        private val KEY_ACTIVE_TARGET_FOLDER = stringPreferencesKey("active_target_folder")
        private val KEY_DARK_THEME_OVERRIDE = booleanPreferencesKey("dark_theme_override")
        private val KEY_GITHUB_REPO_SLUG = stringPreferencesKey("github_repo_slug")
        private val KEY_AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        private val KEY_LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        private val KEY_CAMERA_VIDEO_QUALITY = stringPreferencesKey("camera_video_quality")
        private val KEY_STREAM_RESOLUTION = stringPreferencesKey("stream_resolution")
        private val KEY_STREAM_ASPECT_RATIO = stringPreferencesKey("stream_aspect_ratio")
        private val KEY_STREAM_SENSITIVITY = stringPreferencesKey("stream_sensitivity")
        private val KEY_STREAM_FORMAT = stringPreferencesKey("stream_format")
        private val KEY_STREAM_MIRROR_FRONT = booleanPreferencesKey("stream_mirror_front")
        private val KEY_PROFILE_BASE = stringPreferencesKey("profile_base_level")
        private val KEY_PROFILE_OVERRIDES = stringPreferencesKey("profile_overrides_kv")
        private val KEY_PROFILE_SORT_BY_USAGE = booleanPreferencesKey("profile_sort_by_usage")
        private val KEY_PROFILE_PINNED_APPS = stringPreferencesKey("profile_pinned_apps")
        private val KEY_PROFILE_LAUNCH_COUNTS = stringPreferencesKey("profile_launch_counts")
        private val KEY_SUBJECT_CUTOUT_CONFIG = stringPreferencesKey("subject_cutout_config_v2")
        private val KEY_BROWSER_TILE_PATTERNS = stringPreferencesKey("browser_tile_patterns_v1")
        private val KEY_ACTIVE_USER_ID = longPreferencesKey("active_local_user_id_v1")
        private val KEY_ACTIVE_WORKSPACE_ID = longPreferencesKey("active_workspace_id_v1")
        private val KEY_LAST_SESSION_ACTIVITY_MS = longPreferencesKey("last_session_activity_ms_v1")
    }
}
