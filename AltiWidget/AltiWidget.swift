import AppIntents
import SwiftUI
import WidgetKit

// MARK: - Timeline Entry & Zero-Polling Provider

struct AltiWidgetEntry: TimelineEntry {
    let date: Date
    let payload: WidgetAltitudePayload
}

struct AltiWidgetProvider: TimelineProvider {
    func placeholder(in context: Context) -> AltiWidgetEntry {
        AltiWidgetEntry(date: Date(), payload: .placeholder)
    }

    func getSnapshot(in context: Context, completion: @escaping (AltiWidgetEntry) -> Void) {
        let payload = context.isPreview ? .placeholder : WidgetSharedStore.load()
        completion(AltiWidgetEntry(date: Date(), payload: payload))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<AltiWidgetEntry>) -> Void) {
        // policy: .never — 零后台定时轮询耗电；仅在打开主 App 或点击小组件「刷新」按钮时更新
        let entry = AltiWidgetEntry(date: Date(), payload: WidgetSharedStore.load())
        completion(Timeline(entries: [entry], policy: .never))
    }
}

// MARK: - Widget Views (Home Screen Small / Medium + Lock Screen Circular / Rectangular)

struct AltiWidgetEntryView: View {
    @Environment(\.widgetFamily) private var family
    let entry: AltiWidgetEntry

