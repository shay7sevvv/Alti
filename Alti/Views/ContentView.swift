import SwiftUI
import UIKit

/// 主界面：Apple 原生「指南针」极简深色风 OLED 海拔仪
struct ContentView: View {
    @Bindable var viewModel: AltimeterViewModel
    @Environment(\.openURL) private var openURL

    @State private var showCalibrationSheet = false
    @State private var showFullScreenMap = false

    private let compassRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            ScrollView(showsIndicators: false) {
                VStack(spacing: 18) {
                    topBar

                    if viewModel.locationAuthState == .denied || viewModel.locationAuthState == .restricted {
                        permissionBanner
                    }

                    heroAltitudeSection

                    telemetryGrid

                    coordinateStrip

                    EmbeddedMapCard(
                        coordinate: viewModel.snapshot.coordinate,
                        terrainElevationMeters: viewModel.snapshot.terrainElevationMeters,
                        unit: viewModel.unit,
                        onExpand: { showFullScreenMap = true }
                    )
                }
                .padding(.horizontal, 18)
                .padding(.top, 8)
                .padding(.bottom, 28)
            }
        }
        .preferredColorScheme(.dark)
        .sensoryFeedback(.selection, trigger: viewModel.hapticTriggerCount)
        .sheet(isPresented: $showCalibrationSheet) {
            CalibrationSheet(viewModel: viewModel)
                .presentationDetents([.medium, .large])
                .presentationDragIndicator(.visible)
        }
        .fullScreenCover(isPresented: $showFullScreenMap) {
            FullScreenMapElevationView(viewModel: viewModel)
        }
        .onAppear {
            viewModel.start()
        }
    }

    // MARK: - Top Bar

    private var topBar: some View {
        VStack(spacing: 12) {
            CompassHeadingStrip(headingDegrees: viewModel.snapshot.headingDegrees)

            HStack(spacing: 8) {
                AccuracyPill(
                    source: viewModel.snapshot.source,
                    accuracyTier: viewModel.snapshot.accuracyTier,
                    verticalAccuracyMeters: viewModel.snapshot.verticalAccuracyMeters,
                    unit: viewModel.unit,
                    isSimulated: viewModel.isSimulatedMode
                )

                Spacer()

                // 单位一键切换 (m / ft)
                Button {
                    viewModel.toggleUnit()
                } label: {
                    Text(viewModel.unit == .meters ? "m" : "ft")
                        .font(.system(size: 13, weight: .bold, design: .monospaced))
                        .foregroundStyle(.white)
                        .frame(width: 34, height: 30)
                        .background(Color(white: 0.13), in: Capsule())
                        .overlay(
                            Capsule().strokeBorder(Color.white.opacity(0.10), lineWidth: 0.75)
                        )
                }
                .buttonStyle(.plain)
                .accessibilityLabel("切换海拔单位")

                // 校准入口
                Button {
                    showCalibrationSheet = true
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "scope")
                            .font(.system(size: 12, weight: .semibold))
                        Text("校准")
                            .font(.system(size: 12, weight: .semibold))
                    }
                    .foregroundStyle(.white)
                    .padding(.horizontal, 11)
                    .frame(height: 30)
                    .background(Color(white: 0.13), in: Capsule())
                    .overlay(
                        Capsule().strokeBorder(Color.white.opacity(0.10), lineWidth: 0.75)
                    )
                }
                .buttonStyle(.plain)
            }
        }
    }

    // MARK: - Permission Banner

    private var permissionBanner: some View {
        HStack(spacing: 12) {
            Image(systemName: "location.slash.fill")
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(compassRed)

            VStack(alignment: .leading, spacing: 2) {
                Text("未开启定位权限")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(.white)
                Text("开启「使用 App 期间」定位以获取 GPS 海拔与地图地形校准")
                    .font(.system(size: 11))
                    .foregroundStyle(Color(white: 0.62))
            }

            Spacer()

            Button("去设置") {
                if let url = URL(string: UIApplication.openSettingsURLString) {
                    openURL(url)
                }
            }
            .font(.system(size: 12, weight: .semibold))
            .foregroundStyle(.black)
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(.white, in: Capsule())
        }
        .padding(13)
        .background(compassRed.opacity(0.14), in: RoundedRectangle(cornerRadius: 15, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 15, style: .continuous)
                .strokeBorder(compassRed.opacity(0.32), lineWidth: 0.75)
        )
    }

    // MARK: - Hero Readout

    private var heroAltitudeSection: some View {
        VStack(spacing: 10) {
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                if let altitude = viewModel.snapshot.displayAltitudeMeters {
                    Text(viewModel.unit.formatInteger(meters: altitude))
                        .font(.system(size: 84, weight: .light, design: .rounded).monospacedDigit())
                        .foregroundStyle(.white)
                        .contentTransition(.numericText(value: altitude.rounded()))
                        .animation(.easeOut(duration: 0.25), value: altitude.rounded())
                        .lineLimit(1)
                        .minimumScaleFactor(0.65)

                    Text(viewModel.unit.symbol)
                        .font(.system(size: 26, weight: .regular, design: .rounded))
                        .foregroundStyle(Color(white: 0.52))
                } else {
                    Text("— —")
                        .font(.system(size: 72, weight: .ultraLight, design: .rounded))
                        .foregroundStyle(Color(white: 0.38))
                }
            }
            .padding(.top, 8)
            .accessibilityElement(children: .combine)

            // 精密动态刻度标尺
            AltitudeScaleBar(
                altitudeMeters: viewModel.snapshot.displayAltitudeMeters,
                unit: viewModel.unit
            )

            // 次级状态微条：相对变化 & 离地高度 (AGL)
            HStack(spacing: 10) {
                if let rel = viewModel.relativeChangeSinceAnchorMeters {
                    Label {
                        Text("相对 \(viewModel.unit.formatPrecise(meters: rel, showSign: true))")
                            .font(.system(size: 12, weight: .medium).monospacedDigit())
                    } icon: {
                        Image(systemName: "arrow.up.and.down")
                            .font(.system(size: 10, weight: .semibold))
                    }
                    .foregroundStyle(Color(white: 0.72))
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Color(white: 0.10), in: Capsule())
                }

                if let agl = viewModel.snapshot.heightAboveGroundMeters, abs(agl) >= 2.5 {
                    Label {
                        Text("离地 \(viewModel.unit.formatPrecise(meters: agl, showSign: true))")
                            .font(.system(size: 12, weight: .medium).monospacedDigit())
                    } icon: {
                        Image(systemName: "building.2.fill")
                            .font(.system(size: 10, weight: .semibold))
                    }
                    .foregroundStyle(Color(red: 0.40, green: 0.78, blue: 1.0))
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Color(red: 0.40, green: 0.78, blue: 1.0).opacity(0.12), in: Capsule())
                } else if let cal = viewModel.calibration {
                    Label {
                        Text(cal.method.label)
                            .font(.system(size: 12, weight: .medium))
                    } icon: {
                        Image(systemName: "checkmark.circle.fill")
                            .font(.system(size: 10, weight: .semibold))
                    }
                    .foregroundStyle(Color(red: 0.19, green: 0.82, blue: 0.35))
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Color(red: 0.19, green: 0.82, blue: 0.35).opacity(0.12), in: Capsule())
                }
            }
        }
        .padding(.vertical, 4)
    }

    // MARK: - Telemetry Grid

    private var telemetryGrid: some View {
        let columns = [
            GridItem(.flexible(), spacing: 12),
            GridItem(.flexible(), spacing: 12)
        ]

        return LazyVGrid(columns: columns, spacing: 12) {
            // 1. GPS 海拔
            MetricTile(
                title: "GPS 海拔",
                value: gpsAltitudeText,
                subtitle: gpsAccuracySubtitle,
                systemImage: "location.fill",
                accentColor: Color(red: 0.25, green: 0.65, blue: 1.0)
            )

            // 2. 地形 DEM 高程（带手动刷新按钮）
            MetricTile(
                title: "地形高程",
                value: terrainAltitudeText,
                subtitle: terrainSubtitle,
                systemImage: "mountain.2.fill",
                accentColor: Color(red: 0.19, green: 0.82, blue: 0.35)
            ) {
                Button {
                    viewModel.refreshTerrainElevation(force: true)
                } label: {
                    if viewModel.isFetchingTerrain {
                        ProgressView()
                            .scaleEffect(0.65)
                            .tint(.white)
                    } else {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(Color(white: 0.58))
                    }
                }
                .buttonStyle(.plain)
                .accessibilityLabel("刷新地形高程")
            }

            // 3. 实时大气压
            MetricTile(
                title: "大气压强",
                value: pressureText,
                subtitle: String(format: "QNH %.1f hPa", viewModel.effectiveSeaLevelPressureHPa),
                systemImage: "gauge.with.needle",
                accentColor: Color(red: 1.0, green: 0.62, blue: 0.04)
            )

            // 4. 硬件融合 / 气压状态
            MetricTile(
                title: "气压计状态",
                value: barometerStatusValue,
                subtitle: barometerStatusSubtitle,
                systemImage: "waveform.path.ecg",
                accentColor: compassRed
            )
        }
    }

    private var gpsAltitudeText: String {
        guard let gps = viewModel.snapshot.gpsAltitudeMeters,
              let vAcc = viewModel.snapshot.gpsVerticalAccuracyMeters,
              vAcc >= 0 else {
            return "--"
        }
        return viewModel.unit.formatPrecise(meters: gps)
    }

    private var gpsAccuracySubtitle: String {
        guard let vAcc = viewModel.snapshot.gpsVerticalAccuracyMeters, vAcc >= 0 else {
            return "室内或搜星中"
        }
        return "垂直精度 \(viewModel.unit.formatAccuracy(meters: vAcc))"
    }

    private var terrainAltitudeText: String {
        guard let terrain = viewModel.snapshot.terrainElevationMeters else {
            return viewModel.isFetchingTerrain ? "查询中" : "--"
        }
        return viewModel.unit.formatPrecise(meters: terrain)
    }

    private var terrainSubtitle: String {
        if let err = viewModel.terrainErrorMessage, viewModel.snapshot.terrainElevationMeters == nil {
            return err
        }
        return viewModel.snapshot.terrainProviderName ?? "等待定位坐标"
    }

    private var pressureText: String {
        guard let pressure = viewModel.snapshot.pressureHPa else {
            return viewModel.barometerAvailability.relativeAvailable ? "读取中" : "无传感器"
        }
        return String(format: "%.1f hPa", pressure)
    }

    private var barometerStatusValue: String {
        if let absAlt = viewModel.snapshot.absoluteBarometerAltitudeMeters {
            return viewModel.unit.formatPrecise(meters: absAlt)
        }
        if viewModel.barometerAvailability.relativeAvailable {
            return "已启用"
        }
        return "不可用"
    }

    private var barometerStatusSubtitle: String {
        if let acc = viewModel.snapshot.absoluteBarometerAccuracyMeters {
            return "硬件绝对高度 \(viewModel.unit.formatAccuracy(meters: acc))"
        }
        if viewModel.barometerAvailability.relativeAvailable {
            return "相对气压追踪中"
        }
        return "将使用 GPS 与地形"
    }

    // MARK: - Coordinate Strip (Tap to toggle DMS / Decimal)

    private var coordinateStrip: some View {
        Button {
            viewModel.toggleCoordinateFormat()
        } label: {
            HStack {
                VStack(alignment: .leading, spacing: 3) {
                    Text("当前坐标")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(Color(white: 0.52))

                    if let lat = viewModel.snapshot.latitude, let lon = viewModel.snapshot.longitude {
                        Text(viewModel.coordinateFormat.format(latitude: lat, longitude: lon))
                            .font(.system(size: 14, weight: .semibold, design: .monospaced))
                            .foregroundStyle(.white)
                    } else {
                        Text("正在获取卫星坐标...")
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(Color(white: 0.55))
                    }
                }

                Spacer()

                Text(viewModel.coordinateFormat.shortLabel)
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(Color(white: 0.65))
                    .padding(.horizontal, 9)
                    .padding(.vertical, 5)
                    .background(Color.white.opacity(0.08), in: Capsule())
            }
            .padding(.horizontal, 15)
            .padding(.vertical, 12)
            .background(Color(white: 0.085), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .strokeBorder(Color.white.opacity(0.08), lineWidth: 0.75)
            )
        }
        .buttonStyle(.plain)
        .accessibilityLabel("切换经纬度格式")
    }
}

#Preview {
    ContentView(viewModel: .makePreview())
}
