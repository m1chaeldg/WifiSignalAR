package com.kodersoft.ui.scanner

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kodersoft.R
import com.kodersoft.ar.ArMath3D
import com.kodersoft.domain.model.ArOverlayMode
import com.kodersoft.domain.model.MAX_LANDMARK_NOTE_LENGTH
import com.kodersoft.domain.model.MAX_SCAN_NAME_LENGTH
import com.kodersoft.domain.model.RelocalizationState
import com.kodersoft.domain.model.SignalQuality
import com.kodersoft.domain.model.WifiTelemetry
import com.kodersoft.ui.theme.JetBrainsMonoFontFamily
import com.kodersoft.ui.theme.SignalModerateYellow
import com.kodersoft.ui.theme.SignalStrongGreen
import com.kodersoft.ui.theme.SignalWeakRed
import com.kodersoft.ui.theme.TacticalBorder
import com.kodersoft.ui.theme.TacticalBorderBright
import com.kodersoft.ui.theme.TacticalCyan
import com.kodersoft.ui.theme.TacticalCyanContainer
import com.kodersoft.ui.theme.TacticalHudGlass
import com.kodersoft.ui.theme.TacticalHudGlassStrong
import com.kodersoft.ui.theme.TacticalInk
import com.kodersoft.ui.theme.TacticalInkMuted
import com.kodersoft.ui.theme.TacticalInkSecondary
import com.kodersoft.ui.theme.TacticalObsidian
import com.kodersoft.ui.theme.TacticalOnCyan
import com.kodersoft.ui.theme.TacticalSurfaceElevated
import com.kodersoft.ui.theme.toColor
import com.kodersoft.ui.theme.toContainerColor
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ArScannerScreen(
    viewModel: ScannerViewModel,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val pose by viewModel.pose.collectAsStateWithLifecycle()
    val points by viewModel.points.collectAsStateWithLifecycle()
    val heatmapMesh by viewModel.heatmapMesh.collectAsStateWithLifecycle()
    val overlayMode by viewModel.overlayMode.collectAsStateWithLifecycle()
    val isAutoDropEnabled by viewModel.isAutoDropEnabled.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val relocalization by viewModel.relocalizationState.collectAsStateWithLifecycle()
    val tapRipple by viewModel.tapRipple.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var useFallbackGridMode by rememberSaveable { mutableStateOf(false) }
    var arCoreUnavailable by rememberSaveable { mutableStateOf(false) }
    var cameraHardwareUnavailable by remember { mutableStateOf(false) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    var showSaveDialog by rememberSaveable { mutableStateOf(false) }
    var showClearDialog by rememberSaveable { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            useFallbackGridMode = true
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // WifiTelemetryMonitor polls every second and will automatically pick up SSID
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.startTracking()
                Lifecycle.Event.ON_PAUSE -> viewModel.stopTracking()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.startTracking()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopTracking()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.statusMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val showLiveCamera = hasCameraPermission && !cameraHardwareUnavailable && !useFallbackGridMode

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TacticalObsidian)
    ) {
        // 1. Live ARCore 6-DoF Camera Feed (with automatic CameraX fallback on non-ARCore devices)
        if (showLiveCamera) {
            if (!arCoreUnavailable) {
                ArCoreCameraView(
                    bridge = viewModel.arCoreBridge,
                    modifier = Modifier.fillMaxSize(),
                    onArCoreUnavailable = { arCoreUnavailable = true }
                )
            } else {
                CameraPreviewView(
                    modifier = Modifier.fillMaxSize(),
                    onCameraUnavailable = { cameraHardwareUnavailable = true }
                )
            }
        }

        // 2. Interactive 3D AR Overlay Canvas (Tap-to-Place + Fallback Drag-Pan)
        ArOverlayCanvas(
            pose = pose,
            telemetry = telemetry,
            points = points,
            heatmapMesh = heatmapMesh,
            overlayMode = overlayMode,
            preferences = preferences,
            showFallbackGrid = !showLiveCamera,
            tapRipple = tapRipple,
            modifier = Modifier
                .fillMaxSize()
                .testTag("ar_viewport_canvas")
                .onSizeChanged { viewportSize = it }
                .pointerInput(viewportSize, preferences.hapticsEnabled) {
                    detectTapGestures { offset ->
                        val placed = viewModel.onViewportTap(
                            screenX = offset.x,
                            screenY = offset.y
                        )
                        if (placed && preferences.hapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    }
                }
                .pointerInput(viewportSize) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        if (viewportSize.width > 0 && viewportSize.height > 0) {
                            viewModel.applyManualPan(
                                deltaXNorm = dragAmount.x / viewportSize.width.toFloat(),
                                deltaYNorm = dragAmount.y / viewportSize.height.toFloat()
                            )
                        }
                    }
                }
        )

        // 3. Top Tactical Telemetry HUD
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TacticalTelemetryHeader(
                telemetry = telemetry,
                pointCount = points.size,
                onRequestLocationForSsid = {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            )

            // Overlay Mode Switcher (Points | Heatmap | Both) + Sensor/Signal Status
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OverlayModeToggleRow(
                    selectedMode = overlayMode,
                    onSelectMode = { viewModel.setOverlayMode(it) }
                )

                // Legend pill showing Strong / Moderate / Weak color key
                SignalLegendChip()
            }

            // Disconnected or Relocalization Banner
            AnimatedVisibility(
                visible = relocalization.isActive,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                RelocalizationGuideCard(
                    relocalization = relocalization,
                    currentAzimuthDeg = pose.azimuthDeg,
                    onLockOrigin = { viewModel.lockRelocalizedOrigin() },
                    onDismiss = { viewModel.dismissRelocalization() }
                )
            }

            AnimatedVisibility(
                visible = !telemetry.isConnected,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                TacticalBanner(
                    icon = Icons.Default.WifiOff,
                    text = stringResource(R.string.hud_no_wifi_banner),
                    accentColor = SignalWeakRed
                )
            }

            AnimatedVisibility(
                visible = pose.isArCoreActive && !pose.isArCoreTracking,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                TacticalBanner(
                    icon = Icons.Default.MyLocation,
                    text = pose.trackingHint ?: stringResource(R.string.hud_ar_initializing_banner),
                    accentColor = SignalModerateYellow
                )
            }

            AnimatedVisibility(
                visible = !pose.isArCoreActive && !pose.hasOrientationSensor && telemetry.isConnected,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                TacticalBanner(
                    icon = Icons.Default.Explore,
                    text = stringResource(R.string.hud_no_sensor_banner),
                    accentColor = TacticalCyan
                )
            }
        }

        // 4. Corner Mini Radar & Fallback Step Nudge
        if (preferences.showMiniRadar) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = contentPadding.calculateBottomPadding() + 148.dp, end = 12.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TacticalMiniRadar(
                    pose = pose,
                    points = points
                )
                if (!pose.hasStepSensor && !pose.hasAccelerometer) {
                    Surface(
                        onClick = { viewModel.nudgeForwardStep() },
                        shape = RoundedCornerShape(8.dp),
                        color = TacticalHudGlassStrong,
                        border = BorderStroke(1.dp, TacticalCyan.copy(alpha = 0.6f)),
                        modifier = Modifier.testTag("step_forward_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DirectionsWalk,
                                contentDescription = "Advance stride",
                                tint = TacticalCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "+STEP",
                                style = MaterialTheme.typography.labelSmall,
                                color = TacticalCyan
                            )
                        }
                    }
                }
            }
        }

        // 5. Camera Permission Prompt Overlay (Non-blocking — allows Tactical Grid Mode)
        if (!hasCameraPermission && !useFallbackGridMode) {
            CameraPermissionOverlay(
                onGrantCamera = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                onUseGridMode = { useFallbackGridMode = true },
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            )
        }

        // 6. Bottom Tactical Control Dock & Snackbar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 10.dp)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SnackbarHost(hostState = snackbarHostState)

            TacticalControlDock(
                isAutoDropEnabled = isAutoDropEnabled,
                pointCount = points.size,
                isWifiConnected = telemetry.isConnected,
                onToggleAutoDrop = { viewModel.toggleAutoDrop() },
                onDropPoint = {
                    val placed = viewModel.dropPointAtCurrentLocation()
                    if (placed && preferences.hapticsEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                },
                onUndo = { viewModel.undoLastPoint() },
                onClear = { showClearDialog = true },
                onSave = { showSaveDialog = true }
            )
        }
    }

    if (showSaveDialog) {
        SaveScanDialog(
            pointCount = points.size,
            defaultSsid = telemetry.ssid,
            onDismiss = { showSaveDialog = false },
            onConfirm = { name, landmark ->
                viewModel.saveCurrentScan(name, landmark)
                showSaveDialog = false
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = TacticalSurfaceElevated,
            title = {
                Text(
                    text = stringResource(R.string.clear_dialog_title),
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.clear_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TacticalInkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllPoints()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignalWeakRed),
                    modifier = Modifier.testTag("confirm_clear_button")
                ) {
                    Text(stringResource(R.string.hud_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.save_dialog_cancel))
                }
            }
        )
    }
}

