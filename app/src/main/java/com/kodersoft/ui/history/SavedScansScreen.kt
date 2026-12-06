package com.kodersoft.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kodersoft.R
import com.kodersoft.data.local.ScanSessionEntity
import com.kodersoft.domain.model.classifySignalQuality
import com.kodersoft.ui.theme.JetBrainsMonoFontFamily
import com.kodersoft.ui.theme.SignalModerateYellow
import com.kodersoft.ui.theme.SignalStrongGreen
import com.kodersoft.ui.theme.SignalWeakRed
import com.kodersoft.ui.theme.TacticalBorder
import com.kodersoft.ui.theme.TacticalBorderBright
import com.kodersoft.ui.theme.TacticalCyan
import com.kodersoft.ui.theme.TacticalCyanContainer
import com.kodersoft.ui.theme.TacticalInk
import com.kodersoft.ui.theme.TacticalInkMuted
import com.kodersoft.ui.theme.TacticalInkSecondary
import com.kodersoft.ui.theme.TacticalObsidian
import com.kodersoft.ui.theme.TacticalOnCyan
import com.kodersoft.ui.theme.TacticalSurface
import com.kodersoft.ui.theme.TacticalSurfaceElevated
import com.kodersoft.ui.theme.toColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SavedScansScreen(
    viewModel: HistoryViewModel,
    isExpandedScreen: Boolean,
    contentPadding: PaddingValues,
    onOpenScanDetail: (Long) -> Unit,
    onRestoreInAr: (Long) -> Unit,
    onNavigateToScanner: () -> Unit
) {
    val sessions by viewModel.filteredSessions.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedSessionId by viewModel.selectedSessionId.collectAsStateWithLifecycle()
    val selectedDetail by viewModel.selectedSessionDetail.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    if (isExpandedScreen) {
        // Canonical List-Detail layout on expanded tablets / foldables
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(TacticalObsidian)
                .padding(contentPadding)
        ) {
            SavedScansListPane(
                sessions = sessions,
                searchQuery = searchQuery,
                selectedSessionId = selectedSessionId,
                strongThresholdDbm = prefs.strongThresholdDbm,
                moderateThresholdDbm = prefs.moderateThresholdDbm,
                onSearchChange = viewModel::updateSearchQuery,
                onSelectSession = { id -> viewModel.selectSession(id) },
                onNavigateToScanner = onNavigateToScanner,
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight()
            )
            Box(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight()
                    .background(TacticalSurface)
            ) {
                val detail = selectedDetail
                if (detail != null) {
                    ScanDetailContent(
                        detail = detail,
                        showBackButton = false,
                        onBack = {},
                        onRestoreInAr = { onRestoreInAr(detail.session.id) },
                        onDelete = { viewModel.deleteSession(detail.session.id) }
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Select a saved scan to inspect its 2D heatmap",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TacticalInkMuted
                        )
                    }
                }
            }
        }
    } else {
        SavedScansListPane(
            sessions = sessions,
            searchQuery = searchQuery,
            selectedSessionId = null,
            strongThresholdDbm = prefs.strongThresholdDbm,
            moderateThresholdDbm = prefs.moderateThresholdDbm,
            onSearchChange = viewModel::updateSearchQuery,
            onSelectSession = { id ->
                viewModel.selectSession(id)
                onOpenScanDetail(id)
            },
            onNavigateToScanner = onNavigateToScanner,
            modifier = Modifier
                .fillMaxSize()
                .background(TacticalObsidian)
                .padding(bottom = contentPadding.calculateBottomPadding())
        )
    }
}

