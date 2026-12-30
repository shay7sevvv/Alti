package com.alti.android.data

import com.alti.android.model.CalibrationState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 国际标准大气气压高度公式、QNH 反推、低通滤波与地理距离计算（纯函数，与 iOS 端数学口径完全一致）
 */
object AltitudeMath {
    const val STANDARD_SEA_LEVEL_PRESSURE_HPA = 1013.25
    private const val SCALE_HEIGHT_METERS = 44330.0
    private const val BAROMETRIC_EXPONENT = 0.19029495
    private const val INVERSE_BAROMETRIC_EXPONENT = 5.255

    /** 根据实测气压 P 与海平面参考气压 P0 (QNH) 计算气压海拔（米） */
    fun barometricAltitudeMeters(
        pressureHPa: Double,
        seaLevelPressureHPa: Double = STANDARD_SEA_LEVEL_PRESSURE_HPA
    ): Double? {
        if (pressureHPa <= 0.0 || seaLevelPressureHPa <= 0.0) return null
        val ratio = pressureHPa / seaLevelPressureHPa
        return SCALE_HEIGHT_METERS * (1.0 - ratio.pow(BAROMETRIC_EXPONENT))
    }

    /** 根据已知海拔与当前实测气压反推当地海平面参考气压 QNH (hPa) */
    fun inferredSeaLevelPressureHPa(
        pressureHPa: Double,
        knownAltitudeMeters: Double
    ): Double? {
        if (pressureHPa <= 0.0 || knownAltitudeMeters >= SCALE_HEIGHT_METERS) return null
        val base = 1.0 - (knownAltitudeMeters / SCALE_HEIGHT_METERS)
        if (base <= 0.0) return null
        return pressureHPa / base.pow(INVERSE_BAROMETRIC_EXPONENT)
    }

    /** 使用校准锚点与当前标准气压高度的相对差值计算融合海拔 */
    fun fusedAltitudeMeters(
        calibration: CalibrationState,
        currentPressureAltitudeMeters: Double
    ): Double {
        val delta = currentPressureAltitudeMeters - calibration.anchorPressureAltitudeMeters
        return calibration.referenceAltitudeMeters + delta
    }

    /** 一阶指数低通滤波（抑制 GPS 垂直抖动） */
    fun lowPassFilter(previous: Double?, incoming: Double, alpha: Double = 0.35): Double {
        if (previous == null) return incoming
        val clamped = min(max(alpha, 0.0), 1.0)
        return previous + clamped * (incoming - previous)
    }

    /** 按 GPS 垂直精度动态衰减滤波权重，精度越差越强阻尼 */
    fun adaptiveGpsAlpha(verticalAccuracyMeters: Double?): Double {
        val acc = verticalAccuracyMeters ?: return 0.12
        return when {
            acc <= 8.0 -> 0.40
            acc <= 20.0 -> 0.22
            acc <= 35.0 -> 0.12
            else -> 0.06
        }
    }

    /** 死区防抖：微小抖动不触发显示数值来回跳动 */
    fun stabilizeWithDeadband(previous: Double?, incoming: Double, deadbandMeters: Double = 0.6): Double {
        if (previous == null) return incoming
        return if (kotlin.math.abs(incoming - previous) < deadbandMeters) previous else incoming
    }

    /** Haversine 球面距离（米） */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadius = 6_371_000.0
        val dLat = (lat2 - lat1) * PI / 180.0
        val dLon = (lon2 - lon1) * PI / 180.0
        val rLat1 = lat1 * PI / 180.0
        val rLat2 = lat2 * PI / 180.0
        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2.0) * sin(dLon / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
        return earthRadius * c
    }

    /** 将 0~360° 航向角转为中文 8 方位 */
    fun cardinalDirection(degrees: Double): String {
        val normalized = ((degrees % 360.0) + 360.0) % 360.0
        val labels = arrayOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")
        val index = (((normalized + 22.5) / 45.0).toInt()) % 8
        return labels[index]
    }
}
