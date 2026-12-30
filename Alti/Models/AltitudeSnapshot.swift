import CoreLocation
import Foundation

/// 地图选点查询结果
struct PinElevationQuery: Equatable, Sendable {
    let latitude: Double
    let longitude: Double
    let elevationMeters: Double
    let providerName: String
    let fetchedAt: Date

    var coordinate: CLLocationCoordinate2D {
        CLLocationCoordinate2D(latitude: latitude, longitude: longitude)
    }
}

/// 某一时刻的传感器综合快照
struct AltitudeSnapshot: Equatable, Sendable {
    /// 展示用的主海拔（米）
    var displayAltitudeMeters: Double?
    /// 当前主海拔的数据源
    var source: AltitudeSource = .acquiring
    /// 当前估计垂直精度（米）
    var verticalAccuracyMeters: Double?

    /// 原始 GPS 海拔（米，MSL）
    var gpsAltitudeMeters: Double?
    /// GPS 垂直精度（米，< 0 表示无效）
    var gpsVerticalAccuracyMeters: Double?
    /// GPS 水平精度（米）
    var horizontalAccuracyMeters: Double?
    /// 当前经纬度
    var latitude: Double?
    var longitude: Double?
    /// 真北 / 磁北航向（0~360°）
    var headingDegrees: Double?

    /// 气压计实时大气压（hPa / mbar）
    var pressureHPa: Double?
    /// 本次会话气压计相对高度变化（米）
    var relativeAltitudeMeters: Double?
    /// CoreMotion 绝对海拔（iOS 15+）
    var absoluteBarometerAltitudeMeters: Double?
    var absoluteBarometerAccuracyMeters: Double?

    /// 地图 DEM 地形地面高程（米）
    var terrainElevationMeters: Double?
    var terrainProviderName: String?
    var terrainUpdatedAt: Date?

    /// 离地高度估算 AGL（当前海拔 - 地面地形高程），适合查看楼层高度或飞行高度
    var heightAboveGroundMeters: Double? {
        guard let current = displayAltitudeMeters,
              let ground = terrainElevationMeters else {
            return nil
        }
        return current - ground
    }

    var accuracyTier: AccuracyTier {
        AccuracyTier.from(verticalAccuracyMeters: verticalAccuracyMeters)
    }

    var coordinate: CLLocationCoordinate2D? {
        guard let latitude, let longitude else { return nil }
        return CLLocationCoordinate2D(latitude: latitude, longitude: longitude)
    }
}
