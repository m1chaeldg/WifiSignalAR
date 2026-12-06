package com.kodersoft.ui.scanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kodersoft.ar.ArMath3D
import com.kodersoft.ar.IdwHeatmapEngine
import com.kodersoft.data.local.PreferencesRepository
import com.kodersoft.data.repository.ScanRepository
import com.kodersoft.data.repository.toDomainModel
import com.kodersoft.domain.model.ArOverlayMode
import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.DevicePose
import com.kodersoft.domain.model.HeatmapMesh
import com.kodersoft.domain.model.HudPreferences
import com.kodersoft.domain.model.PlacementMode
import com.kodersoft.domain.model.RelocalizationState
import com.kodersoft.domain.model.WifiTelemetry
import com.kodersoft.domain.model.classifySignalQuality
import com.kodersoft.sensor.SpatialPoseTracker
import com.kodersoft.sensor.WifiTelemetryMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TapRippleEvent(
    val x: Float,
    val y: Float,
    val id: Long = System.nanoTime()
)

class ScannerViewModel(
    private val wifiMonitor: WifiTelemetryMonitor,
    private val poseTracker: SpatialPoseTracker,
    private val scanRepository: ScanRepository,
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    private var nextTempPointId = 1L
    private var lastAutoDropPos: Triple<Float, Float, Float>? = null
    private var lastAutoDropTimeMs = 0L

    val preferences: StateFlow<HudPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = HudPreferences()
        )

    val telemetry: StateFlow<WifiTelemetry> = wifiMonitor
        .observeTelemetry { preferences.value }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = WifiTelemetry()
        )

    val pose: StateFlow<DevicePose> = poseTracker.pose

    private val _rawPoints = MutableStateFlow<List<ArSignalPoint>>(emptyList())

    // Dynamically re-classify active points whenever the user adjusts dBm calibration thresholds
    val points: StateFlow<List<ArSignalPoint>> = combine(_rawPoints, preferences) { pts, prefs ->
        pts.map { pt ->
            pt.copy(
                quality = classifySignalQuality(
                    isConnected = true,
                    rssiDbm = pt.rssiDbm,
                    strongThresholdDbm = prefs.strongThresholdDbm,
                    moderateThresholdDbm = prefs.moderateThresholdDbm
                )
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    // Asynchronously compute IDW 3D heatmap mesh on Dispatchers.Default ONLY when points or prefs change
    val heatmapMesh: StateFlow<HeatmapMesh> = combine(points, preferences) { pts, prefs ->
        IdwHeatmapEngine.buildHeatmapMesh(
            points = pts,
            strongThresholdDbm = prefs.strongThresholdDbm,
            moderateThresholdDbm = prefs.moderateThresholdDbm,
            elevationOffsetMeters = prefs.heatmapElevationOffset
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = HeatmapMesh()
        )

    private val _overlayMode = MutableStateFlow(ArOverlayMode.BOTH)
    val overlayMode: StateFlow<ArOverlayMode> = _overlayMode.asStateFlow()

    private val _isAutoDropEnabled = MutableStateFlow(true)
    val isAutoDropEnabled: StateFlow<Boolean> = _isAutoDropEnabled.asStateFlow()

    private val _relocalizationState = MutableStateFlow(RelocalizationState())
    val relocalizationState: StateFlow<RelocalizationState> = _relocalizationState.asStateFlow()

    private val _tapRipple = MutableStateFlow<TapRippleEvent?>(null)
    val tapRipple: StateFlow<TapRippleEvent?> = _tapRipple.asStateFlow()

    private val _statusMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val statusMessages: SharedFlow<String> = _statusMessages.asSharedFlow()

    init {
        // Sync initial overlay mode from saved preferences
        viewModelScope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                if (_rawPoints.value.isEmpty()) {
                    _overlayMode.value = prefs.defaultOverlayMode
                }
            }
        }

        // Observe walking pose displacement for auto-drop
        viewModelScope.launch {
            pose.collect { currentPose ->
                maybeAutoDropPoint(currentPose)
            }
        }
    }

    fun startTracking() {
        poseTracker.start()
    }

    fun stopTracking() {
        poseTracker.stop()
    }

    fun toggleAutoDrop() {
        _isAutoDropEnabled.update { !it }
    }

    fun setOverlayMode(mode: ArOverlayMode) {
        _overlayMode.value = mode
    }

    fun applyManualPan(deltaXNorm: Float, deltaYNorm: Float) {
        poseTracker.applyManualPan(deltaXNorm, deltaYNorm)
    }

    fun nudgeForwardStep() {
        poseTracker.nudgeForwardStep()
    }

    fun onViewportTap(
        screenX: Float,
        screenY: Float,
        viewportWidth: Float,
        viewportHeight: Float
    ): Boolean {
        val currentTelemetry = telemetry.value
        if (!currentTelemetry.isConnected) {
            _statusMessages.tryEmit("Connect to Wi-Fi to record a signal point.")
            return false
        }

        val currentPose = pose.value
        val depth = preferences.value.manualDropDepthMeters
        val (wx, wy, wz) = ArMath3D.unprojectScreenToWorld(
            screenX = screenX,
            screenY = screenY,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            depthMeters = depth,
            pose = currentPose
        )

        appendPoint(
            worldX = wx,
            worldY = wy,
            worldZ = wz,
            telemetry = currentTelemetry,
            mode = PlacementMode.MANUAL
        )
        _tapRipple.value = TapRippleEvent(screenX, screenY)
        return true
    }

    fun dropPointAtCrosshair(): Boolean {
        val currentTelemetry = telemetry.value
        if (!currentTelemetry.isConnected) {
            _statusMessages.tryEmit("Connect to Wi-Fi to drop a signal point.")
            return false
        }

        val currentPose = pose.value
        val depth = preferences.value.manualDropDepthMeters
        val wx = currentPose.posX + currentPose.forwardX * depth
        val wy = currentPose.posY + currentPose.forwardY * depth
        val wz = currentPose.posZ + currentPose.forwardZ * depth

        appendPoint(
            worldX = wx,
            worldY = wy,
            worldZ = wz,
            telemetry = currentTelemetry,
            mode = PlacementMode.MANUAL
        )
        lastAutoDropPos = Triple(currentPose.posX, currentPose.posY, currentPose.posZ)
        lastAutoDropTimeMs = System.currentTimeMillis()
        return true
    }

    fun undoLastPoint() {
        _rawPoints.update { current ->
            if (current.isEmpty()) current else current.dropLast(1)
        }
    }

    fun clearAllPoints() {
        _rawPoints.value = emptyList()
        lastAutoDropPos = null
        poseTracker.resetOrigin()
        _relocalizationState.value = RelocalizationState()
        _statusMessages.tryEmit("Cleared active AR points and reset origin.")
    }

    fun saveCurrentScan(name: String, landmarkNote: String) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            _statusMessages.tryEmit("Please enter a room or zone name.")
            return
        }
        val activePoints = points.value
        if (activePoints.isEmpty()) {
            _statusMessages.tryEmit("Drop at least one Wi-Fi point before saving.")
            return
        }
        val originPose = pose.value
        viewModelScope.launch {
            runCatching {
                scanRepository.saveScanSession(
                    name = trimmedName,
                    landmarkNote = landmarkNote,
                    originPose = originPose,
                    points = activePoints
                )
            }.onSuccess {
                _statusMessages.tryEmit("Saved \"$trimmedName\" (${activePoints.size} points) locally.")
            }.onFailure { err ->
                _statusMessages.tryEmit("Could not save scan: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun prepareRestoreSession(sessionId: Long) {
        viewModelScope.launch {
            val detail = scanRepository.getSessionDetailOnce(sessionId) ?: return@launch
            val savedPoints = detail.points.map { it.toDomainModel() }
            if (savedPoints.isEmpty()) {
                _statusMessages.tryEmit("Saved scan has no points to restore.")
                return@launch
            }
            _relocalizationState.value = RelocalizationState(
                isActive = true,
                sessionId = detail.session.id,
                sessionName = detail.session.name,
                landmarkNote = detail.session.originLandmarkNote,
                targetAzimuthDeg = detail.session.originAzimuthDeg,
                savedRelativePoints = savedPoints
            )
            // Immediately preview restored points aligned to current origin,
            // allowing user to re-lock once facing their landmark
            val aligned = ArMath3D.transformRelativePointsToCurrentPose(
                relativePoints = savedPoints,
                savedAzimuthDeg = detail.session.originAzimuthDeg,
                currentPose = pose.value
            )
            _rawPoints.value = aligned
            _overlayMode.value = ArOverlayMode.BOTH
        }
    }

    fun lockRelocalizedOrigin() {
        val reloc = _relocalizationState.value
        if (!reloc.isActive) return
        val aligned = ArMath3D.transformRelativePointsToCurrentPose(
            relativePoints = reloc.savedRelativePoints,
            savedAzimuthDeg = reloc.targetAzimuthDeg,
            currentPose = pose.value
        )
        _rawPoints.value = aligned
        _relocalizationState.value = RelocalizationState()
        _statusMessages.tryEmit("Origin locked — restored ${aligned.size} AR points from \"${reloc.sessionName}\".")
    }

    fun dismissRelocalization() {
        _relocalizationState.value = RelocalizationState()
    }

    private fun maybeAutoDropPoint(currentPose: DevicePose) {
        if (!_isAutoDropEnabled.value) return
        if (_relocalizationState.value.isActive) return
        val currentTelemetry = telemetry.value
        if (!currentTelemetry.isConnected) return

        val now = System.currentTimeMillis()
        if (now - lastAutoDropTimeMs < 900L) return

        val prev = lastAutoDropPos
        val minSpacing = preferences.value.autoDropDistanceMeters

        if (prev == null) {
            // Establish initial walk baseline without spamming at startup until first step
            lastAutoDropPos = Triple(currentPose.posX, currentPose.posY, currentPose.posZ)
            return
        }

        val moved = ArMath3D.horizontalDistance(
            currentPose.posX,
            currentPose.posZ,
            prev.first,
            prev.third
        )

        if (moved >= minSpacing) {
            // Place auto-dropped beacon slightly ahead along walking trajectory at chest/waist level
            val dropDistance = 1.25f
            val wx = currentPose.posX + currentPose.forwardX * dropDistance
            val wy = currentPose.posY - 0.15f
            val wz = currentPose.posZ + currentPose.forwardZ * dropDistance

            appendPoint(
                worldX = wx,
                worldY = wy,
                worldZ = wz,
                telemetry = currentTelemetry,
                mode = PlacementMode.AUTO
            )
            lastAutoDropPos = Triple(currentPose.posX, currentPose.posY, currentPose.posZ)
            lastAutoDropTimeMs = now
        }
    }

    private fun appendPoint(
        worldX: Float,
        worldY: Float,
        worldZ: Float,
        telemetry: WifiTelemetry,
        mode: PlacementMode
    ) {
        val point = ArSignalPoint(
            id = nextTempPointId++,
            worldX = worldX,
            worldY = worldY,
            worldZ = worldZ,
            rssiDbm = telemetry.rssiDbm,
            quality = telemetry.quality,
            ssid = telemetry.ssid ?: "SSID Hidden",
            frequencyMhz = telemetry.frequencyMhz,
            linkSpeedMbps = telemetry.linkSpeedMbps,
            placementMode = mode,
            timestampEpochMs = System.currentTimeMillis()
        )
        _rawPoints.update { current ->
            // Cap active live session at 240 points for rock-solid 60fps performance
            val next = if (current.size >= 240) current.drop(1) + point else current + point
            next
        }
    }

    override fun onCleared() {
        poseTracker.stop()
        super.onCleared()
    }

    class Factory(
        private val wifiMonitor: WifiTelemetryMonitor,
        private val poseTracker: SpatialPoseTracker,
        private val scanRepository: ScanRepository,
        private val preferencesRepository: PreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScannerViewModel(
                wifiMonitor = wifiMonitor,
                poseTracker = poseTracker,
                scanRepository = scanRepository,
                preferencesRepository = preferencesRepository
            ) as T
        }
    }
}
