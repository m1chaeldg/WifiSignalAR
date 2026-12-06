package com.kodersoft.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.kodersoft.R
import com.kodersoft.SignalArContainer
import com.kodersoft.ui.history.HistoryViewModel
import com.kodersoft.ui.history.SavedScansScreen
import com.kodersoft.ui.history.ScanDetailScreen
import com.kodersoft.ui.scanner.ArScannerScreen
import com.kodersoft.ui.scanner.ScannerViewModel
import com.kodersoft.ui.settings.SettingsScreen
import com.kodersoft.ui.settings.SettingsViewModel
import com.kodersoft.ui.theme.TacticalCyan
import com.kodersoft.ui.theme.TacticalCyanContainer
import com.kodersoft.ui.theme.TacticalInkMuted
import com.kodersoft.ui.theme.TacticalObsidian
import com.kodersoft.ui.theme.TacticalSurface

const val ROUTE_SCANNER = "scanner"
const val ROUTE_HISTORY = "history"
const val ROUTE_SCAN_DETAIL = "scan_detail/{sessionId}"
const val ROUTE_SETTINGS = "settings"

private data class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelDestinations = listOf(
    TopLevelDestination(
        route = ROUTE_SCANNER,
        labelRes = R.string.nav_scanner,
        selectedIcon = Icons.Filled.Radar,
        unselectedIcon = Icons.Outlined.Radar,
        testTag = "nav_tab_scanner"
    ),
    TopLevelDestination(
        route = ROUTE_HISTORY,
        labelRes = R.string.nav_history,
        selectedIcon = Icons.Filled.History,
        unselectedIcon = Icons.Outlined.History,
        testTag = "nav_tab_history"
    ),
    TopLevelDestination(
        route = ROUTE_SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_tab_settings"
    )
)

@Composable
fun SignalArApp(container: SignalArContainer) {
    val navController = rememberNavController()

    val scannerViewModel: ScannerViewModel = viewModel(
        factory = ScannerViewModel.Factory(
            wifiMonitor = container.wifiTelemetryMonitor,
            poseTracker = container.spatialPoseTracker,
            arCoreBridge = container.arCoreSessionBridge,
            scanRepository = container.scanRepository,
            preferencesRepository = container.preferencesRepository
        )
    )
    val historyViewModel: HistoryViewModel = viewModel(
        factory = HistoryViewModel.Factory(
            scanRepository = container.scanRepository,
            preferencesRepository = container.preferencesRepository
        )
    )
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.Factory(
            preferencesRepository = container.preferencesRepository,
            poseTracker = container.spatialPoseTracker,
            arCoreBridge = container.arCoreSessionBridge
        )
    )

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_SCANNER

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun handleRestoreInAr(sessionId: Long) {
        scannerViewModel.prepareRestoreSession(sessionId)
        navigateTopLevel(ROUTE_SCANNER)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(TacticalObsidian)
    ) {
        val useNavRail = maxWidth >= 600.dp
        val isExpanded = maxWidth >= 840.dp

        if (useNavRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = TacticalSurface,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    TopLevelDestinations.forEach { dest ->
                        val selected = currentRoute == dest.route ||
                            (dest.route == ROUTE_HISTORY && currentRoute.startsWith("scan_detail"))
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(dest.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = stringResource(dest.labelRes)
                                )
                            },
                            label = {
                                Text(
                                    text = stringResource(dest.labelRes),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = TacticalCyan,
                                selectedTextColor = TacticalCyan,
                                indicatorColor = TacticalCyanContainer,
                                unselectedIconColor = TacticalInkMuted,
                                unselectedTextColor = TacticalInkMuted
                            ),
                            modifier = Modifier.testTag(dest.testTag)
                        )
                    }
                }

                SignalArNavHost(
                    navController = navController,
                    scannerViewModel = scannerViewModel,
                    historyViewModel = historyViewModel,
                    settingsViewModel = settingsViewModel,
                    isExpandedScreen = isExpanded,
                    contentPadding = PaddingValues(0.dp),
                    onNavigateToScanner = { navigateTopLevel(ROUTE_SCANNER) },
                    onRestoreInAr = ::handleRestoreInAr,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Scaffold(
                containerColor = TacticalObsidian,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    NavigationBar(
                        containerColor = TacticalSurface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route ||
                                (dest.route == ROUTE_HISTORY && currentRoute.startsWith("scan_detail"))
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = TacticalCyan,
                                    selectedTextColor = TacticalCyan,
                                    indicatorColor = TacticalCyanContainer,
                                    unselectedIconColor = TacticalInkMuted,
                                    unselectedTextColor = TacticalInkMuted
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            ) { innerPadding ->
                SignalArNavHost(
                    navController = navController,
                    scannerViewModel = scannerViewModel,
                    historyViewModel = historyViewModel,
                    settingsViewModel = settingsViewModel,
                    isExpandedScreen = false,
                    contentPadding = innerPadding,
                    onNavigateToScanner = { navigateTopLevel(ROUTE_SCANNER) },
                    onRestoreInAr = ::handleRestoreInAr,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun SignalArNavHost(
    navController: NavHostController,
    scannerViewModel: ScannerViewModel,
    historyViewModel: HistoryViewModel,
    settingsViewModel: SettingsViewModel,
    isExpandedScreen: Boolean,
    contentPadding: PaddingValues,
    onNavigateToScanner: () -> Unit,
    onRestoreInAr: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = ROUTE_SCANNER,
        modifier = modifier
    ) {
        composable(ROUTE_SCANNER) {
            ArScannerScreen(
                viewModel = scannerViewModel,
                contentPadding = contentPadding
            )
        }

        composable(ROUTE_HISTORY) {
            SavedScansScreen(
                viewModel = historyViewModel,
                isExpandedScreen = isExpandedScreen,
                contentPadding = contentPadding,
                onOpenScanDetail = { sessionId ->
                    navController.navigate("scan_detail/$sessionId")
                },
                onRestoreInAr = onRestoreInAr,
                onNavigateToScanner = onNavigateToScanner
            )
        }

        composable(
            route = ROUTE_SCAN_DETAIL,
            arguments = listOf(navArgument("sessionId") { type = NavType.LongType })
        ) { backStackEntry ->
            val sessionId = backStackEntry.arguments?.getLong("sessionId") ?: return@composable
            ScanDetailScreen(
                sessionId = sessionId,
                viewModel = historyViewModel,
                contentPadding = contentPadding,
                onBack = { navController.popBackStack() },
                onRestoreInAr = onRestoreInAr
            )
        }

        composable(ROUTE_SETTINGS) {
            SettingsScreen(
                viewModel = settingsViewModel,
                contentPadding = contentPadding
            )
        }
    }
}
