package com.alti.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.alti.android.model.AccuracyTier
import com.alti.android.ui.AltimeterUiState
import com.alti.android.ui.components.AltitudeScaleRuler
import com.alti.android.ui.components.MetricCard
import com.alti.android.ui.theme.SignalAmber
import com.alti.android.ui.theme.SignalGreen
import com.alti.android.ui.theme.SignalRed
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AltimeterScreen(
    uiState: AltimeterUiState,
    contentPadding: PaddingValues,
    onRequestLocationPermission: () -> Unit,
    onOpenCalibration: () -> Unit,
    onRefreshTerrain: () -> Unit,
    onToggleCoordinateFormat: () -> Unit,
    onOpenMapTab: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val snapshot = uiState.snapshot

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!uiState.hasLocationPermission) {
            LocationPermissionCard(onRequestPermission = onRequestLocationPermission)
        }

        // Material 3 Hero 海拔主仪表容器（surfaceContainer + 28dp 大圆角）
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 数据源 & 精度状态胶囊行
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val dotColor = when (snapshot.accuracyTier) {
                        AccuracyTier.HIGH -> SignalGreen
                        AccuracyTier.MEDIUM -> SignalAmber
                        AccuracyTier.LOW -> SignalRed
                        AccuracyTier.UNKNOWN -> MaterialTheme.colorScheme.outline
                    }

                    AssistChip(
                        onClick = onOpenCalibration,
                        label = {
                            val accText = snapshot.verticalAccuracyMeters
                                ?.takeIf { it >= 0.0 }
                                ?.let { "  ${uiState.unit.formatAccuracy(it)}" }
                                ?: ""
                            Text("${snapshot.source.title}$accText")
                        },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                    )

                    uiState.calibration?.let { cal ->
                        AssistChip(
                            onClick = onOpenCalibration,
                            label = { Text(cal.method.label) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = SignalGreen
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 超大等宽主海拔读数
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val displayAlt = snapshot.displayAltitudeMeters
                    Text(
                        text = displayAlt?.let { uiState.unit.formatInteger(it) } ?: "— —",
                        style = MaterialTheme.typography.displayLarge,
                        color = if (displayAlt != null) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    if (displayAlt != null) {
                        Text(
                            text = uiState.unit.symbol,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 动态精密标尺
                AltitudeScaleRuler(
                    altitudeMeters = snapshot.displayAltitudeMeters,
                    unit = uiState.unit
                )

                // 次级指标微胶囊：相对高度变化 & 离地高度 (AGL)
                val relDelta = snapshot.barometricRelativeDeltaMeters
                val agl = snapshot.heightAboveGroundMeters?.takeIf { abs(it) >= 2.5 }
                if (relDelta != null || agl != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        if (relDelta != null) {
                            AssistChip(
                                onClick = {},
                                label = {
                                    Text("相对 ${uiState.unit.formatPrecise(relDelta, showSign = true)}")
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Height,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                        if (agl != null) {
                            AssistChip(
                                onClick = {},
                                label = {
                                    Text("离地 ${uiState.unit.formatPrecise(agl, showSign = true)}")
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Apartment,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    labelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    leadingIconContentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                ),
                                border = null
                            )
                        }
                    }
                }
            }
        }

        // 2×2 Material 3 Tonal 遥测网格
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val gpsVal = snapshot.gpsAltitudeMeters
                ?.takeIf { (snapshot.gpsVerticalAccuracyMeters ?: -1.0) >= 0.0 }
                ?.let { uiState.unit.formatPrecise(it) }
                ?: "--"
            val gpsSub = snapshot.gpsVerticalAccuracyMeters
                ?.takeIf { it >= 0.0 }
                ?.let { "垂直精度 ${uiState.unit.formatAccuracy(it)}" }
                ?: "室内或搜星中"

            MetricCard(
                title = "GPS 海拔",
                value = gpsVal,
                subtitle = gpsSub,
                icon = Icons.Rounded.MyLocation,
                iconTint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f)
            )

            val terrainVal = snapshot.terrainElevationMeters
                ?.let { uiState.unit.formatPrecise(it) }
                ?: if (uiState.isFetchingTerrain) "查询中" else "--"
            val terrainSub = snapshot.terrainProviderName
                ?: uiState.terrainError
                ?: "等待定位坐标"

            MetricCard(
                title = "地形高程",
                value = terrainVal,
                subtitle = terrainSub,
                icon = Icons.Rounded.Landscape,
                iconTint = SignalGreen,
                modifier = Modifier.weight(1f),
                trailing = {
                    if (uiState.isFetchingTerrain) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        FilledTonalIconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRefreshTerrain()
                            },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "刷新地形高程",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val pressureVal = snapshot.pressureHPa
                ?.let { String.format(Locale.US, "%.1f hPa", it) }
                ?: if (snapshot.hasBarometerHardware) "读取中" else "无传感器"

            MetricCard(
                title = "大气压强",
                value = pressureVal,
                subtitle = String.format(Locale.US, "QNH %.1f hPa", uiState.effectiveSeaLevelPressureHPa),
                icon = Icons.Rounded.Speed,
                iconTint = SignalAmber,
                modifier = Modifier.weight(1f)
            )

            val baroStatusVal = if (snapshot.hasBarometerHardware) "已启用" else "不可用"
            val baroStatusSub = if (snapshot.hasBarometerHardware) {
                "气压相对追踪在线"
            } else {
                "使用 GPS 与地形高程"
            }

            MetricCard(
                title = "气压计状态",
                value = baroStatusVal,
                subtitle = baroStatusSub,
                icon = Icons.Rounded.Sensors,
                iconTint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
        }

        // 当前坐标卡（点击切换 度分秒 / 十进制）
        Card(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleCoordinateFormat()
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "当前坐标",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    val coordText = if (snapshot.latitude != null && snapshot.longitude != null) {
                        uiState.coordinateFormat.format(snapshot.latitude, snapshot.longitude)
                    } else {
                        "正在获取卫星坐标..."
                    }
                    Text(
                        text = coordText,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = uiState.coordinateFormat.shortLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 快速跳转地图高程探索卡片
        Card(
            onClick = onOpenMapTab,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "地图地形选点查高程",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "拖动十字准星查询全球任意点 DEM 高程并一键校准气压计",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f)
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Landscape,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }

        // 给 ExtendedFAB 留出底部安全滚距
        Spacer(modifier = Modifier.height(76.dp))
    }
}

@Composable
private fun LocationPermissionCard(onRequestPermission: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.LocationOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "需要定位权限",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = "授予定位后即可读取 GPS 海拔并自动校准地形高程",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                )
            }
            Button(onClick = onRequestPermission) {
                Text("授权")
            }
        }
    }
}
