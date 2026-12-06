package com.kodersoft.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.HeatmapMesh
import com.kodersoft.ui.theme.TacticalBorderBright
import com.kodersoft.ui.theme.TacticalCyan
import com.kodersoft.ui.theme.TacticalHudGlassStrong
import com.kodersoft.ui.theme.TacticalInkSecondary
import com.kodersoft.ui.theme.TacticalObsidian
import com.kodersoft.ui.theme.toColor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive zoomable & pannable 2D Top-Down Spatial Signal Heatmap Canvas displaying
 * the interpolated IDW field, iso-signal contour lines, origin anchor crosshair,
 * and tappable color-coded Wi-Fi signal nodes.
 */
@Composable
fun TopDownHeatmapCanvas(
    points: List<ArSignalPoint>,
    heatmapMesh: HeatmapMesh,
    selectedPointId: Long?,
    onSelectPoint: (ArSignalPoint?) -> Unit,
    modifier: Modifier = Modifier
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // Compute spatial bounds covering both points and origin (0, 0)
    val bounds = remember(points, heatmapMesh) {
        var minX = 0f
        var maxX = 0f
        var minZ = 0f
        var maxZ = 0f
        if (!heatmapMesh.isEmpty &&
            heatmapMesh.minX.isFinite() &&
            heatmapMesh.maxX.isFinite() &&
            heatmapMesh.minZ.isFinite() &&
            heatmapMesh.maxZ.isFinite()
        ) {
            minX = min(minX, heatmapMesh.minX)
            maxX = max(maxX, heatmapMesh.maxX)
            minZ = min(minZ, heatmapMesh.minZ)
            maxZ = max(maxZ, heatmapMesh.maxZ)
        }
        for (p in points) {
            if (!p.worldX.isFinite() || !p.worldZ.isFinite()) continue
            minX = min(minX, p.worldX)
            maxX = max(maxX, p.worldX)
            minZ = min(minZ, p.worldZ)
            maxZ = max(maxZ, p.worldZ)
        }
        val pad = 0.7f
        val span = max(maxX - minX + pad * 2f, maxZ - minZ + pad * 2f).coerceIn(2.4f, 1000f)
        val cx = (minX + maxX) / 2f
        val cz = (minZ + maxZ) / 2f
        floatArrayOf(cx, cz, span)
    }

    fun worldToCanvas(wx: Float, wz: Float, width: Float, height: Float): Offset {
        val cx = bounds[0]
        val cz = bounds[1]
        val span = bounds[2]
        val baseScale = (min(width, height) * 0.84f) / span
        val px = width / 2f + (wx - cx) * baseScale * scale + panOffset.x
        val py = height / 2f + (wz - cz) * baseScale * scale + panOffset.y
        return Offset(px, py)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(TacticalObsidian)
            .border(1.dp, TacticalBorderBright, RoundedCornerShape(14.dp))
            .semantics { contentDescription = "2D top-down interpolated Wi-Fi signal heatmap" }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(0.65f, 4.0f)
                        panOffset = Offset(
                            x = (panOffset.x + pan.x).coerceIn(-600f, 600f),
                            y = (panOffset.y + pan.y).coerceIn(-600f, 600f)
                        )
                    }
                }
                .pointerInput(points, scale, panOffset, canvasSize) {
                    detectTapGestures { tap ->
                        if (canvasSize.width == 0 || canvasSize.height == 0) return@detectTapGestures
                        var nearest: ArSignalPoint? = null
                        var bestDist = 44f
                        for (pt in points) {
                            val pos = worldToCanvas(
                                pt.worldX,
                                pt.worldZ,
                                canvasSize.width.toFloat(),
                                canvasSize.height.toFloat()
                            )
                            val d = hypot(pos.x - tap.x, pos.y - tap.y)
                            if (d < bestDist) {
                                bestDist = d
                                nearest = pt
                            }
                        }
                        onSelectPoint(nearest)
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // Metric background grid (adaptive spacing capped to prevent unbounded draw loops)
            val span = bounds[2]
            val halfMeters = ((span / 2f).toInt() + 2).coerceIn(2, 500)
            val gridStep = ((halfMeters * 2) / 36).coerceAtLeast(1)
            val gridOriginX = (bounds[0].toInt() / gridStep) * gridStep
            val gridOriginZ = (bounds[1].toInt() / gridStep) * gridStep
            val minGridX = gridOriginX - halfMeters
            val maxGridX = gridOriginX + halfMeters
            val minGridZ = gridOriginZ - halfMeters
            val maxGridZ = gridOriginZ + halfMeters
            var gx = minGridX
            while (gx <= maxGridX) {
                val top = worldToCanvas(gx.toFloat(), minGridZ.toFloat(), w, h)
                val bot = worldToCanvas(gx.toFloat(), maxGridZ.toFloat(), w, h)
                drawLine(
                    color = TacticalCyan.copy(alpha = if (gx == 0) 0.22f else 0.08f),
                    start = top,
                    end = bot,
                    strokeWidth = if (gx == 0) 1.2.dp.toPx() else 0.7.dp.toPx()
                )
                gx += gridStep
            }
            var gz = minGridZ
            while (gz <= maxGridZ) {
                val left = worldToCanvas(minGridX.toFloat(), gz.toFloat(), w, h)
                val right = worldToCanvas(maxGridX.toFloat(), gz.toFloat(), w, h)
                drawLine(
                    color = TacticalCyan.copy(alpha = if (gz == 0) 0.22f else 0.08f),
                    start = left,
                    end = right,
                    strokeWidth = if (gz == 0) 1.2.dp.toPx() else 0.7.dp.toPx()
                )
                gz += gridStep
            }

            // IDW Heatmap 2D Surface Quads
            if (!heatmapMesh.isEmpty) {
                val path = Path()
                for (r in 0 until heatmapMesh.rows - 1) {
                    for (c in 0 until heatmapMesh.cols - 1) {
                        val v0 = heatmapMesh.vertexAt(r, c)
                        val v1 = heatmapMesh.vertexAt(r, c + 1)
                        val v2 = heatmapMesh.vertexAt(r + 1, c + 1)
                        val v3 = heatmapMesh.vertexAt(r + 1, c)

                        val avgConf = (v0.confidenceAlpha + v1.confidenceAlpha + v2.confidenceAlpha + v3.confidenceAlpha) * 0.25f
                        if (avgConf < 0.05f) continue

                        val p0 = worldToCanvas(v0.worldX, v0.worldZ, w, h)
                        val p1 = worldToCanvas(v1.worldX, v1.worldZ, w, h)
                        val p2 = worldToCanvas(v2.worldX, v2.worldZ, w, h)
                        val p3 = worldToCanvas(v3.worldX, v3.worldZ, w, h)

                        val blended = lerp(lerp(v0.color, v1.color, 0.5f), lerp(v3.color, v2.color, 0.5f), 0.5f)
                        path.reset()
                        path.moveTo(p0.x, p0.y)
                        path.lineTo(p1.x, p1.y)
                        path.lineTo(p2.x, p2.y)
                        path.lineTo(p3.x, p3.y)
                        path.close()

                        drawPath(
                            path = path,
                            color = blended.copy(alpha = (avgConf * 0.58f).coerceIn(0f, 0.65f)),
                            style = Fill
                        )
                    }
                }

                // Iso-signal contour boundaries
                for (seg in heatmapMesh.contours) {
                    val a = worldToCanvas(seg.startX, seg.startZ, w, h)
                    val b = worldToCanvas(seg.endX, seg.endZ, w, h)
                    drawLine(
                        color = seg.color.copy(alpha = 0.85f),
                        start = a,
                        end = b,
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // Origin Anchor Crosshair at (0, 0)
            val originPos = worldToCanvas(0f, 0f, w, h)
            val crossLen = 8.dp.toPx()
            drawCircle(
                color = TacticalCyan,
                radius = 5.dp.toPx(),
                center = originPos,
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawLine(
                color = TacticalCyan,
                start = Offset(originPos.x - crossLen, originPos.y),
                end = Offset(originPos.x + crossLen, originPos.y),
                strokeWidth = 1.2.dp.toPx()
            )
            drawLine(
                color = TacticalCyan,
                start = Offset(originPos.x, originPos.y - crossLen),
                end = Offset(originPos.x, originPos.y + crossLen),
                strokeWidth = 1.2.dp.toPx()
            )

            // Trajectory path connecting points
            for (i in 1 until points.size) {
                val p1 = worldToCanvas(points[i - 1].worldX, points[i - 1].worldZ, w, h)
                val p2 = worldToCanvas(points[i].worldX, points[i].worldZ, w, h)
                drawLine(
                    color = Color.White.copy(alpha = 0.25f),
                    start = p1,
                    end = p2,
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Individual Wi-Fi Signal Nodes
            for (pt in points) {
                val pos = worldToCanvas(pt.worldX, pt.worldZ, w, h)
                val ptColor = pt.quality.toColor()
                val isSelected = pt.id == selectedPointId

                if (isSelected) {
                    drawCircle(
                        color = TacticalCyan,
                        radius = 12.dp.toPx(),
                        center = pos,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }

                drawCircle(
                    color = ptColor.copy(alpha = 0.35f),
                    radius = 8.dp.toPx(),
                    center = pos
                )
                drawCircle(
                    color = ptColor,
                    radius = 4.5.dp.toPx(),
                    center = pos
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = 1.6.dp.toPx(),
                    center = pos
                )
            }
        }

        // Top-left scale / pinch hint badge
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = TacticalHudGlassStrong,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
        ) {
            Text(
                text = "1m GRID · PINCH/TAP NODE",
                style = MaterialTheme.typography.labelSmall,
                color = TacticalInkSecondary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
