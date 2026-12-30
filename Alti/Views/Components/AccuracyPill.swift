import SwiftUI

/// 数据源与垂直精度状态胶囊（高对比度语义色）
struct AccuracyPill: View {
    let source: AltitudeSource
    let accuracyTier: AccuracyTier
    let verticalAccuracyMeters: Double?
    let unit: AltitudeUnit
    let isSimulated: Bool

    private var dotColor: Color {
        switch accuracyTier {
        case .high: return Color(red: 0.19, green: 0.82, blue: 0.35)
        case .medium: return Color(red: 1.0, green: 0.62, blue: 0.04)
        case .low: return Color(red: 1.0, green: 0.27, blue: 0.23)
        case .unknown: return Color(white: 0.45)
        }
    }

    var body: some View {
        HStack(spacing: 7) {
            Circle()
                .fill(dotColor)
                .frame(width: 7, height: 7)
                .shadow(color: dotColor.opacity(0.7), radius: 4)

            Text(source.title)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(.white)

            if let acc = verticalAccuracyMeters, acc >= 0 {
                Text(unit.formatAccuracy(meters: acc))
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundStyle(Color(white: 0.68))
            }

            if isSimulated {
                Text("演示")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundStyle(Color(red: 1.0, green: 0.62, blue: 0.04))
                    .padding(.horizontal, 5)
                    .padding(.vertical, 1)
                    .background(Color(red: 1.0, green: 0.62, blue: 0.04).opacity(0.16), in: Capsule())
            }
        }
        .padding(.horizontal, 11)
        .padding(.vertical, 6)
        .background(Color(white: 0.11), in: Capsule())
        .overlay(
            Capsule()
                .strokeBorder(Color.white.opacity(0.10), lineWidth: 0.75)
        )
    }
}
