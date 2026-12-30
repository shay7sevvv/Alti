import CoreMotion
import Foundation

/// 相对气压计单次读数
struct BarometerRelativeReading: Equatable, Sendable {
    /// 相对启动时刻的高度变化（米）
    let relativeAltitudeMeters: Double
    /// 实时大气压（hPa / mbar）
    let pressureHPa: Double
    let timestamp: Date
}

/// CoreMotion 绝对海拔读数（iOS 15+ 硬件融合）
struct BarometerAbsoluteReading: Equatable, Sendable {
    let altitudeMeters: Double
    let accuracyMeters: Double
    let precisionMeters: Double
    let timestamp: Date
}

/// 气压计硬件支持情况
struct BarometerAvailability: Equatable, Sendable {
    let relativeAvailable: Bool
    let absoluteAvailable: Bool
    let isAuthorized: Bool
}

@MainActor
protocol BarometerServiceProtocol: AnyObject {
    var availability: BarometerAvailability { get }
    var onRelativeUpdate: ((BarometerRelativeReading) -> Void)? { get set }
    var onAbsoluteUpdate: ((BarometerAbsoluteReading) -> Void)? { get set }
    var onError: ((String) -> Void)? { get set }

    func startUpdating()
    func stopUpdating()
}

/// 真机 CoreMotion CMAltimeter 服务
@MainActor
final class CoreMotionBarometerService: BarometerServiceProtocol {
    private let altimeter = CMAltimeter()
    private var isRunning = false

    var onRelativeUpdate: ((BarometerRelativeReading) -> Void)?
    var onAbsoluteUpdate: ((BarometerAbsoluteReading) -> Void)?
    var onError: ((String) -> Void)?

    var availability: BarometerAvailability {
        let auth = CMAltimeter.authorizationStatus()
        let allowed = (auth == .authorized || auth == .notDetermined)
        return BarometerAvailability(
            relativeAvailable: CMAltimeter.isRelativeAltitudeAvailable(),
            absoluteAvailable: CMAltimeter.isAbsoluteAltitudeAvailable(),
            isAuthorized: allowed
        )
    }

    func startUpdating() {
        guard !isRunning else { return }
        isRunning = true

        if CMAltimeter.isRelativeAltitudeAvailable() {
            altimeter.startRelativeAltitudeUpdates(to: .main) { [weak self] data, error in
                if let error {
                    let message = error.localizedDescription
                    Task { @MainActor [weak self] in
                        self?.onError?(message)
                    }
                    return
                }
                guard let data else { return }
                // CMAltitudeData.pressure 单位是 kPa，乘以 10 转换为标准气象单位 hPa (mbar)
                let reading = BarometerRelativeReading(
                    relativeAltitudeMeters: data.relativeAltitude.doubleValue,
                    pressureHPa: data.pressure.doubleValue * 10.0,
                    timestamp: Date()
                )
                Task { @MainActor [weak self] in
                    self?.onRelativeUpdate?(reading)
                }
            }
        }

        if CMAltimeter.isAbsoluteAltitudeAvailable() {
            altimeter.startAbsoluteAltitudeUpdates(to: .main) { [weak self] data, error in
                if let error {
                    let message = error.localizedDescription
                    Task { @MainActor [weak self] in
                        self?.onError?(message)
                    }
                    return
                }
                guard let data else { return }
                let reading = BarometerAbsoluteReading(
                    altitudeMeters: data.altitude,
                    accuracyMeters: data.accuracy,
                    precisionMeters: data.precision,
                    timestamp: Date()
                )
                Task { @MainActor [weak self] in
                    self?.onAbsoluteUpdate?(reading)
                }
            }
        }
    }

    func stopUpdating() {
        guard isRunning else { return }
        isRunning = false
        altimeter.stopRelativeAltitudeUpdates()
        if CMAltimeter.isAbsoluteAltitudeAvailable() {
            altimeter.stopAbsoluteAltitudeUpdates()
        }
    }
}

/// 模拟器 / 预览用的气压计模拟服务
@MainActor
final class SimulatedBarometerService: BarometerServiceProtocol {
    var onRelativeUpdate: ((BarometerRelativeReading) -> Void)?
    var onAbsoluteUpdate: ((BarometerAbsoluteReading) -> Void)?
    var onError: ((String) -> Void)?

    var availability: BarometerAvailability {
        BarometerAvailability(relativeAvailable: true, absoluteAvailable: true, isAuthorized: true)
    }

    private var timer: Timer?
    private var tick: Int = 0

    func startUpdating() {
        stopUpdating()
        emitTick()
        timer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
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
        let relativeDelta = Double(tick) * 0.25
        let simulatedAltitude = 557.2 + relativeDelta
        // 约每上升 8.5 米气压下降 1 hPa
        let pressure = 948.4 - (relativeDelta / 8.5)

        onRelativeUpdate?(
            BarometerRelativeReading(
                relativeAltitudeMeters: relativeDelta,
                pressureHPa: pressure,
                timestamp: Date()
            )
        )
        onAbsoluteUpdate?(
            BarometerAbsoluteReading(
                altitudeMeters: simulatedAltitude,
                accuracyMeters: 3.1,
                precisionMeters: 0.4,
                timestamp: Date()
            )
        )
    }
}
