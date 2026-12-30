import Foundation

/// 经纬度展示格式（Apple 指南针风格度分秒 / 十进制度）
enum CoordinateFormat: String, CaseIterable, Identifiable, Codable, Sendable {
    case dms
    case decimal

    var id: String { rawValue }

    var shortLabel: String {
        switch self {
        case .dms: return "度分秒"
        case .decimal: return "十进制"
        }
    }

    /// 将经纬度格式化为易读字符串
    func format(latitude: Double, longitude: Double) -> String {
        switch self {
        case .dms:
            let latStr = Self.formatDMS(latitude, positiveHemisphere: "N", negativeHemisphere: "S")
            let lonStr = Self.formatDMS(longitude, positiveHemisphere: "E", negativeHemisphere: "W")
            return "\(latStr)  \(lonStr)"
        case .decimal:
            let latHem = latitude >= 0 ? "N" : "S"
            let lonHem = longitude >= 0 ? "E" : "W"
            return String(format: "%.5f°%@  %.5f°%@", abs(latitude), latHem, abs(longitude), lonHem)
        }
    }

    /// 单个轴的度分秒转换，例如 `39°54'15"N`
    static func formatDMS(
        _ coordinate: Double,
        positiveHemisphere: String,
        negativeHemisphere: String
    ) -> String {
        let hemisphere = coordinate >= 0 ? positiveHemisphere : negativeHemisphere
        let totalSeconds = Int((abs(coordinate) * 3600.0).rounded())
        let degrees = totalSeconds / 3600
        let minutes = (totalSeconds % 3600) / 60
        let seconds = totalSeconds % 60
        return "\(degrees)°\(minutes)′\(seconds)″\(hemisphere)"
    }
}
