import SwiftUI

/// 气压计与海拔校准弹窗（地形一键校准 / GPS 锚定 / 手动海拔 / QNH 海平面气压微调）
struct CalibrationSheet: View {
    @Bindable var viewModel: AltimeterViewModel
    @Environment(\.dismiss) private var dismiss

    @State private var manualAltitudeText: String = ""
    @State private var qnhPressureHPa: Double = CalibrationState.standardSeaLevelPressureHPa
    @FocusState private var isAltitudeFieldFocused: Bool

    private let compassRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    currentStatusCard
                    quickCalibrationSection
                    manualAltitudeSection
                    if viewModel.snapshot.pressureHPa != nil {
                        qnhCalibrationSection
                    }
                    if viewModel.calibration != nil {
                        resetSection
                    }
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 14)
            }
            .background(Color.black.ignoresSafeArea())
            .navigationTitle("海拔校准")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }
                        .fontWeight(.semibold)
                        .foregroundStyle(.white)
                }
            }
        }
        .preferredColorScheme(.dark)
        .onAppear {
            qnhPressureHPa = min(max(viewModel.effectiveSeaLevelPressureHPa, 960.0), 1050.0)
            if let current = viewModel.snapshot.displayAltitudeMeters {
                let converted = viewModel.unit.convert(meters: current)
                manualAltitudeText = String(format: "%.1f", converted)
            }
        }
    }

    // MARK: - Current Calibration Status

    private var currentStatusCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("当前校准基准")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(Color(white: 0.56))
                Spacer()
                if let cal = viewModel.calibration {
                    Text(cal.method.label)
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(Color(red: 0.19, green: 0.82, blue: 0.35))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(Color(red: 0.19, green: 0.82, blue: 0.35).opacity(0.15), in: Capsule())
                } else {
                    Text("自动模式")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(Color(white: 0.6))
                }
            }

            if let cal = viewModel.calibration {
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    Text(viewModel.unit.formatPrecise(meters: cal.referenceAltitudeMeters))
                        .font(.system(size: 26, weight: .semibold, design: .rounded).monospacedDigit())
                        .foregroundStyle(.white)

                    Text(String(format: "QNH %.1f hPa", cal.seaLevelPressureHPa))
                        .font(.system(size: 12, weight: .medium).monospacedDigit())
                        .foregroundStyle(Color(white: 0.55))
                }
            } else {
                Text("尚未锁定手动基准。气压计上线后会自动结合高精度 GPS 或地形高程平滑融合。")
                    .font(.system(size: 13))
                    .foregroundStyle(Color(white: 0.65))
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .background(Color(white: 0.09), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(Color.white.opacity(0.08), lineWidth: 0.75)
        )
    }

    // MARK: - Quick 1-Tap Calibration

    private var quickCalibrationSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("一键校准")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(Color(white: 0.6))

            VStack(spacing: 10) {
                quickActionButton(
                    title: "用当前地图地形高程校准",
                    subtitle: viewModel.snapshot.terrainElevationMeters.map {
                        "地面高程 \(viewModel.unit.formatPrecise(meters: $0)) · 适合站在地面时校准"
                    } ?? "正在获取当前位置 DEM 地形高程...",
                    systemImage: "mountain.2.fill",
                    isEnabled: viewModel.snapshot.terrainElevationMeters != nil
                ) {
                    if viewModel.calibrateToTerrain() {
                        dismiss()
                    }
                }

                quickActionButton(
                    title: "用当前 GPS 卫星读数校准",
                    subtitle: gpsSubtitle,
                    systemImage: "location.fill",
                    isEnabled: viewModel.snapshot.gpsAltitudeMeters != nil && (viewModel.snapshot.gpsVerticalAccuracyMeters ?? -1) >= 0
                ) {
                    if viewModel.calibrateToGPS() {
                        dismiss()
                    }
                }
            }
        }
    }

    private var gpsSubtitle: String {
        if let gps = viewModel.snapshot.gpsAltitudeMeters,
           let acc = viewModel.snapshot.gpsVerticalAccuracyMeters,
           acc >= 0 {
            return "GPS \(viewModel.unit.formatPrecise(meters: gps)) (\(viewModel.unit.formatAccuracy(meters: acc)))"
        }
        return "暂无有效 GPS 垂直高度信号"
    }

    private func quickActionButton(
        title: String,
        subtitle: String,
        systemImage: String,
        isEnabled: Bool,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: systemImage)
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(isEnabled ? .white : Color(white: 0.4))
                    .frame(width: 36, height: 36)
                    .background(Color.white.opacity(isEnabled ? 0.12 : 0.05), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(isEnabled ? .white : Color(white: 0.45))
                    Text(subtitle)
                        .font(.system(size: 11).monospacedDigit())
                        .foregroundStyle(Color(white: 0.52))
                        .lineLimit(1)
                }

                Spacer()

                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(Color(white: 0.4))
            }
            .padding(13)
            .background(Color(white: 0.09), in: RoundedRectangle(cornerRadius: 15, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 15, style: .continuous)
                    .strokeBorder(Color.white.opacity(0.08), lineWidth: 0.75)
            )
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled)
    }

    // MARK: - Manual Known Altitude Input

    private var manualAltitudeSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("手动输入已知海拔（如山顶界碑）")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(Color(white: 0.6))

            HStack(spacing: 10) {
                HStack {
                    TextField("输入海拔", text: $manualAltitudeText)
                        .keyboardType(.numbersAndPunctuation)
                        .focused($isAltitudeFieldFocused)
                        .font(.system(size: 18, weight: .medium, design: .rounded).monospacedDigit())
                        .foregroundStyle(.white)

                    Text(viewModel.unit.symbol)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Color(white: 0.55))
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 11)
                .background(Color(white: 0.12), in: RoundedRectangle(cornerRadius: 12, style: .continuous))

                Button {
                    if let parsed = Double(manualAltitudeText.trimmingCharacters(in: .whitespacesAndNewlines)) {
                        let meters = viewModel.unit.toMeters(parsed)
                        viewModel.calibrateManually(altitudeMeters: meters)
                        isAltitudeFieldFocused = false
                        dismiss()
                    }
                } label: {
                    Text("应用")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(.black)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 12)
                        .background(.white, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
                .disabled(Double(manualAltitudeText.trimmingCharacters(in: .whitespacesAndNewlines)) == nil)
            }
        }
        .padding(16)
        .background(Color(white: 0.09), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(Color.white.opacity(0.08), lineWidth: 0.75)
        )
    }

    // MARK: - QNH Sea Level Pressure Calibration

    private var qnhCalibrationSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("海平面参考气压 (QNH)")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(Color(white: 0.6))
                Spacer()
                Text(String(format: "%.2f hPa", qnhPressureHPa))
                    .font(.system(size: 14, weight: .semibold).monospacedDigit())
                    .foregroundStyle(.white)
            }

            Slider(value: $qnhPressureHPa, in: 960.0...1050.0, step: 0.25)
                .tint(compassRed)

            HStack {
                if let p = viewModel.snapshot.pressureHPa,
                   let previewAlt = AltitudeMath.barometricAltitudeMeters(
                    pressureHPa: p,
                    seaLevelPressureHPa: qnhPressureHPa
                   ) {
                    Text("推算海拔：\(viewModel.unit.formatPrecise(meters: previewAlt))")
                        .font(.system(size: 12, weight: .medium).monospacedDigit())
                        .foregroundStyle(Color(white: 0.68))
                }

                Spacer()

                Button("标准 1013.25") {
                    qnhPressureHPa = CalibrationState.standardSeaLevelPressureHPa
                }
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(Color(white: 0.6))
            }

            Button {
                if viewModel.calibrateWithQNH(seaLevelPressureHPa: qnhPressureHPa) {
                    dismiss()
                }
            } label: {
                Text("按此 QNH 气压校准")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 11)
                    .background(Color.white.opacity(0.14), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
            .buttonStyle(.plain)
        }
        .padding(16)
        .background(Color(white: 0.09), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(Color.white.opacity(0.08), lineWidth: 0.75)
        )
    }

    // MARK: - Reset

    private var resetSection: some View {
        Button(role: .destructive) {
            viewModel.resetCalibration()
            dismiss()
        } label: {
            Text("恢复自动传感器融合")
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(compassRed)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 13)
                .background(compassRed.opacity(0.12), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}