    private let compassRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        switch family {
        case .systemSmall:
            smallHomeView
        case .systemMedium:
            mediumHomeView
        case .accessoryCircular:
            lockScreenCircularView
        case .accessoryRectangular:
            lockScreenRectangularView
        default:
            smallHomeView
        }
    }

    // MARK: 2x2 Home Screen (Apple Compass OLED + Liquid Glass / Tinted compatible)

    private var smallHomeView: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 6) {
                Circle()
                    .fill(compassRed)
                    .frame(width: 7, height: 7)
                    .widgetAccentable()

                Text(entry.payload.sourceTitle)
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)

                Spacer(minLength: 4)

                Button(intent: RefreshAltitudeIntent()) {
                    Image(systemName: "arrow.clockwise")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundStyle(.primary)
                        .frame(width: 26, height: 26)
                        .background(.quaternary, in: Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("单次刷新海拔")
            }

            Spacer(minLength: 6)

            if let altitude = entry.payload.altitudeMeters {
                HStack(alignment: .firstTextBaseline, spacing: 3) {
                    Text(entry.payload.unit.formatInteger(meters: altitude))
                        .font(.system(size: 38, weight: .light, design: .rounded).monospacedDigit())
                        .foregroundStyle(.primary)
                        .minimumScaleFactor(0.6)
                        .lineLimit(1)
                        .widgetAccentable()

                    Text(entry.payload.unit.symbol)
                        .font(.system(size: 15, weight: .regular, design: .rounded))
                        .foregroundStyle(.secondary)
                }
            } else {
                Text("— —")
                    .font(.system(size: 34, weight: .ultraLight, design: .rounded))
                    .foregroundStyle(.secondary)
            }

            Spacer(minLength: 6)

            Text(footerText)
                .font(.system(size: 11, weight: .medium).monospacedDigit())
                .foregroundStyle(.secondary)
                .lineLimit(1)
        }
        .containerBackground(for: .widget) {
            LinearGradient(
                colors: [Color(white: 0.08), Color.black],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        }
    }

    // MARK: 4x2 Home Screen

    private var mediumHomeView: some View {
        HStack(spacing: 14) {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 6) {
                    Circle()
                        .fill(compassRed)
                        .frame(width: 7, height: 7)
                        .widgetAccentable()
                    Text(entry.payload.sourceTitle)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(.secondary)
                }

                Spacer(minLength: 2)

                if let altitude = entry.payload.altitudeMeters {
                    HStack(alignment: .firstTextBaseline, spacing: 4) {
                        Text(entry.payload.unit.formatInteger(meters: altitude))
                            .font(.system(size: 46, weight: .light, design: .rounded).monospacedDigit())
                            .foregroundStyle(.primary)
                            .minimumScaleFactor(0.6)
                            .lineLimit(1)
                            .widgetAccentable()
                        Text(entry.payload.unit.symbol)
                            .font(.system(size: 18, weight: .regular, design: .rounded))
                            .foregroundStyle(.secondary)
                    }
                } else {
                    Text("— —")
                        .font(.system(size: 40, weight: .ultraLight, design: .rounded))
                        .foregroundStyle(.secondary)
                }

                Spacer(minLength: 2)

                Text(footerText)
                    .font(.system(size: 11, weight: .medium).monospacedDigit())
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            VStack(alignment: .trailing, spacing: 8) {
                Button(intent: RefreshAltitudeIntent()) {
                    HStack(spacing: 5) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 11, weight: .bold))
                        Text("单次刷新")
                            .font(.system(size: 11, weight: .semibold))
                    }
                    .foregroundStyle(.primary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(.quaternary, in: Capsule())
                }
                .buttonStyle(.plain)

                Spacer(minLength: 2)

                VStack(alignment: .trailing, spacing: 4) {
                    if let terrain = entry.payload.terrainElevationMeters {
                        Text("地形 \(entry.payload.unit.formatPrecise(meters: terrain))")
                            .font(.system(size: 11, weight: .medium).monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                    if let gps = entry.payload.gpsAltitudeMeters {
                        Text("GPS \(entry.payload.unit.formatPrecise(meters: gps))")
                            .font(.system(size: 11, weight: .medium).monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
        .containerBackground(for: .widget) {
            LinearGradient(
                colors: [Color(white: 0.08), Color.black],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        }
    }

    // MARK: Lock Screen Circular

    private var lockScreenCircularView: some View {
        ZStack {
            AccessoryWidgetBackground()
            VStack(spacing: 1) {
                Image(systemName: "mountain.2.fill")
                    .font(.system(size: 10, weight: .semibold))
                if let altitude = entry.payload.altitudeMeters {
                    Text(entry.payload.unit.formatInteger(meters: altitude))
                        .font(.system(size: 15, weight: .semibold, design: .rounded).monospacedDigit())
                        .minimumScaleFactor(0.6)
                        .lineLimit(1)
                    Text(entry.payload.unit.symbol)
                        .font(.system(size: 9, weight: .medium))
                        .foregroundStyle(.secondary)
                } else {
                    Text("--")
                        .font(.system(size: 14, weight: .medium))
                }
            }
        }
        .containerBackground(.clear, for: .widget)
    }

    // MARK: Lock Screen Rectangular

    private var lockScreenRectangularView: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: 4) {
                Image(systemName: "mountain.2.fill")
                    .font(.system(size: 10, weight: .semibold))
                Text("海拔 · \(entry.payload.sourceTitle)")
                    .font(.system(size: 11, weight: .semibold))
                    .lineLimit(1)
            }
            Text(entry.payload.formattedAltitude)
                .font(.system(size: 22, weight: .semibold, design: .rounded).monospacedDigit())
                .lineLimit(1)
            Text(footerText)
                .font(.system(size: 10).monospacedDigit())
                .foregroundStyle(.secondary)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .containerBackground(.clear, for: .widget)
    }

    private var footerText: String {
        if let note = entry.payload.statusNote, entry.payload.altitudeMeters == nil {
            return note
        }
        guard entry.payload.updatedAt > .distantPast else {
            return "点右上角刷新"
        }
        let formatter = DateFormatter()
        formatter.dateFormat = "HH:mm"
        let timeStr = formatter.string(from: entry.payload.updatedAt)
        if let acc = entry.payload.formattedAccuracy {
            return "\(acc) · \(timeStr)"
        }
        return "\(timeStr) 更新"
    }
}

// MARK: - Widget Configuration & Bundle

struct AltiAltitudeWidget: Widget {
    let kind: String = "AltiAltitudeWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: AltiWidgetProvider()) { entry in
            AltiWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("海拔仪表")
        .description("零后台耗电海拔小组件，平时展示缓存，点刷新按钮单次定位更新。")
        .supportedFamilies([
            .systemSmall,
            .systemMedium,
            .accessoryCircular,
            .accessoryRectangular
        ])
    }
}

@main
struct AltiWidgetBundle: WidgetBundle {
    var body: some Widget {
        AltiAltitudeWidget()
    }
}
