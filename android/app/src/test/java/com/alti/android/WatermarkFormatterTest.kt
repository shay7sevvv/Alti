package com.alti.android

import com.alti.android.camera.WatermarkFormatter
import com.alti.android.camera.WatermarkPayload
import com.alti.android.camera.WatermarkStyle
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

        // 低于海平面（例如吐鲁番艾丁湖 -154.31m）应使用 ref = "1" 且取正值有理数
        assertEquals("15431/100", WatermarkFormatter.exifAltitudeRational(-154.31))
        assertEquals("1", WatermarkFormatter.exifAltitudeRef(-154.31))
        assertEquals("0", WatermarkFormatter.exifAltitudeRef(8848.86))
        assertEquals("884886/100", WatermarkFormatter.exifAltitudeRational(8848.86))

        // 进位边界测试：接近整度不应出现 60 分或 6000 厘秒
        val boundary = WatermarkFormatter.toExifDmsRational(31.999999)
        assertFalse(boundary.contains(",60/1,"))
        assertFalse(boundary.contains(",6000/100"))
        assertEquals(3, WatermarkStyle.entries.size)
    }
}
