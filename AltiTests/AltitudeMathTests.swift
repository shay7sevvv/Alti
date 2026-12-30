import XCTest
@testable import Alti

final class AltitudeMathTests: XCTestCase {
    func testStandardSeaLevelPressureGivesZeroAltitude() throws {
        let altitude = try XCTUnwrap(
            AltitudeMath.barometricAltitudeMeters(
                pressureHPa: 1013.25,
                seaLevelPressureHPa: 1013.25
            )
        )
        XCTAssertEqual(altitude, 0.0, accuracy: 0.01)
    }

    func testBarometricAltitudeAndQNHInverseRoundTrip() throws {
        let knownAltitude = 1480.0
        let trueQNH = 1018.4
        // 约 850 hPa 附近
        let pressure = trueQNH * pow(1.0 - (knownAltitude / 44330.0), 5.255)

        let computedAlt = try XCTUnwrap(
            AltitudeMath.barometricAltitudeMeters(
                pressureHPa: pressure,
                seaLevelPressureHPa: trueQNH
            )
        )
        XCTAssertEqual(computedAlt, knownAltitude, accuracy: 0.5)

        let inferredQNH = try XCTUnwrap(
            AltitudeMath.inferredSeaLevelPressureHPa(
                pressureHPa: pressure,
                knownAltitudeMeters: knownAltitude
            )
        )
        XCTAssertEqual(inferredQNH, trueQNH, accuracy: 0.05)
    }

    func testUnitConversions() {
        let meters = 1000.0
        let feet = AltitudeUnit.feet.convert(meters: meters)
        XCTAssertEqual(feet, 3280.84, accuracy: 0.05)
        XCTAssertEqual(AltitudeUnit.feet.toMeters(feet), meters, accuracy: 0.01)
    }

    func testCoordinateDMSFormatting() {
        let formatted = CoordinateFormat.dms.format(latitude: 39.9042, longitude: 116.4074)
        XCTAssertTrue(formatted.contains("39°54′"))
        XCTAssertTrue(formatted.contains("N"))
        XCTAssertTrue(formatted.contains("116°24′"))
        XCTAssertTrue(formatted.contains("E"))
    }

    func testCardinalDirectionMapping() {
        XCTAssertEqual(AltitudeMath.cardinalDirection(for: 0), "北")
        XCTAssertEqual(AltitudeMath.cardinalDirection(for: 90), "东")
        XCTAssertEqual(AltitudeMath.cardinalDirection(for: 180), "南")
        XCTAssertEqual(AltitudeMath.cardinalDirection(for: 270), "西")
        XCTAssertEqual(AltitudeMath.cardinalDirection(for: 315), "西北")
    }
}
