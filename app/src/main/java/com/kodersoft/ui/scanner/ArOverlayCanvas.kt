package com.kodersoft.ui.scanner

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kodersoft.ar.ArMath3D
import com.kodersoft.ar.ProjectedPoint
import com.kodersoft.domain.model.ArOverlayMode
import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.DevicePose
import com.kodersoft.domain.model.HeatmapMesh
import com.kodersoft.domain.model.HudPreferences
import com.kodersoft.domain.model.WifiTelemetry
import com.kodersoft.ui.theme.JetBrainsMonoFontFamily
import com.kodersoft.ui.theme.TacticalCyan
import com.kodersoft.ui.theme.TacticalHudGlassStrong
import com.kodersoft.ui.theme.TacticalInk
import com.kodersoft.ui.theme.TacticalObsidian
import com.kodersoft.ui.theme.toColor
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class RenderableQuad(
    val p0: ProjectedPoint,
    val p1: ProjectedPoint,
    val p2: ProjectedPoint,
    val p3: ProjectedPoint,
    val avgDepth: Float,
    val fillColor: Color,
    val avgConfidence: Float
)

private data class RenderableBeacon(
    val point: ArSignalPoint,
    val projected: ProjectedPoint
)

/**
 * 60fps 3D perspective AR renderer drawing:
 * 1. Optional dark tactical 3D reference grid when camera is inactive
 * 2. Smooth interpolated 3D IDW Heatmap surface mesh + contour isolines
 * 3. Connecting 3D spatial trajectory lines
 * 4. Depth-sorted color-coded 3D Wi-Fi signal beacons + dBm tags + off-screen indicators
 * 5. Dynamic signal-colored center reticle & tap sonar pulse
 */
