package com.kodersoft.ar

import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.HeatmapContourSegment
import com.kodersoft.domain.model.HeatmapMesh
import com.kodersoft.domain.model.HeatmapVertex
import com.kodersoft.ui.theme.SignalModerateYellow
import com.kodersoft.ui.theme.SignalStrongGreen
import com.kodersoft.ui.theme.interpolateSignalColor
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Generates a smooth 3D spatial heatmap mesh from discrete AR Wi-Fi signal points
 * using Inverse Distance Weighting (IDW) interpolation, radial coverage confidence falloff,
 * and Marching Squares contour isoline extraction at the configured strong/moderate dBm bounds.
 */
object IdwHeatmapEngine {

    private const val MARGIN_METERS = 0.85f
    private const val MAX_GRID_CELLS = 18
    private const val MIN_GRID_CELLS = 8
    private const val IDW_EPSILON = 0.14f
    private const val INFLUENCE_RADIUS_METERS = 3.6f
    private const val CORE_CONFIDENCE_RADIUS = 1.35f

    fun buildHeatmapMesh(
        points: List<ArSignalPoint>,
        strongThresholdDbm: Int,
        moderateThresholdDbm: Int,
        elevationOffsetMeters: Float
    ): HeatmapMesh {
        if (points.size < 2) return HeatmapMesh()

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var sumY = 0f

        for (p in points) {
            minX = min(minX, p.worldX)
            maxX = max(maxX, p.worldX)
            minZ = min(minZ, p.worldZ)
            maxZ = max(maxZ, p.worldZ)
            sumY += p.worldY
        }

        val boundMinX = minX - MARGIN_METERS
        val boundMaxX = maxX + MARGIN_METERS
        val boundMinZ = minZ - MARGIN_METERS
        val boundMaxZ = maxZ + MARGIN_METERS
        val spanX = (boundMaxX - boundMinX).coerceAtLeast(1.6f)
        val spanZ = (boundMaxZ - boundMinZ).coerceAtLeast(1.6f)

        val cellsX = ceil(spanX / 0.42f).toInt().coerceIn(MIN_GRID_CELLS, MAX_GRID_CELLS)
        val cellsZ = ceil(spanZ / 0.42f).toInt().coerceIn(MIN_GRID_CELLS, MAX_GRID_CELLS)
        val cols = cellsX + 1
        val rows = cellsZ + 1

        val elevationY = (sumY / points.size) + elevationOffsetMeters
        val vertices = ArrayList<HeatmapVertex>(cols * rows)

        val stepX = spanX / cellsX
        val stepZ = spanZ / cellsZ

        for (r in 0 until rows) {
            val wz = boundMinZ + r * stepZ
            for (c in 0 until cols) {
                val wx = boundMinX + c * stepX

                var weightedSum = 0f
                var weightTotal = 0f
                var nearestDist = Float.POSITIVE_INFINITY

                for (p in points) {
                    val dx = wx - p.worldX
                    val dz = wz - p.worldZ
                    val distSq = dx * dx + dz * dz
                    val dist = sqrt(distSq)
                    if (dist < nearestDist) nearestDist = dist

                    if (dist <= INFLUENCE_RADIUS_METERS) {
                        val w = 1f / (distSq + IDW_EPSILON)
                        weightedSum += w * p.rssiDbm
                        weightTotal += w
                    }
                }

                val interpolatedDbm = if (weightTotal > 0f) {
                    weightedSum / weightTotal
                } else {
                    moderateThresholdDbm.toFloat()
                }

                // Smoothstep falloff: 1.0 within core radius, 0.0 outside influence radius
                val confidence = when {
                    nearestDist <= CORE_CONFIDENCE_RADIUS -> 1f
                    nearestDist >= INFLUENCE_RADIUS_METERS -> 0f
                    else -> {
                        val t = 1f - ((nearestDist - CORE_CONFIDENCE_RADIUS) /
                            (INFLUENCE_RADIUS_METERS - CORE_CONFIDENCE_RADIUS))
                        t * t * (3f - 2f * t)
                    }
                }

                val color = interpolateSignalColor(
                    rssiDbm = interpolatedDbm,
                    strongThresholdDbm = strongThresholdDbm,
                    moderateThresholdDbm = moderateThresholdDbm
                )

                vertices.add(
                    HeatmapVertex(
                        worldX = wx,
                        worldY = elevationY,
                        worldZ = wz,
                        rssiDbm = interpolatedDbm,
                        color = color,
                        confidenceAlpha = confidence
                    )
                )
            }
        }

        val contours = mutableListOf<HeatmapContourSegment>()
        extractContoursForThreshold(
            vertices = vertices,
            cols = cols,
            rows = rows,
            threshold = strongThresholdDbm,
            color = SignalStrongGreen,
            output = contours
        )
        extractContoursForThreshold(
            vertices = vertices,
            cols = cols,
            rows = rows,
            threshold = moderateThresholdDbm,
            color = SignalModerateYellow,
            output = contours
        )

        return HeatmapMesh(
            cols = cols,
            rows = rows,
            minX = boundMinX,
            maxX = boundMaxX,
            minZ = boundMinZ,
            maxZ = boundMaxZ,
            elevationY = elevationY,
            vertices = vertices,
            contours = contours
        )
    }

