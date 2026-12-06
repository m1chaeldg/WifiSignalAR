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
import com.kodersoft.domain.model.PlacementMode
import com.kodersoft.domain.model.WifiTelemetry
import com.kodersoft.ui.theme.JetBrainsMonoFontFamily
import com.kodersoft.ui.theme.TacticalCyan
import com.kodersoft.ui.theme.TacticalHudGlassStrong
import com.kodersoft.ui.theme.TacticalInk
import com.kodersoft.ui.theme.TacticalObsidian
import com.kodersoft.ui.theme.toColor
import java.util.Locale
import kotlin.math.cos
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

private const val AT_PHONE_PROXIMITY_METERS = 0.30f

/**
 * 60fps 3D perspective AR renderer drawing:
 * 1. Optional dark tactical 3D reference grid when camera is inactive
 * 2. Smooth interpolated 3D IDW Heatmap surface mesh + contour isolines
 * 3. Optional 3D trajectory links between captured phone positions
 * 4. Depth-sorted world-locked 3D Wi-Fi signal markers directly at the phone's capture location
 *    with floating dBm/distance tags and directional off-screen chevrons
 * 5. Minimal AR horizon orientation cue & drop pulse feedback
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

    val signalAccentColor by animateColorAsState(
        targetValue = telemetry.quality.toColor(),
        animationSpec = tween(260),
        label = "signalAccentColor"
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

    val ssidTextStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 9.5.sp,
            color = TacticalCyan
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

        // Layer 2: Optional 3D Connecting Trajectory Lines directly between signal points
        if (preferences.showTrails && overlayMode != ArOverlayMode.HEATMAP && points.size >= 2) {
            drawTrajectoryVectors(points, pose, w, h)
        }

        // Layer 3: World-Locked 3D Signal Markers at Exact Phone Capture Locations
        if (overlayMode == ArOverlayMode.POINTS || overlayMode == ArOverlayMode.BOTH) {
            draw3DSignalBeacons(
                points = points,
                pose = pose,
                showLabels = preferences.showDbmLabels,
                pulsePhase = pulsePhase,
                textMeasurer = textMeasurer,
                labelTextStyle = labelTextStyle,
                ssidTextStyle = ssidTextStyle,
                width = w,
                height = h
            )
        }

        // Layer 4: Minimal AR Horizon Orientation Cue
        drawHorizonReference(
            color = signalAccentColor,
            pulsePhase = pulsePhase,
            isConnected = telemetry.isConnected
        )

        // Layer 5: Manual Drop Sonar Pulse
        if (tapRipple != null && rippleProgress.value < 0.99f) {
            val t = rippleProgress.value
            val maxR = 64.dp.toPx()
            val currentR = 10.dp.toPx() + t * maxR
            val alpha = (1f - t).coerceIn(0f, 1f)
            drawCircle(
                color = signalAccentColor.copy(alpha = alpha * 0.75f),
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

    val floorY = pose.posY - 1.15f
    val baseX = kotlin.math.floor(pose.posX.toDouble()).toFloat()
    val baseZ = kotlin.math.floor(pose.posZ.toDouble()).toFloat()
    val gridRadius = 6

    for (i in -gridRadius..gridRadius) {
        val xLine = baseX + i
        val segX = ArMath3D.projectClippedSegment(
            ax = xLine, ay = floorY, az = baseZ - gridRadius,
            bx = xLine, by = floorY, bz = baseZ + gridRadius,
            pose = pose, viewportWidth = width, viewportHeight = height
        )
        if (segX != null) {
            drawLine(
                color = TacticalCyan.copy(alpha = if (i == 0) 0.24f else 0.09f),
                start = Offset(segX.startX, segX.startY),
                end = Offset(segX.endX, segX.endY),
                strokeWidth = if (i == 0) 1.5.dp.toPx() else 1.dp.toPx()
            )
        }

        val zLine = baseZ + i
        val segZ = ArMath3D.projectClippedSegment(
            ax = baseX - gridRadius, ay = floorY, az = zLine,
            bx = baseX + gridRadius, by = floorY, bz = zLine,
            pose = pose, viewportWidth = width, viewportHeight = height
        )
        if (segZ != null) {
            drawLine(
                color = TacticalCyan.copy(alpha = if (i == 0) 0.24f else 0.09f),
                start = Offset(segZ.startX, segZ.startY),
                end = Offset(segZ.endX, segZ.endY),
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

    val contourStroke = 1.8.dp.toPx()
    for (seg in mesh.contours) {
        val clipped = ArMath3D.projectClippedSegment(
            ax = seg.startX, ay = seg.startY, az = seg.startZ,
            bx = seg.endX, by = seg.endY, bz = seg.endZ,
            pose = pose, viewportWidth = width, viewportHeight = height
        )
        if (clipped != null) {
            drawLine(
                color = seg.color.copy(alpha = 0.82f),
                start = Offset(clipped.startX, clipped.startY),
                end = Offset(clipped.endX, clipped.endY),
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
        val clipped = ArMath3D.projectClippedSegment(
            ax = prev.worldX, ay = prev.worldY, az = prev.worldZ,
            bx = curr.worldX, by = curr.worldY, bz = curr.worldZ,
            pose = pose, viewportWidth = width, viewportHeight = height
        )
        if (clipped != null) {
            val lineColor = lerp(prev.quality.toColor(), curr.quality.toColor(), 0.5f)
            drawLine(
                color = lineColor.copy(alpha = 0.42f),
                start = Offset(clipped.startX, clipped.startY),
                end = Offset(clipped.endX, clipped.endY),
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
    ssidTextStyle: TextStyle,
    width: Float,
    height: Float
) {
    val renderables = points.map { pt ->
        RenderableBeacon(
            point = pt,
            projected = ArMath3D.projectWorldToScreen(
                pt.worldX, pt.worldY, pt.worldZ, pose, width, height
            )
        )
    }.sortedByDescending { it.projected.distanceMeters }

    val edgeMargin = 20.dp.toPx()
    val autoRingDash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
    var nearestAtPhone: RenderableBeacon? = null

    for (item in renderables) {
        val pt = item.point
        val proj = item.projected
        val color = pt.quality.toColor()

        if (!proj.isInFront || !proj.isOnScreen) {
            if (proj.distanceMeters < AT_PHONE_PROXIMITY_METERS) {
                val existing = nearestAtPhone
                if (existing == null || pt.timestampEpochMs > existing.point.timestampEpochMs) {
                    nearestAtPhone = item
                }
            } else {
                drawOffScreenChevron(
                    angleRad = proj.offScreenAngleRad,
                    color = color,
                    width = width,
                    height = height,
                    edgeMargin = edgeMargin
                )
            }
            continue
        }

        // Perspective size scaling inversely with camera depth
        val depthScale = (1.85f / proj.depthMeters.coerceIn(0.35f, 9.0f)).coerceIn(0.42f, 1.95f)
        val coreRadius = 11.dp.toPx() * depthScale
        val haloRadius = (24.dp.toPx() + pulsePhase * 5.dp.toPx()) * depthScale
        val center = Offset(proj.screenX, proj.screenY)

        // Outer soft radial RF glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    color.copy(alpha = 0.54f),
                    color.copy(alpha = 0.16f),
                    Color.Transparent
                ),
                center = center,
                radius = haloRadius
            ),
            radius = haloRadius,
            center = center
        )

        // Outer signal ring: solid for MANUAL drop, dashed for AUTO drop
        drawCircle(
            color = color.copy(alpha = 0.88f),
            radius = coreRadius * 1.45f,
            center = center,
            style = Stroke(
                width = (1.6.dp.toPx() * depthScale).coerceAtLeast(1f),
                pathEffect = if (pt.placementMode == PlacementMode.AUTO) autoRingDash else null
            )
        )

        // Glowing solid core sphere pinned at exact phone capture coordinates
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.94f), color),
                center = Offset(center.x - coreRadius * 0.25f, center.y - coreRadius * 0.25f),
                radius = coreRadius * 1.3f
            ),
            radius = coreRadius,
            center = center
        )

        // Floating Wi-Fi SSID, dBm & distance telemetry badge
        if (showLabels && proj.distanceMeters <= 8.0f) {
            val distLabel = String.format(Locale.US, "%.1fm", proj.distanceMeters)
            val metricText = "${pt.rssiDbm} dBm · $distLabel"
            val ssidLabel = formatMarkerSsid(pt.ssid, maxChars = 18)
            drawTelemetryBadge(
                ssidText = ssidLabel,
                metricText = metricText,
                anchorBottomCenter = Offset(center.x, center.y - coreRadius * 1.65f - 6.dp.toPx()),
                accentColor = color,
                textMeasurer = textMeasurer,
                ssidTextStyle = ssidTextStyle,
                metricTextStyle = labelTextStyle,
                viewportWidth = width,
                viewportHeight = height
            )
        }
    }

    // Subtle confirmation pill when standing right inside a just-dropped signal point
    val atPhone = nearestAtPhone
    if (atPhone != null) {
        val pt = atPhone.point
        val color = pt.quality.toColor()
        val ssidLabel = formatMarkerSsid(pt.ssid, maxChars = 14)
        val label = "PINNED · $ssidLabel · ${pt.rssiDbm} dBm · Step back"
        val measured = textMeasurer.measure(label, style = labelTextStyle)
        val padH = 10.dp.toPx()
        val padV = 6.dp.toPx()
        val pillW = (measured.size.width + padH * 2f).coerceAtMost(width - 16.dp.toPx())
        val pillH = measured.size.height + padV * 2f
        val pillX = ((width - pillW) / 2f).coerceIn(8.dp.toPx(), (width - pillW - 8.dp.toPx()).coerceAtLeast(8.dp.toPx()))
        val pillY = height - 210.dp.toPx()

        drawRoundRect(
            color = TacticalHudGlassStrong,
            topLeft = Offset(pillX, pillY),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
        )
        drawRoundRect(
            color = color.copy(alpha = 0.85f),
            topLeft = Offset(pillX, pillY),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
            style = Stroke(width = 1.2.dp.toPx())
        )
        drawText(
            textLayoutResult = measured,
            topLeft = Offset(pillX + (pillW - measured.size.width) / 2f, pillY + padV)
        )
    }
}

private fun formatMarkerSsid(rawSsid: String, maxChars: Int): String {
    val trimmed = rawSsid.trim()
    if (trimmed.isEmpty()) return "Unknown Wi-Fi"
    return if (trimmed.length > maxChars) {
        trimmed.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
    } else {
        trimmed
    }
}

private fun DrawScope.drawTelemetryBadge(
    ssidText: String,
    metricText: String,
    anchorBottomCenter: Offset,
    accentColor: Color,
    textMeasurer: TextMeasurer,
    ssidTextStyle: TextStyle,
    metricTextStyle: TextStyle,
    viewportWidth: Float,
    viewportHeight: Float
) {
    val measuredSsid = textMeasurer.measure(ssidText, style = ssidTextStyle)
    val measuredMetric = textMeasurer.measure(metricText, style = metricTextStyle)
    val padH = 7.dp.toPx()
    val padV = 4.dp.toPx()
    val lineGap = 1.5.dp.toPx()
    val contentW = maxOf(measuredSsid.size.width, measuredMetric.size.width).toFloat()
    val contentH = measuredSsid.size.height + lineGap + measuredMetric.size.height
    val pillW = contentW + padH * 2f
    val pillH = contentH + padV * 2f
    val pillX = (anchorBottomCenter.x - pillW / 2f)
        .coerceIn(8.dp.toPx(), (viewportWidth - pillW - 8.dp.toPx()).coerceAtLeast(8.dp.toPx()))
    val pillY = (anchorBottomCenter.y - pillH)
        .coerceIn(96.dp.toPx(), (viewportHeight - pillH - 150.dp.toPx()).coerceAtLeast(96.dp.toPx()))

    drawRoundRect(
        color = TacticalHudGlassStrong,
        topLeft = Offset(pillX, pillY),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
    )
    drawRoundRect(
        color = accentColor.copy(alpha = 0.80f),
        topLeft = Offset(pillX, pillY),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
        style = Stroke(width = 1.dp.toPx())
    )
    drawText(
        textLayoutResult = measuredSsid,
        topLeft = Offset(pillX + (pillW - measuredSsid.size.width) / 2f, pillY + padV)
    )
    drawText(
        textLayoutResult = measuredMetric,
        topLeft = Offset(
            pillX + (pillW - measuredMetric.size.width) / 2f,
            pillY + padV + measuredSsid.size.height + lineGap
        )
    )
}

private fun DrawScope.drawOffScreenChevron(
    angleRad: Float,
    color: Color,
    width: Float,
    height: Float,
    edgeMargin: Float
) {
    val cx = width / 2f
    val cy = height / 2f
    val rx = (width / 2f) - edgeMargin
    val ry = (height / 2f) - 120.dp.toPx()
    val dirX = cos(angleRad)
    val dirY = sin(angleRad)
    val ix = (cx + dirX * rx).coerceIn(edgeMargin, width - edgeMargin)
    val iy = (cy + dirY * ry).coerceIn(115.dp.toPx(), height - 155.dp.toPx())

    val tipLen = 8.dp.toPx()
    val wingSpread = 5.5.dp.toPx()
    val perpX = -dirY
    val perpY = dirX

    val tip = Offset(ix + dirX * tipLen * 0.6f, iy + dirY * tipLen * 0.6f)
    val leftWing = Offset(
        ix - dirX * tipLen * 0.45f + perpX * wingSpread,
        iy - dirY * tipLen * 0.45f + perpY * wingSpread
    )
    val rightWing = Offset(
        ix - dirX * tipLen * 0.45f - perpX * wingSpread,
        iy - dirY * tipLen * 0.45f - perpY * wingSpread
    )

    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(leftWing.x, leftWing.y)
        lineTo(rightWing.x, rightWing.y)
        close()
    }
    drawPath(path = path, color = color.copy(alpha = 0.85f), style = Fill)
    drawPath(path = path, color = TacticalObsidian.copy(alpha = 0.65f), style = Stroke(width = 1.dp.toPx()))
}

private fun DrawScope.drawHorizonReference(
    color: Color,
    pulsePhase: Float,
    isConnected: Boolean
) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val gap = 16.dp.toPx()
    val tickLen = 10.dp.toPx()
    val strokeW = 1.4.dp.toPx()
    val alpha = if (isConnected) 0.45f + pulsePhase * 0.16f else 0.24f

    drawLine(
        color = color.copy(alpha = alpha),
        start = Offset(cx - gap - tickLen, cy),
        end = Offset(cx - gap, cy),
        strokeWidth = strokeW,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color.copy(alpha = alpha),
        start = Offset(cx + gap, cy),
        end = Offset(cx + gap + tickLen, cy),
        strokeWidth = strokeW,
        cap = StrokeCap.Round
    )
    drawCircle(
        color = color.copy(alpha = alpha + 0.15f),
        radius = 2.dp.toPx(),
        center = Offset(cx, cy)
    )
}
