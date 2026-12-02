package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.mirrorSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mirrorbridge_prefs"
)

enum class CaptureEngineMode(val id: String) {
    HYBRID_H264("HYBRID_H264"),
    RAW_FRAMEBUFFER("RAW_FRAMEBUFFER")
}

enum class ResolutionPreset(val id: String, val maxLongEdge: Int) {
    HD_720("720p", 1280),
    FHD_1080("1080p", 1920),
    NATIVE("NATIVE", 0)
}

enum class AppLanguage(val code: String) {
    PERSIAN("fa"),
    ENGLISH("en")
}

data class MirrorSettings(
    val captureMode: CaptureEngineMode = CaptureEngineMode.HYBRID_H264,
    val resolutionPreset: ResolutionPreset = ResolutionPreset.FHD_1080,
    val bitrateMbps: Int = 8,
    val useMotionEventStream: Boolean = true,
    val keepScreenAwake: Boolean = true,
    val showTouchFeedback: Boolean = true,
    val autoOpenRescuePad: Boolean = false,
    val language: AppLanguage = AppLanguage.PERSIAN
)

class MirrorSettingsRepository(private val context: Context) {

    private object Keys {
        val CAPTURE_MODE = stringPreferencesKey("capture_mode")
        val RESOLUTION = stringPreferencesKey("resolution")
        val BITRATE_MBPS = intPreferencesKey("bitrate_mbps")
        val MOTION_EVENT_STREAM = booleanPreferencesKey("motion_event_stream")
        val KEEP_AWAKE = booleanPreferencesKey("keep_awake")
        val TOUCH_FEEDBACK = booleanPreferencesKey("touch_feedback")
        val AUTO_RESCUE = booleanPreferencesKey("auto_rescue")
        val LANGUAGE = stringPreferencesKey("language")
    }

    val settingsFlow: Flow<MirrorSettings> = context.mirrorSettingsDataStore.data.map { prefs ->
        MirrorSettings(
            captureMode = CaptureEngineMode.entries.firstOrNull {
                it.id == prefs[Keys.CAPTURE_MODE]
            } ?: CaptureEngineMode.HYBRID_H264,
            resolutionPreset = ResolutionPreset.entries.firstOrNull {
                it.id == prefs[Keys.RESOLUTION]
            } ?: ResolutionPreset.FHD_1080,
            bitrateMbps = (prefs[Keys.BITRATE_MBPS] ?: 8).coerceIn(2, 20),
            useMotionEventStream = prefs[Keys.MOTION_EVENT_STREAM] ?: true,
            keepScreenAwake = prefs[Keys.KEEP_AWAKE] ?: true,
            showTouchFeedback = prefs[Keys.TOUCH_FEEDBACK] ?: true,
            autoOpenRescuePad = prefs[Keys.AUTO_RESCUE] ?: false,
            language = AppLanguage.entries.firstOrNull {
                it.code == prefs[Keys.LANGUAGE]
            } ?: AppLanguage.PERSIAN
        )
    }

    suspend fun updateCaptureMode(mode: CaptureEngineMode) {
        context.mirrorSettingsDataStore.edit { it[Keys.CAPTURE_MODE] = mode.id }
    }

    suspend fun updateResolution(preset: ResolutionPreset) {
        context.mirrorSettingsDataStore.edit { it[Keys.RESOLUTION] = preset.id }
    }

    suspend fun updateBitrate(mbps: Int) {
        context.mirrorSettingsDataStore.edit { it[Keys.BITRATE_MBPS] = mbps.coerceIn(2, 20) }
    }

    suspend fun updateMotionEventStream(enabled: Boolean) {
        context.mirrorSettingsDataStore.edit { it[Keys.MOTION_EVENT_STREAM] = enabled }
    }

    suspend fun updateKeepAwake(enabled: Boolean) {
        context.mirrorSettingsDataStore.edit { it[Keys.KEEP_AWAKE] = enabled }
    }

    suspend fun updateTouchFeedback(enabled: Boolean) {
        context.mirrorSettingsDataStore.edit { it[Keys.TOUCH_FEEDBACK] = enabled }
    }

    suspend fun updateAutoRescue(enabled: Boolean) {
        context.mirrorSettingsDataStore.edit { it[Keys.AUTO_RESCUE] = enabled }
    }

    suspend fun updateLanguage(lang: AppLanguage) {
        context.mirrorSettingsDataStore.edit { it[Keys.LANGUAGE] = lang.code }
    }
}
