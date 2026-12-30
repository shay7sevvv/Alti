package com.alti.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alti.android.data.AltitudeMath
import com.alti.android.model.AltitudeUnit
import com.alti.android.ui.AltimeterViewModel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Material 3 应用根框架：
 * - Edge-to-Edge Scaffold + CenterAlignedTopAppBar + SingleChoiceSegmentedButtonRow (m/ft)
 * - Material 3 NavigationBar（海拔仪 / 地形图）
 * - ExtendedFloatingActionButton（快捷校准入口）+ ModalBottomSheet
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AltiAppRoot(
    viewModel: AltimeterViewModel,
    onRequestLocationPermission: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showCalibrationSheet by rememberSaveable { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                title = {
                    val heading = uiState.snapshot.headingDegrees
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Explore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (heading != null) {
                                "${heading.roundToInt()}° ${AltitudeMath.cardinalDirection(heading)}"
                            } else {
                                "海拔仪"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                },
                actions = {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        AltitudeUnit.entries.forEachIndexed { index, option ->
                            SegmentedButton(
                                selected = uiState.unit == option,
                                onClick = { viewModel.setUnit(option) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = AltitudeUnit.entries.size
                                ),
                                icon = {}
                            ) {
                                Text(option.symbol, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Terrain, contentDescription = null) },
                    label = { Text("海拔仪") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.Map, contentDescription = null) },
                    label = { Text("地形图") }
                )
            }
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                ExtendedFloatingActionButton(
                    onClick = { showCalibrationSheet = true },
                    icon = { Icon(Icons.Rounded.GpsFixed, contentDescription = null) },
                    text = { Text("校准") }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> AltimeterScreen(
                uiState = uiState,
                contentPadding = innerPadding,
                onRequestLocationPermission = onRequestLocationPermission,
                onOpenCalibration = { showCalibrationSheet = true },
                onRefreshTerrain = { viewModel.refreshTerrainElevation(force = true) },
                onToggleCoordinateFormat = { viewModel.toggleCoordinateFormat() },
                onOpenMapTab = { selectedTab = 1 }
            )

            else -> TerrainMapScreen(
                uiState = uiState,
                contentPadding = innerPadding,
                onInspectCoordinate = { lat, lon -> viewModel.inspectMapCoordinate(lat, lon) },
                onCalibrateToPin = { pin ->
                    viewModel.calibrateToPin(pin)
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            "已按 ${uiState.unit.formatPrecise(pin.elevationMeters)} 校准气压计"
                        )
                    }
                },
                onToggleMapTheme = { viewModel.toggleMapTileTheme() }
            )
        }
    }

    if (showCalibrationSheet) {
        CalibrationBottomSheet(
            uiState = uiState,
            onDismiss = { showCalibrationSheet = false },
            onCalibrateTerrain = {
                if (viewModel.calibrateToTerrain()) {
                    scope.launch { snackbarHostState.showSnackbar("已用当前地形高程校准") }
                }
            },
            onCalibrateGps = {
                if (viewModel.calibrateToGps()) {
                    scope.launch { snackbarHostState.showSnackbar("已用当前 GPS 海拔校准") }
                }
            },
            onCalibrateManualMeters = { meters ->
                viewModel.calibrateManually(meters)
                scope.launch { snackbarHostState.showSnackbar("已应用手动海拔校准") }
            },
            onCalibrateQnh = { qnh ->
                if (viewModel.calibrateWithQnh(qnh)) {
                    scope.launch { snackbarHostState.showSnackbar("已按 QNH 参考气压校准") }
                }
            },
            onResetCalibration = {
                viewModel.resetCalibration()
                scope.launch { snackbarHostState.showSnackbar("已恢复自动传感器融合") }
            }
        )
    }
}
