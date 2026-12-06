package com.kodersoft.ui.scanner

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.DevicePose
import com.kodersoft.ui.theme.JetBrainsMonoFontFamily
import com.kodersoft.ui.theme.TacticalBorderBright
import com.kodersoft.ui.theme.TacticalCyan
import com.kodersoft.ui.theme.TacticalHudGlassStrong
import com.kodersoft.ui.theme.TacticalInkMuted
import com.kodersoft.ui.theme.toColor
import kotlin.math.cos
import kotlin.math.sin

/**
 * Compact circular top-down tactical radar displaying surrounding plotted 3D Wi-Fi points
 * relative to the user's current position and live camera heading cone.
 */
@Composable
fun TacticalMiniRadar(
    pose: DevicePose,
    points: List<ArSignalPoint>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(102.dp)
            .clip(CircleShape)
            .background(TacticalHudGlassStrong)
            .border(1.dp, TacticalBorderBright, CircleShape)
            .semantics { contentDescription = "Top-down signal radar with ${points.size} points" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(96.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val maxRadius = size.minDimension / 2f - 4.dp.toPx()
            val radarRangeMeters = 6.0f

            // Concentric range rings (2m, 4m, 6m)
            for (frac in listOf(0.33f, 0.66f, 1.0f)) {
                drawCircle(
                    color = TacticalCyan.copy(alpha = 0.16f),
                    radius = maxRadius * frac,
                    center = Offset(cx, cy),
                    style = Stroke(width = 0.8.dp.toPx())
                )
            }

            // Crosshair axes
            drawLine(
                color = TacticalCyan.copy(alpha = 0.12f),
                start = Offset(cx - maxRadius, cy),
                end = Offset(cx + maxRadius, cy),
                strokeWidth = 0.7.dp.toPx()
            )
            drawLine(
                color = TacticalCyan.copy(alpha = 0.12f),
                start = Offset(cx, cy - maxRadius),
                end = Offset(cx, cy + maxRadius),
                strokeWidth = 0.7.dp.toPx()
            )

            // Facing FOV cone (always oriented up in head-up radar mode)
            val fovHalfRad = Math.toRadians(31.0).toFloat()
            val conePath = Path().apply {
                moveTo(cx, cy)
                lineTo(cx - sin(fovHalfRad) * maxRadius * 0.85f, cy - cos(fovHalfRad) * maxRadius * 0.85f)
                lineTo(cx + sin(fovHalfRad) * maxRadius * 0.85f, cy - cos(fovHalfRad) * maxRadius * 0.85f)
                close()
            }
            drawPath(
                path = conePath,
                brush = Brush.radialGradient(
                    colors = listOf(TacticalCyan.copy(alpha = 0.34f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = maxRadius * 0.88f
                )
            )

            // Plot points in head-up radar coordinates (forward = up, right = right)
            val yawRad = Math.toRadians(pose.azimuthDeg.toDouble()).toFloat()
            val cosY = cos(yawRad)
            val sinY = sin(yawRad)

            for (pt in points) {
                val dx = pt.worldX - pose.posX
                val dz = pt.worldZ - pose.posZ

                // Rotate world offset by -azimuth so camera forward points straight up (-Y on Canvas)
                val localRight = dx * cosY + dz * sinY
                val localForward = dx * sinY - dz * cosY

                val px = cx + (localRight / radarRangeMeters) * maxRadius
                val py = cy - (localForward / radarRangeMeters) * maxRadius

                // Clamp inside radar circle
                val vx = px - cx
                val vy = py - cy
                val distPx = kotlin.math.hypot(vx, vy)
                val clampedX: Float
                val clampedY: Float
                if (distPx > maxRadius - 4f) {
                    val s = (maxRadius - 4f) / distPx
                    clampedX = cx + vx * s
                    clampedY = cy + vy * s
                } else {
                    clampedX = px
                    clampedY = py
                }

                val ptColor = pt.quality.toColor()
                drawCircle(
                    color = ptColor.copy(alpha = 0.35f),
                    radius = 5.5.dp.toPx(),
                    center = Offset(clampedX, clampedY)
                )
                drawCircle(
                    color = ptColor,
                    radius = 2.8.dp.toPx(),
                    center = Offset(clampedX, clampedY)
                )
            }

            // Center user marker
            drawCircle(
                color = TacticalCyan,
                radius = 3.2.dp.toPx(),
                center = Offset(cx, cy)
            )
        }

        // Heading readout at bottom edge of radar
        Text(
            text = "${pose.azimuthDeg.toInt()}°",
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            color = TacticalInkMuted,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 3.dp)
        )
    }
}
