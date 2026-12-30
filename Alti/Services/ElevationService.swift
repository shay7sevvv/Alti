import Foundation

/// 地形高程查询结果
struct ElevationResult: Equatable, Sendable {
    let elevationMeters: Double
    let providerName: String
    let fetchedAt: Date
}

enum ElevationError: LocalizedError, Sendable {
    case invalidURL
    case httpStatus(Int)
    case emptyPayload
    case allProvidersFailed(String)

    var errorDescription: String? {
        switch self {
        case .invalidURL:
            return "无效的高程查询地址"
        case .httpStatus(let code):
            return "地形高程服务返回异常状态码 (\(code))"
        case .emptyPayload:
            return "地形高程服务未返回有效海拔数据"
        case .allProvidersFailed(let detail):
            return "无法获取地形高程：\(detail)"
        }
    }
}

protocol ElevationServiceProtocol: Sendable {
    func fetchElevation(latitude: Double, longitude: Double, forceRefresh: Bool) async throws -> ElevationResult
}

/// 基于公开 DEM 数据源（Open-Meteo Copernicus 90m 为主，Open-Elevation 为备）的地形高程服务
actor RemoteElevationService: ElevationServiceProtocol {
    typealias DataFetcher = @Sendable (URL) async throws -> (Data, URLResponse)

    private struct CacheEntry {
        let latitude: Double
        let longitude: Double
        let result: ElevationResult
    }

    private let fetcher: DataFetcher
    private let cacheRadiusMeters: Double
    private let cacheTTLSeconds: TimeInterval
    private var cache: [CacheEntry] = []

    init(
        cacheRadiusMeters: Double = 40.0,
        cacheTTLSeconds: TimeInterval = 600,
        fetcher: DataFetcher? = nil
    ) {
        self.cacheRadiusMeters = cacheRadiusMeters
        self.cacheTTLSeconds = cacheTTLSeconds
        self.fetcher = fetcher ?? { url in
            var request = URLRequest(url: url)
            request.timeoutInterval = 8
            request.cachePolicy = .reloadIgnoringLocalCacheData
            return try await URLSession.shared.data(for: request)
        }
    }

    func fetchElevation(
        latitude: Double,
        longitude: Double,
        forceRefresh: Bool = false
    ) async throws -> ElevationResult {
        let now = Date()
        if !forceRefresh, let hit = cachedEntry(latitude: latitude, longitude: longitude, now: now) {
            return hit
        }

        do {
            let primary = try await fetchFromOpenMeteo(latitude: latitude, longitude: longitude, now: now)
            storeCache(latitude: latitude, longitude: longitude, result: primary)
            return primary
        } catch let primaryError {
            do {
                let fallback = try await fetchFromOpenElevation(latitude: latitude, longitude: longitude, now: now)
                storeCache(latitude: latitude, longitude: longitude, result: fallback)
                return fallback
            } catch {
                throw ElevationError.allProvidersFailed(primaryError.localizedDescription)
            }
        }
    }

    // MARK: - Providers

    private func fetchFromOpenMeteo(
        latitude: Double,
        longitude: Double,
        now: Date
    ) async throws -> ElevationResult {
        var components = URLComponents(string: "https://api.open-meteo.com/v1/elevation")
        components?.queryItems = [
            URLQueryItem(name: "latitude", value: String(format: "%.6f", latitude)),
            URLQueryItem(name: "longitude", value: String(format: "%.6f", longitude))
        ]
        guard let url = components?.url else { throw ElevationError.invalidURL }

        let (data, response) = try await fetcher(url)
        try validateHTTP(response)

        struct OpenMeteoResponse: Decodable {
            let elevation: [Double]
        }

        let decoded = try JSONDecoder().decode(OpenMeteoResponse.self, from: data)
        guard let meters = decoded.elevation.first, meters.isFinite else {
            throw ElevationError.emptyPayload
        }
        return ElevationResult(
            elevationMeters: meters,
            providerName: "Open-Meteo DEM",
            fetchedAt: now
        )
    }

    private func fetchFromOpenElevation(
        latitude: Double,
        longitude: Double,
        now: Date
    ) async throws -> ElevationResult {
        var components = URLComponents(string: "https://api.open-elevation.com/api/v1/lookup")
        components?.queryItems = [
            URLQueryItem(
                name: "locations",
                value: String(format: "%.6f,%.6f", latitude, longitude)
            )
        ]
        guard let url = components?.url else { throw ElevationError.invalidURL }

        let (data, response) = try await fetcher(url)
        try validateHTTP(response)

        struct OpenElevationResponse: Decodable {
            struct Item: Decodable {
                let elevation: Double
            }
            let results: [Item]
        }

        let decoded = try JSONDecoder().decode(OpenElevationResponse.self, from: data)
        guard let meters = decoded.results.first?.elevation, meters.isFinite else {
            throw ElevationError.emptyPayload
        }
        return ElevationResult(
            elevationMeters: meters,
            providerName: "Open-Elevation",
            fetchedAt: now
        )
    }

    private func validateHTTP(_ response: URLResponse) throws {
        if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            throw ElevationError.httpStatus(http.statusCode)
        }
    }

    // MARK: - Spatial Cache

    private func cachedEntry(latitude: Double, longitude: Double, now: Date) -> ElevationResult? {
        cache.removeAll { now.timeIntervalSince($0.result.fetchedAt) > cacheTTLSeconds }
        return cache.first { entry in
            AltitudeMath.distanceMeters(
                lat1: entry.latitude, lon1: entry.longitude,
                lat2: latitude, lon2: longitude
            ) <= cacheRadiusMeters
        }?.result
    }

    private func storeCache(latitude: Double, longitude: Double, result: ElevationResult) {
        cache.insert(CacheEntry(latitude: latitude, longitude: longitude, result: result), at: 0)
        if cache.count > 40 {
            cache.removeLast(cache.count - 40)
        }
    }
}

/// 预览 / 离线演示用的高程服务
struct SimulatedElevationService: ElevationServiceProtocol {
    func fetchElevation(latitude: Double, longitude: Double, forceRefresh: Bool) async throws -> ElevationResult {
        // 根据坐标制造轻微地形起伏，便于地图十字准星选点体验
        let variation = sin(latitude * 800) * 18.0 + cos(longitude * 800) * 14.0
        return ElevationResult(
            elevationMeters: 554.0 + variation,
            providerName: "模拟地形 DEM",
            fetchedAt: Date()
        )
    }
}
