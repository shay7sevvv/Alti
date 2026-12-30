package com.alti.android.widget

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.alti.android.MainActivity
import com.alti.android.R
import com.alti.android.data.RemoteElevationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

enum class PinWidgetOutcome {
    REQUESTED,
    NEEDS_SHORTCUT_PERMISSION,
    UNSUPPORTED
}

/**
 * Material 3 省电桌面小组件：
 * - updatePeriodMillis = 0，平时不唤醒定位硬件，不消耗后台电量；
 * - 轻点右上角「刷新」按钮执行单次定位（限时 7 秒拿完即停）并结合地形数据更新；
 * - 支持 2×2 紧凑卡片与 4×2 宽屏卡片自适应切换。
 */
class AltiWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val cache = WidgetSnapshotStore.load(context)
        for (widgetId in appWidgetIds) {
            val isWide = isWideWidget(appWidgetManager.getAppWidgetOptions(widgetId))
            appWidgetManager.updateAppWidget(widgetId, buildRemoteViews(context, cache, isWide))
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val cache = WidgetSnapshotStore.load(context)
        val isWide = isWideWidget(newOptions)
        appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, cache, isWide))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REFRESH_ALTITUDE -> {
                val pendingResult = goAsync()
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                scope.launch {
                    try {
                        performSingleShotRefresh(context.applicationContext)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            ACTION_WIDGET_PINNED -> {
                refreshAllWidgets(context.applicationContext)
            }
        }
    }

    private suspend fun performSingleShotRefresh(context: Context) {
        val existing = WidgetSnapshotStore.load(context)
        val hasPerm = hasLocationPermission(context)
        if (!hasPerm) {
            WidgetSnapshotStore.save(
                context,
                existing.copy(isRefreshing = false, statusNote = "点此开启定位权限")
            )
            refreshAllWidgets(context)
            return
        }

        // 1. 立即反馈更新中状态
        WidgetSnapshotStore.save(
            context,
            existing.copy(isRefreshing = true, statusNote = "正在更新海拔…")
        )
        refreshAllWidgets(context)

        // 2. 单次定位（最多 7 秒，不开启持续监听）
        val location = fetchSingleShotLocation(context)
        if (location == null) {
            WidgetSnapshotStore.save(
                context,
                existing.copy(
                    isRefreshing = false,
                    statusNote = if (existing.altitudeMeters != null) "暂未定位 · 保留上次" else "信号弱，到窗边试试"
                )
            )
            refreshAllWidgets(context)
            return
        }

        val altMeters: Double? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                location.hasMslAltitude() -> location.mslAltitudeMeters
            location.hasAltitude() -> location.altitude
            else -> null
        }
        val vAccMeters: Double? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                location.hasMslAltitudeAccuracy() -> location.mslAltitudeAccuracyMeters.toDouble()
            location.hasVerticalAccuracy() -> location.verticalAccuracyMeters.toDouble()
            else -> null
        }

        // 3. 解算（弱信号自动回落到地形高程）
        val updated = WidgetAltitudeResolver.resolveSingleShot(
            latitude = location.latitude,
            longitude = location.longitude,
            gpsAltitudeMeters = altMeters,
            gpsVerticalAccuracyMeters = vAccMeters,
            unit = existing.unit,
            elevationRepository = RemoteElevationRepository()
        )
        WidgetSnapshotStore.save(context, updated)
        refreshAllWidgets(context)
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchSingleShotLocation(context: Context): Location? {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null

        // API 30+ 使用官方省电单次定位 API getCurrentLocation（拿完自动关闭定位硬件）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val preferredProvider = when {
                manager.isProviderEnabled(LocationManager.FUSED_PROVIDER) &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> LocationManager.FUSED_PROVIDER
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> null
            }

            if (preferredProvider != null) {
                val fresh = withTimeoutOrNull(7_000L) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        try {
                            manager.getCurrentLocation(
                                preferredProvider,
                                signal,
                                context.mainExecutor
                            ) { loc ->
                                if (cont.isActive) cont.resume(loc)
                            }
                        } catch (_: Exception) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                if (fresh != null) return fresh
            }
        }

        // 兜底读取系统最新已知位置（无额外定位耗电）
        val candidates = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }
        return candidates.maxByOrNull { it.time }
    }

    private fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    companion object {
        const val ACTION_REFRESH_ALTITUDE = "com.alti.android.widget.ACTION_REFRESH_ALTITUDE"
        const val ACTION_WIDGET_PINNED = "com.alti.android.widget.ACTION_WIDGET_PINNED"
        private const val WIDE_WIDGET_MIN_WIDTH_DP = 220

        private fun isWideWidget(options: Bundle?): Boolean {
            if (options == null) return false
            val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            return minWidthDp >= WIDE_WIDGET_MIN_WIDTH_DP
        }

        fun refreshAllWidgets(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val component = ComponentName(appContext, AltiWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val cache = WidgetSnapshotStore.load(appContext)
            for (id in ids) {
                val isWide = isWideWidget(manager.getAppWidgetOptions(id))
                manager.updateAppWidget(id, buildRemoteViews(appContext, cache, isWide))
            }
        }

        fun currentWidgetCount(context: Context): Int {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val component = ComponentName(appContext, AltiWidgetProvider::class.java)
            return runCatching { manager.getAppWidgetIds(component).size }.getOrDefault(0)
        }

        /**
         * 调起系统原生「添加到桌面小组件」（Android 8.0+），全厂商兼容：
         * - 传 extras = null 避开部分定制桌面解析 EXTRA_APPWIDGET_PREVIEW 静默丢弃的问题；
         * - 传标准 ACTION_WIDGET_PINNED PendingIntent，添加成功后自动触发一次视图刷新；
         * - 若当前厂商支持 AppOps 快捷方式权限检测且未授权，返回 NEEDS_SHORTCUT_PERMISSION 引导开启。
         */
        fun requestPinWidget(context: Context): PinWidgetOutcome {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return PinWidgetOutcome.UNSUPPORTED
            val appContext = context.applicationContext
            if (OemWidgetAdapter.checkShortcutPermissionIfSupported(appContext) == false) {
                return PinWidgetOutcome.NEEDS_SHORTCUT_PERMISSION
            }
            val manager = AppWidgetManager.getInstance(appContext)
            if (!manager.isRequestPinAppWidgetSupported) return PinWidgetOutcome.UNSUPPORTED
            val provider = ComponentName(appContext, AltiWidgetProvider::class.java)
            val pinnedIntent = Intent(appContext, AltiWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_PINNED
            }
            val pinnedCallback = PendingIntent.getBroadcast(
                appContext,
                103,
                pinnedIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val ok = runCatching {
                manager.requestPinAppWidget(provider, null, pinnedCallback)
            }.getOrDefault(false)
            return if (ok) PinWidgetOutcome.REQUESTED else PinWidgetOutcome.UNSUPPORTED
        }

        private fun buildRemoteViews(
            context: Context,
            cache: WidgetAltitudeCache,
            isWide: Boolean
        ): RemoteViews {
            val layoutId = if (isWide) R.layout.widget_alti_wide else R.layout.widget_alti
            val views = RemoteViews(context.packageName, layoutId)

            // 顶部胶囊来源标识（简洁友好中文）
            views.setTextViewText(R.id.widget_source_label, cache.widgetBadgeTitle())

            // 中央主海拔数字 + 独立基线对齐单位（按字符长度精准适配字号，杜绝各 ROM 截断）
            val numberText = cache.formattedNumber()
            views.setTextViewText(R.id.widget_altitude_number, numberText)
            val heroSizeSp = when {
                cache.altitudeMeters == null -> if (isWide) 36f else 30f
                numberText.length <= 5 -> if (isWide) 42f else 35f
                numberText.length == 6 -> if (isWide) 36f else 29f
                else -> if (isWide) 30f else 24f
            }
            views.setTextViewTextSize(
                R.id.widget_altitude_number,
                TypedValue.COMPLEX_UNIT_SP,
                heroSizeSp
            )

            if (cache.altitudeMeters != null) {
                views.setTextViewText(R.id.widget_altitude_unit, cache.unit.symbol)
                views.setViewVisibility(R.id.widget_altitude_unit, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_altitude_unit, View.GONE)
            }

            // 底部左侧状态/更新时间 + 右侧精度角标
            val isTransientNote = cache.isRefreshing ||
                (cache.statusNote != null && (cache.altitudeMeters == null || cache.statusNote.contains("暂未定位") || cache.statusNote.contains("权限")))

            val footerText = when {
                cache.isRefreshing -> cache.statusNote ?: "正在更新海拔…"
                isTransientNote -> cache.statusNote ?: "轻点右上角更新"
                cache.updatedAtMillis > 0L -> {
                    val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault())
                        .format(Date(cache.updatedAtMillis))
                    "$timeStr 更新"
                }
                else -> if (isWide) "轻点右侧更新海拔" else "轻点右上角更新"
            }
            views.setTextViewText(R.id.widget_footer_text, footerText)

            val accCompact = cache.formattedCompactAccuracy()
            if (!isTransientNote && cache.altitudeMeters != null && accCompact != null) {
                val accText = if (isWide) "精度 $accCompact" else accCompact
                views.setTextViewText(R.id.widget_accuracy_badge, accText)
                views.setViewVisibility(R.id.widget_accuracy_badge, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_accuracy_badge, View.GONE)
            }

            // 点击整个卡片主体 -> 打开主 App
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                101,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)

            // 点击右上角刷新按钮 -> 触发省电单次更新
            val refreshIntent = Intent(context, AltiWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_ALTITUDE
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                102,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)

            return views
        }
    }
}
