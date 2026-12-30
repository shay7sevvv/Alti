import Foundation
#if canImport(WidgetKit)
import WidgetKit
#endif

/// 主 App 与 iOS WidgetKit 小组件共享的轻量缓存载荷
struct WidgetAltitudePayload: Codable, Equatable, Sendable {
    let altitudeMeters: Double?
    let unitRawValue: String
    let sourceTitle: String
    let accuracyMeters: Double?
    let gpsAltitudeMeters: Double?
    let terrainElevationMeters: Double?
    let updatedAt: Date
    let statusNote: String?

    var unit: AltitudeUnit {
        AltitudeUnit(rawValue: unitRawValue) ?? .meters
    }

    var formattedAltitude: String {
        guard let altitudeMeters else { return "— —" }
        return "\(unit.formatInteger(meters: altitudeMeters)) \(unit.symbol)"
    }

    var formattedAccuracy: String? {
        guard let accuracyMeters, accuracyMeters >= 0 else { return nil }
        return unit.formatAccuracy(meters: accuracyMeters)
    }

    static let placeholder = WidgetAltitudePayload(
        altitudeMeters: 558.0,
        unitRawValue: AltitudeUnit.meters.rawValue,
        sourceTitle: "地形高程",
        accuracyMeters: 10.0,
        gpsAltitudeMeters: 559.2,
        terrainElevationMeters: 558.0,
        updatedAt: Date(),
        statusNote: nil
    )

    static let empty = WidgetAltitudePayload(
        altitudeMeters: nil,
        unitRawValue: AltitudeUnit.meters.rawValue,
        sourceTitle: "等待刷新",
        accuracyMeters: nil,
        gpsAltitudeMeters: nil,
        terrainElevationMeters: nil,
        updatedAt: .distantPast,
        statusNote: "点右上角单次测海拔"
    )
}

/// 跨进程共享存储（在付费开发者账号下于 Xcode 开启 App Group `group.com.alti.app` 后主 App 与小组件实时互通；
/// 免费个人账号未开启 App Group 时自动回退到 `.standard`，确保零签名报错且小组件一键刷新仍完全可用）
enum WidgetSharedStore {
    static let appGroupID = "group.com.alti.app"
    private static let payloadKey = "alti.widget.latestPayload"

    private static var defaults: UserDefaults {
        UserDefaults(suiteName: appGroupID) ?? .standard
    }

    static func save(_ payload: WidgetAltitudePayload) {
        if let encoded = try? JSONEncoder().encode(payload) {
            defaults.set(encoded, forKey: payloadKey)
        }
    }

    static func load() -> WidgetAltitudePayload {
        guard let data = defaults.data(forKey: payloadKey),
              let decoded = try? JSONDecoder().decode(WidgetAltitudePayload.self, from: data) else {
            return .empty
        }
        return decoded
    }

    static func reloadTimelines() {
        #if canImport(WidgetKit)
        WidgetCenter.shared.reloadAllTimelines()
        #endif
    }
}
