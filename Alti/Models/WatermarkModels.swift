import Foundation

/// 水印视觉风格（与 Android 端保持一致，延续 Alti 朱红峰顶与海平面语言）
enum WatermarkStyle: String, CaseIterable, Identifiable, Sendable {
    case minimalOverlay
    case galleryFrame
    case trailBadge

    var id: String { rawValue }

    var label: String {
        switch self {
        case .minimalOverlay: return "极简悬浮"
        case .galleryFrame: return "画廊底栏"
        case .trailBadge: return "户外胶囊"
        }
    }
}

/// 快门按下瞬间的不可变海拔 & GPS 水印快照
struct WatermarkMetadata: Equatable, Sendable {
    let altitudeMeters: Double?
    let unit: AltitudeUnit
    let source: AltitudeSource
    let verticalAccuracyMeters: Double?
    let latitude: Double?
    let longitude: Double?
    let coordinateFormat: CoordinateFormat
    let headingDegrees: Double?
    let capturedAt: Date
    let showTimestamp: Bool
    let showHeading: Bool

    init(
        snapshot: AltitudeSnapshot,
        unit: AltitudeUnit,
        coordinateFormat: CoordinateFormat,
        showTimestamp: Bool = true,
        showHeading: Bool = true,
        capturedAt: Date = Date()
    ) {
        self.altitudeMeters = snapshot.displayAltitudeMeters
        self.unit = unit
        self.source = snapshot.source
        self.verticalAccuracyMeters = snapshot.verticalAccuracyMeters
        self.latitude = snapshot.latitude
        self.longitude = snapshot.longitude
        self.coordinateFormat = coordinateFormat
        self.headingDegrees = snapshot.headingDegrees
        self.capturedAt = capturedAt
        self.showTimestamp = showTimestamp
        self.showHeading = showHeading
    }

    init(
        altitudeMeters: Double?,
        unit: AltitudeUnit,
        source: AltitudeSource,
        verticalAccuracyMeters: Double?,
        latitude: Double?,
        longitude: Double?,
        coordinateFormat: CoordinateFormat,
        headingDegrees: Double?,
        capturedAt: Date = Date(),
        showTimestamp: Bool = true,
        showHeading: Bool = true
    ) {
        self.altitudeMeters = altitudeMeters
        self.unit = unit
        self.source = source
        self.verticalAccuracyMeters = verticalAccuracyMeters
        self.latitude = latitude
        self.longitude = longitude
        self.coordinateFormat = coordinateFormat
        self.headingDegrees = headingDegrees
        self.capturedAt = capturedAt
        self.showTimestamp = showTimestamp
        self.showHeading = showHeading
    }

    var altitudeNumberText: String {
        guard let altitudeMeters else { return "— —" }
        return unit.formatInteger(meters: altitudeMeters)
    }

    var altitudeUnitSymbol: String {
        altitudeMeters != nil ? unit.symbol : ""
    }

    var sourceLabel: String {
        switch source {
        case .fusedBarometer, .absoluteBarometer:
            return "气压海拔"
        case .gpsOnly:
            return "卫星海拔"
        case .terrainFallback:
            return "地形海拔"
        case .acquiring:
            return "实时海拔"
        }
    }

    var compactAccuracyText: String? {
        guard let acc = verticalAccuracyMeters, acc >= 0 else { return nil }
        return unit.formatAccuracy(meters: acc).replacingOccurrences(of: " ", with: "")
    }

    var coordinateText: String {
        guard let latitude, let longitude else { return "未获取到定位坐标" }
        return coordinateFormat.format(latitude: latitude, longitude: longitude)
    }

    var headingText: String? {
        guard showHeading, let deg = headingDegrees else { return nil }
        let normalized = (deg.truncatingRemainder(dividingBy: 360.0) + 360.0).truncatingRemainder(dividingBy: 360.0)
        return "\(Int(normalized.rounded()))° \(AltitudeMath.cardinalDirection(for: normalized))"
    }

    var timestampText: String? {
        guard showTimestamp else { return nil }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy.MM.dd HH:mm"
        return formatter.string(from: capturedAt)
    }

    var metaLine: String {
        var parts: [String] = []
        if let ts = timestampText { parts.append(ts) }
        if let heading = headingText { parts.append(heading) }
        if let acc = compactAccuracyText, altitudeMeters != nil { parts.append(acc) }
        return parts.isEmpty ? sourceLabel : parts.joined(separator: "  ·  ")
    }

    var galleryRightMetaLine: String {
        let parts = [timestampText, headingText].compactMap { $0 }
        return parts.isEmpty ? "Alti 海拔" : parts.joined(separator: "  ·  ")
    }

    /// EXIF GPS 参考值（0 = 海平面以上，1 = 海平面以下）
    var exifAltitudeRef: Int {
        guard let alt = altitudeMeters else { return 0 }
        return alt < 0 ? 1 : 0
    }

    var exifLatitudeRef: String? {
        guard let latitude else { return nil }
        return latitude >= 0 ? "N" : "S"
    }

    var exifLongitudeRef: String? {
        guard let longitude else { return nil }
        return longitude >= 0 ? "E" : "W"
    }
}
