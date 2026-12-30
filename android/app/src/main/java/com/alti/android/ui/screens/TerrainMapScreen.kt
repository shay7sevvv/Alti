package com.alti.android.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.alti.android.model.PinElevationQuery
import com.alti.android.ui.AltimeterUiState
import com.alti.android.ui.TerrainMapLayer
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

/**
 * 专业地形等高线图 OpenTopoMap（WGS84，免 Key，含等高线 + 山体阴影 + 山峰海拔 + 中文标注，有效缩放 0..17）。
 */
private val OpenTopoMapTiles = XYTileSource(
    "OpenTopoMap",
    0,
    17,
    256,
    ".png",
    arrayOf(
        "https://a.tile.opentopomap.org/",
        "https://b.tile.opentopomap.org/",
        "https://c.tile.opentopomap.org/"
    ),
    "© OpenStreetMap contributors, SRTM | Map style: © OpenTopoMap (CC-BY-SA)"
)

/**
 * ArcGIS REST 瓦片源（注意坐标顺序为 {z}/{y}/{x}）。
 */
private class EsriRestTileSource(
    name: String,
    maxZoom: Int,
    baseUrl: String
) : OnlineTileSourceBase(
    name,
    0,
    maxZoom,
    256,
    "",
    arrayOf(baseUrl),
    "© Esri, Maxar, Earthstar Geographics"
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val zoom = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "$baseUrl$zoom/$y/$x"
    }
}

private val EsriWorldImageryTiles = EsriRestTileSource(
    name = "EsriWorldImagery",
    maxZoom = 17,
    baseUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/"
)

private val EsriDarkGrayTiles = EsriRestTileSource(
    name = "EsriDarkGrayCanvas",
    maxZoom = 16,
    baseUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/"
)

private fun TerrainMapLayer.toTileSource(): ITileSource = when (this) {
    TerrainMapLayer.TOPO -> OpenTopoMapTiles
    TerrainMapLayer.SATELLITE -> EsriWorldImageryTiles
    TerrainMapLayer.DARK -> EsriDarkGrayTiles
}

private fun TerrainMapLayer.maxZoom(): Double = when (this) {
    TerrainMapLayer.TOPO -> 17.0
    TerrainMapLayer.SATELLITE -> 17.0
    TerrainMapLayer.DARK -> 16.0
}

private fun createUserLocationDotDrawable(context: Context): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val sizePx = (28f * density).toInt().coerceAtLeast(32)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    val cx = sizePx / 2f
    val cy = sizePx / 2f

    // 柔和蓝色外光晕
    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x3D4C8DF6
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, sizePx * 0.46f, haloPaint)

    // 白色描边环
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, sizePx * 0.27f, ringPaint)

    // 核心钴蓝定位圆点
    val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3B82F6.toInt()
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, sizePx * 0.20f, corePaint)

    return BitmapDrawable(context.resources, bitmap)
}

/**
 * Material 3 交互式地形高程探索屏：
 * - 默认加载真正的 OpenTopoMap 等高线+山体阴影地形图，支持一键切换「地形 / 卫星 / 暗色」
 * - 高对比双环十字准星 + 蓝点定位标 + 底部悬浮 DEM 高程 HUD
 */
