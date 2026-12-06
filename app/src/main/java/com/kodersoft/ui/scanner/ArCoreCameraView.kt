package com.kodersoft.ui.scanner

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.opengl.GLSurfaceView
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.kodersoft.ar.ArCoreCameraRenderer
import com.kodersoft.ar.ArCoreSessionBridge
import kotlinx.coroutines.delay

/**
 * Hosts a real ARCore 6-DoF SLAM [Session] backed by [GLSurfaceView].
 * Automatically verifies ARCore availability and notifies [onArCoreUnavailable] on unsupported
 * devices or emulators so the scanner can fall back cleanly to CameraX + IMU sensors.
 */
@Composable
fun ArCoreCameraView(
    bridge: ArCoreSessionBridge,
    modifier: Modifier = Modifier,
    onArCoreUnavailable: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val sessionLock = remember { Any() }
    var arSession by remember { mutableStateOf<Session?>(null) }
    var isSessionResumed by remember { mutableStateOf(false) }
    var isReady by remember { mutableStateOf(false) }

    val renderer = remember(context, bridge) {
        ArCoreCameraRenderer(
            context = context,
            sessionLock = sessionLock,
            sessionProvider = { arSession },
            isSessionResumedProvider = { isSessionResumed },
            bridge = bridge
        )
    }

    val glSurfaceView = remember(context, renderer) {
        GLSurfaceView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }

    // Asynchronously verify ARCore support and open the Session once camera permission is granted
    LaunchedEffect(context) {
        var availability = runCatching {
            ArCoreApk.getInstance().checkAvailability(context)
        }.getOrNull()

        var attempts = 0
        while (availability != null && availability.isTransient && attempts < 12) {
            delay(200L)
            availability = runCatching {
                ArCoreApk.getInstance().checkAvailability(context)
            }.getOrNull()
            attempts++
        }

        if (availability == null || !availability.isSupported) {
            bridge.clearArCoreSession()
            onArCoreUnavailable()
            return@LaunchedEffect
        }

        val activity = context.findActivity()
        if (activity != null && availability != ArCoreApk.Availability.SUPPORTED_INSTALLED) {
            val installStatus = runCatching {
                ArCoreApk.getInstance().requestInstall(activity, true)
            }.getOrNull()
            if (installStatus != ArCoreApk.InstallStatus.INSTALLED) {
                bridge.clearArCoreSession()
                onArCoreUnavailable()
                return@LaunchedEffect
            }
        }

        val createdSession = runCatching {
            Session(context).apply {
                val config = Config(this).apply {
                    focusMode = Config.FocusMode.AUTO
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    lightEstimationMode = Config.LightEstimationMode.DISABLED
                }
                configure(config)
            }
        }.getOrNull()

        if (createdSession == null) {
            bridge.clearArCoreSession()
            onArCoreUnavailable()
            return@LaunchedEffect
        }

        synchronized(sessionLock) {
            arSession = createdSession
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                val resumed = runCatching {
                    createdSession.resume()
                    true
                }.getOrDefault(false)
                if (!resumed) {
                    runCatching { createdSession.close() }
                    arSession = null
                    bridge.clearArCoreSession()
                    onArCoreUnavailable()
                    return@LaunchedEffect
                }
                isSessionResumed = true
                glSurfaceView.onResume()
            }
        }
        isReady = true
    }

    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            synchronized(sessionLock) {
                val session = arSession ?: return@LifecycleEventObserver
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        if (!isSessionResumed) {
                            val ok = runCatching {
                                session.resume()
                                true
                            }.getOrDefault(false)
                            if (ok) {
                                isSessionResumed = true
                                glSurfaceView.onResume()
                            } else {
                                isSessionResumed = false
                                bridge.clearArCoreSession()
                                onArCoreUnavailable()
                            }
                        }
                    }

                    Lifecycle.Event.ON_PAUSE -> {
                        if (isSessionResumed) {
                            isSessionResumed = false
                            glSurfaceView.onPause()
                            runCatching { session.pause() }
                        }
                    }

                    else -> Unit
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            synchronized(sessionLock) {
                if (isSessionResumed) {
                    isSessionResumed = false
                    glSurfaceView.onPause()
                }
                renderer.detachAllAnchorsLocked()
                arSession?.let { session ->
                    runCatching { session.pause() }
                    runCatching { session.close() }
                }
                arSession = null
            }
            bridge.clearArCoreSession()
        }
    }

    if (isReady) {
        AndroidView(
            factory = { glSurfaceView },
            modifier = modifier
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