@Composable
fun ArOverlayCanvas(
    pose: DevicePose,
    telemetry: WifiTelemetry,
    points: List<ArSignalPoint>,
    heatmapMesh: HeatmapMesh,
    overlayMode: ArOverlayMode,
    preferences: HudPreferences,
    showFallbackGrid: Boolean,
    tapRipple: TapRippleEvent?,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()

    val reticleColor by animateColorAsState(
        targetValue = telemetry.quality.toColor(),
        animationSpec = tween(260),
        label = "reticleColor"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "hudPulse")
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulsePhase"
    )

    val rippleProgress = remember { Animatable(1f) }
    LaunchedEffect(tapRipple?.id) {
        if (tapRipple != null) {
            rippleProgress.snapTo(0f)
            rippleProgress.animateTo(1f, animationSpec = tween(520, easing = FastOutSlowInEasing))
        }
    }

    val labelTextStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = TacticalInk
        )
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Layer 0: Dark Tactical 3D Grid when operating without live camera
        if (showFallbackGrid) {
            drawTactical3DGridBackdrop(pose, w, h)
        }

        // Layer 1: Smooth 3D Interpolated IDW Heatmap Surface + Contour Isolines
        if ((overlayMode == ArOverlayMode.HEATMAP || overlayMode == ArOverlayMode.BOTH) &&
            !heatmapMesh.isEmpty
        ) {
            draw3DHeatmapSurface(
                mesh = heatmapMesh,
                pose = pose,
                opacityMultiplier = preferences.heatmapOpacity,
                width = w,
                height = h
            )
        }

        // Layer 2: 3D Connecting Trajectory Lines
        if (preferences.showTrails && overlayMode != ArOverlayMode.HEATMAP && points.size >= 2) {
            drawTrajectoryVectors(points, pose, w, h)
        }

        // Layer 3: Depth-Sorted 3D Color-Coded Signal Beacons + Off-Screen Indicators
        if (overlayMode == ArOverlayMode.POINTS || overlayMode == ArOverlayMode.BOTH) {
            draw3DSignalBeacons(
                points = points,
                pose = pose,
                showLabels = preferences.showDbmLabels,
                pulsePhase = pulsePhase,
                textMeasurer = textMeasurer,
                labelTextStyle = labelTextStyle,
                width = w,
                height = h
            )
        }

        // Layer 4: Center Tactical Reticle
        drawTacticalReticle(
            color = reticleColor,
            pulsePhase = pulsePhase,
            isConnected = telemetry.isConnected
        )

        // Layer 5: Tap-to-Place Sonar Pulse
        if (tapRipple != null && rippleProgress.value < 0.99f) {
            val t = rippleProgress.value
            val maxR = 64.dp.toPx()
            val currentR = 10.dp.toPx() + t * maxR
            val alpha = (1f - t).coerceIn(0f, 1f)
            drawCircle(
                color = reticleColor.copy(alpha = alpha * 0.75f),
                radius = currentR,
                center = Offset(tapRipple.x, tapRipple.y),
                style = Stroke(width = 2.5.dp.toPx())
            )
            drawCircle(
                color = TacticalCyan.copy(alpha = alpha * 0.45f),
                radius = currentR * 0.55f,
                center = Offset(tapRipple.x, tapRipple.y),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}

private fun DrawScope.drawTactical3DGridBackdrop(
    pose: DevicePose,
    width: Float,
    height: Float
) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF070C12), TacticalObsidian, Color(0xFF0B141D))
        )
    )

    // Draw perspective 3D ground reference grid at y = -1.1m around user
    val floorY = pose.posY - 1.1f
    val baseX = kotlin.math.floor(pose.posX.toDouble()).toFloat()
    val baseZ = kotlin.math.floor(pose.posZ.toDouble()).toFloat()
    val gridRadius = 6

    for (i in -gridRadius..gridRadius) {
        val xLine = baseX + i
        val pStart = ArMath3D.projectWorldToScreen(xLine, floorY, baseZ - gridRadius, pose, width, height)
        val pEnd = ArMath3D.projectWorldToScreen(xLine, floorY, baseZ + gridRadius, pose, width, height)
        if (pStart.isInFront && pEnd.isInFront) {
            drawLine(
                color = TacticalCyan.copy(alpha = if (i == 0) 0.22f else 0.09f),
                start = Offset(pStart.screenX, pStart.screenY),
                end = Offset(pEnd.screenX, pEnd.screenY),
                strokeWidth = if (i == 0) 1.5.dp.toPx() else 1.dp.toPx()
            )
        }

        val zLine = baseZ + i
        val qStart = ArMath3D.projectWorldToScreen(baseX - gridRadius, floorY, zLine, pose, width, height)
        val qEnd = ArMath3D.projectWorldToScreen(baseX + gridRadius, floorY, zLine, pose, width, height)
        if (qStart.isInFront && qEnd.isInFront) {
            drawLine(
                color = TacticalCyan.copy(alpha = if (i == 0) 0.22f else 0.09f),
                start = Offset(qStart.screenX, qStart.screenY),
                end = Offset(qEnd.screenX, qEnd.screenY),
                strokeWidth = if (i == 0) 1.5.dp.toPx() else 1.dp.toPx()
            )
        }
    }
}

