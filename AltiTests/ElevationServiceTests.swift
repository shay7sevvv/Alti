import Foundation
import XCTest
@testable import Alti

final class ElevationServiceTests: XCTestCase {
    func testPrimaryOpenMeteoSuccessAndSpatialCacheHit() async throws {
        let counter = RequestCounter()
        let service = RemoteElevationService(
            cacheRadiusMeters: 50,
            cacheTTLSeconds: 600
        ) { url in
            await counter.increment()
            let json = #"{"elevation":[556.5]}"#
            let response = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: nil,
                headerFields: nil
            )!
            return (Data(json.utf8), response)
        }

        let first = try await service.fetchElevation(latitude: 39.9912, longitude: 116.1886, forceRefresh: false)
        XCTAssertEqual(first.elevationMeters, 556.5, accuracy: 0.01)
        XCTAssertEqual(first.providerName, "Open-Meteo DEM")

        // 距离约 11 米，应命中缓存不再发请求
        let second = try await service.fetchElevation(latitude: 39.9913, longitude: 116.1886, forceRefresh: false)
        XCTAssertEqual(second.elevationMeters, 556.5, accuracy: 0.01)
        let callCount = await counter.value
        XCTAssertEqual(callCount, 1)
    }

    func testFallsBackToOpenElevationWhenPrimaryFails() async throws {
        let service = RemoteElevationService { url in
            if url.host == "api.open-meteo.com" {
                let response = HTTPURLResponse(url: url, statusCode: 503, httpVersion: nil, headerFields: nil)!
                return (Data(), response)
            }
            let json = #"{"results":[{"latitude":39.9912,"longitude":116.1886,"elevation":558.0}]}"#
            let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)!
            return (Data(json.utf8), response)
        }

        let result = try await service.fetchElevation(latitude: 39.9912, longitude: 116.1886, forceRefresh: true)
        XCTAssertEqual(result.elevationMeters, 558.0, accuracy: 0.01)
        XCTAssertEqual(result.providerName, "Open-Elevation")
    }
}

private actor RequestCounter {
    var value: Int = 0
    func increment() { value += 1 }
}
