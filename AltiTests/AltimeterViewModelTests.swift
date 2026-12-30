import Foundation
import XCTest
@testable import Alti

@MainActor
final class AltimeterViewModelTests: XCTestCase {
    func testBarometerFusionTracksRelativeClimbAfterManualCalibration() {
        let location = StubLocationService()
        let barometer = StubBarometerService()
        let elevation = StubElevationService(meters: 500.0)
        let defaults = UserDefaults(suiteName: "AltiTests.\(UUID().uuidString)")!

        let vm = AltimeterViewModel(
            locationService: location,
            barometerService: barometer,
            elevationService: elevation,
            userDefaults: defaults
        )

        // 气压计初始读数：相对 0m，气压 955 hPa
        vm.handleRelativeBarometerUpdate(
            BarometerRelativeReading(relativeAltitudeMeters: 0.0, pressureHPa: 955.0, timestamp: Date())
        )
        // 手动标定为 520m
        vm.calibrateManually(altitudeMeters: 520.0)
        XCTAssertEqual(vm.snapshot.displayAltitudeMeters ?? 0, 520.0, accuracy: 0.01)
        XCTAssertEqual(vm.snapshot.source, .fusedBarometer)

        // 爬楼上升 12.5m
        vm.handleRelativeBarometerUpdate(
            BarometerRelativeReading(relativeAltitudeMeters: 12.5, pressureHPa: 953.5, timestamp: Date())
        )
        XCTAssertEqual(vm.snapshot.displayAltitudeMeters ?? 0, 532.5, accuracy: 0.01)
        XCTAssertEqual(vm.relativeChangeSinceAnchorMeters ?? 0, 12.5, accuracy: 0.01)
    }

    func testHeightAboveGroundCalculationRespectsAccuracyGate() {
        var reliable = AltitudeSnapshot()
        reliable.displayAltitudeMeters = 152.0
        reliable.source = .fusedBarometer
        reliable.verticalAccuracyMeters = 3.5
        reliable.terrainElevationMeters = 100.0
        XCTAssertEqual(reliable.heightAboveGroundMeters ?? 0, 52.0, accuracy: 0.01)

        var noisy = AltitudeSnapshot()
        noisy.displayAltitudeMeters = 13.2
        noisy.source = .gpsOnly
        noisy.verticalAccuracyMeters = 101.0
        noisy.terrainElevationMeters = 4.0
        XCTAssertNil(noisy.heightAboveGroundMeters)
    }
}

@MainActor
private final class StubLocationService: LocationServiceProtocol {
    var authorizationState: LocationAuthorizationState = .authorized
    var onAuthorizationChange: ((LocationAuthorizationState) -> Void)?
    var onLocationUpdate: ((LocationReading) -> Void)?
    var onHeadingUpdate: ((Double) -> Void)?
    var onError: ((String) -> Void)?
    func requestAuthorization() {}
    func startUpdating() {}
    func stopUpdating() {}
}

@MainActor
private final class StubBarometerService: BarometerServiceProtocol {
    var availability = BarometerAvailability(relativeAvailable: true, absoluteAvailable: false, isAuthorized: true)
    var onRelativeUpdate: ((BarometerRelativeReading) -> Void)?
    var onAbsoluteUpdate: ((BarometerAbsoluteReading) -> Void)?
    var onError: ((String) -> Void)?
    func startUpdating() {}
    func stopUpdating() {}
}

private struct StubElevationService: ElevationServiceProtocol {
    let meters: Double
    func fetchElevation(latitude: Double, longitude: Double, forceRefresh: Bool) async throws -> ElevationResult {
        ElevationResult(elevationMeters: meters, providerName: "Stub", fetchedAt: Date())
    }
}