@Composable
fun TerrainMapScreen(
    uiState: AltimeterUiState,
    contentPadding: PaddingValues,
    onInspectCoordinate: (Double, Double) -> Unit,
    onCalibrateToPin: (PinElevationQuery) -> Unit,
    onSelectMapLayer: (TerrainMapLayer) -> Unit
) {
    val context = LocalContext.current
    val snapshot = uiState.snapshot

    val defaultLat = snapshot.latitude ?: 39.9912
    val defaultLon = snapshot.longitude ?: 116.1886

    var centerLat by remember { mutableStateOf(defaultLat) }
    var centerLon by remember { mutableStateOf(defaultLon) }
    var hasAutoCentered by remember { mutableStateOf(false) }
    var calibratedFeedback by remember { mutableStateOf(false) }
    val userDotDrawable = remember { createUserLocationDotDrawable(context) }

    val mapView = remember {
        Configuration.getInstance().userAgentValue = "AltiAndroid/1.1.2 (+https://github.com/shay7sevvv/Alti)"
        MapView(context).apply {
            setTileSource(uiState.mapLayer.toTileSource())
            isTilesScaledToDpi = true
            minZoomLevel = 3.0
            maxZoomLevel = uiState.mapLayer.maxZoom()
            setMultiTouchControls(true)
            controller.setZoom(13.5)
            controller.setCenter(GeoPoint(defaultLat, defaultLon))
        }
    }

    // 切换专业地形图层（等高线地形 / 卫星实景 / 极简暗色）
    LaunchedEffect(uiState.mapLayer) {
        mapView.overlayManager.tilesOverlay.setColorFilter(null)
        mapView.maxZoomLevel = uiState.mapLayer.maxZoom()
        if (mapView.zoomLevelDouble > uiState.mapLayer.maxZoom()) {
            mapView.controller.setZoom(uiState.mapLayer.maxZoom())
        }
        mapView.setTileSource(uiState.mapLayer.toTileSource())
        mapView.invalidate()
    }

    // 拖动查询新点时重置按钮成功状态
    LaunchedEffect(uiState.inspectedPin) {
        calibratedFeedback = false
    }

    // 更新清爽蓝点定位标
    LaunchedEffect(snapshot.latitude, snapshot.longitude) {
        val lat = snapshot.latitude
        val lon = snapshot.longitude
        if (lat != null && lon != null) {
            mapView.overlays.removeAll { it is Marker }
            val userMarker = Marker(mapView).apply {
                position = GeoPoint(lat, lon)
                icon = userDotDrawable
                infoWindow = null
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            }
            mapView.overlays.add(userMarker)
            if (!hasAutoCentered) {
                hasAutoCentered = true
                centerLat = lat
                centerLon = lon
                mapView.controller.setCenter(GeoPoint(lat, lon))
                onInspectCoordinate(lat, lon)
            }
            mapView.invalidate()
        }
    }

    DisposableEffect(mapView) {
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                val c = mapView.mapCenter
                centerLat = c.latitude
                centerLon = c.longitude
                onInspectCoordinate(c.latitude, c.longitude)
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean = false
        }
        mapView.addMapListener(listener)
        mapView.onResume()
        onInspectCoordinate(centerLat, centerLon)

        onDispose {
            mapView.removeMapListener(listener)
            mapView.onPause()
        }
    }

    val crosshairColor = Color(0xFFFF453A)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
    ) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize()
        )

        // 屏幕中央高对比双描边十字准星（在亮色地形图、卫星图与暗色底图上均清晰可见）
        Canvas(
            modifier = Modifier
                .size(36.dp)
                .align(Alignment.Center)
        ) {
            val r = 13.dp.toPx()
            val outerStroke = 4.dp.toPx()
            val innerStroke = 2.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)
            val outlineColor = Color.White.copy(alpha = 0.85f)

            drawCircle(color = outlineColor, radius = r, center = center, style = Stroke(width = outerStroke))
            drawLine(
                color = outlineColor,
                start = Offset(center.x - 8.dp.toPx(), center.y),
                end = Offset(center.x + 8.dp.toPx(), center.y),
                strokeWidth = outerStroke
            )
            drawLine(
                color = outlineColor,
                start = Offset(center.x, center.y - 8.dp.toPx()),
                end = Offset(center.x, center.y + 8.dp.toPx()),
                strokeWidth = outerStroke
            )

            drawCircle(color = crosshairColor, radius = r, center = center, style = Stroke(width = innerStroke))
            drawLine(
                color = crosshairColor,
                start = Offset(center.x - 8.dp.toPx(), center.y),
                end = Offset(center.x + 8.dp.toPx(), center.y),
                strokeWidth = innerStroke
            )
            drawLine(
                color = crosshairColor,
                start = Offset(center.x, center.y - 8.dp.toPx()),
                end = Offset(center.x, center.y + 8.dp.toPx()),
                strokeWidth = innerStroke
            )
        }

        // 左上角 Material 3 三段式图层切换胶囊（等高线地形 / 卫星 / 暗色）
        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp),
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
            tonalElevation = 4.dp,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TerrainMapLayer.entries.forEach { layer ->
                    val selected = layer == uiState.mapLayer
                    Surface(
                        onClick = { onSelectMapLayer(layer) },
                        shape = RoundedCornerShape(50),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Transparent
                        }
                    ) {
                        Text(
                            text = layer.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        // 右上角回到当前位置按钮
        if (snapshot.latitude != null && snapshot.longitude != null) {
            SmallFloatingActionButton(
                onClick = {
                    val pt = GeoPoint(snapshot.latitude, snapshot.longitude)
                    mapView.controller.animateTo(pt)
                    centerLat = pt.latitude
                    centerLon = pt.longitude
                    onInspectCoordinate(pt.latitude, pt.longitude)
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = "回到当前位置"
                )
            }
        }

        // 底部 Material 3 ElevatedCard 高程查询浮层
        ElevatedCard(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column {
                        Text(
                            text = "准星位置地形高程",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        when {
                            uiState.isInspectingPin -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        text = "查询 DEM 高程...",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                            }

                            uiState.inspectedPin != null -> {
                                Text(
                                    text = uiState.unit.formatPrecise(uiState.inspectedPin.elevationMeters),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            uiState.pinError != null -> {
                                Text(
                                    text = uiState.pinError,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            else -> {
                                Text(
                                    text = "拖动地图瞄准任意地点",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    uiState.inspectedPin?.let { pin ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = pin.providerName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Text(
                    text = uiState.coordinateFormat.format(centerLat, centerLon),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                uiState.inspectedPin?.let { pin ->
                    Spacer(modifier = Modifier.height(4.dp))
                    val actionLabel = when {
                        calibratedFeedback -> "已应用该点高程基准"
                        snapshot.hasBarometerHardware -> "以此点高程校准气压计"
                        else -> "以此点高程校准基准"
                    }
                    Button(
                        onClick = {
                            onCalibrateToPin(pin)
                            calibratedFeedback = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = if (calibratedFeedback) Icons.Rounded.CheckCircle else Icons.Rounded.GpsFixed,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}
