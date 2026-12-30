import CoreLocation
import Foundation

/// 位置权限状态
enum LocationAuthorizationState: Equatable, Sendable {
    case notDetermined
    case authorized
    case denied
    case restricted

    init(status: CLAuthorizationStatus) {
        switch status {
        case .notDetermined:
            self = .notDetermined
        case .authorizedWhenInUse, .authorizedAlways:
            self = .authorized
        case .denied:
            self = .denied
        case .restricted:
            self = .restricted
        @unknown default:
            self = .denied
        }
    }
}

/// 单次 GPS 定位读数（Sendable 值类型）
struct LocationReading: Equatable, Sendable {
    let latitude: Double
    let longitude: Double
    let altitudeMeters: Double
    let verticalAccuracyMeters: Double
    let horizontalAccuracyMeters: Double
    let timestamp: Date

    var hasValidVerticalFix: Bool {
        verticalAccuracyMeters >= 0
    }
}

@MainActor
protocol LocationServiceProtocol: AnyObject {
    var authorizationState: LocationAuthorizationState { get }
    var onAuthorizationChange: ((LocationAuthorizationState) -> Void)? { get set }
    var onLocationUpdate: ((LocationReading) -> Void)? { get set }
    var onHeadingUpdate: ((Double) -> Void)? { get set }
    var onError: ((String) -> Void)? { get set }

    func requestAuthorization()
    func startUpdating()
    func stopUpdating()
}

/// 真机 CoreLocation 服务实现（GPS 海拔 + 指南针航向）
@MainActor
final class CoreLocationService: NSObject, LocationServiceProtocol {
    private let manager: CLLocationManager

    var onAuthorizationChange: ((LocationAuthorizationState) -> Void)?
    var onLocationUpdate: ((LocationReading) -> Void)?
    var onHeadingUpdate: ((Double) -> Void)?
    var onError: ((String) -> Void)?

    var authorizationState: LocationAuthorizationState {
        LocationAuthorizationState(status: manager.authorizationStatus)
    }

    override init() {
        self.manager = CLLocationManager()
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = kCLDistanceFilterNone
        manager.activityType = .fitness
    }

    func requestAuthorization() {
        manager.requestWhenInUseAuthorization()
    }

    func startUpdating() {
        let status = manager.authorizationStatus
        if status == .notDetermined {
            manager.requestWhenInUseAuthorization()
        }
        manager.startUpdatingLocation()
        if CLLocationManager.headingAvailable() {
            manager.headingFilter = 1.0
            manager.startUpdatingHeading()
        }
    }

    func stopUpdating() {
        manager.stopUpdatingLocation()
        if CLLocationManager.headingAvailable() {
            manager.stopUpdatingHeading()
        }
    }
}

extension CoreLocationService: CLLocationManagerDelegate {
    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let state = LocationAuthorizationState(status: manager.authorizationStatus)
        Task { @MainActor [weak self] in
            self?.onAuthorizationChange?(state)
            if state == .authorized {
                self?.startUpdating()
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let latest = locations.last else { return }
        let reading = LocationReading(
            latitude: latest.coordinate.latitude,
            longitude: latest.coordinate.longitude,
            altitudeMeters: latest.altitude,
            verticalAccuracyMeters: latest.verticalAccuracy,
            horizontalAccuracyMeters: latest.horizontalAccuracy,
            timestamp: latest.timestamp
        )
        Task { @MainActor [weak self] in
            self?.onLocationUpdate?(reading)
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateHeading newHeading: CLHeading) {
        let degrees = newHeading.trueHeading >= 0 ? newHeading.trueHeading : newHeading.magneticHeading
        guard degrees >= 0 else { return }
        Task { @MainActor [weak self] in
            self?.onHeadingUpdate?(degrees)
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        let nsError = error as NSError
        // locationUnknown 是短暂的搜星中状态，不需要报错打扰用户
        if nsError.domain == kCLErrorDomain && nsError.code == CLError.locationUnknown.rawValue {
            return
        }
        let message = error.localizedDescription
        Task { @MainActor [weak self] in
            self?.onError?(message)
        }
    }
}

/// 模拟器 / SwiftUI 预览专用的模拟定位服务（模拟北京香山登山场景）
@MainActor
final class SimulatedLocationService: LocationServiceProtocol {
    var authorizationState: LocationAuthorizationState = .authorized
    var onAuthorizationChange: ((LocationAuthorizationState) -> Void)?
    var onLocationUpdate: ((LocationReading) -> Void)?
    var onHeadingUpdate: ((Double) -> Void)?
    var onError: ((String) -> Void)?

    private var timer: Timer?
    private var tick: Int = 0

    func requestAuthorization() {
        authorizationState = .authorized
        onAuthorizationChange?(.authorized)
    }

    func startUpdating() {
        stopUpdating()
        emitTick()
        timer = Timer.scheduledTimer(withTimeInterval: 1.5, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.emitTick()
            }
        }
    }

    func stopUpdating() {
        timer?.invalidate()
        timer = nil
    }

    private func emitTick() {
        tick += 1
        let drift = sin(Double(tick) * 0.25) * 1.4
        let climb = Double(tick) * 0.35
        let reading = LocationReading(
            latitude: 39.9912 + Double(tick) * 0.00001,
            longitude: 116.1886 + Double(tick) * 0.000008,
            altitudeMeters: 557.4 + climb + drift,
            verticalAccuracyMeters: 4.2,
            horizontalAccuracyMeters: 5.0,
            timestamp: Date()
        )
        onLocationUpdate?(reading)
        onHeadingUpdate?((318.0 + sin(Double(tick) * 0.2) * 6.0).truncatingRemainder(dividingBy: 360.0))
    }
}
