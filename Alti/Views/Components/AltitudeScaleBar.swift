import SwiftUI

/// Apple 指南针极简深色风精密动态海拔标尺
/// 随海拔实时滑动，中心红色指针锁定当前读数，上下楼梯时能直觉看到刻度移动
struct AltitudeScaleBar: View {
    let altitudeMeters: Double?
    let unit: AltitudeUnit

    private let compassRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            let centerX = width / 2.0
            let currentValue = unit.convert(meters: altitudeMeters ?? 0)
            let minorStep: Double = (unit == .meters) ? 2.0 : 10.0
            let majorEvery: Int = 5
            let pixelsPerMinor: CGFloat = 14.0

            ZStack {
                Canvas { context, size in
                    let midY = size.height * 0.52
                    let visibleMinors = Int(ceil(Double(size.width / pixelsPerMinor) / 2.0)) + 2
                    let centerTickIndex = Int(floor(currentValue / minorStep))
                    let fractionalOffset = (currentValue / minorStep) - Double(centerTickIndex)

                    for offset in -visibleMinors...visibleMinors {
                        let tickIndex = centerTickIndex + offset
                        let dx = (CGFloat(offset) - CGFloat(fractionalOffset)) * pixelsPerMinor
                        let x = centerX + dx
                        guard x >= -20 && x <= size.width + 20 else { continue }

                        let isMajor = tickIndex % majorEvery == 0
                        let distanceRatio = min(1.0, abs(x - centerX) / (size.width * 0.48))
                        let opacity = max(0.08, 1.0 - pow(distanceRatio, 1.6))

                        let tickHeight: CGFloat = isMajor ? 20 : 10
                        let tickWidth: CGFloat = isMajor ? 1.5 : 1.0
                        let rect = CGRect(
                            x: x - tickWidth / 2,
                            y: midY - tickHeight / 2,
                            width: tickWidth,
                            height: tickHeight
                        )
                        context.fill(
                            Path(rect),
                            with: .color(Color.white.opacity(isMajor ? opacity * 0.85 : opacity * 0.4))
                        )

                        if isMajor {
                            let labelValue = Int((Double(tickIndex) * minorStep).rounded())
                            let text = Text("\(labelValue)")
                                .font(.system(size: 10, weight: .medium, design: .monospaced))
                                .foregroundStyle(Color.white.opacity(opacity * 0.65))
                            context.draw(
                                text,
                                at: CGPoint(x: x, y: midY + 18),
                                anchor: .center
                            )
                        }
                    }
                }
                .opacity(altitudeMeters == nil ? 0.35 : 1.0)

                // 中央固定红色精密指针（致敬 Apple 指南针）
                VStack(spacing: 2) {
                    TrianglePointer()
                        .fill(compassRed)
                        .frame(width: 9, height: 6)

                    Capsule()
                        .fill(compassRed)
                        .frame(width: 2, height: 24)
                }
                .position(x: centerX, y: proxy.size.height * 0.42)
            }
        }
        .frame(height: 58)
        .accessibilityHidden(true)
    }
}

private struct TrianglePointer: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.midX, y: rect.maxY))
        path.addLine(to: CGPoint(x: rect.minX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
        path.closeSubpath()
        return path
    }
}
