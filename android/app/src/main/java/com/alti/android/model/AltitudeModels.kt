package com.alti.android.model

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 海拔单位（米 / 英尺） */
enum class AltitudeUnit(val symbol: String, val displayName: String) {
    METERS("m", "米 (m)"),
    FEET("ft", "英尺 (ft)");

    fun convertFromMeters(meters: Double): Double = when (this) {
        METERS -> meters
        FEET -> meters * FEET_PER_METER
    }

    fun toMeters(value: Double): Double = when (this) {
        METERS -> value
        FEET -> value / FEET_PER_METER
    }

    fun formatInteger(meters: Double): String {
        val converted = convertFromMeters(meters).roundToInt()
        return NumberFormat.getIntegerInstance(Locale.US).format(converted)
    }

    fun formatPrecise(meters: Double, showSign: Boolean = false): String {
        val converted = convertFromMeters(meters)
        val sign = if (showSign && converted > 0.0) "+" else ""
        return String.format(Locale.US, "%s%.1f %s", sign, converted, symbol)
    }

    fun formatAccuracy(meters: Double): String {
        val converted = abs(convertFromMeters(meters))
        return if (converted < 10.0) {
            String.format(Locale.US, "±%.1f %s", converted, symbol)
        } else {
            String.format(Locale.US, "±%.0f %s", converted, symbol)
        }
    }

    companion object {
        const val FEET_PER_METER = 3.280839895
    }
}

/** 经纬度展示格式 */
enum class CoordinateFormat(val shortLabel: String) {
    DMS("度分秒"),
    DECIMAL("十进制");

    fun format(latitude: Double, longitude: Double): String = when (this) {
        DMS -> "${formatDms(latitude, "N", "S")}  ${formatDms(longitude, "E", "W")}"
        DECIMAL -> {
            val latHem = if (latitude >= 0) "N" else "S"
            val lonHem = if (longitude >= 0) "E" else "W"
            String.format(Locale.US, "%.5f°%s  %.5f°%s", abs(latitude), latHem, abs(longitude), lonHem)
        }
    }

    companion object {
        fun formatDms(coordinate: Double, positiveHem: String, negativeHem: String): String {
            val hemisphere = if (coordinate >= 0) positiveHem else negativeHem
            val totalSeconds = (abs(coordinate) * 3600.0).roundToInt()
            val degrees = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            return "${degrees}°${minutes}′${seconds}″$hemisphere"
        }
    }
}

/** 主海拔数据源 */
enum class AltitudeSource(val title: String) {
    FUSED_BAROMETER("气压融合"),
    GPS_ONLY("GPS 卫星"),
    TERRAIN_FALLBACK("地形高程"),
    ACQUIRING("定位中")
}

/** 垂直精度等级 */
enum class AccuracyTier(val label: String) {
    HIGH("高精度"),
    MEDIUM("中等精度"),
    LOW("信号较弱"),
    UNKNOWN("等待信号");

    companion object {
        fun fromVerticalAccuracy(meters: Double?): AccuracyTier {
            if (meters == null || meters < 0.0) return UNKNOWN
            return when {
                meters <= 8.0 -> HIGH
                meters <= 25.0 -> MEDIUM
                else -> LOW
            }
        }
    }
}

/** 校准方式 */
enum class CalibrationMethod(val label: String) {
    TERRAIN_DEM("地形高程校准"),
    GPS_LOCK("GPS 锚定校准"),
    MANUAL_ALTITUDE("手动海拔校准"),
    MANUAL_QNH("QNH 气压校准")
}

/** 气压计校准锚点 */
data class CalibrationState(
    val referenceAltitudeMeters: Double,
    val anchorPressureAltitudeMeters: Double,
    val anchorPressureHPa: Double?,
    val seaLevelPressureHPa: Double,
    val method: CalibrationMethod,
    val timestampMillis: Long
) {
    companion object {
        const val STANDARD_QNH_HPA = 1013.25
    }
}

/** 地图选点查询结果 */
data class PinElevationQuery(
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double,
    val providerName: String,
    val fetchedAtMillis: Long
)

/** 完整传感器综合快照 */
data class AltitudeSnapshot(
    val displayAltitudeMeters: Double? = null,
    val source: AltitudeSource = AltitudeSource.ACQUIRING,
    val verticalAccuracyMeters: Double? = null,
    val gpsAltitudeMeters: Double? = null,
    val gpsVerticalAccuracyMeters: Double? = null,
    val horizontalAccuracyMeters: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val headingDegrees: Double? = null,
    val pressureHPa: Double? = null,
    val barometricRelativeDeltaMeters: Double? = null,
    val hasBarometerHardware: Boolean = false,
    val terrainElevationMeters: Double? = null,
    val terrainProviderName: String? = null,
    val terrainUpdatedAtMillis: Long? = null
) {
    /** 仅在高精度定位或已校准气压融合（垂直精度 ≤ 15m 且非地形兜底）时展示可信离地高度 AGL */
    val heightAboveGroundMeters: Double?
        get() {
            if (source == AltitudeSource.TERRAIN_FALLBACK || source == AltitudeSource.ACQUIRING) return null
            val vAcc = verticalAccuracyMeters ?: return null
            if (vAcc < 0.0 || vAcc > 15.0) return null
            val current = displayAltitudeMeters ?: return null
            val ground = terrainElevationMeters ?: return null
            return current - ground
        }

    /** 当前是否处于“室内 GPS 信号弱，已自动采用地形 DEM 高程兜底”状态 */
    val isIndoorTerrainFallback: Boolean
        get() = source == AltitudeSource.TERRAIN_FALLBACK &&
            (gpsVerticalAccuracyMeters == null || gpsVerticalAccuracyMeters < 0.0 || gpsVerticalAccuracyMeters > 35.0)

    val accuracyTier: AccuracyTier
        get() = AccuracyTier.fromVerticalAccuracy(verticalAccuracyMeters)
}
