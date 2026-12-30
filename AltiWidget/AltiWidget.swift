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
        // policy: .never — 平时不唤醒定位硬件，仅在打开 App 或点击小组件「刷新」按钮时更新
        let entry = AltiWidgetEntry(date: Date(), payload: WidgetSharedStore.load())
        completion(Timeline(entries: [entry], policy: .never))
    }
}

// MARK: - Subtle Alpine Horizon Backdrop

private struct AlpineWidgetBackdrop: View {
    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height
            let horizonY = h * 0.78

            ZStack {
                Path { path in
                    path.move(to: CGPoint(x: w * 0.06, y: horizonY))
                    path.addLine(to: CGPoint(x: w * 0.36, y: h * 0.44))
                    path.addLine(to: CGPoint(x: w * 0.54, y: h * 0.62))
                    path.addLine(to: CGPoint(x: w * 0.75, y: h * 0.32))
                    path.addLine(to: CGPoint(x: w * 0.94, y: horizonY))
                    path.closeSubpath()
                }
                .fill(Color.white.opacity(0.06))

                Path { path in
                    path.move(to: CGPoint(x: w * 0.06, y: horizonY))
                    path.addLine(to: CGPoint(x: w * 0.36, y: h * 0.44))
                    path.addLine(to: CGPoint(x: w * 0.54, y: h * 0.62))
                    path.addLine(to: CGPoint(x: w * 0.75, y: h * 0.32))
                    path.addLine(to: CGPoint(x: w * 0.94, y: horizonY))
                }
                .stroke(Color.white.opacity(0.14), style: StrokeStyle(lineWidth: 0.9, lineCap: .round, lineJoin: .round))

                Path { path in
                    path.move(to: CGPoint(x: w * 0.04, y: horizonY))
                    path.addLine(to: CGPoint(x: w * 0.96, y: horizonY))
                }
                .stroke(Color.white.opacity(0.11), lineWidth: 0.7)
            }
        }
        .allowsHitTesting(false)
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

    // MARK: 2x2 Home Screen (Alpine Horizon + Liquid Glass / Tinted compatible)

    private var smallHomeView: some View {
        ZStack {
            AlpineWidgetBackdrop()

            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 6) {
                    HStack(spacing: 5) {
                        Circle()
                            .fill(compassRed)
                            .frame(width: 6, height: 6)
                            .widgetAccentable()

                        Text(entry.payload.badgeTitle)
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(.white.opacity(0.08), in: Capsule())

                    Spacer(minLength: 4)

                    Button(intent: RefreshAltitudeIntent()) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(.primary)
                            .frame(width: 28, height: 28)
                            .background(.quaternary, in: Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("更新海拔")
                }

                Spacer(minLength: 4)

                if let altitude = entry.payload.altitudeMeters {
                    HStack(alignment: .firstTextBaseline, spacing: 3) {
                        Text(entry.payload.unit.formatInteger(meters: altitude))
                            .font(.system(size: 38, weight: .semibold, design: .rounded).monospacedDigit())
                            .foregroundStyle(.primary)
                            .minimumScaleFactor(0.6)
                            .lineLimit(1)
                            .widgetAccentable()

                        Text(entry.payload.unit.symbol)
                            .font(.system(size: 15, weight: .medium, design: .rounded))
                            .foregroundStyle(.secondary)
                    }
                } else {
                    Text("— —")
                        .font(.system(size: 32, weight: .regular, design: .rounded))
                        .foregroundStyle(.secondary)
                }

                Spacer(minLength: 8)

                HStack(spacing: 4) {
                    Text(primaryFooterText)
                        .font(.system(size: 11, weight: .medium).monospacedDigit())
                        .foregroundStyle(.secondary)
                        .lineLimit(1)

                    Spacer(minLength: 2)

                    if let acc = entry.payload.formattedCompactAccuracy, entry.payload.altitudeMeters != nil {
                        Text(acc)
                            .font(.system(size: 11, weight: .semibold).monospacedDigit())
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                }
            }
        }
        .containerBackground(for: .widget) {
            LinearGradient(
                colors: [Color(red: 0.14, green: 0.16, blue: 0.21), Color(red: 0.08, green: 0.09, blue: 0.13)],
                startPoint: .top,
                endPoint: .bottom
            )
        }
    }

    // MARK: 4x2 Home Screen

    private var mediumHomeView: some View {
        ZStack {
            AlpineWidgetBackdrop()

            HStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 6) {
                        Circle()
                            .fill(compassRed)
                            .frame(width: 6, height: 6)
                            .widgetAccentable()
                        Text(entry.payload.badgeTitle)
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(.secondary)
                    }
                    .padding(.horizontal, 9)
                    .padding(.vertical, 4)
                    .background(.white.opacity(0.08), in: Capsule())

                    Spacer(minLength: 2)

                    if let altitude = entry.payload.altitudeMeters {
                        HStack(alignment: .firstTextBaseline, spacing: 4) {
                            Text(entry.payload.unit.formatInteger(meters: altitude))
                                .font(.system(size: 44, weight: .semibold, design: .rounded).monospacedDigit())
                                .foregroundStyle(.primary)
                                .minimumScaleFactor(0.6)
                                .lineLimit(1)
                                .widgetAccentable()
                            Text(entry.payload.unit.symbol)
                                .font(.system(size: 18, weight: .medium, design: .rounded))
                                .foregroundStyle(.secondary)
                        }
                    } else {
                        Text("— —")
                            .font(.system(size: 38, weight: .regular, design: .rounded))
                            .foregroundStyle(.secondary)
                    }

                    Spacer(minLength: 2)

                    Text(primaryFooterText)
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
                            Text("刷新")
                                .font(.system(size: 12, weight: .semibold))
                        }
                        .foregroundStyle(.primary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(.quaternary, in: Capsule())
                    }
                    .buttonStyle(.plain)

                    Spacer(minLength: 2)

                    VStack(alignment: .trailing, spacing: 3) {
                        if let acc = entry.payload.formattedCompactAccuracy, entry.payload.altitudeMeters != nil {
                            Text("精度 \(acc)")
                                .font(.system(size: 11, weight: .semibold).monospacedDigit())
                                .foregroundStyle(.secondary)
                        }
                        if let terrain = entry.payload.terrainElevationMeters {
                            Text("地形 \(entry.payload.unit.formatPrecise(meters: terrain))")
                                .font(.system(size: 11, weight: .medium).monospacedDigit())
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .containerBackground(for: .widget) {
            LinearGradient(
                colors: [Color(red: 0.14, green: 0.16, blue: 0.21), Color(red: 0.08, green: 0.09, blue: 0.13)],
                startPoint: .top,
                endPoint: .bottom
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
                Text(entry.payload.badgeTitle)
                    .font(.system(size: 11, weight: .semibold))
                    .lineLimit(1)
            }
            Text(entry.payload.formattedAltitude)
                .font(.system(size: 22, weight: .semibold, design: .rounded).monospacedDigit())
                .lineLimit(1)
            Text(primaryFooterText)
                .font(.system(size: 10).monospacedDigit())
                .foregroundStyle(.secondary)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .containerBackground(.clear, for: .widget)
    }

    private var primaryFooterText: String {
        if let note = entry.payload.statusNote, entry.payload.altitudeMeters == nil {
            return note
        }
        guard entry.payload.updatedAt > .distantPast else {
            return "轻点右上角更新"
        }
        let formatter = DateFormatter()
        formatter.dateFormat = "HH:mm"
        let timeStr = formatter.string(from: entry.payload.updatedAt)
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
        .configurationDisplayName("当前海拔")
        .description("桌面随时看当前海拔，轻点即可刷新，后台不耗电。")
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