    /**
     * Marching Squares iso-contour extraction for crisp -60 dBm and -75 dBm boundaries.
     */
    private fun extractContoursForThreshold(
        vertices: List<HeatmapVertex>,
        cols: Int,
        rows: Int,
        threshold: Int,
        color: androidx.compose.ui.graphics.Color,
        output: MutableList<HeatmapContourSegment>
    ) {
        val level = threshold.toFloat()
        for (r in 0 until rows - 1) {
            for (c in 0 until cols - 1) {
                val v0 = vertices[r * cols + c]
                val v1 = vertices[r * cols + (c + 1)]
                val v2 = vertices[(r + 1) * cols + (c + 1)]
                val v3 = vertices[(r + 1) * cols + c]

                val avgConf = (v0.confidenceAlpha + v1.confidenceAlpha + v2.confidenceAlpha + v3.confidenceAlpha) * 0.25f
                if (avgConf < 0.22f) continue

                val crossings = ArrayList<Triple<Float, Float, Float>>(4)
                addEdgeCrossing(v0, v1, level, crossings)
                addEdgeCrossing(v1, v2, level, crossings)
                addEdgeCrossing(v2, v3, level, crossings)
                addEdgeCrossing(v3, v0, level, crossings)

                if (crossings.size >= 2) {
                    output.add(
                        HeatmapContourSegment(
                            startX = crossings[0].first,
                            startY = crossings[0].second,
                            startZ = crossings[0].third,
                            endX = crossings[1].first,
                            endY = crossings[1].second,
                            endZ = crossings[1].third,
                            thresholdDbm = threshold,
                            color = color
                        )
                    )
                    if (crossings.size == 4) {
                        output.add(
                            HeatmapContourSegment(
                                startX = crossings[2].first,
                                startY = crossings[2].second,
                                startZ = crossings[2].third,
                                endX = crossings[3].first,
                                endY = crossings[3].second,
                                endZ = crossings[3].third,
                                thresholdDbm = threshold,
                                color = color
                            )
                        )
                    }
                }
            }
        }
    }

    private fun addEdgeCrossing(
        a: HeatmapVertex,
        b: HeatmapVertex,
        level: Float,
        crossings: MutableList<Triple<Float, Float, Float>>
    ) {
        val da = a.rssiDbm - level
        val db = b.rssiDbm - level
        if ((da >= 0f && db < 0f) || (da < 0f && db >= 0f)) {
            val denom = (a.rssiDbm - b.rssiDbm)
            if (denom == 0f) return
            val t = (da / denom).coerceIn(0f, 1f)
            crossings.add(
                Triple(
                    a.worldX + (b.worldX - a.worldX) * t,
                    a.worldY + (b.worldY - a.worldY) * t,
                    a.worldZ + (b.worldZ - a.worldZ) * t
                )
            )
        }
    }
}