@Composable
private fun TacticalTelemetryHeader(
    telemetry: WifiTelemetry,
    pointCount: Int,
    onRequestLocationForSsid: () -> Unit
) {
    val signalColor by animateColorAsState(
        targetValue = telemetry.quality.toColor(),
        animationSpec = tween(250),
        label = "headerSignalColor"
    )
    val badgeContainer by animateColorAsState(
        targetValue = telemetry.quality.toContainerColor(),
        animationSpec = tween(250),
        label = "headerBadgeBg"
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = TacticalHudGlassStrong,
        border = BorderStroke(1.dp, signalColor.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Live dBm readout + Quality Pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(signalColor)
                    )
                    Text(
                        text = if (telemetry.isConnected) "${telemetry.rssiDbm} dBm" else "-- dBm",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        color = TacticalInk,
                        modifier = Modifier.testTag("hud_rssi_readout")
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badgeContainer,
                        border = BorderStroke(1.dp, signalColor.copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = when (telemetry.quality) {
                                SignalQuality.STRONG -> stringResource(R.string.status_strong)
                                SignalQuality.MODERATE -> stringResource(R.string.status_moderate)
                                SignalQuality.WEAK -> stringResource(R.string.status_weak)
                                SignalQuality.DISCONNECTED -> stringResource(R.string.status_disconnected)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = signalColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                // Active AR Node Count
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = TacticalCyanContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, TacticalCyan.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "$pointCount PTS",
                        style = MaterialTheme.typography.labelMedium,
                        color = TacticalCyan,
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("hud_point_count")
                    )
                }
            }

            // Secondary RF telemetry row: SSID | Band | Link Speed
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // SSID or opt-in Location Chip
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (telemetry.isConnected) Icons.Default.Wifi else Icons.Default.WifiOff,
                        contentDescription = "Wi-Fi Network",
                        tint = if (telemetry.isConnected) TacticalCyan else TacticalInkMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    if (telemetry.requiresLocationForSsid && telemetry.isConnected) {
                        Text(
                            text = stringResource(R.string.hud_grant_location_ssid),
                            style = MaterialTheme.typography.labelSmall,
                            color = TacticalCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(onClick = onRequestLocationForSsid)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("grant_location_ssid_button")
                        )
                    } else {
                        Text(
                            text = telemetry.ssid ?: stringResource(R.string.hud_ssid_hidden),
                            style = MaterialTheme.typography.labelMedium,
                            color = TacticalInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Frequency Band + Channel
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (telemetry.channel > 0) {
                            "${telemetry.bandLabel} · CH${telemetry.channel}"
                        } else {
                            telemetry.bandLabel
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TacticalInkSecondary
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                // Link Speed Mbps
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = "Link speed",
                        tint = TacticalInkMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (telemetry.linkSpeedMbps > 0) "${telemetry.linkSpeedMbps} Mbps" else "-- Mbps",
                        style = MaterialTheme.typography.labelSmall,
                        color = TacticalInk
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlayModeToggleRow(
    selectedMode: ArOverlayMode,
    onSelectMode: (ArOverlayMode) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = TacticalHudGlassStrong,
        border = BorderStroke(1.dp, TacticalBorder)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Layers,
                contentDescription = "AR overlay layer mode",
                tint = TacticalInkMuted,
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .size(15.dp)
            )
            val modes = listOf(
                ArOverlayMode.POINTS to stringResource(R.string.hud_overlay_points),
                ArOverlayMode.HEATMAP to stringResource(R.string.hud_overlay_heatmap),
                ArOverlayMode.BOTH to stringResource(R.string.hud_overlay_both)
            )
            modes.forEach { (mode, label) ->
                val isSelected = selectedMode == mode
                Surface(
                    onClick = { onSelectMode(mode) },
                    shape = RoundedCornerShape(7.dp),
                    color = if (isSelected) TacticalCyan else Color.Transparent,
                    modifier = Modifier.testTag("overlay_mode_${mode.name.lowercase()}")
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) TacticalOnCyan else TacticalInkSecondary,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SignalLegendChip() {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = TacticalHudGlass,
        border = BorderStroke(1.dp, TacticalBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(SignalStrongGreen))
            Box(Modifier.size(7.dp).clip(CircleShape).background(SignalModerateYellow))
            Box(Modifier.size(7.dp).clip(CircleShape).background(SignalWeakRed))
        }
    }
}

@Composable
private fun RelocalizationGuideCard(
    relocalization: RelocalizationState,
    currentAzimuthDeg: Float,
    onLockOrigin: () -> Unit,
    onDismiss: () -> Unit
) {
    val deltaDeg = ArMath3D.shortestAngleDeltaDeg(currentAzimuthDeg, relocalization.targetAzimuthDeg)
    val absDelta = abs(deltaDeg).roundToInt()
    val alignmentLabel = when {
        absDelta <= 10 -> "HEADING ALIGNED (${relocalization.targetAzimuthDeg.roundToInt()}°)"
        deltaDeg > 0 -> "TURN RIGHT ${absDelta}° (TARGET ${relocalization.targetAzimuthDeg.roundToInt()}°)"
        else -> "TURN LEFT ${absDelta}° (TARGET ${relocalization.targetAzimuthDeg.roundToInt()}°)"
    }
    val alignedColor = if (absDelta <= 10) SignalStrongGreen else TacticalCyan

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = TacticalHudGlassStrong,
        border = BorderStroke(1.dp, alignedColor.copy(alpha = 0.75f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = null,
                        tint = alignedColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${stringResource(R.string.relocalize_title)} · ${relocalization.sessionName}",
                        style = MaterialTheme.typography.labelLarge,
                        color = alignedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.relocalize_dismiss),
                    tint = TacticalInkMuted,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable(onClick = onDismiss)
                )
            }

            if (relocalization.landmarkNote.isNotBlank()) {
                Text(
                    text = "Landmark: ${relocalization.landmarkNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TacticalInk
                )
            }

            Text(
                text = alignmentLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TacticalInkSecondary
            )

            Button(
                onClick = onLockOrigin,
                colors = ButtonDefaults.buttonColors(
                    containerColor = alignedColor,
                    contentColor = TacticalObsidian
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .testTag("lock_origin_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.relocalize_lock_cta),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun TacticalBanner(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    accentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = TacticalHudGlassStrong,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = TacticalInk
            )
        }
    }
}

@Composable
private fun CameraPermissionOverlay(
    onGrantCamera: () -> Unit,
    onUseGridMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = TacticalHudGlassStrong,
        border = BorderStroke(1.dp, TacticalCyan.copy(alpha = 0.6f)),
        modifier = modifier.widthIn(max = 360.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(TacticalCyanContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = "Camera access",
                    tint = TacticalCyan,
                    modifier = Modifier.size(28.dp)
                )
            }
            Text(
                text = stringResource(R.string.camera_permission_title),
                style = MaterialTheme.typography.titleLarge,
                color = TacticalInk
            )
            Text(
                text = stringResource(R.string.camera_permission_body),
                style = MaterialTheme.typography.bodyMedium,
                color = TacticalInkSecondary
            )
            Button(
                onClick = onGrantCamera,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TacticalCyan,
                    contentColor = TacticalOnCyan
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("grant_camera_button")
            ) {
                Text(
                    text = stringResource(R.string.camera_permission_cta),
                    style = MaterialTheme.typography.labelLarge
                )
            }
            OutlinedButton(
                onClick = onUseGridMode,
                border = BorderStroke(1.dp, TacticalBorderBright),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("fallback_grid_mode_button")
            ) {
                Text(
                    text = stringResource(R.string.camera_fallback_mode),
                    style = MaterialTheme.typography.labelMedium,
                    color = TacticalInkSecondary
                )
            }
        }
    }
}

@Composable
private fun TacticalControlDock(
    isAutoDropEnabled: Boolean,
    pointCount: Int,
    isWifiConnected: Boolean,
    onToggleAutoDrop: () -> Unit,
    onDropPoint: () -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onSave: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = TacticalHudGlassStrong,
        border = BorderStroke(1.dp, TacticalBorderBright),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top Dock Row: Auto-Drop Toggle & Quick Secondary Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onToggleAutoDrop,
                    shape = RoundedCornerShape(8.dp),
                    color = if (isAutoDropEnabled) TacticalCyanContainer else TacticalSurfaceElevated,
                    border = BorderStroke(
                        1.dp,
                        if (isAutoDropEnabled) TacticalCyan else TacticalBorder
                    ),
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("toggle_auto_drop_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DirectionsWalk,
                            contentDescription = "Auto drop while walking",
                            tint = if (isAutoDropEnabled) TacticalCyan else TacticalInkMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isAutoDropEnabled) {
                                stringResource(R.string.hud_auto_on)
                            } else {
                                stringResource(R.string.hud_auto_off)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isAutoDropEnabled) TacticalCyan else TacticalInkSecondary
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalIconButton(
                        onClick = onUndo,
                        enabled = pointCount > 0,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = TacticalSurfaceElevated,
                            contentColor = TacticalInk
                        ),
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("undo_point_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.hud_undo),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = onClear,
                        enabled = pointCount > 0,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = TacticalSurfaceElevated,
                            contentColor = SignalWeakRed
                        ),
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("clear_points_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = stringResource(R.string.hud_clear),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Primary Action Row: Drop 3D Point + Save Local Scan
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onDropPoint,
                    enabled = isWifiConnected,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TacticalCyan,
                        contentColor = TacticalOnCyan,
                        disabledContainerColor = TacticalSurfaceElevated,
                        disabledContentColor = TacticalInkMuted
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1.25f)
                        .height(48.dp)
                        .testTag("drop_point_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AddLocationAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.hud_drop_point).uppercase(),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onSave,
                    enabled = pointCount > 0,
                    border = BorderStroke(
                        1.dp,
                        if (pointCount > 0) SignalStrongGreen else TacticalBorder
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = SignalStrongGreen,
                        disabledContentColor = TacticalInkMuted
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_scan_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.hud_save_scan).uppercase(),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun SaveScanDialog(
    pointCount: Int,
    defaultSsid: String?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, landmarkNote: String) -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var landmark by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TacticalSurfaceElevated,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = TacticalCyan
                )
                Text(
                    text = stringResource(R.string.save_dialog_title),
                    style = MaterialTheme.typography.titleLarge
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Saving $pointCount spatial Wi-Fi points${defaultSsid?.let { " on $it" } ?: ""} with your current spatial origin anchor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TacticalInkSecondary
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_SCAN_NAME_LENGTH) },
                    label = { Text(stringResource(R.string.save_dialog_name_label)) },
                    placeholder = { Text(stringResource(R.string.save_dialog_name_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_scan_name_input")
                )
                OutlinedTextField(
                    value = landmark,
                    onValueChange = { landmark = it.take(MAX_LANDMARK_NOTE_LENGTH) },
                    label = { Text(stringResource(R.string.save_dialog_landmark_label)) },
                    placeholder = { Text(stringResource(R.string.save_dialog_landmark_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_scan_landmark_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, landmark) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TacticalCyan,
                    contentColor = TacticalOnCyan
                ),
                modifier = Modifier.testTag("confirm_save_scan_button")
            ) {
                Text(stringResource(R.string.save_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.save_dialog_cancel))
            }
        }
    )
}
