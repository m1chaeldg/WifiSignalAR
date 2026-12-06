package com.kodersoft.domain.model

import androidx.compose.ui.graphics.Color

enum class SignalQuality {
    STRONG,
    MODERATE,
    WEAK,
    DISCONNECTED
}

enum class PlacementMode {
    AUTO,
    MANUAL
}

enum class ArOverlayMode {
    POINTS,
    HEATMAP,
    BOTH
}

data class WifiTelemetry(
    val isConnected: Boolean = false,
    val rssiDbm: Int = -127,
    val ssid: String? = null,
    val requiresLocationForSsid: Boolean = false,
    val frequencyMhz: Int = 0,
    val channel: Int = 0,
    val bandLabel: String = "--",
    val linkSpeedMbps: Int = 0,
    val quality: SignalQuality = SignalQuality.DISCONNECTED,
    val timestampEpochMs: Long = 0L
)

data class ArSignalPoint(
    val id: Long = 0L,
    val worldX: Float,
    val worldY: Float,
    val worldZ: Float,
    val rssiDbm: Int,
    val quality: SignalQuality,
    val ssid: String,
    val frequencyMhz: Int,
    val linkSpeedMbps: Int,
    val placementMode: PlacementMode,
    val timestampEpochMs: Long
)

data class DevicePose(
    val posX: Float = 0f,
    val posY: Float = 0f,
    val posZ: Float = 0f,
    val rightX: Float = 1f,
    val rightY: Float = 0f,
    val rightZ: Float = 0f,
    val upX: Float = 0f,
    val upY: Float = 1f,
    val upZ: Float = 0f,
    val forwardX: Float = 0f,
    val forwardY: Float = 0f,
    val forwardZ: Float = -1f,
    val azimuthDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val projScaleX: Float = 0f,
    val projScaleY: Float = 0f,
    val projOffsetX: Float = 0f,
    val projOffsetY: Float = 0f,
    val isArCoreActive: Boolean = false,
    val isArCoreTracking: Boolean = false,
    val trackingHint: String? = null,
    val hasOrientationSensor: Boolean = false,
    val hasStepSensor: Boolean = false,
    val hasAccelerometer: Boolean = false
)

data class HudPreferences(
    val strongThresholdDbm: Int = -60,
    val moderateThresholdDbm: Int = -75,
    val autoDropDistanceMeters: Float = 1.2f,
    val heatmapOpacity: Float = 0.42f,
    val heatmapElevationOffset: Float = -0.35f,
    val defaultOverlayMode: ArOverlayMode = ArOverlayMode.BOTH,
    val showTrails: Boolean = false,
    val showDbmLabels: Boolean = true,
    val showMiniRadar: Boolean = true,
    val hapticsEnabled: Boolean = true
)

data class HeatmapVertex(
    val worldX: Float,
    val worldY: Float,
    val worldZ: Float,
    val rssiDbm: Float,
    val color: Color,
    val confidenceAlpha: Float
)

data class HeatmapContourSegment(
    val startX: Float,
    val startY: Float,
    val startZ: Float,
    val endX: Float,
    val endY: Float,
    val endZ: Float,
    val thresholdDbm: Int,
    val color: Color
)

data class HeatmapMesh(
    val cols: Int = 0,
    val rows: Int = 0,
    val minX: Float = 0f,
    val maxX: Float = 0f,
    val minZ: Float = 0f,
    val maxZ: Float = 0f,
    val elevationY: Float = 0f,
    val vertices: List<HeatmapVertex> = emptyList(),
    val contours: List<HeatmapContourSegment> = emptyList()
) {
    val isEmpty: Boolean get() = cols < 2 || rows < 2 || vertices.isEmpty()

    fun vertexAt(row: Int, col: Int): HeatmapVertex = vertices[row * cols + col]
}

data class RelocalizationState(
    val isActive: Boolean = false,
    val sessionId: Long = 0L,
    val sessionName: String = "",
    val landmarkNote: String = "",
    val targetAzimuthDeg: Float = 0f,
    val savedRelativePoints: List<ArSignalPoint> = emptyList()
)

fun classifySignalQuality(
    isConnected: Boolean,
    rssiDbm: Int,
    strongThresholdDbm: Int = -60,
    moderateThresholdDbm: Int = -75
): SignalQuality {
    if (!isConnected || rssiDbm <= -120) return SignalQuality.DISCONNECTED
    return when {
        rssiDbm >= strongThresholdDbm -> SignalQuality.STRONG
        rssiDbm >= moderateThresholdDbm -> SignalQuality.MODERATE
        else -> SignalQuality.WEAK
    }
}

fun frequencyToBandLabel(frequencyMhz: Int): String = when {
    frequencyMhz in 2400..2500 -> "2.4 GHz"
    frequencyMhz in 4900..5900 -> "5 GHz"
    frequencyMhz in 5925..7125 -> "6 GHz"
    frequencyMhz > 0 -> "${frequencyMhz} MHz"
    else -> "--"
}

fun frequencyToChannel(frequencyMhz: Int): Int = when {
    frequencyMhz == 2484 -> 14
    frequencyMhz in 2412..2472 -> (frequencyMhz - 2407) / 5
    frequencyMhz in 5180..5885 -> (frequencyMhz - 5000) / 5
    frequencyMhz in 5955..7115 -> (frequencyMhz - 5950) / 5
    else -> 0
}

const val MAX_SSID_LENGTH = 64
const val MAX_SCAN_NAME_LENGTH = 80
const val MAX_LANDMARK_NOTE_LENGTH = 200
const val MAX_SEARCH_QUERY_LENGTH = 100
const val MAX_WORLD_COORDINATE_METERS = 500f

/**
 * Strips ISO control characters, line breaks, and Unicode bidirectional/format override characters
 * from untrusted text (such as external Wi-Fi SSIDs or user-supplied scan metadata) and enforces
 * a strict maximum length.
 */
fun sanitizeUntrustedLabel(raw: String?, maxLength: Int): String {
    if (raw.isNullOrEmpty() || maxLength <= 0) return ""
    val sb = StringBuilder(minOf(raw.length, maxLength))
    var lastWasSpace = false
    for (ch in raw) {
        if (sb.length >= maxLength) break
        val type = Character.getType(ch)
        when {
            ch == '\n' || ch == '\r' || ch == '\t' -> {
                if (sb.isNotEmpty() && !lastWasSpace) {
                    sb.append(' ')
                    lastWasSpace = true
                }
            }
            Character.isISOControl(ch) ||
                type == Character.FORMAT.toInt() ||
                type == Character.CONTROL.toInt() ||
                type == Character.SURROGATE.toInt() -> {
                // Drop control and bidirectional spoofing characters
            }
            else -> {
                sb.append(ch)
                lastWasSpace = ch == ' '
            }
        }
    }
    return sb.toString().trim()
}

/**
 * Ensures a 3D spatial coordinate is finite and within reasonable indoor survey bounds.
 */
fun sanitizeFiniteCoordinate(value: Float, fallback: Float = 0f): Float {
    if (!value.isFinite()) return fallback
    return value.coerceIn(-MAX_WORLD_COORDINATE_METERS, MAX_WORLD_COORDINATE_METERS)
}
