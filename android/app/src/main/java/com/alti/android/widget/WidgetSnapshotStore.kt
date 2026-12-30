package com.alti.android.widget

import android.content.Context
import com.alti.android.data.ElevationRepository
import com.alti.android.model.AltitudeSnapshot
import com.alti.android.model.AltitudeSource
import com.alti.android.model.AltitudeUnit

/** 供桌面小组件零耗电直接读取的本地缓存快照 */
data class WidgetAltitudeCache(
    val altitudeMeters: Double?,
    val unit: AltitudeUnit,
    val sourceTitle: String,
    val accuracyMeters: Double?,
    val latitude: Double?,
    val longitude: Double?,
    val updatedAtMillis: Long,
    val isRefreshing: Boolean = false,
    val statusNote: String? = null
) {
    fun formattedAltitude(): String {
        val meters = altitudeMeters ?: return "— —"
        return "${unit.formatInteger(meters)} ${unit.symbol}"
    }

    fun formattedNumber(): String {
        val meters = altitudeMeters ?: return "— —"
        return unit.formatInteger(meters)
    }

    fun formattedAccuracy(): String? {
        val acc = accuracyMeters?.takeIf { it >= 0.0 } ?: return null
        return unit.formatAccuracy(acc)
    }

    fun formattedCompactAccuracy(): String? {
        val acc = accuracyMeters?.takeIf { it >= 0.0 } ?: return null
        return unit.formatAccuracy(acc).replace(" ", "")
    }

    /** 桌面小组件顶部胶囊的简洁中文标识，避免出现英文缩写或技术术语 */
    fun widgetBadgeTitle(): String = when (sourceTitle) {
        AltitudeSource.FUSED_BAROMETER.title -> "气压海拔"
        AltitudeSource.GPS_ONLY.title -> "卫星海拔"
        AltitudeSource.TERRAIN_FALLBACK.title -> "地形海拔"
        else -> "当前海拔"
    }
}

/** 轻量 SharedPreferences 缓存读写（App 打开或用户点刷新按钮时写入，小组件静止时 0 耗电） */
object WidgetSnapshotStore {
    private const val PREFS_NAME = "alti_widget_cache"
    private const val KEY_HAS_ALT = "has_alt"
    private const val KEY_ALT_METERS = "alt_meters"
    private const val KEY_UNIT = "unit"
    private const val KEY_SOURCE = "source"
    private const val KEY_HAS_ACC = "has_acc"
    private const val KEY_ACC_METERS = "acc_meters"
    private const val KEY_HAS_COORD = "has_coord"
    private const val KEY_LAT = "lat"
    private const val KEY_LON = "lon"
    private const val KEY_UPDATED_AT = "updated_at"
    private const val KEY_REFRESHING = "refreshing"
    private const val KEY_NOTE = "note"

    fun save(context: Context, cache: WidgetAltitudeCache) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (cache.altitudeMeters != null) {
                putBoolean(KEY_HAS_ALT, true)
                putLong(KEY_ALT_METERS, java.lang.Double.doubleToRawLongBits(cache.altitudeMeters))
            } else {
                putBoolean(KEY_HAS_ALT, false)
            }
            putString(KEY_UNIT, cache.unit.name)
            putString(KEY_SOURCE, cache.sourceTitle)
            if (cache.accuracyMeters != null) {
                putBoolean(KEY_HAS_ACC, true)
                putLong(KEY_ACC_METERS, java.lang.Double.doubleToRawLongBits(cache.accuracyMeters))
            } else {
                putBoolean(KEY_HAS_ACC, false)
            }
            if (cache.latitude != null && cache.longitude != null) {
                putBoolean(KEY_HAS_COORD, true)
                putLong(KEY_LAT, java.lang.Double.doubleToRawLongBits(cache.latitude))
                putLong(KEY_LON, java.lang.Double.doubleToRawLongBits(cache.longitude))
            } else {
                putBoolean(KEY_HAS_COORD, false)
            }
            putLong(KEY_UPDATED_AT, cache.updatedAtMillis)
            putBoolean(KEY_REFRESHING, cache.isRefreshing)
            if (cache.statusNote != null) {
                putString(KEY_NOTE, cache.statusNote)
            } else {
                remove(KEY_NOTE)
            }
            apply()
        }
    }

    fun load(context: Context): WidgetAltitudeCache {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val alt = if (prefs.getBoolean(KEY_HAS_ALT, false)) {
            java.lang.Double.longBitsToDouble(prefs.getLong(KEY_ALT_METERS, 0L))
        } else {
            null
        }
        val unitName = prefs.getString(KEY_UNIT, AltitudeUnit.METERS.name) ?: AltitudeUnit.METERS.name
        val unit = runCatching { AltitudeUnit.valueOf(unitName) }.getOrDefault(AltitudeUnit.METERS)
        val source = prefs.getString(KEY_SOURCE, AltitudeSource.ACQUIRING.title) ?: AltitudeSource.ACQUIRING.title
        val acc = if (prefs.getBoolean(KEY_HAS_ACC, false)) {
            java.lang.Double.longBitsToDouble(prefs.getLong(KEY_ACC_METERS, 0L))
        } else {
            null
        }
        val hasCoord = prefs.getBoolean(KEY_HAS_COORD, false)
        val lat = if (hasCoord) java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LAT, 0L)) else null
        val lon = if (hasCoord) java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LON, 0L)) else null

        return WidgetAltitudeCache(
            altitudeMeters = alt,
            unit = unit,
            sourceTitle = source,
            accuracyMeters = acc,
            latitude = lat,
            longitude = lon,
            updatedAtMillis = prefs.getLong(KEY_UPDATED_AT, 0L),
            isRefreshing = prefs.getBoolean(KEY_REFRESHING, false),
            statusNote = prefs.getString(KEY_NOTE, null)
        )
    }

    fun fromAppSnapshot(
        snapshot: AltitudeSnapshot,
        unit: AltitudeUnit,
        nowMillis: Long = System.currentTimeMillis()
    ): WidgetAltitudeCache = WidgetAltitudeCache(
        altitudeMeters = snapshot.displayAltitudeMeters,
        unit = unit,
        sourceTitle = snapshot.source.title,
        accuracyMeters = snapshot.verticalAccuracyMeters,
        latitude = snapshot.latitude,
        longitude = snapshot.longitude,
        updatedAtMillis = nowMillis,
        isRefreshing = false,
        statusNote = if (snapshot.isIndoorTerrainFallback) "室内参考" else null
    )
}