private fun DrawScope.draw3DHeatmapSurface(
    mesh: HeatmapMesh,
    pose: DevicePose,
    opacityMultiplier: Float,
    width: Float,
    height: Float
) {
    val projectedVertices = Array(mesh.vertices.size) { idx ->
        val v = mesh.vertices[idx]
        ArMath3D.projectWorldToScreen(v.worldX, v.worldY, v.worldZ, pose, width, height)
    }

    val quads = ArrayList<RenderableQuad>((mesh.rows - 1) * (mesh.cols - 1))

    for (r in 0 until mesh.rows - 1) {
        for (c in 0 until mesh.cols - 1) {
            val i0 = r * mesh.cols + c
            val i1 = r * mesh.cols + (c + 1)
            val i2 = (r + 1) * mesh.cols + (c + 1)
            val i3 = (r + 1) * mesh.cols + c

            val p0 = projectedVertices[i0]
            val p1 = projectedVertices[i1]
            val p2 = projectedVertices[i2]
            val p3 = projectedVertices[i3]

            if (!p0.isInFront || !p1.isInFront || !p2.isInFront || !p3.isInFront) continue

            val v0 = mesh.vertices[i0]
            val v1 = mesh.vertices[i1]
            val v2 = mesh.vertices[i2]
            val v3 = mesh.vertices[i3]

            val avgConf = (v0.confidenceAlpha + v1.confidenceAlpha + v2.confidenceAlpha + v3.confidenceAlpha) * 0.25f
            if (avgConf < 0.06f) continue

            // Blend 4 corner colors smoothly for continuous surface gradient
            val topBlend = lerp(v0.color, v1.color, 0.5f)
            val bottomBlend = lerp(v3.color, v2.color, 0.5f)
            val centerColor = lerp(topBlend, bottomBlend, 0.5f)
            val avgDepth = (p0.depthMeters + p1.depthMeters + p2.depthMeters + p3.depthMeters) * 0.25f

            quads.add(
                RenderableQuad(
                    p0 = p0,
                    p1 = p1,
                    p2 = p2,
                    p3 = p3,
                    avgDepth = avgDepth,
                    fillColor = centerColor,
                    avgConfidence = avgConf
                )
            )
        }
    }

    // Painter's algorithm: farthest quads first
    quads.sortByDescending { it.avgDepth }

    val quadPath = Path()
    val wireStroke = 0.65.dp.toPx()

    for (quad in quads) {
        quadPath.reset()
        quadPath.moveTo(quad.p0.screenX, quad.p0.screenY)
        quadPath.lineTo(quad.p1.screenX, quad.p1.screenY)
        quadPath.lineTo(quad.p2.screenX, quad.p2.screenY)
        quadPath.lineTo(quad.p3.screenX, quad.p3.screenY)
        quadPath.close()

        val fillAlpha = (quad.avgConfidence * opacityMultiplier).coerceIn(0f, 0.78f)
        drawPath(
            path = quadPath,
            color = quad.fillColor.copy(alpha = fillAlpha),
            style = Fill
        )
        drawPath(
            path = quadPath,
            color = Color.White.copy(alpha = (quad.avgConfidence * 0.14f).coerceIn(0f, 0.16f)),
            style = Stroke(width = wireStroke)
        )
    }

    // Draw crisp Marching Squares iso-signal contour boundaries (-60 dBm, -75 dBm)
    val contourStroke = 1.8.dp.toPx()
    for (seg in mesh.contours) {
        val a = ArMath3D.projectWorldToScreen(seg.startX, seg.startY, seg.startZ, pose, width, height)
        val b = ArMath3D.projectWorldToScreen(seg.endX, seg.endY, seg.endZ, pose, width, height)
        if (a.isInFront && b.isInFront) {
            drawLine(
                color = seg.color.copy(alpha = 0.82f),
                start = Offset(a.screenX, a.screenY),
                end = Offset(b.screenX, b.screenY),
                strokeWidth = contourStroke,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawTrajectoryVectors(
    points: List<ArSignalPoint>,
    pose: DevicePose,
    width: Float,
    height: Float
) {
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
    val strokeW = 1.5.dp.toPx()
    for (i in 1 until points.size) {
        val prev = points[i - 1]
        val curr = points[i]
        val p1 = ArMath3D.projectWorldToScreen(prev.worldX, prev.worldY, prev.worldZ, pose, width, height)
        val p2 = ArMath3D.projectWorldToScreen(curr.worldX, curr.worldY, curr.worldZ, pose, width, height)
        if (p1.isInFront && p2.isInFront) {
            val lineColor = lerp(prev.quality.toColor(), curr.quality.toColor(), 0.5f)
            drawLine(
                color = lineColor.copy(alpha = 0.42f),
                start = Offset(p1.screenX, p1.screenY),
                end = Offset(p2.screenX, p2.screenY),
                strokeWidth = strokeW,
                pathEffect = dashEffect
            )
        }
    }
}

private fun DrawScope.draw3DSignalBeacons(
    points: List<ArSignalPoint>,
    pose: DevicePose,
    showLabels: Boolean,
    pulsePhase: Float,
    textMeasurer: TextMeasurer,
    labelTextStyle: TextStyle,
    width: Float,
    height: Float
) {
    val renderables = points.map { pt ->
        RenderableBeacon(
            point = pt,
            projected = ArMath3D.projectWorldToScreen(
                pt.worldX,
                pt.worldY,
                pt.worldZ,
                pose,
                width,
                height
            )
        )
    }.sortedByDescending { it.projected.depthMeters }

    val edgeMargin = 22.dp.toPx()

    for (item in renderables) {
        val proj = item.projected
        val color = item.point.quality.toColor()

        if (!proj.isInFront || !proj.isOnScreen) {
            // Draw compact tactical edge chevron indicator for off-screen 3D points
            val cx = width / 2f
            val cy = height / 2f
            val rx = (width / 2f) - edgeMargin
            val ry = (height / 2f) - 110.dp.toPx()
            val angle = proj.offScreenAngleRad
            val ix = (cx + cos(angle) * rx).coerceIn(edgeMargin, width - edgeMargin)
            val iy = (cy + sin(angle) * ry).coerceIn(110.dp.toPx(), height - 140.dp.toPx())

            drawCircle(
                color = color.copy(alpha = 0.65f),
                radius = 4.dp.toPx(),
                center = Offset(ix, iy)
            )
            continue
        }

        // Perspective size scaling inversely with depth
        val depthScale = (2.2f / proj.depthMeters.coerceIn(0.6f, 9.0f)).coerceIn(0.45f, 1.85f)
        val coreRadius = 11.dp.toPx() * depthScale
        val haloRadius = (24.dp.toPx() + pulsePhase * 6.dp.toPx()) * depthScale
        val center = Offset(proj.screenX, proj.screenY)

        // Outer soft radial RF glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    color.copy(alpha = 0.52f),
                    color.copy(alpha = 0.16f),
                    Color.Transparent
                ),
                center = center,
                radius = haloRadius
            ),
            radius = haloRadius,
            center = center
        )

        // Tactical outer targeting ring
        drawCircle(
            color = color.copy(alpha = 0.85f),
            radius = coreRadius * 1.42f,
            center = center,
            style = Stroke(width = (1.6.dp.toPx() * depthScale).coerceAtLeast(1f))
        )

        // Glowing solid core sphere
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.92f), color),
                center = Offset(center.x - coreRadius * 0.25f, center.y - coreRadius * 0.25f),
                radius = coreRadius * 1.3f
            ),
            radius = coreRadius,
            center = center
        )

        // Floating dBm telemetry badge above closer points
        if (showLabels && proj.depthMeters <= 6.5f) {
            val labelText = "${item.point.rssiDbm} dBm"
            val measured = textMeasurer.measure(labelText, style = labelTextStyle)
            val padH = 6.dp.toPx()
            val padV = 3.dp.toPx()
            val pillW = measured.size.width + padH * 2f
            val pillH = measured.size.height + padV * 2f
            val pillX = center.x - pillW / 2f
            val pillY = center.y - coreRadius * 1.65f - pillH - 4.dp.toPx()

            drawRoundRect(
                color = TacticalHudGlassStrong,
                topLeft = Offset(pillX, pillY),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            drawRoundRect(
                color = color.copy(alpha = 0.78f),
                topLeft = Offset(pillX, pillY),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                style = Stroke(width = 1.dp.toPx())
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(pillX + padH, pillY + padV)
            )
        }
    }
}

