package com.kodersoft.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.kodersoft.domain.model.DevicePose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tracks 3D device orientation and walking displacement using Android's SensorManager
 * (Rotation Vector, Step Detector, Linear Acceleration) and provides touch-drag pan fallback
 * on devices/emulators without hardware orientation sensors.
 */
class SpatialPoseTracker(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val stepSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val linearAccelSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    private val hasOrientationSensor: Boolean = rotationSensor != null
    private val hasStepSensor: Boolean = stepSensor != null
    private val hasAccelerometer: Boolean = linearAccelSensor != null

    private val rotationMatrixRaw = FloatArray(9)
    private var isStarted = false

    // World position in meters
    private var posX = 0f
    private var posY = 0f
    private var posZ = 0f

    // Current camera basis in Y-Up world coordinates
    private var rightX = 1f
    private var rightY = 0f
    private var rightZ = 0f
    private var upX = 0f
    private var upY = 1f
    private var upZ = 0f
    private var forwardX = 0f
    private var forwardY = 0f
    private var forwardZ = -1f
    private var azimuthDeg = 0f
    private var pitchDeg = 0f

    // Fallback touch-drag yaw/pitch when hardware sensor is absent or idle
    private var receivedHardwareRotation = false
    private var manualYawRad = 0f
    private var manualPitchRad = -0.08f

    // Step-like acceleration peak detector fallback when TYPE_STEP_DETECTOR is unavailable
    private var lastAccelStepMs = 0L
    private var smoothedAccelMag = 0f

    private val _pose = MutableStateFlow(
        DevicePose(
            hasOrientationSensor = hasOrientationSensor,
            hasStepSensor = hasStepSensor,
            hasAccelerometer = hasAccelerometer
        )
    )
    val pose: StateFlow<DevicePose> = _pose.asStateFlow()

    fun start() {
        if (isStarted) return
        isStarted = true
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        stepSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
        linearAccelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        if (!receivedHardwareRotation) {
            updateBasisFromManualAngles()
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        sensorManager.unregisterListener(this)
    }

    fun resetOrigin() {
        posX = 0f
        posY = 0f
        posZ = 0f
        emitPose()
    }

    /**
     * Allows dragging the viewport to orbit/look around when a device lacks a hardware gyroscope
     * (or on an emulator preview).
     */
    fun applyManualPan(deltaXNorm: Float, deltaYNorm: Float) {
        if (receivedHardwareRotation) return
        manualYawRad = (manualYawRad - deltaXNorm * 1.8f) % (2f * Math.PI.toFloat())
        manualPitchRad = (manualPitchRad + deltaYNorm * 1.2f).coerceIn(-1.15f, 1.15f)
        updateBasisFromManualAngles()
    }

    /**
     * Advances simulated stride along horizontal facing direction when walking in fallback mode.
     */
    fun nudgeForwardStep(stepMeters: Float = 0.65f) {
        advanceHorizontalStep(stepMeters)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR,
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                receivedHardwareRotation = true
                SensorManager.getRotationMatrixFromVector(rotationMatrixRaw, event.values)

                // Convert Android ENU world (East, North, Up) -> Y-Up world (X=East, Y=Up, Z=-North)
                // Device basis: +X right, +Y top, -Z out of rear camera lens
                rightX = rotationMatrixRaw[0]
                rightY = rotationMatrixRaw[6]
                rightZ = -rotationMatrixRaw[3]

                upX = rotationMatrixRaw[1]
                upY = rotationMatrixRaw[7]
                upZ = -rotationMatrixRaw[4]

                forwardX = -rotationMatrixRaw[2]
                forwardY = -rotationMatrixRaw[8]
                forwardZ = rotationMatrixRaw[5]

                updateAnglesFromForward()
                emitPose()
            }

            Sensor.TYPE_STEP_DETECTOR -> {
                advanceHorizontalStep(STRIDE_LENGTH_METERS)
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (!hasStepSensor) {
                    val ax = event.values[0]
                    val ay = event.values[1]
                    val az = event.values[2]
                    val mag = sqrt(ax * ax + ay * ay + az * az)
                    smoothedAccelMag = smoothedAccelMag * 0.72f + mag * 0.28f
                    val now = System.currentTimeMillis()
                    if (smoothedAccelMag > 1.85f && now - lastAccelStepMs > 480L) {
                        lastAccelStepMs = now
                        advanceHorizontalStep(STRIDE_LENGTH_METERS)
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun advanceHorizontalStep(stepMeters: Float) {
        val hLen = sqrt(forwardX * forwardX + forwardZ * forwardZ)
        if (hLen > 0.05f) {
            posX += (forwardX / hLen) * stepMeters
            posZ += (forwardZ / hLen) * stepMeters
            emitPose()
        }
    }

    private fun updateBasisFromManualAngles() {
        val cosP = cos(manualPitchRad)
        val sinP = sin(manualPitchRad)
        val sinY = sin(manualYawRad)
        val cosY = cos(manualYawRad)

        forwardX = sinY * cosP
        forwardY = sinP
        forwardZ = -cosY * cosP

        rightX = cosY
        rightY = 0f
        rightZ = sinY

        // up = right x forward (Right-handed) -> wait: forward x right = up in our frame:
        // At yaw=0, pitch=0: forward=(0,0,-1), right=(1,0,0), right x forward = (0,1,0)
        upX = rightY * forwardZ - rightZ * forwardY
        upY = rightZ * forwardX - rightX * forwardZ
        upZ = rightX * forwardY - rightY * forwardX

        updateAnglesFromForward()
        emitPose()
    }

    private fun updateAnglesFromForward() {
        val rawAzimuth = Math.toDegrees(atan2(forwardX.toDouble(), (-forwardZ).toDouble())).toFloat()
        azimuthDeg = (rawAzimuth + 360f) % 360f
        pitchDeg = Math.toDegrees(asin(forwardY.coerceIn(-1f, 1f).toDouble())).toFloat()
    }

    private fun emitPose() {
        _pose.value = DevicePose(
            posX = posX,
            posY = posY,
            posZ = posZ,
            rightX = rightX,
            rightY = rightY,
            rightZ = rightZ,
            upX = upX,
            upY = upY,
            upZ = upZ,
            forwardX = forwardX,
            forwardY = forwardY,
            forwardZ = forwardZ,
            azimuthDeg = azimuthDeg,
            pitchDeg = pitchDeg,
            hasOrientationSensor = hasOrientationSensor,
            hasStepSensor = hasStepSensor,
            hasAccelerometer = hasAccelerometer
        )
    }

    companion object {
        private const val STRIDE_LENGTH_METERS = 0.68f
    }
}
