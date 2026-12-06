package com.kodersoft.ar

import android.content.Context
import android.hardware.display.DisplayManager
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Display
import android.view.Surface
import com.google.ar.core.Anchor
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.kodersoft.domain.model.DevicePose
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Lightweight OpenGL ES 2.0 renderer for ARCore:
 * 1. Draws the live full-screen rear camera feed from ARCore's OES external texture.
 * 2. Streams true 6-DoF camera pose (real world meters + calibrated camera projection matrix)
 *    to [ArCoreSessionBridge] at up to 60fps.
 * 3. Creates and maintains real world-locked ARCore [Anchor] instances at the phone's exact
 *    capture location so dropped Wi-Fi signal markers stay locked in physical space.
 */
class ArCoreCameraRenderer(
    context: Context,
    private val sessionLock: Any,
    private val sessionProvider: () -> Session?,
    private val isSessionResumedProvider: () -> Boolean,
    private val bridge: ArCoreSessionBridge
) : GLSurfaceView.Renderer {

    private val displayManager =
        context.applicationContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

    private var cameraTextureId = -1
    private var shaderProgram = 0
    private var positionAttrib = -1
    private var texCoordAttrib = -1
    private var textureUniform = -1

    private var viewportWidth = 1
    private var viewportHeight = 1
    private var lastDisplayRotation = -1
    @Volatile
    private var displayGeometryDirty = true
    private var texCoordsInitialized = false

    private val quadCoords: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_COORDS)
            position(0)
        }

    private val quadTexCoords: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private val poseMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)

    private val activeAnchors = HashMap<Long, Anchor>()
    private val pendingAnchorRequests = ArrayList<AnchorCommand.Create>()
    private val lastPublishedAnchorCoords = HashMap<Long, Triple<Float, Float, Float>>()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.03f, 0.05f, 0.08f, 1.0f)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        cameraTextureId = textures[0]

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MAG_FILTER,
            GLES20.GL_LINEAR
        )

        shaderProgram = buildShaderProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        positionAttrib = GLES20.glGetAttribLocation(shaderProgram, "a_Position")
        texCoordAttrib = GLES20.glGetAttribLocation(shaderProgram, "a_TexCoord")
        textureUniform = GLES20.glGetUniformLocation(shaderProgram, "sTexture")

        texCoordsInitialized = false
        displayGeometryDirty = true

        synchronized(sessionLock) {
            runCatching {
                sessionProvider()?.setCameraTextureName(cameraTextureId)
            }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
        displayGeometryDirty = true
        texCoordsInitialized = false
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        synchronized(sessionLock) {
            val session = sessionProvider() ?: return
            if (!isSessionResumedProvider() || cameraTextureId < 0) return

            runCatching {
                session.setCameraTextureName(cameraTextureId)

                val currentRotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
                    ?: Surface.ROTATION_0
                if (displayGeometryDirty || currentRotation != lastDisplayRotation) {
                    lastDisplayRotation = currentRotation
                    displayGeometryDirty = false
                    session.setDisplayGeometry(currentRotation, viewportWidth, viewportHeight)
                    texCoordsInitialized = false
                }

                val frame = session.update()
                if (!texCoordsInitialized || frame.hasDisplayGeometryChanged()) {
                    quadCoords.position(0)
                    quadTexCoords.position(0)
                    frame.transformCoordinates2d(
                        Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                        quadCoords,
                        Coordinates2d.TEXTURE_NORMALIZED,
                        quadTexCoords
                    )
                    texCoordsInitialized = true
                }

                // Render live camera background once ARCore has delivered its first frame
                if (frame.timestamp != 0L) {
                    drawCameraQuad()
                }

                val camera = frame.camera
                val isTracking = camera.trackingState == TrackingState.TRACKING
                val hint = if (isTracking) null else trackingFailureHint(camera.trackingFailureReason)

                // Process queued anchor commands on the GL thread that owns the ARCore session
                drainAnchorCommands(session, isTracking)

                if (isTracking) {
                    val displayPose = camera.displayOrientedPose
                    displayPose.toMatrix(poseMatrix, 0)
                    camera.getProjectionMatrix(projMatrix, 0, 0.05f, 100f)

                    val rightX = poseMatrix[0]
                    val rightY = poseMatrix[1]
                    val rightZ = poseMatrix[2]

                    val upX = poseMatrix[4]
                    val upY = poseMatrix[5]
                    val upZ = poseMatrix[6]

                    // Camera forward is -Z column in ARCore right-handed coordinates
                    val forwardX = -poseMatrix[8]
                    val forwardY = -poseMatrix[9]
                    val forwardZ = -poseMatrix[10]

                    val posX = poseMatrix[12]
                    val posY = poseMatrix[13]
                    val posZ = poseMatrix[14]

                    val azimuthDeg = computeAzimuthDeg(forwardX, forwardY, forwardZ, upX, upZ)
                    val pitchDeg = Math.toDegrees(asin(forwardY.coerceIn(-1f, 1f).toDouble())).toFloat()

                    val projScaleX = if (projMatrix[0].isFinite() && projMatrix[0] > 0f) projMatrix[0] else 0f
                    val projScaleY = if (projMatrix[5].isFinite() && projMatrix[5] > 0f) projMatrix[5] else 0f
                    val projOffsetX = if (projMatrix[8].isFinite()) projMatrix[8] else 0f
                    val projOffsetY = if (projMatrix[9].isFinite()) projMatrix[9] else 0f

                    bridge.publishPose(
                        DevicePose(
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
                            projScaleX = projScaleX,
                            projScaleY = projScaleY,
                            projOffsetX = projOffsetX,
                            projOffsetY = projOffsetY,
                            isArCoreActive = true,
                            isArCoreTracking = true,
                            trackingHint = null,
                            hasOrientationSensor = true,
                            hasStepSensor = true,
                            hasAccelerometer = true
                        )
                    )

                    publishUpdatedAnchorPositions()
                } else {
                    val prev = bridge.arCorePose.value
                    bridge.publishPose(
                        (prev ?: DevicePose()).copy(
                            isArCoreActive = true,
                            isArCoreTracking = false,
                            trackingHint = hint,
                            hasOrientationSensor = true,
                            hasStepSensor = true,
                            hasAccelerometer = true
                        )
                    )
                }
            }
        }
    }

    fun detachAllAnchorsLocked() {
        for (anchor in activeAnchors.values) {
            runCatching { anchor.detach() }
        }
        activeAnchors.clear()
        pendingAnchorRequests.clear()
        lastPublishedAnchorCoords.clear()
    }

    private fun drainAnchorCommands(session: Session, isTracking: Boolean) {
        bridge.drainCommands { cmd ->
            when (cmd) {
                is AnchorCommand.Create -> {
                    if (isTracking) {
                        createAndStoreAnchor(session, cmd)
                    } else {
                        pendingAnchorRequests.add(cmd)
                    }
                }
                is AnchorCommand.Detach -> {
                    pendingAnchorRequests.removeAll { it.pointId == cmd.pointId }
                    activeAnchors.remove(cmd.pointId)?.let { runCatching { it.detach() } }
                    lastPublishedAnchorCoords.remove(cmd.pointId)
                }
                AnchorCommand.DetachAll -> {
                    detachAllAnchorsLocked()
                }
            }
        }

        if (isTracking && pendingAnchorRequests.isNotEmpty()) {
            val iterator = pendingAnchorRequests.iterator()
            while (iterator.hasNext()) {
                val req = iterator.next()
                createAndStoreAnchor(session, req)
                iterator.remove()
            }
        }
    }

    private fun createAndStoreAnchor(session: Session, req: AnchorCommand.Create) {
        runCatching {
            val anchor = session.createAnchor(Pose.makeTranslation(req.worldX, req.worldY, req.worldZ))
            activeAnchors.put(req.pointId, anchor)?.let { old -> runCatching { old.detach() } }
            lastPublishedAnchorCoords[req.pointId] = Triple(req.worldX, req.worldY, req.worldZ)
        }
    }

    private fun publishUpdatedAnchorPositions() {
        if (activeAnchors.isEmpty()) return
        var anyChanged = false
        for ((pointId, anchor) in activeAnchors) {
            if (anchor.trackingState != TrackingState.TRACKING) continue
            val pose = anchor.pose
            val tx = pose.tx()
            val ty = pose.ty()
            val tz = pose.tz()
            if (!tx.isFinite() || !ty.isFinite() || !tz.isFinite()) continue
            val prev = lastPublishedAnchorCoords[pointId]
            if (prev == null ||
                abs(prev.first - tx) > ANCHOR_UPDATE_EPSILON_METERS ||
                abs(prev.second - ty) > ANCHOR_UPDATE_EPSILON_METERS ||
                abs(prev.third - tz) > ANCHOR_UPDATE_EPSILON_METERS
            ) {
                lastPublishedAnchorCoords[pointId] = Triple(tx, ty, tz)
                anyChanged = true
            }
        }
        if (anyChanged) {
            bridge.publishAnchorPositions(HashMap(lastPublishedAnchorCoords))
        }
    }

    private fun drawCameraQuad() {
        GLES20.glUseProgram(shaderProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glUniform1i(textureUniform, 0)

        quadCoords.position(0)
        GLES20.glVertexAttribPointer(positionAttrib, 2, GLES20.GL_FLOAT, false, 0, quadCoords)
        GLES20.glEnableVertexAttribArray(positionAttrib)

        quadTexCoords.position(0)
        GLES20.glVertexAttribPointer(texCoordAttrib, 2, GLES20.GL_FLOAT, false, 0, quadTexCoords)
        GLES20.glEnableVertexAttribArray(texCoordAttrib)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(positionAttrib)
        GLES20.glDisableVertexAttribArray(texCoordAttrib)
    }

    private fun computeAzimuthDeg(
        forwardX: Float,
        forwardY: Float,
        forwardZ: Float,
        upX: Float,
        upZ: Float
    ): Float {
        val fwdHoriz = sqrt(forwardX * forwardX + forwardZ * forwardZ)
        val upHoriz = sqrt(upX * upX + upZ * upZ)
        val hx: Float
        val hz: Float
        if (fwdHoriz >= upHoriz && fwdHoriz > 0.05f) {
            hx = forwardX / fwdHoriz
            hz = forwardZ / fwdHoriz
        } else if (upHoriz > 0.05f) {
            val sign = if (forwardY <= 0f) 1f else -1f
            hx = (upX * sign) / upHoriz
            hz = (upZ * sign) / upHoriz
        } else {
            return 0f
        }
        val raw = Math.toDegrees(atan2(hx.toDouble(), (-hz).toDouble())).toFloat()
        return (raw + 360f) % 360f
    }

    private fun trackingFailureHint(reason: TrackingFailureReason): String = when (reason) {
        TrackingFailureReason.INSUFFICIENT_LIGHT -> "Low light — move to a brighter area to lock AR"
        TrackingFailureReason.EXCESSIVE_MOTION -> "Moving too fast — steady phone to lock AR"
        TrackingFailureReason.INSUFFICIENT_FEATURES -> "Point camera at textured surroundings to lock AR"
        TrackingFailureReason.CAMERA_UNAVAILABLE -> "Camera busy — waiting for ARCore feed"
        else -> "Move phone slowly to lock 6-DoF AR position"
    }

    private fun buildShaderProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vShader)
        GLES20.glAttachShader(program, fShader)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vShader)
        GLES20.glDeleteShader(fShader)
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val ANCHOR_UPDATE_EPSILON_METERS = 0.002f

        private val QUAD_COORDS = floatArrayOf(
            -1.0f, -1.0f,
            1.0f, -1.0f,
            -1.0f, 1.0f,
            1.0f, 1.0f
        )

        private const val VERTEX_SHADER = """
            attribute vec4 a_Position;
            attribute vec2 a_TexCoord;
            varying vec2 v_TexCoord;
            void main() {
                gl_Position = a_Position;
                v_TexCoord = a_TexCoord;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 v_TexCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, v_TexCoord);
            }
        """
    }
}
