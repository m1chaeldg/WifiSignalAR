package com.kodersoft.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.kodersoft.domain.model.SignalQuality

// Dark Tactical RF Instrument Surface Tokens
val TacticalObsidian = Color(0xFF080C10)
val TacticalSurface = Color(0xFF0E151D)
val TacticalSurfaceElevated = Color(0xFF15202B)
val TacticalSurfaceBright = Color(0xFF1C2A38)
val TacticalHudGlass = Color(0xCC0A1017)
val TacticalHudGlassStrong = Color(0xE60B121A)
val TacticalBorder = Color(0xFF243647)
val TacticalBorderBright = Color(0xFF335069)

// Primary Tactical Instrument Accent
val TacticalCyan = Color(0xFF00E5FF)
val TacticalCyanContainer = Color(0xFF083542)
val TacticalOnCyan = Color(0xFF002026)

// Semantic Wi-Fi Signal Strength Palette
val SignalStrongGreen = Color(0xFF00E676)
val SignalStrongContainer = Color(0xFF0A3320)
val SignalModerateYellow = Color(0xFFFFD600)
val SignalModerateContainer = Color(0xFF3A3106)
val SignalWeakRed = Color(0xFFFF3D57)
val SignalWeakContainer = Color(0xFF3D0E17)
val SignalDisconnectedGray = Color(0xFF6B7D8F)

// High-Contrast Ink Tokens
val TacticalInk = Color(0xFFF0F6FC)
val TacticalInkSecondary = Color(0xFF9EB1C4)
val TacticalInkMuted = Color(0xFF64788C)

fun SignalQuality.toColor(): Color = when (this) {
    SignalQuality.STRONG -> SignalStrongGreen
    SignalQuality.MODERATE -> SignalModerateYellow
    SignalQuality.WEAK -> SignalWeakRed
    SignalQuality.DISCONNECTED -> SignalDisconnectedGray
}

fun SignalQuality.toContainerColor(): Color = when (this) {
    SignalQuality.STRONG -> SignalStrongContainer
    SignalQuality.MODERATE -> SignalModerateContainer
    SignalQuality.WEAK -> SignalWeakContainer
    SignalQuality.DISCONNECTED -> TacticalSurfaceElevated
}

/**
 * Maps a continuous dBm reading onto a smooth perceptual Green -> Yellow -> Red ramp
 * anchored around the user's configured strong and moderate dBm thresholds.
 */
fun interpolateSignalColor(
    rssiDbm: Float,
    strongThresholdDbm: Int = -60,
    moderateThresholdDbm: Int = -75
): Color {
    val strongPeak = (strongThresholdDbm + 10).toFloat()
    val midPoint = ((strongThresholdDbm + moderateThresholdDbm) / 2f)
    val weakFloor = (moderateThresholdDbm - 12).toFloat()

    return when {
        rssiDbm >= strongPeak -> SignalStrongGreen
        rssiDbm >= midPoint -> {
            val t = ((rssiDbm - midPoint) / (strongPeak - midPoint).coerceAtLeast(1f)).coerceIn(0f, 1f)
            lerp(SignalModerateYellow, SignalStrongGreen, t)
        }
        rssiDbm >= weakFloor -> {
            val t = ((rssiDbm - weakFloor) / (midPoint - weakFloor).coerceAtLeast(1f)).coerceIn(0f, 1f)
            lerp(SignalWeakRed, SignalModerateYellow, t)
        }
        else -> SignalWeakRed
    }
}
