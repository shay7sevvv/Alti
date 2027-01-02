package com.alti.android

import com.alti.android.camera.CameraZoomPolicy
import com.alti.android.camera.WatermarkFormatter
import com.alti.android.camera.WatermarkPayload
import com.alti.android.camera.WatermarkStyle
import com.alti.android.data.PlaceNameFormatter
import com.alti.android.model.AltitudeSource
import com.alti.android.model.AltitudeUnit
import com.alti.android.model.CoordinateFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatermarkFormatterTest {

    @Test
    fun formatsMetricAltitudeGpsHeadingAndTimestamp() {
        val payload = WatermarkPayload(
            altitudeMeters = 1248.4,
            unit = AltitudeUnit.METERS,
            source = AltitudeSource.TERRAIN_FALLBACK,
            verticalAccuracyMeters = 5.0,
            latitude = 31.1572,
            longitude = 121.4864,
            coordinateFormat = CoordinateFormat.DMS,
            headingDegrees = 142.0,
            capturedAtMillis = 1_767_076_800_000L,
            showTimestamp = true,
            showHeading = true
        )

        assertEquals("1,248", WatermarkFormatter.altitudeNumber(payload))
        assertEquals("m", WatermarkFormatter.altitudeUnitSymbol(payload))
        assertEquals("1,248 m", WatermarkFormatter.altitudeFull(payload))
        assertEquals("地形海拔", WatermarkFormatter.sourceLabel(payload.source))
        assertEquals("±5.0m", WatermarkFormatter.compactAccuracy(payload))
        assertEquals("31°9′26″N  121°29′11″E", WatermarkFormatter.coordinateText(payload))
        assertEquals("142° 东南", WatermarkFormatter.headingText(payload))
        assertTrue(WatermarkFormatter.metaLine(payload).contains("142° 东南"))
        assertTrue(WatermarkFormatter.metaLine(payload).contains("±5.0m"))
    }

    @Test
    fun handlesFeetUnitAndDisabledTimestampOrHeading() {
        val payload = WatermarkPayload(
            altitudeMeters = 1000.0,
            unit = AltitudeUnit.FEET,
            source = AltitudeSource.GPS_ONLY,
            verticalAccuracyMeters = null,
            latitude = -33.8688,
            longitude = -151.2093,
            coordinateFormat = CoordinateFormat.DECIMAL,
            headingDegrees = 359.6,
            capturedAtMillis = 1_767_076_800_000L,
            showTimestamp = false,
            showHeading = false
        )

        assertEquals("3,281", WatermarkFormatter.altitudeNumber(payload))
        assertEquals("ft", WatermarkFormatter.altitudeUnitSymbol(payload))
        assertEquals("卫星海拔", WatermarkFormatter.sourceLabel(payload.source))
        assertEquals("33.86880°S  151.20930°W", WatermarkFormatter.coordinateText(payload))
        assertNull(WatermarkFormatter.timestampText(payload))
        assertNull(WatermarkFormatter.headingText(payload))
        assertEquals("卫星海拔", WatermarkFormatter.metaLine(payload))
    }

    @Test
    fun handlesMissingAltitudeAndCoordinatesGracefully() {
        val payload = WatermarkPayload(
            altitudeMeters = null,
            unit = AltitudeUnit.METERS,
            source = AltitudeSource.ACQUIRING,
            verticalAccuracyMeters = -1.0,
            latitude = null,
            longitude = null,
            coordinateFormat = CoordinateFormat.DMS,
            headingDegrees = null
        )

        assertEquals("— —", WatermarkFormatter.altitudeNumber(payload))
        assertEquals("", WatermarkFormatter.altitudeUnitSymbol(payload))
        assertEquals("未获取到定位坐标", WatermarkFormatter.coordinateText(payload))
        assertNull(WatermarkFormatter.compactAccuracy(payload))
    }

    @Test
    fun encodesExifDmsAndNegativeAltitudeAccurately() {
        assertEquals("31/1,9/1,2592/100", WatermarkFormatter.toExifDmsRational(31.1572))
        assertEquals("N", WatermarkFormatter.exifLatitudeRef(31.1572))
        assertEquals("S", WatermarkFormatter.exifLatitudeRef(-33.8688))
        assertEquals("E", WatermarkFormatter.exifLongitudeRef(121.4864))
        assertEquals("W", WatermarkFormatter.exifLongitudeRef(-122.4194))

        assertEquals("15431/100", WatermarkFormatter.exifAltitudeRational(-154.31))
        assertEquals("1", WatermarkFormatter.exifAltitudeRef(-154.31))
        assertEquals("0", WatermarkFormatter.exifAltitudeRef(8848.86))
        assertEquals("884886/100", WatermarkFormatter.exifAltitudeRational(8848.86))

        val boundary = WatermarkFormatter.toExifDmsRational(31.999999)
        assertFalse(boundary.contains(",60/1,"))
        assertFalse(boundary.contains(",6000/100"))
        assertEquals(3, WatermarkStyle.entries.size)
    }

    @Test
    fun formatsChinesePlaceNamesAndParsesNominatimJson() {
        // 直辖市（Nominatim 将浦东新区放在 city、上海市放在 state）
        val shanghaiJson = """
            {
              "name": "中林",
              "address": {
                "suburb": "杨思",
                "town": "三林镇",
                "city": "浦东新区",
                "state": "上海市",
                "country": "中国"
              }
            }
        """.trimIndent()
        assertEquals("上海市 · 浦东新区", PlaceNameFormatter.parseNominatimJson(shanghaiJson))

        // Android Geocoder 直辖市常见格式：adminArea="上海市", locality="上海市", subLocality="浦东新区"
        assertEquals(
            "上海市 · 浦东新区",
            PlaceNameFormatter.formatChinese(
                state = "上海市",
                city = "上海市",
                district = "浦东新区"
            )
        )

        // 标准省市区
        assertEquals(
            "杭州市 · 西湖区",
            PlaceNameFormatter.formatChinese(
                state = "浙江省",
                city = "杭州市",
                district = "西湖区"
            )
        )

        // 无区县时回退省 + 市
        assertEquals(
            "云南省 · 丽江市",
            PlaceNameFormatter.formatChinese(
                state = "云南省",
                city = "丽江市",
                district = null
            )
        )
    }

    @Test
    fun formatsCustomNoteCapAndPlaceNameToggle() {
        val longNote = "四姑娘山大峰峰顶清晨日出云海打卡纪念超级长文本"
        val payload = WatermarkPayload(
            altitudeMeters = 5025.0,
            unit = AltitudeUnit.METERS,
            source = AltitudeSource.GPS_ONLY,
            verticalAccuracyMeters = 4.0,
            latitude = 31.11,
            longitude = 102.90,
            coordinateFormat = CoordinateFormat.DMS,
            headingDegrees = 90.0,
            placeName = "阿坝藏族羌族自治州 · 小金县",
            showPlaceName = true,
            customNote = "  $longNote  "
        )

        val note = WatermarkFormatter.displayNote(payload)
        assertEquals(WatermarkFormatter.MAX_NOTE_LENGTH, note?.length)
        assertEquals("阿坝藏族羌族自治州 · 小金县", WatermarkFormatter.displayPlaceName(payload))
        assertEquals(note, WatermarkFormatter.galleryLeftSubtitle(payload))
        assertTrue(WatermarkFormatter.topBadgeLine(payload).contains("卫星海拔"))

        val hidden = payload.copy(showPlaceName = false, customNote = "   ")
        assertNull(WatermarkFormatter.displayPlaceName(hidden))
        assertNull(WatermarkFormatter.displayNote(hidden))
        assertEquals("卫星海拔 · ±4.0m", WatermarkFormatter.galleryLeftSubtitle(hidden))
    }

    @Test
    fun computesDynamicCameraZoomPresetsAccurately() {
        // 带 0.5x 超广角多摄
        assertEquals(listOf(0.5f, 1.0f, 2.0f), CameraZoomPolicy.presets(0.5f, 10.0f))
        // 带 0.6x 超广角多摄（部分安卓机型）
        assertEquals(listOf(0.6f, 1.0f, 2.0f), CameraZoomPolicy.presets(0.6f, 8.0f))
        // 无超广角主摄
        assertEquals(listOf(1.0f, 2.0f, 3.0f), CameraZoomPolicy.presets(1.0f, 8.0f))
        // 定焦前置无变焦
        assertTrue(CameraZoomPolicy.presets(1.0f, 1.0f).isEmpty())

        assertEquals("0.5×", CameraZoomPolicy.formatZoomLabel(0.5f))
        assertEquals("1×", CameraZoomPolicy.formatZoomLabel(1.0f))
        assertEquals("1.4×", CameraZoomPolicy.formatZoomLabel(1.42f))
        assertTrue(CameraZoomPolicy.isPresetActive(1.04f, 1.0f))
        assertFalse(CameraZoomPolicy.isPresetActive(1.4f, 1.0f))
    }
}
