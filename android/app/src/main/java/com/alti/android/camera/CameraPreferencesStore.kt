package com.alti.android.camera

import android.content.Context

/** 水印相机持久化偏好配置（打开相机自动延续用户上次选择） */
data class CameraWatermarkPrefs(
    val style: WatermarkStyle = WatermarkStyle.MINIMAL_OVERLAY,
    val showPlaceName: Boolean = true,
    val showTimestamp: Boolean = true,
    val showHeading: Boolean = true,
    val customNote: String = "",
    val mirrorFrontPhoto: Boolean = true
)

object CameraPreferencesStore {
    private const val PREFS_NAME = "alti_camera_prefs"
    private const val KEY_STYLE = "style"
    private const val KEY_SHOW_PLACE = "show_place_name"
    private const val KEY_SHOW_TIME = "show_timestamp"
    private const val KEY_SHOW_HEADING = "show_heading"
    private const val KEY_CUSTOM_NOTE = "custom_note"
    private const val KEY_MIRROR_FRONT = "mirror_front_photo"

    fun load(context: Context): CameraWatermarkPrefs {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val styleName = prefs.getString(KEY_STYLE, WatermarkStyle.MINIMAL_OVERLAY.name)
        val style = runCatching {
            WatermarkStyle.valueOf(styleName ?: WatermarkStyle.MINIMAL_OVERLAY.name)
        }.getOrDefault(WatermarkStyle.MINIMAL_OVERLAY)
        return CameraWatermarkPrefs(
            style = style,
            showPlaceName = prefs.getBoolean(KEY_SHOW_PLACE, true),
            showTimestamp = prefs.getBoolean(KEY_SHOW_TIME, true),
            showHeading = prefs.getBoolean(KEY_SHOW_HEADING, true),
            customNote = prefs.getString(KEY_CUSTOM_NOTE, "") ?: "",
            mirrorFrontPhoto = prefs.getBoolean(KEY_MIRROR_FRONT, true)
        )
    }

    fun save(context: Context, state: CameraWatermarkPrefs) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_STYLE, state.style.name)
            .putBoolean(KEY_SHOW_PLACE, state.showPlaceName)
            .putBoolean(KEY_SHOW_TIME, state.showTimestamp)
            .putBoolean(KEY_SHOW_HEADING, state.showHeading)
            .putString(KEY_CUSTOM_NOTE, state.customNote.take(WatermarkFormatter.MAX_NOTE_LENGTH))
            .putBoolean(KEY_MIRROR_FRONT, state.mirrorFrontPhoto)
            .apply()
    }
}
