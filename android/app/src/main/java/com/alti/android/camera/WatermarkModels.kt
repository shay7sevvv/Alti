package com.alti.android.camera

import com.alti.android.data.AltitudeMath
import com.alti.android.model.AltitudeSnapshot
import com.alti.android.model.AltitudeSource
import com.alti.android.model.AltitudeUnit
import com.alti.android.model.CoordinateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** 水印视觉风格（三套均延续 Alti 朱红峰顶 + 海平面极简设计语言） */
enum class WatermarkStyle(val label: String) {
    MINIMAL_OVERLAY("极简悬浮"),
    GALLERY_FRAME("画廊底栏"),
    TRAIL_BADGE("户外胶囊")
}

/** 快门按下瞬间的不可变海拔 & GPS 水印数据快照 */
data class WatermarkPayload(
    val altitudeMeters: Double?,
    val unit: AltitudeUnit,
    val source: AltitudeSource,
    val verticalAccuracyMeters: Double?,
    val latitude: Double?,
    val longitude: Double?,
    val coordinateFormat: CoordinateFormat,
    val headingDegrees: Double?,
    val capturedAtMillis: Long = System.currentTimeMillis(),
    val showTimestamp: Boolean = true,
    val showHeading: Boolean = true,
    val placeName: String? = null,
    val showPlaceName: Boolean = true,
    val customNote: String = ""
) {
    companion object {
        fun fromSnapshot(
            snapshot: AltitudeSnapshot,
            unit: AltitudeUnit,
            coordinateFormat: CoordinateFormat,
            showTimestamp: Boolean = true,
            showHeading: Boolean = true,
            placeName: String? = null,
            showPlaceName: Boolean = true,
            customNote: String = "",
            capturedAtMillis: Long = System.currentTimeMillis()
        ): WatermarkPayload = WatermarkPayload(
            altitudeMeters = snapshot.displayAltitudeMeters,
            unit = unit,
            source = snapshot.source,
            verticalAccuracyMeters = snapshot.verticalAccuracyMeters,
            latitude = snapshot.latitude,
            longitude = snapshot.longitude,
            coordinateFormat = coordinateFormat,
            headingDegrees = snapshot.headingDegrees,
            capturedAtMillis = capturedAtMillis,
            showTimestamp = showTimestamp,
            showHeading = showHeading,
            placeName = placeName,
            showPlaceName = showPlaceName,
            customNote = customNote
        )
    }
}

/** 动态镜头焦段策略（根据真机物理变焦范围生成干净不冗余的快捷倍率） */
object CameraZoomPolicy {

    /**
     * 基于设备真实的 [minZoom..maxZoom] 生成 2–3 个常用焦段快捷键：
     * - 支持超广角（minZoom <= 0.65）时展示 [0.5x/0.6x, 1x, 2x]
     * - 无超广角时展示 [1x, 2x] 或 [1x, 2x, 3x]
     * - 定焦或无变焦能力（如部分前置镜头 maxZoom <= minZoom + 0.05）返回空列表以便自动隐藏焦段条
     */
    fun presets(minZoom: Float, maxZoom: Float): List<Float> {
        if (maxZoom <= minZoom + 0.05f) return emptyList()

        val result = mutableListOf<Float>()
        if (minZoom <= 0.65f) {
            val wideStep = if (minZoom <= 0.55f) 0.5f else 0.6f
            result += wideStep.coerceAtLeast(minZoom)
        }
        if (1.0f in (minZoom - 0.02f)..(maxZoom + 0.02f)) {
            result += 1.0f.coerceIn(minZoom, maxZoom)
        }
        if (maxZoom >= 1.95f) {
            result += 2.0f.coerceAtMost(maxZoom)
        }
        if (result.size < 3 && maxZoom >= 2.95f) {
            result += 3.0f.coerceAtMost(maxZoom)
        }
        if (result.size < 2 && maxZoom >= 1.45f) {
            result += ((maxZoom * 10f).roundToInt() / 10f).coerceAtMost(2.0f)
        }
        return result.distinctBy { (it * 10f).roundToInt() }.take(3)
    }

    /** 将焦段数值格式化为简洁标签（如 0.5×、1×、2×、1.4×） */
    fun formatZoomLabel(zoom: Float): String {
        val tenths = (zoom * 10f).roundToInt()
        return if (tenths % 10 == 0) {
            "${tenths / 10}×"
        } else {
            String.format(Locale.US, "%.1f×", tenths / 10f)
        }
    }

    /** 判断当前实际变焦是否对齐某个快捷焦段（容差 0.08×） */
    fun isPresetActive(currentZoom: Float, preset: Float): Boolean {
        return abs(currentZoom - preset) <= 0.08f
    }
}

/** 纯逻辑水印文案与 EXIF 坐标格式化器（独立于 Android 相机框架，便于完整单元测试） */
object WatermarkFormatter {

    const val MAX_NOTE_LENGTH = 20

    fun altitudeNumber(payload: WatermarkPayload): String {
        val alt = payload.altitudeMeters ?: return "— —"
        return payload.unit.formatInteger(alt)
    }

    fun altitudeUnitSymbol(payload: WatermarkPayload): String {
        return if (payload.altitudeMeters != null) payload.unit.symbol else ""
    }