/**
 * 纯函数单次刷新解算器（与主 App 完全一致的弱 GPS -> 地形高程兜底规则，便于单元测试）
 */
object WidgetAltitudeResolver {
    suspend fun resolveSingleShot(
        latitude: Double,
        longitude: Double,
        gpsAltitudeMeters: Double?,
        gpsVerticalAccuracyMeters: Double?,
        unit: AltitudeUnit,
        elevationRepository: ElevationRepository,
        nowMillis: Long = System.currentTimeMillis()
    ): WidgetAltitudeCache {
        val hasReliableGps = gpsAltitudeMeters != null &&
            gpsVerticalAccuracyMeters != null &&
            gpsVerticalAccuracyMeters in 0.0..35.0

        if (hasReliableGps) {
            return WidgetAltitudeCache(
                altitudeMeters = gpsAltitudeMeters,
                unit = unit,
                sourceTitle = AltitudeSource.GPS_ONLY.title,
                accuracyMeters = gpsVerticalAccuracyMeters,
                latitude = latitude,
                longitude = longitude,
                updatedAtMillis = nowMillis,
                isRefreshing = false,
                statusNote = null
            )
        }

        // 室内或弱 GPS（> 35m）：优先查询一次地形高程
        val terrainResult = runCatching {
            elevationRepository.fetchElevation(latitude, longitude, forceRefresh = false)
        }.getOrNull()

        if (terrainResult != null) {
            return WidgetAltitudeCache(
                altitudeMeters = terrainResult.elevationMeters,
                unit = unit,
                sourceTitle = AltitudeSource.TERRAIN_FALLBACK.title,
                accuracyMeters = 10.0,
                latitude = latitude,
                longitude = longitude,
                updatedAtMillis = nowMillis,
                isRefreshing = false,
                statusNote = "地形海拔"
            )
        }

        // 离线兜底：若尚有弱 GPS 读数则使用，否则提示检查网络
        return if (gpsAltitudeMeters != null && (gpsVerticalAccuracyMeters ?: -1.0) >= 0.0) {
            WidgetAltitudeCache(
                altitudeMeters = gpsAltitudeMeters,
                unit = unit,
                sourceTitle = AltitudeSource.GPS_ONLY.title,
                accuracyMeters = gpsVerticalAccuracyMeters,
                latitude = latitude,
                longitude = longitude,
                updatedAtMillis = nowMillis,
                isRefreshing = false,
                statusNote = "信号较弱"
            )
        } else {
            WidgetAltitudeCache(
                altitudeMeters = null,
                unit = unit,
                sourceTitle = AltitudeSource.ACQUIRING.title,
                accuracyMeters = null,
                latitude = latitude,
                longitude = longitude,
                updatedAtMillis = nowMillis,
                isRefreshing = false,
                statusNote = "请检查网络"
            )
        }
    }
}
