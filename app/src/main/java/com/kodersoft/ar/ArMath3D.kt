package com.kodersoft.ar

import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.DevicePose
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class ProjectedPoint(
    val screenX: Float,
    val screenY: Float,
    val depthMeters: Float,
    val distanceMeters: Float,
    val isInFront: Boolean,
    val isOnScreen: Boolean,
    val offScreenAngleRad: Float
)

object ArMath3D {

    private const val DEFAULT_VERTICAL_FOV_DEG = 62f
    private const val NEAR_PLANE_METERS = 0.20f

    fun focalLengthPx(heightPx: Float, verticalFovDeg: Float = DEFAULT_VERTICAL_FOV_DEG): Float {
        val halfFovRad = Math.toRadians((verticalFovDeg / 2f).toDouble()).toFloat()
        return (heightPx / 2f) / tan(halfFovRad)
    }

    /**
     * Projects a 3D world point (Right-Handed Y-Up) into 2D viewport pixel coordinates
     * using the current camera basis in [pose].
     */
    fun projectWorldToScreen(
        worldX: Float,
        worldY: Float,
        worldZ: Float,
        pose: DevicePose,
        viewportWidth: Float,
        viewportHeight: Float,
        verticalFovDeg: Float = DEFAULT_VERTICAL_FOV_DEG
    ): ProjectedPoint {
        val dx = worldX - pose.posX
        val dy = worldY - pose.posY
        val dz = worldZ - pose.posZ

        val camX = dx * pose.rightX + dy * pose.rightY + dz * pose.rightZ
        val camY = dx * pose.upX + dy * pose.upY + dz * pose.upZ
        val camZ = dx * pose.forwardX + dy * pose.forwardY + dz * pose.forwardZ

        val distance = sqrt(dx * dx + dy * dy + dz * dz)
        val cx = viewportWidth / 2f
        val cy = viewportHeight / 2f
        val focal = focalLengthPx(viewportHeight, verticalFovDeg)

        val offScreenAngle = atan2(-camY, camX)

        if (camZ <= NEAR_PLANE_METERS) {
            // Point is behind or too close to camera; compute edge indicator angle pointing back
            val flippedAngle = atan2(camY, -camX)
            return ProjectedPoint(
                screenX = -1000f,
                screenY = -1000f,
                depthMeters = camZ,
                distanceMeters = distance,
                isInFront = false,
                isOnScreen = false,
                offScreenAngleRad = flippedAngle
            )
        }

        val screenX = cx + (camX / camZ) * focal
        val screenY = cy - (camY / camZ) * focal
        val onScreen = screenX in -40f..(viewportWidth + 40f) && screenY in -40f..(viewportHeight + 40f)

        return ProjectedPoint(
            screenX = screenX,
            screenY = screenY,
            depthMeters = camZ,
            distanceMeters = distance,
            isInFront = true,
            isOnScreen = onScreen,
            offScreenAngleRad = offScreenAngle
        )
    }

    /**
     * Unprojects a 2D tap coordinate (screenX, screenY) onto a 3D world point at [depthMeters]
     * along the camera ray from [pose].
     */
    fun unprojectScreenToWorld(
        screenX: Float,
        screenY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        depthMeters: Float,
        pose: DevicePose,
        verticalFovDeg: Float = DEFAULT_VERTICAL_FOV_DEG
    ): Triple<Float, Float, Float> {
        val cx = viewportWidth / 2f
        val cy = viewportHeight / 2f
        val focal = focalLengthPx(viewportHeight, verticalFovDeg).coerceAtLeast(1f)

        val nx = (screenX - cx) / focal
        val ny = -(screenY - cy) / focal
        val invLen = 1f / sqrt(nx * nx + ny * ny + 1f)

        val rx = nx * invLen
        val ry = ny * invLen
        val rz = invLen

        val worldDirX = rx * pose.rightX + ry * pose.upX + rz * pose.forwardX
        val worldDirY = rx * pose.rightY + ry * pose.upY + rz * pose.forwardY
        val worldDirZ = rx * pose.rightZ + ry * pose.upZ + rz * pose.forwardZ

        return Triple(
            pose.posX + worldDirX * depthMeters,
            pose.posY + worldDirY * depthMeters,
            pose.posZ + worldDirZ * depthMeters
        )
    }

    fun distance3D(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Float {
        val dx = ax - bx
        val dy = ay - by
        val dz = az - bz
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun horizontalDistance(ax: Float, az: Float, bx: Float, bz: Float): Float {
        return hypot(ax - bx, az - bz)
    }

    /**
     * Transforms saved origin-relative points into the user's current world frame
     * when locking an Origin Anchor during Relocalization.
     */
    fun transformRelativePointsToCurrentPose(
        relativePoints: List<ArSignalPoint>,
        savedAzimuthDeg: Float,
        currentPose: DevicePose
    ): List<ArSignalPoint> {
        val deltaYawRad = Math.toRadians((currentPose.azimuthDeg - savedAzimuthDeg).toDouble()).toFloat()
        val cosYaw = cos(deltaYawRad)
        val sinYaw = sin(deltaYawRad)

        return relativePoints.map { pt ->
            // Rotate around Y-up axis clockwise by deltaYaw
            val rotX = pt.worldX * cosYaw - pt.worldZ * sinYaw
            val rotZ = pt.worldX * sinYaw + pt.worldZ * cosYaw
            pt.copy(
                worldX = currentPose.posX + rotX,
                worldY = currentPose.posY + pt.worldY,
                worldZ = currentPose.posZ + rotZ
            )
        }
    }

    /**
     * Computes shortest signed angular delta in degrees in [-180, 180].
     */
    fun shortestAngleDeltaDeg(currentDeg: Float, targetDeg: Float): Float {
        var delta = (targetDeg - currentDeg) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }
}
