import SwiftUI
import UIKit

/// 主界面：Apple 原生「指南针」极简深色风 + iOS 26 Liquid Glass 交互规范
/// - 内容层（超大海拔数字、精密标尺、2×2 遥测数据、3D 地图）：纯净 OLED 高对比，不堆叠玻璃；
/// - 导航与交互控制层（顶部原生浮动 Toolbar、动态融合状态胶囊、地图浮层）：严格采用 Liquid Glass。
struct ContentView: View {
    @Bindable var viewModel: AltimeterViewModel
    @Environment(\.openURL) private var openURL

    @State private var showCalibrationSheet = false
    @State private var showFullScreenMap = false
    @State private var showWatermarkCamera = false
    @Namespace private var glassNamespace

    private let compassRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        NavigationStack {
            ZStack {
                Color.black.ignoresSafeArea()

                ScrollView(showsIndicators: false) {
                    VStack(spacing: 18) {
                        statusRow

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
                    .padding(.top, 6)
                    .padding(.bottom, 28)
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    CompassHeadingStrip(headingDegrees: viewModel.snapshot.headingDegrees)
                }

                // 原生 ToolbarItemGroup 在 iOS 26 自动渲染为悬浮 Liquid Glass 合并胶囊与滚动边缘柔化
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        viewModel.toggleUnit()
                    } label: {
                        Text(viewModel.unit == .meters ? "m" : "ft")
                            .font(.system(size: 13, weight: .bold, design: .monospaced))
                    }
                    .accessibilityLabel("切换海拔单位")

                    Button {
                        showWatermarkCamera = true
                    } label: {
                        Label("水印拍照", systemImage: "camera.fill")
                    }
                    .accessibilityLabel("打开海拔水印相机")

                    Button {
                        showCalibrationSheet = true
                    } label: {
                        Label("校准", systemImage: "scope")
                    }
                    .accessibilityLabel("打开海拔校准")
                }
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
        .fullScreenCover(isPresented: $showWatermarkCamera) {
            WatermarkCameraView(viewModel: viewModel)
        }
        .onAppear {
            viewModel.start()
        }
    }

    // MARK: - Top Interactive Glass Status Row

