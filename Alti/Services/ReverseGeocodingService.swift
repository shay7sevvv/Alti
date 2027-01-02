import CoreLocation
import Foundation

/// 纯函数中文地名格式化器（与 Android 端保持 100% 一致的直辖市去重与简洁二段式规则）
enum PlaceNameFormatter {
    private static let directMunicipalities: Set<String> = [
        "北京市", "上海市", "天津市", "重庆市",
        "北京", "上海", "天津", "重庆",
        "香港特别行政区", "香港", "澳门特别行政区", "澳门"
    ]

    static func formatChinese(
        state: String?,
        city: String?,
        district: String?,
        town: String? = nil,
        country: String? = nil,
        fallbackName: String? = nil
    ) -> String? {
        let s = nonBlank(state)
        let c = nonBlank(city)
        let d = nonBlank(district)
        let t = nonBlank(town)
        let co = nonBlank(country)
        let fb = nonBlank(fallbackName)

        if let s, directMunicipalities.contains(s) {
            let sub = firstDistinct(primary: s, candidates: [d, c, t])
            return joinDistinct(s, sub)
        }
        if let c, directMunicipalities.contains(c) {
            let sub = firstDistinct(primary: c, candidates: [d, t])
            return joinDistinct(c, sub)
        }

        if let c {
            if let sub = firstDistinct(primary: c, candidates: [d, t]) {
                return joinDistinct(c, sub)
            }
            return joinDistinct(s, c) ?? joinDistinct(c, co)
        }

        if let s {
            let sub = firstDistinct(primary: s, candidates: [d, t, fb])
            return joinDistinct(s, sub)
        }

        return joinDistinct(d ?? t ?? fb, co)
    }

    static func parseNominatimJSON(_ data: Data) -> String? {
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return nil
        }
        let fallbackName = nonBlank(root["name"] as? String)
        guard let addr = root["address"] as? [String: Any] else {
            return fallbackName
        }

        let state = firstString(in: addr, keys: ["state", "province", "region"])
        let city = firstString(in: addr, keys: ["city", "municipality"])
        let district = firstString(in: addr, keys: ["city_district", "district", "county", "borough"])
        let town = firstString(in: addr, keys: ["suburb", "town", "village", "hamlet", "neighbourhood"])
        let country = firstString(in: addr, keys: ["country"])

        return formatChinese(
            state: state,
            city: city,
            district: district,
            town: town,
            country: country,
            fallbackName: fallbackName
        )
    }

    private static func nonBlank(_ value: String?) -> String? {
        guard let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines),
              !trimmed.isEmpty else {
            return nil
        }
        return trimmed
    }

    private static func firstString(in dict: [String: Any], keys: [String]) -> String? {
        for key in keys {
            if let str = nonBlank(dict[key] as? String) {
                return str
            }
        }
        return nil
    }

    private static func firstDistinct(primary: String, candidates: [String?]) -> String? {
        candidates.first { candidate in
            guard let candidate, !candidate.isEmpty else { return false }
            return !isSamePlace(primary, candidate)
        } ?? nil
    }

    private static func joinDistinct(_ first: String?, _ second: String?) -> String? {
        let a = nonBlank(first)
        let b = nonBlank(second)
        if let a, let b, !isSamePlace(a, b) {
            return "\(a) · \(b)"
        }
        return a ?? b
    }

    private static func isSamePlace(_ a: String, _ b: String) -> Bool {
        if a.caseInsensitiveCompare(b) == .orderedSame { return true }
        let normA = stripAdminSuffix(a)
        let normB = stripAdminSuffix(b)
        return normA.caseInsensitiveCompare(normB) == .orderedSame
    }

    private static func stripAdminSuffix(_ value: String) -> String {
        var result = value
        if result.hasSuffix("市") || result.hasSuffix("省") {
            result.removeLast()
        }
        return result
    }
}

/// 按需省电中文逆地理编码服务：
/// - 150 m / 30 分钟空间缓存，零后台轮询；
/// - 优先 Apple 原生 CLGeocoder（国内直连高德数据，极速准确），失败时回退至 OpenStreetMap Nominatim。
actor ReverseGeocodingService {
    private let cacheDistanceMeters: Double = 150.0
    private let cacheTTLSeconds: TimeInterval = 30 * 60

    private var cachedCoordinate: (lat: Double, lon: Double)?
    private var cachedName: String?
    private var cachedAt: Date = .distantPast

    func resolvePlaceName(
        latitude: Double,
        longitude: Double,
        forceRefresh: Bool = false
    ) async -> String? {
        let now = Date()
        if !forceRefresh,
           let prev = cachedCoordinate,
           let prevName = cachedName,
           now.timeIntervalSince(cachedAt) < cacheTTLSeconds,
           AltitudeMath.distanceMeters(lat1: prev.lat, lon1: prev.lon, lat2: latitude, lon2: longitude) < cacheDistanceMeters {
            return prevName
        }

        let resolved: String?
        if let native = await queryAppleGeocoder(latitude: latitude, longitude: longitude) {
            resolved = native
        } else {
            resolved = await queryNominatim(latitude: latitude, longitude: longitude)
        }

        if let resolved, !resolved.isEmpty {
            cachedCoordinate = (latitude, longitude)
            cachedName = resolved
            cachedAt = now
        }
        return resolved ?? cachedName
    }

    private func queryAppleGeocoder(latitude: Double, longitude: Double) async -> String? {
        let geocoder = CLGeocoder()
        let location = CLLocation(latitude: latitude, longitude: longitude)
        guard let placemarks = try? await geocoder.reverseGeocodeLocation(
            location,
            preferredLocale: Locale(identifier: "zh_CN")
        ), let pm = placemarks.first else {
            return nil
        }
        return PlaceNameFormatter.formatChinese(
            state: pm.administrativeArea,
            city: pm.locality,
            district: pm.subLocality ?? pm.subAdministrativeArea,
            town: pm.thoroughfare,
            country: pm.country,
            fallbackName: pm.name
        )
    }

    private func queryNominatim(latitude: Double, longitude: Double) async -> String? {
        let urlString = String(
            format: "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.6f&lon=%.6f&accept-language=zh-CN&zoom=14",
            latitude,
            longitude
        )
        guard let url = URL(string: urlString) else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 5.0)
        request.setValue("Alti/1.3.0 (iOS Altimeter)", forHTTPHeaderField: "User-Agent")
        request.setValue("application/json", forHTTPHeaderField: "Accept")

        guard let (data, response) = try? await URLSession.shared.data(for: request),
              let http = response as? HTTPURLResponse,
              (200...299).contains(http.statusCode) else {
            return nil
        }
        return PlaceNameFormatter.parseNominatimJSON(data)
    }
}
