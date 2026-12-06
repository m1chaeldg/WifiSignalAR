package com.kodersoft.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kodersoft.R
import com.kodersoft.ui.theme.JetBrainsMonoFontFamily
import com.kodersoft.ui.theme.SignalModerateYellow
import com.kodersoft.ui.theme.SignalStrongGreen
import com.kodersoft.ui.theme.SignalWeakRed
import com.kodersoft.ui.theme.TacticalBorder
import com.kodersoft.ui.theme.TacticalBorderBright
import com.kodersoft.ui.theme.TacticalCyan
import com.kodersoft.ui.theme.TacticalInk
import com.kodersoft.ui.theme.TacticalInkMuted
import com.kodersoft.ui.theme.TacticalInkSecondary
import com.kodersoft.ui.theme.TacticalObsidian
import com.kodersoft.ui.theme.TacticalOnCyan
import com.kodersoft.ui.theme.TacticalSurface
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val poseDiag by viewModel.poseDiagnostics.collectAsStateWithLifecycle()

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasLocation by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var hasActivityRecognition by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { hasCamera = it }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasLocation = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
    }

    val activityRecognitionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasActivityRecognition = granted
        if (granted) {
            viewModel.refreshStepSensor()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TacticalObsidian)
            .padding(bottom = contentPadding.calculateBottomPadding()),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .statusBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = TacticalInk
                )
            }

            // Section 1: dBm Signal Thresholds
            item {
                SettingsSectionCard(title = stringResource(R.string.settings_thresholds_section)) {
                    // Live color band preview
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                    ) {
                        Box(Modifier.weight(1f).fillMaxSize().background(SignalStrongGreen))
                        Box(Modifier.weight(1f).fillMaxSize().background(SignalModerateYellow))
                        Box(Modifier.weight(1f).fillMaxSize().background(SignalWeakRed))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Strong >= ${prefs.strongThresholdDbm} dBm",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalStrongGreen
                        )
                        Text(
                            text = "Mod >= ${prefs.moderateThresholdDbm} dBm",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalModerateYellow
                        )
                        Text(
                            text = "Weak < ${prefs.moderateThresholdDbm}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalWeakRed
                        )
                    }

                    CalibrationSliderRow(
                        label = "Strong Cutoff (Green)",
                        valueText = "${prefs.strongThresholdDbm} dBm",
                        value = prefs.strongThresholdDbm.toFloat(),
                        range = -70f..-45f,
                        accentColor = SignalStrongGreen,
                        onValueChange = {
                            val strong = it.roundToInt()
                            val mod = prefs.moderateThresholdDbm.coerceAtMost(strong - 5)
                            viewModel.updateThresholds(strong, mod)
                        },
                        testTag = "strong_threshold_slider"
                    )

                    CalibrationSliderRow(
                        label = "Moderate Cutoff (Yellow)",
                        valueText = "${prefs.moderateThresholdDbm} dBm",
                        value = prefs.moderateThresholdDbm.toFloat(),
                        range = -90f..(prefs.strongThresholdDbm - 5).toFloat().coerceAtLeast(-85f),
                        accentColor = SignalModerateYellow,
                        onValueChange = {
                            viewModel.updateThresholds(prefs.strongThresholdDbm, it.roundToInt())
                        },
                        testTag = "moderate_threshold_slider"
                    )
                }
            }

            // Section 2: 3D AR & Heatmap Calibration
            item {
                SettingsSectionCard(title = stringResource(R.string.settings_ar_section)) {
                    CalibrationSliderRow(
                        label = "Auto-Drop Walking Interval",
                        valueText = String.format(Locale.US, "%.1f m", prefs.autoDropDistanceMeters),
                        value = prefs.autoDropDistanceMeters,
                        range = 0.6f..3.0f,
                        accentColor = TacticalCyan,
                        onValueChange = { viewModel.updateAutoDropDistance(it) },
                        testTag = "auto_drop_distance_slider"
                    )

                    CalibrationSliderRow(
                        label = "3D Heatmap Surface Opacity",
                        valueText = "${(prefs.heatmapOpacity * 100).roundToInt()}%",
                        value = prefs.heatmapOpacity,
                        range = 0.15f..0.75f,
                        accentColor = TacticalCyan,
                        onValueChange = { viewModel.updateHeatmapOpacity(it) },
                        testTag = "heatmap_opacity_slider"
                    )

                    CalibrationSliderRow(
                        label = "3D Heatmap Elevation Offset",
                        valueText = String.format(Locale.US, "%+.2f m", prefs.heatmapElevationOffset),
                        value = prefs.heatmapElevationOffset,
                        range = -1.5f..0.4f,
                        accentColor = TacticalCyan,
                        onValueChange = { viewModel.updateHeatmapElevation(it) },
                        testTag = "heatmap_elevation_slider"
                    )
                }
            }

            // Section 3: HUD Display Layers
            item {
                SettingsSectionCard(title = stringResource(R.string.settings_hud_section)) {
                    HudToggleRow(
                        label = "3D Spatial Trajectory Trails",
                        subtitle = "Connect adjacent Wi-Fi points with vector paths",
                        checked = prefs.showTrails,
                        onCheckedChange = viewModel::updateShowTrails,
                        testTag = "toggle_trails_switch"
                    )
                    HorizontalDivider(color = TacticalBorder)
                    HudToggleRow(
                        label = "Floating dBm Telemetry Badges",
                        subtitle = "Render numeric signal readouts over 3D nodes",
                        checked = prefs.showDbmLabels,
                        onCheckedChange = viewModel::updateShowDbmLabels,
                        testTag = "toggle_labels_switch"
                    )
                    HorizontalDivider(color = TacticalBorder)
                    HudToggleRow(
                        label = "Corner Top-Down Mini Radar",
                        subtitle = "Show live head-up compass radar in AR view",
                        checked = prefs.showMiniRadar,
                        onCheckedChange = viewModel::updateShowMiniRadar,
                        testTag = "toggle_radar_switch"
                    )
                    HorizontalDivider(color = TacticalBorder)
                    HudToggleRow(
                        label = "Haptic Point Placement Feedback",
                        subtitle = "Tactile confirmation when pinning signal points",
                        checked = prefs.hapticsEnabled,
                        onCheckedChange = viewModel::updateHapticsEnabled,
                        testTag = "toggle_haptics_switch"
                    )
                }
            }

            // Section 4: Hardware & Permissions Diagnostics
            item {
                SettingsSectionCard(title = stringResource(R.string.settings_diagnostics_section)) {
                    DiagnosticRow(
                        label = "AR Camera Permission",
                        status = if (hasCamera) "GRANTED" else "NOT GRANTED",
                        ok = hasCamera,
                        actionLabel = if (!hasCamera) "Grant" else null,
                        onAction = { cameraLauncher.launch(Manifest.permission.CAMERA) }
                    )
                    HorizontalDivider(color = TacticalBorder)
                    DiagnosticRow(
                        label = "Foreground Location (SSID)",
                        status = if (hasLocation) "GRANTED" else "OPTIONAL",
                        ok = hasLocation,
                        actionLabel = if (!hasLocation) "Enable" else null,
                        onAction = {
                            locationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    )
                    HorizontalDivider(color = TacticalBorder)
                    DiagnosticRow(
                        label = "Spatial Tracking Engine",
                        status = when {
                            poseDiag.isArCoreActive && poseDiag.isArCoreTracking -> "ARCORE 6-DoF LOCKED"
                            poseDiag.isArCoreActive -> "ARCORE INITIALIZING"
                            else -> "IMU FALLBACK"
                        },
                        ok = poseDiag.isArCoreActive && poseDiag.isArCoreTracking
                    )
                    HorizontalDivider(color = TacticalBorder)
                    DiagnosticRow(
                        label = "3D Rotation Vector Sensor",
                        status = if (poseDiag.hasOrientationSensor) "ACTIVE" else "FALLBACK DRAG",
                        ok = poseDiag.hasOrientationSensor
                    )
                    HorizontalDivider(color = TacticalBorder)
                    DiagnosticRow(
                        label = "Motion / Step Displacement",
                        status = when {
                            poseDiag.hasStepSensor && hasActivityRecognition -> "STEP DETECTOR"
                            poseDiag.hasAccelerometer -> "LINEAR ACCEL"
                            else -> "MANUAL STEP"
                        },
                        ok = (poseDiag.hasStepSensor && hasActivityRecognition) || poseDiag.hasAccelerometer,
                        actionLabel = if (poseDiag.hasStepSensor && !hasActivityRecognition &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ) {
                            "Enable Steps"
                        } else {
                            null
                        },
                        onAction = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                            }
                        }
                    )
                }
            }

            item {
                OutlinedButton(
                    onClick = { viewModel.resetToDefaults() },
                    border = BorderStroke(1.dp, TacticalBorderBright),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("reset_defaults_button")
                ) {
                    Text(
                        text = stringResource(R.string.settings_reset_defaults).uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = TacticalInkSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = TacticalSurface,
        border = BorderStroke(1.dp, TacticalBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = TacticalCyan
            )
            content()
        }
    }
}

@Composable
private fun CalibrationSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
    testTag: String
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = TacticalInk
            )
            Text(
                text = valueText,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = TacticalBorder
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun HudToggleRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = TacticalInk
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TacticalInkMuted
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TacticalOnCyan,
                checkedTrackColor = TacticalCyan,
                uncheckedThumbColor = TacticalInkSecondary,
                uncheckedTrackColor = TacticalObsidian,
                uncheckedBorderColor = TacticalBorderBright
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    status: String,
    ok: Boolean,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TacticalInk,
            modifier = Modifier.weight(1f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = if (ok) SignalStrongGreen else SignalModerateYellow
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = TacticalCyan
                    )
                }
            }
        }
    }
}
