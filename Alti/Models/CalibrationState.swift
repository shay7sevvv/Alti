import Foundation

/// 气压计校准来源
enum CalibrationMethod: String, Codable, Sendable {
    case terrainDEM       // 用地图 DEM 地形高程校准
    case gpsLock          // 用高精度 GPS 读数校准
    case manualAltitude   // 用户手动输入已知海拔（如山顶标牌）
    case manualQNH        // 用户手动设置海平面参考气压 (hPa)

    var label: String {
        switch self {
        case .terrainDEM: return "地形高程校准"
        case .gpsLock: return "GPS 锚定校准"
        case .manualAltitude: return "手动海拔校准"
        case .manualQNH: return "QNH 气压校准"
        }
    }
}

/// 气压计融合基准状态
struct CalibrationState: Equatable, Codable, Sendable {
    /// 标定时的基准海拔（米）
    var referenceAltitudeMeters: Double
    /// 标定时气压计报告的相对高度读数（米），后续高度 = referenceAltitude + (currentRelative - anchorRelative)
    var anchorRelativeAltitudeMeters: Double
    /// 标定时的本地实测气压（hPa），可选
    var anchorPressureHPa: Double?
    /// 推算或设定的海平面参考气压 QNH（hPa），标准值为 1013.25 hPa
    var seaLevelPressureHPa: Double
    /// 校准方式
    var method: CalibrationMethod
    /// 校准时间
    var timestamp: Date

    static let standardSeaLevelPressureHPa: Double = 1013.25
}
