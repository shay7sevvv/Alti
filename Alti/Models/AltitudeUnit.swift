import Foundation

/// 海拔显示单位（米 / 英尺）
enum AltitudeUnit: String, CaseIterable, Identifiable, Codable, Sendable {
    case meters = "m"
    case feet = "ft"

    var id: String { rawValue }

    var symbol: String { rawValue }

    var displayName: String {
        switch self {
        case .meters: return "米 (m)"
        case .feet: return "英尺 (ft)"
        }
    }

    /// 1 米 = 3.280839895 英尺
    static let feetPerMeter: Double = 3.280839895

    /// 将米转换为当前单位
    func convert(meters: Double) -> Double {
        switch self {
        case .meters: return meters
        case .feet: return meters * Self.feetPerMeter
        }
    }

    /// 将当前单位转换回米
    func toMeters(_ value: Double) -> Double {
        switch self {
        case .meters: return value
        case .feet: return value / Self.feetPerMeter
        }
    }

    /// 格式化主海拔整数读数（如 "1,248"）
    func formatInteger(meters: Double) -> String {
        let converted = convert(meters: meters)
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        formatter.maximumFractionDigits = 0
        formatter.minimumFractionDigits = 0
        return formatter.string(from: NSNumber(value: converted.rounded())) ?? "\(Int(converted.rounded()))"
    }

    /// 格式化带 1 位小数的读数（如 "1,248.5 m" 或 "+12.4 m"）
    func formatPrecise(meters: Double, showSign: Bool = false) -> String {
        let converted = convert(meters: meters)
        let sign = showSign && converted > 0 ? "+" : ""
        return String(format: "%@%.1f %@", sign, converted, symbol)
    }

    /// 格式化精度误差（如 "±4 m"）
    func formatAccuracy(meters: Double) -> String {
        let converted = abs(convert(meters: meters))
        if converted < 10 {
            return String(format: "±%.1f %@", converted, symbol)
        }
        return String(format: "±%.0f %@", converted, symbol)
    }
}