private fun DrawScope.drawTacticalReticle(
    color: Color,
    pulsePhase: Float,
    isConnected: Boolean
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val baseRadius = min(size.width, size.height) * 0.062f
    val dynamicRadius = baseRadius + if (isConnected) pulsePhase * 4.dp.toPx() else 0f
    val bracketLen = 10.dp.toPx()
    val strokeW = 2.dp.toPx()

    // Subtle center ring
    drawCircle(
        color = color.copy(alpha = 0.28f),
        radius = dynamicRadius,
        center = Offset(cx, cy),
        style = Stroke(width = 1.2.dp.toPx())
    )

    // 4 Corner tactical precision brackets
    val halfBox = dynamicRadius + 6.dp.toPx()
    val corners = listOf(
        Pair(Offset(cx - halfBox, cy - halfBox), Offset(1f, 1f)),
        Pair(Offset(cx + halfBox, cy - halfBox), Offset(-1f, 1f)),
        Pair(Offset(cx - halfBox, cy + halfBox), Offset(1f, -1f)),
        Pair(Offset(cx + halfBox, cy + halfBox), Offset(-1f, -1f))
    )

    for ((corner, dir) in corners) {
        drawLine(
            color = color.copy(alpha = 0.9f),
            start = corner,
            end = Offset(corner.x + dir.x * bracketLen, corner.y),
            strokeWidth = strokeW,
            cap = StrokeCap.Square
        )
        drawLine(
            color = color.copy(alpha = 0.9f),
            start = corner,
            end = Offset(corner.x, corner.y + dir.y * bracketLen),
            strokeWidth = strokeW,
            cap = StrokeCap.Square
        )
    }

    // Center crosshair dot
    drawCircle(
        color = color,
        radius = 3.dp.toPx(),
        center = Offset(cx, cy)
    )
}
