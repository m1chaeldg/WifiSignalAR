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
}
