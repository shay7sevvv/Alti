import Foundation

/// 当前主海拔数值的数据来源
enum AltitudeSource: String, Codable, Sendable {
    /// 气压计相对高度 + 已知基准点（地形高程 / 高精度 GPS / 手动标定）智能融合
    case fusedBarometer
    /// CoreMotion 绝对海拔（iOS 15+ 气压 + GPS 硬件融合）
    case absoluteBarometer
    /// 仅 GPS 卫星海拔
    case gpsOnly
    /// 地图 DEM 地形高程兜底（室内/无 GPS 垂直高度时）
    case terrainFallback
    /// 等待传感器数据
    case acquiring

    var title: String {
        switch self {
        case .fusedBarometer: return "气压融合"
        case .absoluteBarometer: return "硬件融合"
        case .gpsOnly: return "GPS 卫星"
        case .terrainFallback: return "地形高程"
        case .acquiring: return "定位中"
        }
    }

    var systemImage: String {
        switch self {
        case .fusedBarometer: return "gauge.with.needle"
        case .absoluteBarometer: return "sensor.tag.radiowaves.forward.fill"
        case .gpsOnly: return "location.fill"
        case .terrainFallback: return "mountain.2.fill"
        case .acquiring: return "dot.radiowaves.left.and.right"
        }
    }
}

/// 垂直精度等级，用于高对比度状态指示
enum AccuracyTier: String, Codable, Sendable {
    case high      // ≤ 8m
    case medium    // 8m ~ 25m
    case low       // > 25m
    case unknown

    static func from(verticalAccuracyMeters: Double?) -> AccuracyTier {
        guard let accuracy = verticalAccuracyMeters, accuracy >= 0 else {
            return .unknown
        }
        switch accuracy {
        case ...8: return .high
        case ...25: return .medium
        default: return .low
        }
    }

    var label: String {
        switch self {
        case .high: return "高精度"
        case .medium: return "中等精度"
        case .low: return "信号较弱"
        case .unknown: return "等待信号"
        }
    }
}