    private var statusRow: some View {
        AdaptiveGlassContainer(spacing: 10) {
            HStack(spacing: 8) {
                AccuracyPill(
                    source: viewModel.snapshot.source,
                    accuracyTier: viewModel.snapshot.accuracyTier,
                    verticalAccuracyMeters: viewModel.snapshot.verticalAccuracyMeters,
                    unit: viewModel.unit,
                    isSimulated: viewModel.isSimulatedMode,
                    onTap: { showCalibrationSheet = true }
                )
                .adaptiveGlassID("accuracy-pill", in: glassNamespace)

                Spacer()

                if let cal = viewModel.calibration {
                    Button {
                        showCalibrationSheet = true
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "checkmark.circle.fill")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(Color(red: 0.19, green: 0.82, blue: 0.35))
                            Text(cal.method.label)
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(.white)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 7)
                    }
                    .buttonStyle(.plain)
                    .adaptiveGlassCapsule(interactive: true)
                    .adaptiveGlassID("cal-badge", in: glassNamespace)
                }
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
            .adaptiveGlassButton(prominent: true, tint: compassRed)
        }
        .padding(14)
        .background(compassRed.opacity(0.14), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(compassRed.opacity(0.32), lineWidth: 0.75)
        )
    }

    // MARK: - Hero Readout (Content Layer)

    private var heroAltitudeSection: some View {
        VStack(spacing: 10) {
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                if let altitude = viewModel.snapshot.displayAltitudeMeters {
                    Text(viewModel.unit.formatInteger(meters: altitude))
                        .font(.system(size: 86, weight: .light, design: .rounded).monospacedDigit())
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
            .padding(.top, 4)
            .accessibilityElement(children: .combine)

            AltitudeScaleBar(
                altitudeMeters: viewModel.snapshot.displayAltitudeMeters,
                unit: viewModel.unit
            )

            // 动态融合玻璃微条：相对变化 & 离地高度 (AGL) & 室内兜底提示
            AdaptiveGlassContainer(spacing: 10) {
                HStack(spacing: 10) {
                    if let rel = viewModel.relativeChangeSinceAnchorMeters {
                        Label {
                            Text("相对 \(viewModel.unit.formatPrecise(meters: rel, showSign: true))")
                                .font(.system(size: 12, weight: .medium).monospacedDigit())
                        } icon: {
                            Image(systemName: "arrow.up.and.down")
                                .font(.system(size: 10, weight: .semibold))
                        }
                        .foregroundStyle(Color(white: 0.80))
                        .padding(.horizontal, 11)
                        .padding(.vertical, 6)
                        .adaptiveGlassCapsule(interactive: false)
                        .adaptiveGlassID("rel-chip", in: glassNamespace)
                    }

                    if let agl = viewModel.snapshot.heightAboveGroundMeters, abs(agl) >= 2.5 {
                        Label {
                            Text("离地 \(viewModel.unit.formatPrecise(meters: agl, showSign: true))")
                                .font(.system(size: 12, weight: .medium).monospacedDigit())
                        } icon: {
                            Image(systemName: "building.2.fill")
                                .font(.system(size: 10, weight: .semibold))
                        }
                        .foregroundStyle(Color(red: 0.48, green: 0.82, blue: 1.0))
                        .padding(.horizontal, 11)
                        .padding(.vertical, 6)
                        .adaptiveGlassCapsule(interactive: false, tint: Color(red: 0.40, green: 0.78, blue: 1.0))
                        .adaptiveGlassID("agl-chip", in: glassNamespace)
                    }

                    if viewModel.snapshot.isIndoorTerrainFallback {
                        Text("室内 GPS 信号弱，已锁定稳定地形高程")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(Color(white: 0.58))
                    }
                }
            }
            .animation(.spring(response: 0.35, dampingFraction: 0.82), value: viewModel.snapshot.heightAboveGroundMeters != nil)
        }
        .padding(.vertical, 2)
    }

    // MARK: - Telemetry Grid (Content Layer — clean OLED cards, concentric 20pt radius)

    private var telemetryGrid: some View {
        let columns = [
            GridItem(.flexible(), spacing: 12),
            GridItem(.flexible(), spacing: 12)
        ]

        return LazyVGrid(columns: columns, spacing: 12) {
            MetricTile(
                title: "GPS 海拔",
                value: gpsAltitudeText,
                subtitle: gpsAccuracySubtitle,
                systemImage: "location.fill",
                accentColor: Color(red: 0.25, green: 0.65, blue: 1.0)
            )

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
                            .foregroundStyle(Color(white: 0.62))
                    }
                }
                .buttonStyle(.plain)
                .accessibilityLabel("刷新地形高程")
            }

            if viewModel.barometerAvailability.relativeAvailable || viewModel.snapshot.pressureHPa != nil {
                MetricTile(
                    title: "大气压强",
                    value: pressureText,
                    subtitle: String(format: "QNH %.1f hPa", viewModel.effectiveSeaLevelPressureHPa),
                    systemImage: "gauge.with.needle",
                    accentColor: Color(red: 1.0, green: 0.62, blue: 0.04)
                )

                MetricTile(
                    title: "气压计状态",
                    value: barometerStatusValue,
                    subtitle: barometerStatusSubtitle,
                    systemImage: "waveform.path.ecg",
                    accentColor: compassRed
                )
            }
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

    // MARK: - Coordinate Strip

    private var coordinateStrip: some View {
        Button {
            viewModel.toggleCoordinateFormat()
        } label: {
            HStack {
                VStack(alignment: .leading, spacing: 3) {
                    Text("当前坐标")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(Color(white: 0.54))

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
                    .foregroundStyle(Color(white: 0.68))
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Color.white.opacity(0.08), in: Capsule())
            }
            .padding(.horizontal, 15)
            .padding(.vertical, 13)
            .background(Color(white: 0.085), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 20, style: .continuous)
                    .strokeBorder(Color.white.opacity(0.08), lineWidth: 0.75)
            )
        }
        .buttonStyle(LiquidGlassFallbackButtonStyle(prominent: false, tint: .white))
        .accessibilityLabel("切换经纬度格式")
    }
}

#Preview {
    ContentView(viewModel: .makePreview())
}
