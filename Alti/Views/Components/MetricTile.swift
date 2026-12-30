import SwiftUI

/// OLED 深色高对比遥测数据卡片
struct MetricTile<Trailing: View>: View {
    let title: String
    let value: String
    let subtitle: String
    let systemImage: String
    let accentColor: Color
    @ViewBuilder let trailing: () -> Trailing

    init(
        title: String,
        value: String,
        subtitle: String,
        systemImage: String,
        accentColor: Color = Color(white: 0.62),
        @ViewBuilder trailing: @escaping () -> Trailing = { EmptyView() }
    ) {
        self.title = title
        self.value = value
        self.subtitle = subtitle
        self.systemImage = systemImage
        self.accentColor = accentColor
        self.trailing = trailing
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 5) {
                Image(systemName: systemImage)
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(accentColor)

                Text(title)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(Color(white: 0.58))

                Spacer(minLength: 4)

                trailing()
            }
            .frame(minHeight: 20)

            Text(value)
                .font(.system(size: 20, weight: .semibold, design: .rounded).monospacedDigit())
                .foregroundStyle(.white)
                .lineLimit(1)
                .minimumScaleFactor(0.75)

            Text(subtitle)
                .font(.system(size: 11, weight: .regular).monospacedDigit())
                .foregroundStyle(Color(white: 0.50))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(Color(white: 0.085), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(Color.white.opacity(0.08), lineWidth: 0.75)
        )
    }
}
