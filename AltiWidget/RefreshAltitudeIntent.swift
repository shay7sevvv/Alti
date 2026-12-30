import AppIntents
import CoreLocation
import Foundation
import WidgetKit

/// iOS 17+ 交互式小组件按钮意图：
/// 仅在用户点击小组件右上角「刷新」时执行一次单次定位（最多 7 秒拿完即停）+ 地形 DEM 兜底，平时 0 后台耗电。
struct RefreshAltitudeIntent: AppIntent {
    static var title: LocalizedStringResource = "刷新当前海拔"
    static var description = IntentDescription("执行单次定位并更新桌面小组件海拔数值（无后台常驻耗电）。")

    func perform() async throws -> some IntentResult {
        let existing = WidgetSharedStore.load()
        let fetcher = await SingleShotLocationFetcher()

        guard let location = await fetcher.fetchOnce(timeoutSeconds: 7.0) else {
            let note = existing.altitudeMeters != nil ? "已保留上次缓存" : "请先打开 App 授权定位"
            let unchanged = WidgetAltitudePayload(
                altitudeMeters: existing.altitudeMeters,
                unitRawValue: existing.unitRawValue,
                sourceTitle: existing.sourceTitle,
                accuracyMeters: existing.accuracyMeters,
                gpsAltitudeMeters: existing.gpsAltitudeMeters,
                terrainElevationMeters: existing.terrainElevationMeters,
                updatedAt: existing.updatedAt,
                statusNote: note
            )
            WidgetSharedStore.save(unchanged)
            WidgetCenter.shared.reloadAllTimelines()
            return .result()
        }

        let gpsAcc = location.verticalAccuracy
        let hasReliableGPS = gpsAcc >= 0 && gpsAcc <= 35.0
        let elevationService = RemoteElevationService()
        let terrain = try? await elevationService.fetchElevation(
            latitude: location.coordinate.latitude,
            longitude: location.coordinate.longitude,
            forceRefresh: false
        )

        let resolved: WidgetAltitudePayload
        if hasReliableGPS {
            resolved = WidgetAltitudePayload(
                altitudeMeters: location.altitude,
                unitRawValue: existing.unitRawValue,
                sourceTitle: "GPS 卫星",
                accuracyMeters: gpsAcc,
                gpsAltitudeMeters: location.altitude,
                terrainElevationMeters: terrain?.elevationMeters,
                updatedAt: Date(),
                statusNote: nil
            )
        } else if let terrain {
            resolved = WidgetAltitudePayload(
                altitudeMeters: terrain.elevationMeters,
                unitRawValue: existing.unitRawValue,
                sourceTitle: "地形高程",
                accuracyMeters: 10.0,
                gpsAltitudeMeters: gpsAcc >= 0 ? location.altitude : nil,
                terrainElevationMeters: terrain.elevationMeters,
                updatedAt: Date(),
                statusNote: "室内地形高程"
            )
        } else if gpsAcc >= 0 {
            resolved = WidgetAltitudePayload(
                altitudeMeters: location.altitude,
                unitRawValue: existing.unitRawValue,
                sourceTitle: "GPS 卫星",
                accuracyMeters: gpsAcc,
                gpsAltitudeMeters: location.altitude,
                terrainElevationMeters: nil,
                updatedAt: Date(),
                statusNote: "离线弱信号"
            )
        } else {
            resolved = WidgetAltitudePayload(
                altitudeMeters: existing.altitudeMeters,
                unitRawValue: existing.unitRawValue,
                sourceTitle: existing.sourceTitle,
                accuracyMeters: existing.accuracyMeters,
                gpsAltitudeMeters: existing.gpsAltitudeMeters,
                terrainElevationMeters: existing.terrainElevationMeters,
                updatedAt: existing.updatedAt,
                statusNote: "暂无高度信号"
            )
        }

        WidgetSharedStore.save(resolved)
        WidgetCenter.shared.reloadAllTimelines()
        return .result()
    }
}

/// 省电单次定位抓取器：调用 `requestLocation()` 后拿完即释放，不开启持续更新
@MainActor
private final class SingleShotLocationFetcher: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var continuation: CheckedContinuation<CLLocation?, Never>?

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
    }

    func fetchOnce(timeoutSeconds: Double) async -> CLLocation? {
        let auth = manager.authorizationStatus
        guard auth == .authorizedWhenInUse || auth == .authorizedAlways else {
            return nil
        }

        return await withCheckedContinuation { cont in
            self.continuation = cont
            manager.requestLocation()

            Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(timeoutSeconds * 1_000_000_000))
                self?.finish(with: self?.manager.location)
            }
        }
    }

    private func finish(with location: CLLocation?) {
        guard let cont = continuation else { return }
        continuation = nil
        manager.stopUpdatingLocation()
        cont.resume(returning: location)
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        let latest = locations.last
        Task { @MainActor [weak self] in
            self?.finish(with: latest)
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        let cached = manager.location
        Task { @MainActor [weak self] in
            self?.finish(with: cached)
        }
    }
}
