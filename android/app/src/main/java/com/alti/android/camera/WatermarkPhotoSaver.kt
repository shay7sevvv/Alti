package com.alti.android.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedWatermarkPhoto(
    val uri: Uri,
    val displayName: String,
    val thumbnail: Bitmap
)

/**
 * 将带水印成片写入系统相册（Pictures/Alti），并注入标准 WGS-84 EXIF 经纬度与海拔标签：
 * - 先写入缓存临时文件并用 ExifInterface 写入 EXIF（规避各厂商 ROM 对 MediaStore FileDescriptor seek 的兼容问题）；
 * - Android 10+ 通过 MediaStore + IS_PENDING 原子提交，无需存储权限弹窗；
 * - 自动清理临时文件。
 */
object WatermarkPhotoSaver {

    fun saveToGallery(
        context: Context,
        bitmap: Bitmap,
        payload: WatermarkPayload,
        jpegQuality: Int = 93
    ): SavedWatermarkPhoto {
        val appContext = context.applicationContext
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
            .format(Date(payload.capturedAtMillis))
        val fileName = "Alti_$timestamp.jpg"

        val tempFile = File(appContext.cacheDir, "alti_capture_${System.nanoTime()}.jpg")
        try {
            FileOutputStream(tempFile).use { fos ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, fos)) {
                    "压缩水印照片失败"
                }
            }

            writeExifMetadata(tempFile, payload)

            val uri = insertIntoMediaStore(appContext, tempFile, fileName, payload.capturedAtMillis)
            val thumb = WatermarkBitmapRenderer.createThumbnail(bitmap)
            return SavedWatermarkPhoto(
                uri = uri,
                displayName = fileName,
                thumbnail = thumb
            )
        } finally {
            tempFile.delete()
        }
    }

    private fun writeExifMetadata(jpegFile: File, payload: WatermarkPayload) {
        runCatching {
            val exif = ExifInterface(jpegFile.absolutePath)
            val exifDate = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
                .format(Date(payload.capturedAtMillis))
            exif.setAttribute(ExifInterface.TAG_DATETIME, exifDate)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifDate)
            exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, exifDate)
            exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Alti")

            val lat = payload.latitude
            val lon = payload.longitude
            if (lat != null && lon != null) {
                exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, WatermarkFormatter.toExifDmsRational(lat))
                exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, WatermarkFormatter.exifLatitudeRef(lat))
                exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, WatermarkFormatter.toExifDmsRational(lon))
                exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, WatermarkFormatter.exifLongitudeRef(lon))
            }

            val alt = payload.altitudeMeters
            if (alt != null) {
                exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, WatermarkFormatter.exifAltitudeRational(alt))
                exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF, WatermarkFormatter.exifAltitudeRef(alt))
            }

            exif.saveAttributes()
        }
    }

    private fun insertIntoMediaStore(
        context: Context,
        sourceFile: File,
        fileName: String,
        capturedAtMillis: Long
    ): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_TAKEN, capturedAtMillis)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Alti")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val uri = requireNotNull(resolver.insert(collection, values)) {
            "无法在系统相册中创建照片记录"
        }

        try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("无法打开系统相册写入流")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }
            return uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }
}
