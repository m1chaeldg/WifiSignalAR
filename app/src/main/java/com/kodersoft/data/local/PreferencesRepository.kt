package com.kodersoft.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kodersoft.domain.model.ArOverlayMode
import com.kodersoft.domain.model.HudPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.signalArDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "signalar_hud_preferences"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val STRONG_THRESHOLD = intPreferencesKey("strong_threshold_dbm")
        val MODERATE_THRESHOLD = intPreferencesKey("moderate_threshold_dbm")
        val AUTO_DROP_DISTANCE = floatPreferencesKey("auto_drop_distance_m")
        val MANUAL_DROP_DEPTH = floatPreferencesKey("manual_drop_depth_m")
        val HEATMAP_OPACITY = floatPreferencesKey("heatmap_opacity")
        val HEATMAP_ELEVATION = floatPreferencesKey("heatmap_elevation_offset")
        val DEFAULT_OVERLAY_MODE = stringPreferencesKey("default_overlay_mode")
        val SHOW_TRAILS = booleanPreferencesKey("show_trails")
        val SHOW_DBM_LABELS = booleanPreferencesKey("show_dbm_labels")
        val SHOW_MINI_RADAR = booleanPreferencesKey("show_mini_radar")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
    }

    val preferencesFlow: Flow<HudPreferences> = context.signalArDataStore.data.map { prefs ->
        val strong = prefs[Keys.STRONG_THRESHOLD] ?: -60
        val moderate = (prefs[Keys.MODERATE_THRESHOLD] ?: -75).coerceAtMost(strong - 5)
        val overlayName = prefs[Keys.DEFAULT_OVERLAY_MODE] ?: ArOverlayMode.BOTH.name
        val overlayMode = runCatching { ArOverlayMode.valueOf(overlayName) }
            .getOrDefault(ArOverlayMode.BOTH)

        HudPreferences(
            strongThresholdDbm = strong,
            moderateThresholdDbm = moderate,
            autoDropDistanceMeters = prefs[Keys.AUTO_DROP_DISTANCE] ?: 1.2f,
            manualDropDepthMeters = prefs[Keys.MANUAL_DROP_DEPTH] ?: 1.8f,
            heatmapOpacity = prefs[Keys.HEATMAP_OPACITY] ?: 0.42f,
            heatmapElevationOffset = prefs[Keys.HEATMAP_ELEVATION] ?: -0.35f,
            defaultOverlayMode = overlayMode,
            showTrails = prefs[Keys.SHOW_TRAILS] ?: true,
            showDbmLabels = prefs[Keys.SHOW_DBM_LABELS] ?: true,
            showMiniRadar = prefs[Keys.SHOW_MINI_RADAR] ?: true,
            hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true
        )
    }

    suspend fun updateThresholds(strongDbm: Int, moderateDbm: Int) {
        context.signalArDataStore.edit { prefs ->
            val clampedStrong = strongDbm.coerceIn(-70, -40)
            val clampedModerate = moderateDbm.coerceIn(-90, clampedStrong - 5)
            prefs[Keys.STRONG_THRESHOLD] = clampedStrong
            prefs[Keys.MODERATE_THRESHOLD] = clampedModerate
        }
    }

    suspend fun updateAutoDropDistance(meters: Float) {
        context.signalArDataStore.edit { it[Keys.AUTO_DROP_DISTANCE] = meters.coerceIn(0.6f, 3.0f) }
    }

    suspend fun updateManualDropDepth(meters: Float) {
        context.signalArDataStore.edit { it[Keys.MANUAL_DROP_DEPTH] = meters.coerceIn(1.0f, 3.5f) }
    }

    suspend fun updateHeatmapOpacity(opacity: Float) {
        context.signalArDataStore.edit { it[Keys.HEATMAP_OPACITY] = opacity.coerceIn(0.15f, 0.75f) }
    }

    suspend fun updateHeatmapElevation(offsetMeters: Float) {
        context.signalArDataStore.edit { it[Keys.HEATMAP_ELEVATION] = offsetMeters.coerceIn(-1.2f, 0.5f) }
    }

    suspend fun updateDefaultOverlayMode(mode: ArOverlayMode) {
        context.signalArDataStore.edit { it[Keys.DEFAULT_OVERLAY_MODE] = mode.name }
    }

    suspend fun updateShowTrails(show: Boolean) {
        context.signalArDataStore.edit { it[Keys.SHOW_TRAILS] = show }
    }

    suspend fun updateShowDbmLabels(show: Boolean) {
        context.signalArDataStore.edit { it[Keys.SHOW_DBM_LABELS] = show }
    }

    suspend fun updateShowMiniRadar(show: Boolean) {
        context.signalArDataStore.edit { it[Keys.SHOW_MINI_RADAR] = show }
    }

    suspend fun updateHapticsEnabled(enabled: Boolean) {
        context.signalArDataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun resetToDefaults() {
        context.signalArDataStore.edit { it.clear() }
    }
}
