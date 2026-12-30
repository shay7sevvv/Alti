package com.alti.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.alti.android.data.AltitudeMath
import com.alti.android.model.CalibrationState
import com.alti.android.ui.AltimeterUiState
import com.alti.android.widget.OemWidgetAdapter
import java.util.Locale

/**
 * Material 3 ModalBottomSheet 校准与快捷面板：
 * 全品牌自适应桌面小组件入口 / 一键地形校准 / 一键 GPS 校准 / 手动输入海拔 / QNH 海平面气压滑块 / 恢复默认融合
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalibrationBottomSheet(
    uiState: AltimeterUiState,
    onDismiss: () -> Unit,
    onPinWidget: () -> Unit,
    onOpenDirectWidgetPicker: () -> Unit,
    onOpenWidgetPermissions: () -> Unit,
    onCalibrateTerrain: () -> Unit,
    onCalibrateGps: () -> Unit,
    onCalibrateManualMeters: (Double) -> Unit,
    onCalibrateQnh: (Double) -> Unit,
    onResetCalibration: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val oemGuide = remember { OemWidgetAdapter.guideFor() }
    val initialAltText = remember(uiState.snapshot.displayAltitudeMeters, uiState.unit) {
        uiState.snapshot.displayAltitudeMeters?.let {
            String.format(Locale.US, "%.1f", uiState.unit.convertFromMeters(it))
        } ?: ""
    }
    var manualInput by remember { mutableStateOf(initialAltText) }
    var qnhSlider by remember {
        mutableFloatStateOf(uiState.effectiveSeaLevelPressureHPa.toFloat().coerceIn(960f, 1050f))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "校准与桌面小组件",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            // 全主流厂商自适应桌面小组件入口（ColorOS / HyperOS / OriginOS / HarmonyOS / One UI / 原生）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "桌面小组件 · 零常驻耗电",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = oemGuide.family.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = oemGuide.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            onPinWidget()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.AddToHomeScreen, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("一键添加到手机桌面")
                    }
                    if (oemGuide.supportsDirectAndroidWidgetPicker) {
                        FilledTonalButton(
                            onClick = {
                                onOpenDirectWidgetPicker()
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Widgets, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("直达系统「原生小组件」列表")
                        }
                    }
                    oemGuide.permissionButtonLabel?.let { permLabel ->
                        OutlinedButton(
                            onClick = {
                                onOpenWidgetPermissions()
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(permLabel)
                        }
                    }
                    Text(
                        text = oemGuide.manualPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 当前基准摘要卡
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = uiState.calibration?.method?.label ?: "自动传感器融合模式",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (uiState.calibration != null) {
                        Text(
                            text = "${uiState.unit.formatPrecise(uiState.calibration.referenceAltitudeMeters)}  ·  " +
                                String.format(Locale.US, "QNH %.1f hPa", uiState.calibration.seaLevelPressureHPa),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        Text(
                            text = "尚未锁定手动基准，气压计会自动锚定到高精度 GPS 或地形高程。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 一键校准按钮组
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "一键校准",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FilledTonalButton(
                    onClick = {
                        onCalibrateTerrain()
                        onDismiss()
                    },
                    enabled = uiState.snapshot.terrainElevationMeters != null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Landscape, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    val label = uiState.snapshot.terrainElevationMeters?.let {
                        "用当前地形高程校准 (${uiState.unit.formatPrecise(it)})"
                    } ?: "正在获取当前地形 DEM 高程..."
                    Text(label)
                }

                val hasValidGps = uiState.snapshot.gpsAltitudeMeters != null &&
                    (uiState.snapshot.gpsVerticalAccuracyMeters ?: -1.0) >= 0.0
                FilledTonalButton(
                    onClick = {
                        onCalibrateGps()
                        onDismiss()
                    },
                    enabled = hasValidGps,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    val label = if (hasValidGps) {
                        "用当前 GPS 读数校准 (${uiState.unit.formatPrecise(uiState.snapshot.gpsAltitudeMeters!!)})"
                    } else {
                        "暂无有效 GPS 垂直高度信号"
                    }
                    Text(label)
                }
            }

            HorizontalDivider()

            // 手动输入已知海拔
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "手动输入已知海拔（如山顶界碑）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = manualInput,
                        onValueChange = { manualInput = it },
                        singleLine = true,
                        label = { Text("海拔 (${uiState.unit.symbol})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )

                    val parsed = manualInput.trim().toDoubleOrNull()
                    Button(
                        onClick = {
                            if (parsed != null) {
                                onCalibrateManualMeters(uiState.unit.toMeters(parsed))
                                onDismiss()
                            }
                        },
                        enabled = parsed != null
                    ) {
                        Text("应用")
                    }
                }
            }

            // QNH 气压校准（仅当设备读取到气压时展示）
            uiState.snapshot.pressureHPa?.let { currentPressure ->
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "海平面参考气压 (QNH)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = String.format(Locale.US, "%.2f hPa", qnhSlider),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Slider(
                        value = qnhSlider,
                        onValueChange = { qnhSlider = it },
                        valueRange = 960f..1050f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val previewAlt = AltitudeMath.barometricAltitudeMeters(
                            pressureHPa = currentPressure,
                            seaLevelPressureHPa = qnhSlider.toDouble()
                        )
                        Text(
                            text = previewAlt?.let { "推算海拔：${uiState.unit.formatPrecise(it)}" } ?: "",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = {
                            qnhSlider = CalibrationState.STANDARD_QNH_HPA.toFloat()
                        }) {
                            Text("标准 1013.25")
                        }
                    }

                    FilledTonalButton(
                        onClick = {
                            onCalibrateQnh(qnhSlider.toDouble())
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("按此 QNH 气压校准")
                    }
                }
            }

            if (uiState.calibration != null) {
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = {
                        onResetCalibration()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("恢复自动传感器融合")
                }
            }
        }
    }
}
