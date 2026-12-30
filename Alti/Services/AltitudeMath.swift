import Foundation

/// 气压高度计算、QNH 反算、平滑滤波与地理距离工具（纯函数，便于单元测试）
enum AltitudeMath {
    /// 国际标准海平面气压 (hPa)
    static let standardSeaLevelPressureHPa: Double = 1013.25
    /// 国际标准大气对流层公式常量
    private static let scaleHeightMeters: Double = 44330.0
    private static let barometricExponent: Double = 0.19029495
    private static let inverseBarometricExponent: Double = 5.255

    /// 根据本地实测气压与海平面参考气压 (QNH) 计算气压海拔（米）
    /// 公式: h = 44330 * (1 - (P / P0)^0.19029495)
    static func barometricAltitudeMeters(
        pressureHPa: Double,
        seaLevelPressureHPa: Double = standardSeaLevelPressureHPa
    ) -> Double? {
        guard pressureHPa > 0, seaLevelPressureHPa > 0 else { return nil }
        let ratio = pressureHPa / seaLevelPressureHPa
        return scaleHeightMeters * (1.0 - pow(ratio, barometricExponent))
    }

    /// 已知当前精准海拔与当前实测气压，反推当地海平面参考气压 QNH（hPa）
    /// 公式: P0 = P / (1 - h / 44330)^5.255
    static func inferredSeaLevelPressureHPa(
        pressureHPa: Double,
        knownAltitudeMeters: Double
    ) -> Double? {
        guard pressureHPa > 0, knownAltitudeMeters < scaleHeightMeters else { return nil }
        let base = 1.0 - (knownAltitudeMeters / scaleHeightMeters)
        guard base > 0 else { return nil }
        return pressureHPa / pow(base, inverseBarometricExponent)
    }

    /// 使用校准锚点与气压计相对高度变化计算融合海拔
    static func fusedAltitudeMeters(
        calibration: CalibrationState,
        currentRelativeAltitudeMeters: Double
    ) -> Double {
        let delta = currentRelativeAltitudeMeters - calibration.anchorRelativeAltitudeMeters
        return calibration.referenceAltitudeMeters + delta
    }

    /// 一阶低通指数平滑（用于抑制 GPS 垂直跳动）
    static func lowPassFilter(previous: Double?, incoming: Double, alpha: Double = 0.35) -> Double {
        guard let previous else { return incoming }
        let clampedAlpha = min(max(alpha, 0.0), 1.0)
        return previous + clampedAlpha * (incoming - previous)
    }

    /// 计算两点间球面距离（米，Haversine 公式）
    static func distanceMeters(
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ) -> Double {
        let earthRadius = 6_371_000.0
        let dLat = (lat2 - lat1) * .pi / 180.0
        let dLon = (lon2 - lon1) * .pi / 180.0
        let rLat1 = lat1 * .pi / 180.0
        let rLat2 = lat2 * .pi / 180.0

        let a = sin(dLat / 2) * sin(dLat / 2)
            + cos(rLat1) * cos(rLat2) * sin(dLon / 2) * sin(dLon / 2)
        let c = 2 * atan2(sqrt(a), sqrt(max(0, 1 - a)))
        return earthRadius * c
    }

    /// 将 0~360° 航向角转为中文 8 方位
    static func cardinalDirection(for degrees: Double) -> String {
        let normalized = ((degrees.truncatingRemainder(dividingBy: 360)) + 360)
            .truncatingRemainder(dividingBy: 360)
        let directions = ["北", "东北", "东", "东南", "南", "西南", "西", "西北"]
        let index = Int(((normalized + 22.5) / 45.0).truncatingRemainder(dividingBy: 8.0))
        return directions[index]
    }
}
