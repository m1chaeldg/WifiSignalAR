package com.kodersoft.ui.history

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kodersoft.R
import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.frequencyToBandLabel
import com.kodersoft.ui.theme.JetBrainsMonoFontFamily
import com.kodersoft.ui.theme.SignalStrongGreen
import com.kodersoft.ui.theme.SignalWeakRed
import com.kodersoft.ui.theme.TacticalBorder
import com.kodersoft.ui.theme.TacticalCyan
import com.kodersoft.ui.theme.TacticalInk
import com.kodersoft.ui.theme.TacticalInkMuted
import com.kodersoft.ui.theme.TacticalInkSecondary
import com.kodersoft.ui.theme.TacticalObsidian
import com.kodersoft.ui.theme.TacticalOnCyan
import com.kodersoft.ui.theme.TacticalSurface
import com.kodersoft.ui.theme.TacticalSurfaceElevated
import com.kodersoft.ui.theme.toColor
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ScanDetailScreen(
    sessionId: Long,
    viewModel: HistoryViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRestoreInAr: (Long) -> Unit
) {
    LaunchedEffect(sessionId) {
        viewModel.selectSession(sessionId)
    }

    val detail by viewModel.selectedSessionDetail.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TacticalObsidian)
            .padding(bottom = contentPadding.calculateBottomPadding()),
        contentAlignment = Alignment.TopCenter
    ) {
        val current = detail
        if (current != null) {
            ScanDetailContent(
                detail = current,
                showBackButton = true,
                onBack = onBack,
                onRestoreInAr = { onRestoreInAr(current.session.id) },
                onDelete = {
                    viewModel.deleteSession(current.session.id)
                    onBack()
                }
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Loading scan telemetry…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TacticalInkMuted
                )
            }
        }
    }
}

@Composable
fun ScanDetailContent(
    detail: ScanDetailUiState,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onRestoreInAr: () -> Unit,
    onDelete: () -> Unit
) {
    var selectedPoint by remember(detail.session.id) { mutableStateOf<ArSignalPoint?>(null) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (showBackButton) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("detail_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to saved scans",
                                tint = TacticalInk
                            )
                        }
                    }
                    Column {
                        Text(
                            text = detail.session.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = TacticalInk
                        )
                        Text(
                            text = "${detail.session.ssid} · ${detail.session.primaryBand} · ${detail.session.pointCount} nodes",
                            style = MaterialTheme.typography.labelSmall,
                            color = TacticalInkSecondary
                        )
                    }
                }
                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.testTag("detail_delete_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.detail_delete_scan),
                        tint = SignalWeakRed
                    )
                }
            }
        }

        // Restore in AR Primary CTA (triggers Persistent Origin Anchor Relocalization)
        item {
            Button(
                onClick = onRestoreInAr,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TacticalCyan,
                    contentColor = TacticalOnCyan
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("restore_in_ar_button")
            ) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.detail_restore_ar).uppercase(),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        // Spatial Origin Anchor Metadata Card
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TacticalSurface,
                border = BorderStroke(1.dp, TacticalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = TacticalCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "ORIGIN ANCHOR · HEADING ${detail.session.originAzimuthDeg.roundToInt()}°",
                            style = MaterialTheme.typography.labelSmall,
                            color = TacticalCyan
                        )
                        Text(
                            text = detail.session.originLandmarkNote.ifBlank {
                                "No landmark note saved (re-align via heading on restore)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TacticalInkSecondary
                        )
                    }
                }
            }
        }

        // 2D Top-Down Interpolated Signal Map
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.detail_heatmap_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = TacticalInk
                )
                TopDownHeatmapCanvas(
                    points = detail.points,
                    heatmapMesh = detail.heatmapMesh,
                    selectedPointId = selectedPoint?.id,
                    onSelectPoint = { selectedPoint = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                )

                val inspected = selectedPoint
                if (inspected != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = TacticalSurfaceElevated,
                        border = BorderStroke(1.dp, inspected.quality.toColor().copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = inspected.ssid.ifBlank { "Unknown Wi-Fi" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TacticalCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${inspected.rssiDbm} dBm (${inspected.quality.name})",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = inspected.quality.toColor()
                                )
                                Text(
                                    text = "${frequencyToBandLabel(inspected.frequencyMhz)} · ${inspected.linkSpeedMbps} Mbps · ${inspected.placementMode.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TacticalInkSecondary
                                )
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Δ(%.1fm, %.1fm)",
                                    inspected.worldX,
                                    inspected.worldZ
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = TacticalCyan
                            )
                        }
                    }
                }
            }
        }

        // Min / Avg / Max dBm Summary Cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryMetricTile(
                    label = "AVG",
                    value = "${detail.session.avgRssiDbm} dBm",
                    accentColor = TacticalCyan,
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricTile(
                    label = "PEAK",
                    value = "${detail.session.maxRssiDbm} dBm",
                    accentColor = SignalStrongGreen,
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricTile(
                    label = "LOW",
                    value = "${detail.session.minRssiDbm} dBm",
                    accentColor = SignalWeakRed,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Signal Coverage Distribution Bar
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TacticalSurface,
                border = BorderStroke(1.dp, TacticalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                SignalDistributionBar(
                    strongCount = detail.session.strongCount,
                    moderateCount = detail.session.moderateCount,
                    weakCount = detail.session.weakCount,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        // Point-by-Point Telemetry Log
        item {
            Text(
                text = "${stringResource(R.string.detail_points_title)} (${detail.points.size})",
                style = MaterialTheme.typography.titleMedium,
                color = TacticalInk
            )
        }

        itemsIndexed(detail.points, key = { _, pt -> pt.id }) { index, pt ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = TacticalSurface,
                border = BorderStroke(1.dp, TacticalBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(pt.quality.toColor())
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "NODE #${index + 1} · ${pt.ssid.ifBlank { "Unknown Wi-Fi" }} · ${pt.placementMode.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TacticalInkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Pos (%.1fm, %.1fm, %.1fm) · %d Mbps",
                                    pt.worldX,
                                    pt.worldY,
                                    pt.worldZ,
                                    pt.linkSpeedMbps
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = TacticalInkMuted
                            )
                        }
                    }

                    Text(
                        text = "${pt.rssiDbm} dBm",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = pt.quality.toColor()
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = TacticalSurfaceElevated,
            title = { Text("Delete \"${detail.session.name}\"?") },
            text = {
                Text(
                    text = "This permanently deletes the scan and its ${detail.points.size} local spatial points from this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TacticalInkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignalWeakRed),
                    modifier = Modifier.testTag("confirm_delete_scan_button")
                ) {
                    Text(stringResource(R.string.detail_delete_scan))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.save_dialog_cancel))
                }
            }
        )
    }
}

@Composable
private fun TelemetryMetricTile(
    label: String,
    value: String,
    accentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = TacticalSurface,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TacticalInkMuted
            )
            Text(
                text = value,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = accentColor
            )
        }
    }
}
