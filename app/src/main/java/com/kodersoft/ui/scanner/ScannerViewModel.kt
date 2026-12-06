package com.kodersoft.ui.scanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kodersoft.ar.ArCoreSessionBridge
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
import com.kodersoft.domain.model.MAX_LANDMARK_NOTE_LENGTH
import com.kodersoft.domain.model.MAX_SCAN_NAME_LENGTH
import com.kodersoft.domain.model.PlacementMode
import com.kodersoft.domain.model.RelocalizationState
import com.kodersoft.domain.model.WifiTelemetry
import com.kodersoft.domain.model.classifySignalQuality
import com.kodersoft.domain.model.sanitizeUntrustedLabel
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
    val arCoreBridge: ArCoreSessionBridge,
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

    // Prefer live 6-DoF ARCore SLAM pose whenever active; automatically fall back to IMU pose otherwise
    val pose: StateFlow<DevicePose> = combine(
        arCoreBridge.arCorePose,
        poseTracker.pose
    ) { arPose, imuPose ->
        arPose ?: imuPose
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = poseTracker.pose.value
    )

    private val _rawPoints = MutableStateFlow<List<ArSignalPoint>>(emptyList())

    // Sync drift-corrected ARCore anchor poses and dynamic dBm calibration thresholds
    val points: StateFlow<List<ArSignalPoint>> = combine(
        _rawPoints,
        arCoreBridge.anchorPositions,
        preferences
    ) { pts, anchorMap, prefs ->
        pts.map { pt ->
            val anchored = anchorMap[pt.id]
            pt.copy(
                worldX = anchored?.first ?: pt.worldX,
                worldY = anchored?.second ?: pt.worldY,
                worldZ = anchored?.third ?: pt.worldZ,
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
        viewModelScope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                if (_rawPoints.value.isEmpty()) {
                    _overlayMode.value = prefs.defaultOverlayMode
                }
            }
        }

        // Observe 6-DoF / walking displacement for auto-drop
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
        if (pose.value.isArCoreActive) return
        poseTracker.applyManualPan(deltaXNorm, deltaYNorm)
    }

    fun nudgeForwardStep() {
        if (pose.value.isArCoreActive) return
        poseTracker.nudgeForwardStep()
    }

    fun onViewportTap(
        screenX: Float,
        screenY: Float
    ): Boolean {
        val currentTelemetry = telemetry.value
        if (!currentTelemetry.isConnected) {
            _statusMessages.tryEmit("Connect to Wi-Fi to record a signal point.")
            return false
        }

        val currentPose = pose.value
        if (currentPose.isArCoreActive && !currentPose.isArCoreTracking) {
            _statusMessages.tryEmit(
                currentPose.trackingHint ?: "Move phone slowly to lock AR tracking first."
            )
            return false
        }

        val (wx, wy, wz) = phoneWorldAnchor(currentPose)
        val pointId = appendPoint(
            worldX = wx,
            worldY = wy,
            worldZ = wz,
            telemetry = currentTelemetry,
            mode = PlacementMode.MANUAL
        )
        if (currentPose.isArCoreActive) {
            arCoreBridge.requestCreateAnchor(pointId, wx, wy, wz)
        }

        lastAutoDropPos = Triple(wx, wy, wz)
        lastAutoDropTimeMs = System.currentTimeMillis()
        _tapRipple.value = TapRippleEvent(screenX, screenY)
        return true
    }

    fun dropPointAtCurrentLocation(): Boolean {
        val currentTelemetry = telemetry.value
        if (!currentTelemetry.isConnected) {
            _statusMessages.tryEmit("Connect to Wi-Fi to drop a signal point.")
            return false
        }

        val currentPose = pose.value
        if (currentPose.isArCoreActive && !currentPose.isArCoreTracking) {
            _statusMessages.tryEmit(
                currentPose.trackingHint ?: "Move phone slowly to lock AR tracking first."
            )
            return false
        }

        val (wx, wy, wz) = phoneWorldAnchor(currentPose)
        val pointId = appendPoint(
            worldX = wx,
            worldY = wy,
            worldZ = wz,
            telemetry = currentTelemetry,
            mode = PlacementMode.MANUAL
        )
        if (currentPose.isArCoreActive) {
            arCoreBridge.requestCreateAnchor(pointId, wx, wy, wz)
        }

        lastAutoDropPos = Triple(wx, wy, wz)
        lastAutoDropTimeMs = System.currentTimeMillis()
        return true
    }

    fun undoLastPoint() {
        var removedId: Long? = null
        _rawPoints.update { current ->
            if (current.isEmpty()) {
                current
            } else {
                removedId = current.last().id
                current.dropLast(1)
            }
        }
        removedId?.let { arCoreBridge.requestDetachAnchor(it) }
    }

    fun clearAllPoints() {
        _rawPoints.value = emptyList()
        lastAutoDropPos = null
        arCoreBridge.requestDetachAllAnchors()
        poseTracker.resetOrigin()
        _relocalizationState.value = RelocalizationState()
        _statusMessages.tryEmit("Cleared active AR points and reset origin.")
    }

    fun saveCurrentScan(name: String, landmarkNote: String) {
        val trimmedName = sanitizeUntrustedLabel(name, MAX_SCAN_NAME_LENGTH)
        val trimmedLandmark = sanitizeUntrustedLabel(landmarkNote, MAX_LANDMARK_NOTE_LENGTH)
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
                    landmarkNote = trimmedLandmark,
                    originPose = originPose,
                    points = activePoints
                )
            }.onSuccess {
                _statusMessages.tryEmit("Saved \"$trimmedName\" (${activePoints.size} points) locally.")
            }.onFailure {
                _statusMessages.tryEmit("Could not save scan locally. Please try again.")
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
            val currentPose = pose.value
            val aligned = ArMath3D.transformRelativePointsToCurrentPose(
                relativePoints = savedPoints,
                savedAzimuthDeg = detail.session.originAzimuthDeg,
                currentPose = currentPose
            )
            arCoreBridge.requestDetachAllAnchors()
            _rawPoints.value = aligned
            if (currentPose.isArCoreActive && currentPose.isArCoreTracking) {
                aligned.forEach { pt ->
                    arCoreBridge.requestCreateAnchor(pt.id, pt.worldX, pt.worldY, pt.worldZ)
                }
            }
            _overlayMode.value = ArOverlayMode.BOTH
        }
    }

    fun lockRelocalizedOrigin() {
        val reloc = _relocalizationState.value
        if (!reloc.isActive) return
        val currentPose = pose.value
        val aligned = ArMath3D.transformRelativePointsToCurrentPose(
            relativePoints = reloc.savedRelativePoints,
            savedAzimuthDeg = reloc.targetAzimuthDeg,
            currentPose = currentPose
        )
        arCoreBridge.requestDetachAllAnchors()
        _rawPoints.value = aligned
        if (currentPose.isArCoreActive && currentPose.isArCoreTracking) {
            aligned.forEach { pt ->
                arCoreBridge.requestCreateAnchor(pt.id, pt.worldX, pt.worldY, pt.worldZ)
            }
        }
        _relocalizationState.value = RelocalizationState()
        _statusMessages.tryEmit("Origin locked — restored ${aligned.size} AR points from \"${reloc.sessionName}\".")
    }

    fun dismissRelocalization() {
        _relocalizationState.value = RelocalizationState()
    }

    private fun maybeAutoDropPoint(currentPose: DevicePose) {
        if (!_isAutoDropEnabled.value) return
        if (_relocalizationState.value.isActive) return
        if (currentPose.isArCoreActive && !currentPose.isArCoreTracking) return
        val currentTelemetry = telemetry.value
        if (!currentTelemetry.isConnected) return

        val now = System.currentTimeMillis()
        if (now - lastAutoDropTimeMs < 900L) return

        val prev = lastAutoDropPos
        val minSpacing = preferences.value.autoDropDistanceMeters

        if (prev == null) {
            // Establish initial position baseline without spamming at startup
            lastAutoDropPos = phoneWorldAnchor(currentPose)
            return
        }

        val moved = ArMath3D.distance3D(
            currentPose.posX,
            currentPose.posY,
            currentPose.posZ,
            prev.first,
            prev.second,
            prev.third
        )

        if (moved >= minSpacing) {
            val (wx, wy, wz) = phoneWorldAnchor(currentPose)
            val pointId = appendPoint(
                worldX = wx,
                worldY = wy,
                worldZ = wz,
                telemetry = currentTelemetry,
                mode = PlacementMode.AUTO
            )
            if (currentPose.isArCoreActive) {
                arCoreBridge.requestCreateAnchor(pointId, wx, wy, wz)
            }
            lastAutoDropPos = Triple(wx, wy, wz)
            lastAutoDropTimeMs = now
        }
    }

    private fun appendPoint(
        worldX: Float,
        worldY: Float,
        worldZ: Float,
        telemetry: WifiTelemetry,
        mode: PlacementMode
    ): Long {
        val pointId = nextTempPointId++
        val point = ArSignalPoint(
            id = pointId,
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
        var evictedId: Long? = null
        _rawPoints.update { current ->
            // Cap active live session at 240 points for rock-solid 60fps performance
            if (current.size >= 240) {
                evictedId = current.first().id
                current.drop(1) + point
            } else {
                current + point
            }
        }
        evictedId?.let { arCoreBridge.requestDetachAnchor(it) }
        return pointId
    }

    override fun onCleared() {
        arCoreBridge.requestDetachAllAnchors()
        poseTracker.stop()
        super.onCleared()
    }

    class Factory(
        private val wifiMonitor: WifiTelemetryMonitor,
        private val poseTracker: SpatialPoseTracker,
        private val arCoreBridge: ArCoreSessionBridge,
        private val scanRepository: ScanRepository,
        private val preferencesRepository: PreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScannerViewModel(
                wifiMonitor = wifiMonitor,
                poseTracker = poseTracker,
                arCoreBridge = arCoreBridge,
                scanRepository = scanRepository,
                preferencesRepository = preferencesRepository
            ) as T
        }
    }

    companion object {
        /**
         * Returns the world-space anchor coordinate corresponding to the phone's
         * current physical position (never offset along camera aim direction).
         */
        fun phoneWorldAnchor(pose: DevicePose): Triple<Float, Float, Float> =
            Triple(pose.posX, pose.posY, pose.posZ)
    }
}
