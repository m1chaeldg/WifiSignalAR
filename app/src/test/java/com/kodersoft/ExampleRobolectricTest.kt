package com.kodersoft

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kodersoft.ar.ArMath3D
import com.kodersoft.ar.IdwHeatmapEngine
import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.DevicePose
import com.kodersoft.domain.model.PlacementMode
import com.kodersoft.domain.model.SignalQuality
import com.kodersoft.domain.model.classifySignalQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("SignalAR", appName)
    }

    @Test
    fun `signal quality classification respects custom thresholds`() {
        assertEquals(SignalQuality.STRONG, classifySignalQuality(true, -52, -60, -75))
        assertEquals(SignalQuality.MODERATE, classifySignalQuality(true, -68, -60, -75))
        assertEquals(SignalQuality.WEAK, classifySignalQuality(true, -82, -60, -75))
        assertEquals(SignalQuality.DISCONNECTED, classifySignalQuality(false, -50, -60, -75))
    }

    @Test
    fun `unproject and project center screen ray round-trips cleanly`() {
        val pose = DevicePose()
        val width = 1080f
        val height = 2400f
        val (wx, wy, wz) = ArMath3D.unprojectScreenToWorld(
            screenX = width / 2f,
            screenY = height / 2f,
            viewportWidth = width,
            viewportHeight = height,
            depthMeters = 2.0f,
            pose = pose
        )
        val projected = ArMath3D.projectWorldToScreen(wx, wy, wz, pose, width, height)
        assertTrue(projected.isInFront)
        assertTrue(projected.isOnScreen)
        assertEquals(width / 2f, projected.screenX, 1.0f)
        assertEquals(height / 2f, projected.screenY, 1.0f)
        assertEquals(2.0f, projected.depthMeters, 0.05f)
    }

    @Test
    fun `idw heatmap engine generates mesh and contour isolines across signal gradient`() {
        val samplePoints = listOf(
            ArSignalPoint(1L, 0f, 0f, -1f, -48, SignalQuality.STRONG, "Lab", 5180, 866, PlacementMode.MANUAL, 1L),
            ArSignalPoint(2L, 1.5f, 0f, -1f, -68, SignalQuality.MODERATE, "Lab", 5180, 433, PlacementMode.AUTO, 2L),
            ArSignalPoint(3L, 3.0f, 0f, -1f, -84, SignalQuality.WEAK, "Lab", 5180, 72, PlacementMode.AUTO, 3L)
        )
        val mesh = IdwHeatmapEngine.buildHeatmapMesh(
            points = samplePoints,
            strongThresholdDbm = -60,
            moderateThresholdDbm = -75,
            elevationOffsetMeters = -0.35f
        )
        assertFalse(mesh.isEmpty)
        assertTrue(mesh.vertices.isNotEmpty())
        assertTrue(mesh.contours.isNotEmpty())
    }

    @Test
    fun `untrusted label sanitization strips control chars bidi overrides and enforces length`() {
        val maliciousSsid = "Corp\u202EWiFi\u0000\nLine2\r\t" + "A".repeat(120)
        val cleaned = com.kodersoft.domain.model.sanitizeUntrustedLabel(
            maliciousSsid,
            com.kodersoft.domain.model.MAX_SSID_LENGTH
        )
        assertFalse(cleaned.contains('\u202E'))
        assertFalse(cleaned.contains('\u0000'))
        assertFalse(cleaned.contains('\n'))
        assertFalse(cleaned.contains('\r'))
        assertTrue(cleaned.startsWith("CorpWiFi Line2"))
        assertTrue(cleaned.length <= com.kodersoft.domain.model.MAX_SSID_LENGTH)
    }

    @Test
    fun `coordinate sanitization rejects NaN infinity and clamps extreme bounds`() {
        assertEquals(0f, com.kodersoft.domain.model.sanitizeFiniteCoordinate(Float.NaN), 0.001f)
        assertEquals(0f, com.kodersoft.domain.model.sanitizeFiniteCoordinate(Float.POSITIVE_INFINITY), 0.001f)
        assertEquals(
            com.kodersoft.domain.model.MAX_WORLD_COORDINATE_METERS,
            com.kodersoft.domain.model.sanitizeFiniteCoordinate(1e9f),
            0.001f
        )
        assertEquals(
            -com.kodersoft.domain.model.MAX_WORLD_COORDINATE_METERS,
            com.kodersoft.domain.model.sanitizeFiniteCoordinate(-1e9f),
            0.001f
        )
    }

    @Test
    fun `phone world anchor captures phone position independent of camera aim direction`() {
        val poseLookingEastDown = DevicePose(
            posX = 2.4f,
            posY = 0.0f,
            posZ = -3.7f,
            rightX = 0f, rightY = 0f, rightZ = 1f,
            upX = 0.707f, upY = 0.707f, upZ = 0f,
            forwardX = 0.707f, forwardY = -0.707f, forwardZ = 0f
        )
        val (wx, wy, wz) = com.kodersoft.ui.scanner.ScannerViewModel.phoneWorldAnchor(poseLookingEastDown)
        assertEquals(2.4f, wx, 0.0001f)
        assertEquals(0.0f, wy, 0.0001f)
        assertEquals(-3.7f, wz, 0.0001f)
    }

    @Test
    fun `world-anchored marker stays fixed when phone walks away and turns back`() {
        // Drop at phone origin (0, 0, 0)
        val dropPose = DevicePose(posX = 0f, posY = 0f, posZ = 0f)
        val (wx, wy, wz) = com.kodersoft.ui.scanner.ScannerViewModel.phoneWorldAnchor(dropPose)

        // Walk 2m North to (0, 0, -2) and turn 180 deg South to look back at (0, 0, 0)
        val lookBackPose = DevicePose(
            posX = 0f, posY = 0f, posZ = -2.0f,
            rightX = -1f, rightY = 0f, rightZ = 0f,
            upX = 0f, upY = 1f, upZ = 0f,
            forwardX = 0f, forwardY = 0f, forwardZ = 1f,
            azimuthDeg = 180f
        )
        val topProj = ArMath3D.projectWorldToScreen(wx, wy, wz, lookBackPose, 1080f, 2400f)
        val floorProj = ArMath3D.projectWorldToScreen(wx, wy - 1.15f, wz, lookBackPose, 1080f, 2400f)

        assertTrue(topProj.isInFront)
        assertTrue(topProj.isOnScreen)
        assertEquals(540f, topProj.screenX, 1.0f)
        assertEquals(1200f, topProj.screenY, 1.0f)
        assertEquals(2.0f, topProj.depthMeters, 0.01f)

        assertTrue(floorProj.isInFront)
        assertTrue(floorProj.screenY > topProj.screenY)
    }

    @Test
    fun `near plane segment clipping keeps vertical stem visible when standing over marker looking down`() {
        // Phone standing right at (0, 0, 0) tilted 45 deg down toward floor
        val tiltedDownPose = DevicePose(
            posX = 0f, posY = 0f, posZ = 0f,
            rightX = 1f, rightY = 0f, rightZ = 0f,
            upX = 0f, upY = 0.7071f, upZ = -0.7071f,
            forwardX = 0f, forwardY = -0.7071f, forwardZ = -0.7071f
        )
        // Marker anchored at (0, 0, 0) with floor pad at (0, -1.15, 0)
        val stem = ArMath3D.projectClippedSegment(
            ax = 0f, ay = -1.15f, az = 0f,
            bx = 0f, by = 0f, bz = 0f,
            pose = tiltedDownPose,
            viewportWidth = 1080f,
            viewportHeight = 2400f
        )
        assertTrue("Vertical stem should clip cleanly and stay visible when looking down", stem != null)
        assertTrue(stem!!.startX.isFinite() && stem.startY.isFinite())
        assertTrue(stem.endX.isFinite() && stem.endY.isFinite())
    }

    @Test
    fun `off-screen angle points right for marker behind and to the right`() {
        val pose = DevicePose() // Facing -Z, Right = +X
        // Marker behind camera (z = +2) and to the right (x = +1.5)
        val proj = ArMath3D.projectWorldToScreen(1.5f, 0f, 2.0f, pose, 1080f, 2400f)
        assertFalse(proj.isInFront)
        assertTrue("Chevron should point toward right edge", kotlin.math.cos(proj.offScreenAngleRad) > 0.5f)
    }

    @Test
    fun `arcore calibrated projection scales project world points accurately`() {
        val pose = DevicePose(
            posX = 0f, posY = 0f, posZ = 0f,
            projScaleX = 2.0f,
            projScaleY = 1.5f,
            projOffsetX = 0f,
            projOffsetY = 0f,
            isArCoreActive = true,
            isArCoreTracking = true
        )
        // Point at (0.5, 0.5, -2.0): camX/camZ = 0.25 -> ndcX = 0.5 -> screenX = 0.75 * 1000 = 750
        // camY/camZ = 0.25 -> ndcY = 0.375 -> screenY = (1 - 0.375) * 0.5 * 2000 = 625
        val proj = ArMath3D.projectWorldToScreen(0.5f, 0.5f, -2.0f, pose, 1000f, 2000f)
        assertTrue(proj.isInFront)
        assertTrue(proj.isOnScreen)
        assertEquals(750f, proj.screenX, 0.5f)
        assertEquals(625f, proj.screenY, 0.5f)
    }

    @Test
    fun `arcore session bridge queues create and detach anchor commands cleanly`() {
        val bridge = com.kodersoft.ar.ArCoreSessionBridge()
        bridge.requestCreateAnchor(1L, 0.5f, 0.2f, -1.0f)
        bridge.requestDetachAnchor(1L)

        val drained = mutableListOf<com.kodersoft.ar.AnchorCommand>()
        bridge.drainCommands { drained.add(it) }
        assertEquals(2, drained.size)
        assertTrue(drained[0] is com.kodersoft.ar.AnchorCommand.Create)
        assertTrue(drained[1] is com.kodersoft.ar.AnchorCommand.Detach)

        bridge.publishAnchorPositions(mapOf(2L to Triple(1.2f, 0.0f, -0.8f)))
        assertEquals(Triple(1.2f, 0.0f, -0.8f), bridge.anchorPositions.value[2L])
        bridge.clearArCoreSession()
        assertTrue(bridge.anchorPositions.value.isEmpty())
    }
}
