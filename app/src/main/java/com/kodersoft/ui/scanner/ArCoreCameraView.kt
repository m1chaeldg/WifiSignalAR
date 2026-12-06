package com.kodersoft.ui.scanner

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import android.os.Build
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

private const val ARCORE_PACKAGE_NAME = "com.google.ar.core"
private const val PLAY_STORE_PACKAGE_NAME = "com.android.vending"
private const val PLAY_INSTALL_SERVICE_ACTION =
    "com.google.android.play.core.install.BIND_INSTALL_SERVICE"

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
        val hasArCorePackage = context.isPackageInstalled(ARCORE_PACKAGE_NAME)
        val canBindPlayInstallService = context.canBindPlayStoreInstallService()

        // Avoid calling ArCoreApk when Google Play Services for AR is not installed and Play Store
        // install service cannot be bound (e.g. emulators or devices without Play Store), preventing
        // ARCore-InstallService bind errors and falling back immediately to CameraX + IMU.
        if (!hasArCorePackage && (!canBindPlayInstallService || isRunningOnEmulator())) {
            bridge.clearArCoreSession()
            onArCoreUnavailable()
            return@LaunchedEffect
        }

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
        if (availability != ArCoreApk.Availability.SUPPORTED_INSTALLED) {
            if (activity == null || !canBindPlayInstallService || isRunningOnEmulator()) {
                bridge.clearArCoreSession()
                onArCoreUnavailable()
                return@LaunchedEffect
            }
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

private fun Context.isPackageInstalled(packageName: String): Boolean = runCatching {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0)
    }
    info.applicationInfo?.enabled != false
}.getOrDefault(false)

private fun Context.canBindPlayStoreInstallService(): Boolean {
    if (!isPackageInstalled(PLAY_STORE_PACKAGE_NAME)) return false
    val intent = Intent(PLAY_INSTALL_SERVICE_ACTION).setPackage(PLAY_STORE_PACKAGE_NAME)
    val resolveInfo = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.resolveService(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.resolveService(intent, 0)
        }
    }.getOrNull()
    return resolveInfo?.serviceInfo?.exported == true
}

private fun isRunningOnEmulator(): Boolean {
    val fingerprint = Build.FINGERPRINT.lowercase()
    val model = Build.MODEL.lowercase()
    val hardware = Build.HARDWARE.lowercase()
    val product = Build.PRODUCT.lowercase()
    val manufacturer = Build.MANUFACTURER.lowercase()
    return fingerprint.startsWith("generic") ||
        fingerprint.startsWith("unknown") ||
        model.contains("google_sdk") ||
        model.contains("emulator") ||
        model.contains("android sdk built for") ||
        manufacturer.contains("genymotion") ||
        hardware.contains("goldfish") ||
        hardware.contains("ranchu") ||
        hardware.contains("cutf") ||
        product.contains("sdk") ||
        product.contains("emulator") ||
        product.contains("simulator") ||
        product.contains("vsoc")
}
