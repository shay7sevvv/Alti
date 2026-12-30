package com.alti.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import com.alti.android.camera.WatermarkCameraScreen
import com.alti.android.data.AltitudeMath
import com.alti.android.model.AltitudeUnit
import com.alti.android.ui.AltimeterViewModel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Material 3 应用根框架（v1.2.0）：
 * - 左对齐平衡 TopAppBar：左侧航向，右侧紧凑 m/ft 切换 + 水印相机入口 + 校准/小组件入口
 * - 底部 Material 3 NavigationBar：海拔仪 / 地形图
 * - 水印相机采用全屏沉浸模式，退出即彻底释放摄像头硬件（零后台耗电）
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
    var showWatermarkCamera by rememberSaveable { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    if (showWatermarkCamera) {
        WatermarkCameraScreen(
            uiState = uiState,
            onClose = { showWatermarkCamera = false }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                title = {
                    val heading = uiState.snapshot.headingDegrees
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Explore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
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
                    Row(
                        modifier = Modifier.padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactUnitSwitcher(
                            selectedUnit = uiState.unit,
                            onSelect = { viewModel.setUnit(it) }
                        )

                        FilledTonalIconButton(
                            onClick = { showWatermarkCamera = true },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = "海拔水印拍照",
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        FilledTonalIconButton(
                            onClick = { showCalibrationSheet = true },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "海拔与气压校准",
                                modifier = Modifier.size(18.dp)
                            )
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
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> AltimeterScreen(
                uiState = uiState,
                contentPadding = innerPadding,
                onRequestLocationPermission = onRequestLocationPermission,
                onOpenCalibration = { showCalibrationSheet = true },
                onRefreshTerrain = { viewModel.refreshTerrainElevation(force = true) },
                onToggleCoordinateFormat = { viewModel.toggleCoordinateFormat() }
            )

            else -> TerrainMapScreen(
                uiState = uiState,
                contentPadding = innerPadding,
                onInspectCoordinate = { lat, lon -> viewModel.inspectMapCoordinate(lat, lon) },
                onCalibrateToPin = { pin ->
                    viewModel.calibrateToPin(pin)
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            "已按 ${uiState.unit.formatPrecise(pin.elevationMeters)} 校准基准"
                        )
                    }
                },
                onSelectMapLayer = { layer -> viewModel.setMapLayer(layer) }
            )
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current

    if (showCalibrationSheet) {
        CalibrationBottomSheet(
            uiState = uiState,
            onDismiss = { showCalibrationSheet = false },
            onOpenDirectWidgetPicker = {
                val opened = com.alti.android.widget.OemWidgetAdapter.openColorOsAndroidWidgetPicker(context)
                if (!opened) {
                    val guide = com.alti.android.widget.OemWidgetAdapter.guideFor()
                    scope.launch {
                        snackbarHostState.showSnackbar(guide.manualPath)
                    }
                }
            },
            onOpenWidgetPermissions = {
                com.alti.android.widget.OemWidgetAdapter.openAppPermissionSettings(context)
            },
            onPinWidget = {
                // 先同步最新快照，保证刚添加到桌面的小组件立即显示当前海拔
                if (uiState.snapshot.displayAltitudeMeters != null) {
                    com.alti.android.widget.WidgetSnapshotStore.save(
                        context,
                        com.alti.android.widget.WidgetSnapshotStore.fromAppSnapshot(
                            uiState.snapshot,
                            uiState.unit
                        )
                    )
                }
                val guide = com.alti.android.widget.OemWidgetAdapter.guideFor()
                val beforeCount = com.alti.android.widget.AltiWidgetProvider.currentWidgetCount(context)
                val outcome = com.alti.android.widget.AltiWidgetProvider.requestPinWidget(context)
                scope.launch {
                    when (outcome) {
                        com.alti.android.widget.PinWidgetOutcome.NEEDS_SHORTCUT_PERMISSION -> {
                            val res = snackbarHostState.showSnackbar(
                                message = "请先开启「桌面快捷方式」权限，再一键添加小组件",
                                actionLabel = "去开启",
                                duration = androidx.compose.material3.SnackbarDuration.Long
                            )
                            if (res == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                                com.alti.android.widget.OemWidgetAdapter.openAppPermissionSettings(context)
                            }
                        }

                        com.alti.android.widget.PinWidgetOutcome.REQUESTED -> {
                            kotlinx.coroutines.delay(650L)
                            val afterCount = com.alti.android.widget.AltiWidgetProvider.currentWidgetCount(context)
                            if (afterCount > beforeCount) {
                                snackbarHostState.showSnackbar("已添加到手机桌面，返回主屏幕即可看到")
                            } else if (guide.supportsDirectAndroidWidgetPicker) {
                                // ColorOS（OPPO / 一加 / 真我）：若系统未弹出确认框，提供一键直达原生小组件抽屉
                                val res = snackbarHostState.showSnackbar(
                                    message = "若未弹出添加确认框，可一键直达系统「原生小组件」列表添加",
                                    actionLabel = "打开列表",
                                    duration = androidx.compose.material3.SnackbarDuration.Long
                                )
                                if (res == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                                    com.alti.android.widget.OemWidgetAdapter.openColorOsAndroidWidgetPicker(context)
                                }
                            } else if (guide.permissionButtonLabel != null) {
                                val res = snackbarHostState.showSnackbar(
                                    message = "若未弹出确认框，请先开启「创建桌面快捷方式」权限或从桌面小组件列表添加",
                                    actionLabel = "去开启",
                                    duration = androidx.compose.material3.SnackbarDuration.Long
                                )
                                if (res == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                                    com.alti.android.widget.OemWidgetAdapter.openAppPermissionSettings(context)
                                }
                            } else {
                                snackbarHostState.showSnackbar("已请求添加到桌面，请在系统弹窗中确认")
                            }
                        }

                        com.alti.android.widget.PinWidgetOutcome.UNSUPPORTED -> {
                            if (guide.supportsDirectAndroidWidgetPicker) {
                                val opened = com.alti.android.widget.OemWidgetAdapter.openColorOsAndroidWidgetPicker(context)
                                if (!opened) {
                                    snackbarHostState.showSnackbar(guide.manualPath)
                                }
                            } else {
                                snackbarHostState.showSnackbar(guide.manualPath)
                            }
                        }
                    }
                }
            },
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

@Composable
private fun CompactUnitSwitcher(
    selectedUnit: AltitudeUnit,
    onSelect: (AltitudeUnit) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.height(36.dp)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            AltitudeUnit.entries.forEach { option ->
                val selected = option == selectedUnit
                Surface(
                    onClick = { onSelect(option) },
                    shape = RoundedCornerShape(50),
                    color = if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .height(30.dp)
                        .width(38.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = option.symbol,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        }
    }
}
