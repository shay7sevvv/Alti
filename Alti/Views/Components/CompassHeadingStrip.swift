import SwiftUI

/// 顶部极简指南针航向指示条（致敬 Apple 指南针的克制排版）
struct CompassHeadingStrip: View {
    let headingDegrees: Double?

    private let compassRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: "location.north.fill")
                .font(.system(size: 10, weight: .bold))
                .foregroundStyle(compassRed)
                .rotationEffect(.degrees(-(headingDegrees ?? 0)))
                .animation(.easeOut(duration: 0.2), value: headingDegrees ?? 0)

            if let headingDegrees {
                Text("\(Int(headingDegrees.rounded()))° \(AltitudeMath.cardinalDirection(for: headingDegrees))")
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundStyle(Color(white: 0.65))
            } else {
                Text("海拔仪")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(Color(white: 0.65))
            }
        }
        .accessibilityElement(children: .combine)
    }
}
