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
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.LightMode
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.alti.android.model.PinElevationQuery
import com.alti.android.ui.AltimeterUiState
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

/**
 * Esri World Dark/Light Gray Canvas（WGS84，免 API Key，无水印，内置清晰中英双语路名，有效缩放级别 0..16）。
 * 注意 ArcGIS REST 瓦片顺序为 {z}/{y}/{x}。
 */
private class EsriCanvasTileSource(
    name: String,
    baseUrl: String
) : OnlineTileSourceBase(
    name,
    0,
    16,
    256,
    "",
    arrayOf(baseUrl),
    "© Esri, HERE, Garmin, OpenStreetMap"
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val zoom = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "$baseUrl$zoom/$y/$x"
    }
}

private val EsriDarkGrayTiles = EsriCanvasTileSource(
    name = "EsriDarkGrayCanvas",
    baseUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/"
)

private val EsriLightGrayTiles = EsriCanvasTileSource(
    name = "EsriLightGrayCanvas",
    baseUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Light_Gray_Base/MapServer/tile/"
)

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
 * - 原生 Esri World Dark/Light Gray Canvas 深浅专业底图（免 Key、无水印、双语路名）
 * - 极简蓝点定位标 + 屏幕中央十字准星 + 底部悬浮 HUD
 */
@Composable
fun TerrainMapScreen(
    uiState: AltimeterUiState,
    contentPadding: PaddingValues,
    onInspectCoordinate: (Double, Double) -> Unit,
    onCalibrateToPin: (PinElevationQuery) -> Unit,
    onToggleMapTheme: () -> Unit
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
        Configuration.getInstance().userAgentValue = "AltiAndroid/1.1.1 (${context.packageName})"
        MapView(context).apply {
            setTileSource(if (uiState.useDarkMapTiles) EsriDarkGrayTiles else EsriLightGrayTiles)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0
            maxZoomLevel = 16.0
            setMultiTouchControls(true)
            controller.setZoom(14.5)
            controller.setCenter(GeoPoint(defaultLat, defaultLon))
        }
    }

    // 切换真正的深色/浅色专业底图，避免 RGB 反色失真与 API Key 水印
    LaunchedEffect(uiState.useDarkMapTiles) {
        mapView.overlayManager.tilesOverlay.setColorFilter(null)
        mapView.setTileSource(if (uiState.useDarkMapTiles) EsriDarkGrayTiles else EsriLightGrayTiles)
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

    val crosshairColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
    ) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize()
        )

        // 屏幕中央十字准星
        Canvas(
            modifier = Modifier
                .size(34.dp)
                .align(Alignment.Center)
        ) {
            val r = 13.dp.toPx()
            val stroke = 2.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                color = crosshairColor,
                radius = r,
                center = center,
                style = Stroke(width = stroke)
            )
            drawLine(
                color = crosshairColor,
                start = Offset(center.x - 8.dp.toPx(), center.y),
                end = Offset(center.x + 8.dp.toPx(), center.y),
                strokeWidth = stroke
            )
            drawLine(
                color = crosshairColor,
                start = Offset(center.x, center.y - 8.dp.toPx()),
                end = Offset(center.x, center.y + 8.dp.toPx()),
                strokeWidth = stroke
            )
        }

        // 右上角悬浮按钮（切换深浅专业底图 + 回到当前位置）
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SmallFloatingActionButton(
                onClick = onToggleMapTheme,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Icon(
                    imageVector = if (uiState.useDarkMapTiles) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = "切换地图底图风格"
                )
            }

            if (snapshot.latitude != null && snapshot.longitude != null) {
                SmallFloatingActionButton(
                    onClick = {
                        val pt = GeoPoint(snapshot.latitude, snapshot.longitude)
                        mapView.controller.animateTo(pt)
                        centerLat = pt.latitude
                        centerLon = pt.longitude
                        onInspectCoordinate(pt.latitude, pt.longitude)
                    },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "回到当前位置"
                    )
                }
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
