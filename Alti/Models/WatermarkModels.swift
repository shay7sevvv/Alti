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

/// 动态焦段快捷倍率计算（与 Android CameraZoomPolicy 完全对等）
enum CameraZoomPolicy {
    static func presets(minZoom: Double, maxZoom: Double) -> [Double] {
        guard maxZoom > minZoom + 0.05 else { return [] }
        var result: [Double] = []
        if minZoom <= 0.65 {
            let wideStep = minZoom <= 0.55 ? 0.5 : 0.6
            result.append(max(wideStep, minZoom))
        }
        if 1.0 >= (minZoom - 0.02) && 1.0 <= (maxZoom + 0.02) {
            result.append(min(max(1.0, minZoom), maxZoom))
        }
        if maxZoom >= 1.95 {
            result.append(min(2.0, maxZoom))
        }
        if result.count < 3 && maxZoom >= 2.95 {
            result.append(min(3.0, maxZoom))
        }
        if result.count < 2 && maxZoom >= 1.45 {
            result.append(min((maxZoom * 10.0).rounded() / 10.0, 2.0))
        }

        var deduped: [Double] = []
        var seenTenths: Set<Int> = []
        for value in result {
            let tenths = Int((value * 10.0).rounded())
            if seenTenths.insert(tenths).inserted {
                deduped.append(value)
            }
        }
        return Array(deduped.prefix(3))
    }

    static func formatZoomLabel(_ zoom: Double) -> String {
        let tenths = Int((zoom * 10.0).rounded())
        if tenths % 10 == 0 {
            return "\(tenths / 10)×"
        }
        return String(format: "%.1f×", Double(tenths) / 10.0)
    }

    static func isPresetActive(currentZoom: Double, preset: Double) -> Bool {
        abs(currentZoom - preset) <= 0.08
    }
}

/// 持久化水印相机偏好配置
struct CameraWatermarkPreferences: Equatable, Sendable {
    var style: WatermarkStyle = .minimalOverlay
    var showPlaceName: Bool = true
    var showTimestamp: Bool = true
    var showHeading: Bool = true
    var customNote: String = ""
    var mirrorFrontPhoto: Bool = true

    private enum Keys {
        static let style = "alti.camera.style"
        static let showPlaceName = "alti.camera.showPlaceName"
        static let showTimestamp = "alti.camera.showTimestamp"
        static let showHeading = "alti.camera.showHeading"
        static let customNote = "alti.camera.customNote"
        static let mirrorFrontPhoto = "alti.camera.mirrorFrontPhoto"
    }

    static func load(from defaults: UserDefaults = .standard) -> CameraWatermarkPreferences {
        let style = defaults.string(forKey: Keys.style).flatMap(WatermarkStyle.init(rawValue:)) ?? .minimalOverlay
        let showPlace = defaults.object(forKey: Keys.showPlaceName) as? Bool ?? true
        let showTime = defaults.object(forKey: Keys.showTimestamp) as? Bool ?? true
        let showHeading = defaults.object(forKey: Keys.showHeading) as? Bool ?? true
        let note = defaults.string(forKey: Keys.customNote) ?? ""
        let mirror = defaults.object(forKey: Keys.mirrorFrontPhoto) as? Bool ?? true
        return CameraWatermarkPreferences(
            style: style,
            showPlaceName: showPlace,
            showTimestamp: showTime,
            showHeading: showHeading,
            customNote: String(note.prefix(WatermarkMetadata.maxNoteLength)),
            mirrorFrontPhoto: mirror
        )
    }

    func save(to defaults: UserDefaults = .standard) {
        defaults.set(style.rawValue, forKey: Keys.style)
        defaults.set(showPlaceName, forKey: Keys.showPlaceName)
        defaults.set(showTimestamp, forKey: Keys.showTimestamp)
        defaults.set(showHeading, forKey: Keys.showHeading)
        defaults.set(String(customNote.prefix(WatermarkMetadata.maxNoteLength)), forKey: Keys.customNote)
        defaults.set(mirrorFrontPhoto, forKey: Keys.mirrorFrontPhoto)
    }
}

/// 快门按下瞬间的不可变海拔 & GPS 水印快照
struct WatermarkMetadata: Equatable, Sendable {
    static let maxNoteLength = 20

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
    let placeName: String?
    let showPlaceName: Bool
    let customNote: String

    init(
        snapshot: AltitudeSnapshot,
        unit: AltitudeUnit,
        coordinateFormat: CoordinateFormat,
        showTimestamp: Bool = true,
        showHeading: Bool = true,
        placeName: String? = nil,
        showPlaceName: Bool = true,
        customNote: String = "",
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
        self.placeName = placeName
        self.showPlaceName = showPlaceName
        self.customNote = customNote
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
        showHeading: Bool = true,
        placeName: String? = nil,
        showPlaceName: Bool = true,
        customNote: String = ""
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
        self.placeName = placeName
        self.showPlaceName = showPlaceName
        self.customNote = customNote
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

    var displayPlaceName: String? {
        guard showPlaceName,
              let trimmed = placeName?.trimmingCharacters(in: .whitespacesAndNewlines),
              !trimmed.isEmpty else {
            return nil
        }
        return trimmed
    }

    var displayNote: String? {
        let trimmed = customNote.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        return String(trimmed.prefix(Self.maxNoteLength))
    }

    var topBadgeLine: String {
        if let note = displayNote {
            return "\(note)  ·  \(sourceLabel)"
        }
        return sourceLabel
    }

    var galleryLeftSubtitle: String {
        if let note = displayNote {
            return note
        }
        if let acc = compactAccuracyText, altitudeMeters != nil {
            return "\(sourceLabel) · \(acc)"
        }
        return sourceLabel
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
        return parts.isEmpty ? "Alti 海拔" : parts.joined(separator: " · ")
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