@Composable
private fun SavedScansListPane(
    sessions: List<ScanSessionEntity>,
    searchQuery: String,
    selectedSessionId: Long?,
    strongThresholdDbm: Int,
    moderateThresholdDbm: Int,
    onSearchChange: (String) -> Unit,
    onSelectSession: (Long) -> Unit,
    onNavigateToScanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.history_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = TacticalInk
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = TacticalSurfaceElevated,
                    border = BorderStroke(1.dp, TacticalBorder)
                ) {
                    Text(
                        text = "${sessions.size} LOCAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = TacticalCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.history_search_placeholder),
                        color = TacticalInkMuted
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search saved scans",
                        tint = TacticalCyan
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TacticalCyan,
                    unfocusedBorderColor = TacticalBorder,
                    focusedContainerColor = TacticalSurface,
                    unfocusedContainerColor = TacticalSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("history_search_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (sessions.isEmpty() && searchQuery.isBlank()) {
                EmptyScansState(
                    onStartScan = onNavigateToScanner,
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (sessions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No saved scans match \"$searchQuery\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TacticalInkMuted
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(sessions, key = { it.id }) { session ->
                        SavedScanCard(
                            session = session,
                            isSelected = session.id == selectedSessionId,
                            strongThresholdDbm = strongThresholdDbm,
                            moderateThresholdDbm = moderateThresholdDbm,
                            onClick = { onSelectSession(session.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedScanCard(
    session: ScanSessionEntity,
    isSelected: Boolean,
    strongThresholdDbm: Int,
    moderateThresholdDbm: Int,
    onClick: () -> Unit
) {
    val dateFormatter = remember { SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()) }
    val avgQuality = classifySignalQuality(
        isConnected = true,
        rssiDbm = session.avgRssiDbm,
        strongThresholdDbm = strongThresholdDbm,
        moderateThresholdDbm = moderateThresholdDbm
    )
    val avgColor = avgQuality.toColor()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) TacticalSurfaceElevated else TacticalSurface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) TacticalCyan else TacticalBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("saved_scan_card_${session.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = session.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = TacticalInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Wifi,
                            contentDescription = null,
                            tint = TacticalCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${session.ssid} · ${session.primaryBand}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TacticalInkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${session.avgRssiDbm} dBm",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = avgColor
                    )
                    Text(
                        text = "${session.pointCount} pts · ${dateFormatter.format(Date(session.createdAtEpochMs))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TacticalInkMuted
                    )
                }
            }

            if (session.originLandmarkNote.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = TacticalInkMuted,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Origin: ${session.originLandmarkNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TacticalInkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Coverage distribution bar (Strong / Moderate / Weak)
            SignalDistributionBar(
                strongCount = session.strongCount,
                moderateCount = session.moderateCount,
                weakCount = session.weakCount
            )
        }
    }
}

@Composable
fun SignalDistributionBar(
    strongCount: Int,
    moderateCount: Int,
    weakCount: Int,
    modifier: Modifier = Modifier
) {
    val total = (strongCount + moderateCount + weakCount).coerceAtLeast(1)
    val strongFrac = strongCount.toFloat() / total
    val modFrac = moderateCount.toFloat() / total
    val weakFrac = weakCount.toFloat() / total

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(TacticalObsidian)
        ) {
            if (strongFrac > 0f) {
                Box(
                    modifier = Modifier
                        .weight(strongFrac)
                        .fillMaxHeight()
                        .background(SignalStrongGreen)
                )
            }
            if (modFrac > 0f) {
                Box(
                    modifier = Modifier
                        .weight(modFrac)
                        .fillMaxHeight()
                        .background(SignalModerateYellow)
                )
            }
            if (weakFrac > 0f) {
                Box(
                    modifier = Modifier
                        .weight(weakFrac)
                        .fillMaxHeight()
                        .background(SignalWeakRed)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LegendCountDot(SignalStrongGreen, "Strong $strongCount")
            LegendCountDot(SignalModerateYellow, "Moderate $moderateCount")
            LegendCountDot(SignalWeakRed, "Weak $weakCount")
        }
    }
}

@Composable
private fun LegendCountDot(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TacticalInkSecondary
        )
    }
}

@Composable
private fun EmptyScansState(
    onStartScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = TacticalSurface,
        border = BorderStroke(1.dp, TacticalBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_scans_1796571013073),
                contentDescription = "3D Wi-Fi heatmap visualization preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
            )
            Text(
                text = stringResource(R.string.history_empty_title),
                style = MaterialTheme.typography.titleLarge,
                color = TacticalInk
            )
            Text(
                text = stringResource(R.string.history_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = TacticalInkSecondary
            )
            Button(
                onClick = onStartScan,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TacticalCyan,
                    contentColor = TacticalOnCyan
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("empty_start_scan_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.history_start_scan_cta).uppercase(),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
