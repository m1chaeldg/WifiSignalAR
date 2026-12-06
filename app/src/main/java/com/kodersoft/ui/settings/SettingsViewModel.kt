package com.kodersoft.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kodersoft.ar.ArCoreSessionBridge
import com.kodersoft.data.local.PreferencesRepository
import com.kodersoft.domain.model.ArOverlayMode
import com.kodersoft.domain.model.DevicePose
import com.kodersoft.domain.model.HudPreferences
import com.kodersoft.sensor.SpatialPoseTracker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val poseTracker: SpatialPoseTracker,
    arCoreBridge: ArCoreSessionBridge
) : ViewModel() {

    val preferences: StateFlow<HudPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = HudPreferences()
        )

    val poseDiagnostics: StateFlow<DevicePose> = combine(
        arCoreBridge.arCorePose,
        poseTracker.pose
    ) { arPose, imuPose ->
        arPose ?: imuPose
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = poseTracker.pose.value
    )

    fun refreshStepSensor() {
        poseTracker.refreshStepSensorRegistration()
    }

    fun updateThresholds(strongDbm: Int, moderateDbm: Int) {
        viewModelScope.launch {
            preferencesRepository.updateThresholds(strongDbm, moderateDbm)
        }
    }

    fun updateAutoDropDistance(meters: Float) {
        viewModelScope.launch {
            preferencesRepository.updateAutoDropDistance(meters)
        }
    }

    fun updateHeatmapOpacity(opacity: Float) {
        viewModelScope.launch {
            preferencesRepository.updateHeatmapOpacity(opacity)
        }
    }

    fun updateHeatmapElevation(offsetMeters: Float) {
        viewModelScope.launch {
            preferencesRepository.updateHeatmapElevation(offsetMeters)
        }
    }

    fun updateDefaultOverlayMode(mode: ArOverlayMode) {
        viewModelScope.launch {
            preferencesRepository.updateDefaultOverlayMode(mode)
        }
    }

    fun updateShowTrails(show: Boolean) {
        viewModelScope.launch { preferencesRepository.updateShowTrails(show) }
    }

    fun updateShowDbmLabels(show: Boolean) {
        viewModelScope.launch { preferencesRepository.updateShowDbmLabels(show) }
    }

    fun updateShowMiniRadar(show: Boolean) {
        viewModelScope.launch { preferencesRepository.updateShowMiniRadar(show) }
    }

    fun updateHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.updateHapticsEnabled(enabled) }
    }

    fun resetToDefaults() {
        viewModelScope.launch { preferencesRepository.resetToDefaults() }
    }

    class Factory(
        private val preferencesRepository: PreferencesRepository,
        private val poseTracker: SpatialPoseTracker,
        private val arCoreBridge: ArCoreSessionBridge
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(preferencesRepository, poseTracker, arCoreBridge) as T
        }
    }
}
