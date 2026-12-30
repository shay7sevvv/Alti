import XCTest
@testable import Alti

final class WatermarkMetadataTests: XCTestCase {

    func testMetricFormattingAndFriendlyLabels() {
        let meta = WatermarkMetadata(
            altitudeMeters: 1248.4,
            unit: .meters,
            source: .terrainFallback,
            verticalAccuracyMeters: 5.0,
            latitude: 31.1572,
            longitude: 121.4864,
            coordinateFormat: .dms,
            headingDegrees: 142.0,
            capturedAt: Date(timeIntervalSince1970: 1_767_076_800),
            showTimestamp: true,
            showHeading: true
        )

        XCTAssertEqual(meta.altitudeNumberText, "1,248")
        XCTAssertEqual(meta.altitudeUnitSymbol, "m")
        XCTAssertEqual(meta.sourceLabel, "地形海拔")
        XCTAssertEqual(meta.compactAccuracyText, "±5.0m")
        XCTAssertEqual(meta.headingText, "142° 东南")
        XCTAssertEqual(meta.exifLatitudeRef, "N")
        XCTAssertEqual(meta.exifLongitudeRef, "E")
        XCTAssertEqual(meta.exifAltitudeRef, 0)
    }

    func testBelowSeaLevelAndOptionalToggles() {
        let meta = WatermarkMetadata(
            altitudeMeters: -154.3,
            unit: .feet,
            source: .gpsOnly,
            verticalAccuracyMeters: nil,
            latitude: -33.8688,
            longitude: -151.2093,
            coordinateFormat: .decimal,
            headingDegrees: 90.0,
            capturedAt: Date(timeIntervalSince1970: 1_767_076_800),
            showTimestamp: false,
            showHeading: false
        )

        XCTAssertEqual(meta.sourceLabel, "卫星海拔")
        XCTAssertEqual(meta.exifLatitudeRef, "S")
        XCTAssertEqual(meta.exifLongitudeRef, "W")
        XCTAssertEqual(meta.exifAltitudeRef, 1)
        XCTAssertNil(meta.timestampText)
        XCTAssertNil(meta.headingText)
        XCTAssertEqual(meta.metaLine, "卫星海拔")
        XCTAssertEqual(meta.galleryRightMetaLine, "Alti 海拔")
    }

    func testMissingSensorValuesFallbackSafely() {
        let meta = WatermarkMetadata(
            altitudeMeters: nil,
            unit: .meters,
            source: .acquiring,
            verticalAccuracyMeters: -1,
            latitude: nil,
            longitude: nil,
            coordinateFormat: .dms,
            headingDegrees: nil
        )

        XCTAssertEqual(meta.altitudeNumberText, "— —")
        XCTAssertEqual(meta.altitudeUnitSymbol, "")
        XCTAssertEqual(meta.coordinateText, "未获取到定位坐标")
        XCTAssertNil(meta.compactAccuracyText)
        XCTAssertEqual(WatermarkStyle.allCases.count, 3)
    }
}
