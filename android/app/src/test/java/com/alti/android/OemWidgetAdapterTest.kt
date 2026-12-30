package com.alti.android

import com.alti.android.widget.DeviceOemFamily
import com.alti.android.widget.OemWidgetAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OemWidgetAdapterTest {

    @Test
    fun detectsAllMajorOemFamiliesAccurately() {
        assertEquals(DeviceOemFamily.COLOR_OS, OemWidgetAdapter.detectFamily("OPPO", "OPPO"))
        assertEquals(DeviceOemFamily.COLOR_OS, OemWidgetAdapter.detectFamily("OnePlus", "OnePlus"))
        assertEquals(DeviceOemFamily.COLOR_OS, OemWidgetAdapter.detectFamily("realme", "realme"))

        assertEquals(DeviceOemFamily.HYPER_OS, OemWidgetAdapter.detectFamily("Xiaomi", "Redmi"))
        assertEquals(DeviceOemFamily.HYPER_OS, OemWidgetAdapter.detectFamily("Xiaomi", "POCO"))

        assertEquals(DeviceOemFamily.ORIGIN_OS, OemWidgetAdapter.detectFamily("vivo", "vivo"))
        assertEquals(DeviceOemFamily.ORIGIN_OS, OemWidgetAdapter.detectFamily("vivo", "iQOO"))

        assertEquals(DeviceOemFamily.HARMONY_MAGIC_OS, OemWidgetAdapter.detectFamily("HUAWEI", "HUAWEI"))
        assertEquals(DeviceOemFamily.HARMONY_MAGIC_OS, OemWidgetAdapter.detectFamily("HONOR", "HONOR"))

        assertEquals(DeviceOemFamily.ONE_UI, OemWidgetAdapter.detectFamily("samsung", "samsung"))
        assertEquals(DeviceOemFamily.STANDARD_ANDROID, OemWidgetAdapter.detectFamily("Google", "google"))
    }

    @Test
    fun colorOsGuideExposesDirectAndroidWidgetPickerAndPermissionButton() {
        val guide = OemWidgetAdapter.guideFor(DeviceOemFamily.COLOR_OS)
        assertTrue(guide.supportsDirectAndroidWidgetPicker)
        assertNotNull(guide.permissionButtonLabel)
        assertTrue(guide.manualPath.contains("原生小组件"))
    }

    @Test
    fun standardAndroidAndOneUiNeedNoExtraPermissionButton() {
        val pixelGuide = OemWidgetAdapter.guideFor(DeviceOemFamily.STANDARD_ANDROID)
        assertFalse(pixelGuide.supportsDirectAndroidWidgetPicker)
        assertNull(pixelGuide.permissionButtonLabel)

        val samsungGuide = OemWidgetAdapter.guideFor(DeviceOemFamily.ONE_UI)
        assertFalse(samsungGuide.supportsDirectAndroidWidgetPicker)
        assertNull(samsungGuide.permissionButtonLabel)
    }
}