    fun altitudeFull(payload: WatermarkPayload): String {
        val alt = payload.altitudeMeters ?: return "海拔定位中"
        return "${payload.unit.formatInteger(alt)} ${payload.unit.symbol}"
    }

    fun sourceLabel(source: AltitudeSource): String = when (source) {
        AltitudeSource.FUSED_BAROMETER -> "气压海拔"
        AltitudeSource.GPS_ONLY -> "卫星海拔"
        AltitudeSource.TERRAIN_FALLBACK -> "地形海拔"
        AltitudeSource.ACQUIRING -> "实时海拔"
    }

    fun displayPlaceName(payload: WatermarkPayload): String? {
        if (!payload.showPlaceName) return null
        return payload.placeName?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun displayNote(payload: WatermarkPayload): String? {
        val trimmed = payload.customNote.trim()
        if (trimmed.isEmpty()) return null
        return trimmed.take(MAX_NOTE_LENGTH)
    }

    /** 悬浮/胶囊样式顶部徽标文案：若有用户自定义备注则突出备注并附带来源 */
    fun topBadgeLine(payload: WatermarkPayload): String {
        val note = displayNote(payload)
        val source = sourceLabel(payload.source)
        return if (note != null) "$note  ·  $source" else source
    }

    /** 画廊底栏左下角副标题：优先展示用户自定义备注，留空时展示来源与精度 */
    fun galleryLeftSubtitle(payload: WatermarkPayload): String {
        val note = displayNote(payload)
        if (note != null) return note
        val acc = compactAccuracy(payload)
        return if (acc != null && payload.altitudeMeters != null) {
            "${sourceLabel(payload.source)} · $acc"
        } else {
            sourceLabel(payload.source)
        }
    }

    fun compactAccuracy(payload: WatermarkPayload): String? {
        val acc = payload.verticalAccuracyMeters?.takeIf { it >= 0.0 } ?: return null
        return payload.unit.formatAccuracy(acc).replace(" ", "")
    }

    fun coordinateText(payload: WatermarkPayload): String {
        val lat = payload.latitude
        val lon = payload.longitude
        if (lat == null || lon == null) return "未获取到定位坐标"
        return payload.coordinateFormat.format(lat, lon)
    }

    fun headingText(payload: WatermarkPayload): String? {
        if (!payload.showHeading) return null
        val deg = payload.headingDegrees ?: return null
        val normalized = ((deg % 360.0) + 360.0) % 360.0
        return "${normalized.roundToInt()}° ${AltitudeMath.cardinalDirection(normalized)}"
    }

    fun timestampText(payload: WatermarkPayload, pattern: String = "yyyy.MM.dd HH:mm"): String? {
        if (!payload.showTimestamp) return null
        return SimpleDateFormat(pattern, Locale.US).format(Date(payload.capturedAtMillis))
    }

    /** 组合次级元信息（时间 + 航向 + 精度），自动省略空字段 */
    fun metaLine(payload: WatermarkPayload): String {
        val parts = mutableListOf<String>()
        timestampText(payload)?.let { parts += it }
        headingText(payload)?.let { parts += it }
        compactAccuracy(payload)?.let { acc ->
            if (payload.altitudeMeters != null) parts += acc
        }
        return if (parts.isEmpty()) sourceLabel(payload.source) else parts.joinToString("  ·  ")
    }

    /** 画廊底栏右下角紧凑时间与航向行 */
    fun galleryRightMetaLine(payload: WatermarkPayload): String {
        val parts = listOfNotNull(
            timestampText(payload),
            headingText(payload)
        )
        return if (parts.isEmpty()) "Alti 海拔" else parts.joinToString(" · ")
    }

    /**
     * 将十进制度转换为标准 EXIF DMS 有理数字符串，格式如 `31/1,9/1,2624/100`。
     * 使用 1/100 秒精度（约 0.3 米），兼容所有 Android / iOS / 桌面相册解析器。
     */
    fun toExifDmsRational(coordinateDegrees: Double): String {
        val absVal = abs(coordinateDegrees)
        val degrees = floor(absVal).toInt()
        val minutesFull = (absVal - degrees) * 60.0
        val minutes = floor(minutesFull).toInt()
        val secondsCentis = ((minutesFull - minutes) * 60.0 * 100.0).roundToInt()

        var d = degrees
        var m = minutes
        var sc = secondsCentis
        if (sc >= 6000) {
            sc -= 6000
            m += 1
        }
        if (m >= 60) {
            m -= 60
            d += 1
        }
        return "$d/1,$m/1,$sc/100"
    }

    fun exifLatitudeRef(latitude: Double): String = if (latitude >= 0.0) "N" else "S"

    fun exifLongitudeRef(longitude: Double): String = if (longitude >= 0.0) "E" else "W"

    /** 标准 EXIF 海拔有理数（厘米精度）与参考面（0 = 海平面以上，1 = 海平面以下） */
    fun exifAltitudeRational(altitudeMeters: Double): String {
        val cm = (abs(altitudeMeters) * 100.0).roundToInt()
        return "$cm/100"
    }

    fun exifAltitudeRef(altitudeMeters: Double): String = if (altitudeMeters < 0.0) "1" else "0"
}
