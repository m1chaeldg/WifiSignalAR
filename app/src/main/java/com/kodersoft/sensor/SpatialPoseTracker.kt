package com.kodersoft.sensor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.kodersoft.domain.model.DevicePose
import com.kodersoft.domain.model.sanitizeFiniteCoordinate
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

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val rotationSensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val stepSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val linearAccelSensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    private val hasOrientationSensor: Boolean = rotationSensor != null
    private val hasStepSensor: Boolean = stepSensor != null
    private val hasAccelerometer: Boolean = linearAccelSensor != null

    private val rotationMatrixRaw = FloatArray(9)
    private var isStarted = false
    private var isStepSensorRegistered = false
    private var receivedHardwareStep = false

    // World position in meters (tracks the phone's actual physical location)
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

    // World-vertical linear acceleration step detector fallback (works without ACTIVITY_RECOGNITION)
    private var lastAccelStepMs = 0L
    private var smoothedVerticalAccel = 0f
    private var stepPeakArmed = false
    private var stepPeakTimestampMs = 0L

    private val _pose = MutableStateFlow(
        DevicePose(
            hasOrientationSensor = hasOrientationSensor,
            hasStepSensor = hasStepSensor,
            hasAccelerometer = hasAccelerometer
        )
    )
    val pose: StateFlow<DevicePose> = _pose.asStateFlow()

    private fun canRegisterStepDetector(): Boolean {
        if (stepSensor == null) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun start() {
        if (isStarted) {
            refreshStepSensorRegistration()
            return
        }
        isStarted = true
        rotationSensor?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        refreshStepSensorRegistration()
        linearAccelSensor?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        if (!receivedHardwareRotation) {
            updateBasisFromManualAngles()
        }
    }

    fun refreshStepSensorRegistration() {
        if (!isStarted || isStepSensorRegistered) return
        if (canRegisterStepDetector()) {
            stepSensor?.let {
                isStepSensorRegistered =
                    sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST) == true
            }
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        isStepSensorRegistered = false
        sensorManager?.unregisterListener(this)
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
        val values = event.values ?: return
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR,
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                if (values.size < 3 || !values[0].isFinite() || !values[1].isFinite() || !values[2].isFinite()) {
                    return
                }
                SensorManager.getRotationMatrixFromVector(rotationMatrixRaw, values)
                if (rotationMatrixRaw.any { !it.isFinite() }) return

                receivedHardwareRotation = true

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

                updateAnglesFromBasis()
                emitPose()
            }

            Sensor.TYPE_STEP_DETECTOR -> {
                receivedHardwareStep = true
                advanceHorizontalStep(STRIDE_LENGTH_METERS)
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                // Use vertical world-frame bounce detection whenever hardware step detector
                // is absent, unpermitted (Android 10+ without ACTIVITY_RECOGNITION), or inactive.
                if (!receivedHardwareStep && values.size >= 3) {
                    val ax = values[0]
                    val ay = values[1]
                    val az = values[2]
                    if (!ax.isFinite() || !ay.isFinite() || !az.isFinite()) return

                    // Project device linear acceleration onto world +Y (vertical up axis):
                    // Device +X -> right, Device +Y -> up, Device +Z -> -forward.
                    val worldUpAccel = ax * rightY + ay * upY - az * forwardY
                    if (!worldUpAccel.isFinite()) return

                    smoothedVerticalAccel = smoothedVerticalAccel * 0.65f + worldUpAccel * 0.35f
                    val now = System.currentTimeMillis()

                    if (!stepPeakArmed && smoothedVerticalAccel > STEP_PEAK_THRESHOLD_MPS2) {
                        stepPeakArmed = true
                        stepPeakTimestampMs = now
                    } else if (stepPeakArmed) {
                        if (now - stepPeakTimestampMs > 650L) {
                            stepPeakArmed = false
                        } else if (smoothedVerticalAccel < STEP_VALLEY_THRESHOLD_MPS2 &&
                            now - lastAccelStepMs > MIN_STEP_INTERVAL_MS
                        ) {
                            stepPeakArmed = false
                            lastAccelStepMs = now
                            advanceHorizontalStep(STRIDE_LENGTH_METERS)
                        }
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /**
     * Computes a continuous unit horizontal walking/compass heading (hx, hz) in world XZ plane.
     * Seamlessly transitions from camera forward (when upright) to phone top edge (when tilted down
     * looking at floor markers) so compass heading and step direction never flip or freeze.
     */
    private fun computeHorizontalHeading(): Pair<Float, Float>? {
        val fwdHorizLen = sqrt(forwardX * forwardX + forwardZ * forwardZ)
        val upHorizLen = sqrt(upX * upX + upZ * upZ)

        val hx: Float
        val hz: Float
        val len: Float
        if (fwdHorizLen >= upHorizLen && fwdHorizLen > 0.05f) {
            hx = forwardX
            hz = forwardZ
            len = fwdHorizLen
        } else if (upHorizLen > 0.05f) {
            val sign = if (forwardY <= 0f) 1f else -1f
            hx = upX * sign
            hz = upZ * sign
            len = upHorizLen
        } else {
            return null
        }

        if (!len.isFinite() || len <= 0.05f) return null
        return Pair(hx / len, hz / len)
    }

    private fun advanceHorizontalStep(stepMeters: Float) {
        if (!stepMeters.isFinite()) return
        val heading = computeHorizontalHeading() ?: return
        posX = sanitizeFiniteCoordinate(posX + heading.first * stepMeters, posX)
        posZ = sanitizeFiniteCoordinate(posZ + heading.second * stepMeters, posZ)
        emitPose()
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

        upX = rightY * forwardZ - rightZ * forwardY
        upY = rightZ * forwardX - rightX * forwardZ
        upZ = rightX * forwardY - rightY * forwardX

        updateAnglesFromBasis()
        emitPose()
    }

    private fun updateAnglesFromBasis() {
        val heading = computeHorizontalHeading()
        if (heading != null) {
            val rawAzimuth = Math.toDegrees(atan2(heading.first.toDouble(), (-heading.second).toDouble())).toFloat()
            azimuthDeg = (rawAzimuth + 360f) % 360f
        }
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
        private const val STEP_PEAK_THRESHOLD_MPS2 = 1.25f
        private const val STEP_VALLEY_THRESHOLD_MPS2 = -0.55f
        private const val MIN_STEP_INTERVAL_MS = 420L
    }
}
