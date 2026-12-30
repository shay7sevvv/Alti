import CoreLocation
import MapKit
import SwiftUI

/// 主屏底部内嵌的深色 3D 地形地图预览卡（地图为内容层，顶部悬浮胶囊归属 Liquid Glass 交互层）
struct EmbeddedMapCard: View {
    let coordinate: CLLocationCoordinate2D?
    let terrainElevationMeters: Double?
    let unit: AltitudeUnit
    let onExpand: () -> Void

    @State private var cameraPosition: MapCameraPosition = .automatic
    @State private var hasCenteredOnce = false
    @Namespace private var mapOverlayNamespace

    var body: some View {
        ZStack(alignment: .topLeading) {
            Map(position: $cameraPosition, interactionModes: []) {
                UserAnnotation()
                if let coordinate {
                    Annotation("", coordinate: coordinate) {
                        ZStack {
                            Circle()
                                .fill(Color(red: 1.0, green: 0.27, blue: 0.23).opacity(0.25))
                                .frame(width: 28, height: 28)
                            Circle()
                                .fill(Color(red: 1.0, green: 0.27, blue: 0.23))
                                .frame(width: 10, height: 10)
                                .overlay(Circle().stroke(.white, lineWidth: 2))
                        }
                    }
                }
            }
            .mapStyle(.standard(elevation: .realistic))
            .frame(height: 184)
            .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 24, style: .continuous)
                    .strokeBorder(Color.white.opacity(0.10), lineWidth: 0.75)
            )
            .onTapGesture { onExpand() }

            // 顶部悬浮 Liquid Glass 控制胶囊（同心圆角内边距 12pt）
            AdaptiveGlassContainer(spacing: 12) {
                HStack {
                    HStack(spacing: 5) {
                        Image(systemName: "map.fill")
                            .font(.system(size: 11, weight: .semibold))
                        Text(terrainTitle)
                            .font(.system(size: 12, weight: .semibold).monospacedDigit())
                    }
                    .foregroundStyle(.white)
                    .padding(.horizontal, 11)
                    .padding(.vertical, 7)
                    .adaptiveGlassCapsule(interactive: false, clear: true)
                    .adaptiveGlassID("map-ground-pill", in: mapOverlayNamespace)

                    Spacer()

                    Button(action: onExpand) {
                        HStack(spacing: 4) {
                            Text("选点查高程")
                                .font(.system(size: 12, weight: .semibold))
                            Image(systemName: "arrow.up.left.and.arrow.down.right")
                                .font(.system(size: 10, weight: .bold))
                        }
                        .foregroundStyle(.white)
                        .padding(.horizontal, 11)
                        .padding(.vertical, 7)
                    }
                    .buttonStyle(.plain)
                    .adaptiveGlassCapsule(interactive: true)
                    .adaptiveGlassID("map-expand-pill", in: mapOverlayNamespace)
                }
            }
            .padding(12)
        }
        .onAppear { centerIfNeeded(animated: false) }
        .onChange(of: coordinate?.latitude) { _, _ in
            centerIfNeeded(animated: true)
        }
    }

    private var terrainTitle: String {
        if let terrainElevationMeters {
            return "地面 \(unit.formatPrecise(meters: terrainElevationMeters))"
        }
        return "地形定位图"
    }

    private func centerIfNeeded(animated: Bool) {
        guard let coordinate else { return }
        let region = MKCoordinateRegion(
            center: coordinate,
            span: MKCoordinateSpan(latitudeDelta: 0.012, longitudeDelta: 0.012)
        )
        if animated && hasCenteredOnce {
            withAnimation(.easeInOut(duration: 0.45)) {
                cameraPosition = .region(region)
            }
        } else {
            cameraPosition = .region(region)
            hasCenteredOnce = true
        }
    }
}

/// 全屏交互式 3D 地形高程探索与校准视图（浮动 Liquid Glass 工具栏 + 浮动玻璃 HUD）
struct FullScreenMapElevationView: View {
    @Bindable var viewModel: AltimeterViewModel
    @Environment(\.dismiss) private var dismiss

    @State private var cameraPosition: MapCameraPosition = .automatic
    @State private var isHybridMap = false
    @State private var currentCenter: CLLocationCoordinate2D?
    @State private var showCalibratedToast = false
    @Namespace private var mapControlsNamespace

    private let compassRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        ZStack {
            Map(position: $cameraPosition) {
                UserAnnotation()
                if let userCoord = viewModel.snapshot.coordinate {
                    Annotation("当前位置", coordinate: userCoord) {
                        Circle()
                            .fill(Color.blue)
                            .frame(width: 12, height: 12)
                            .overlay(Circle().stroke(.white, lineWidth: 2))
                    }
                }
            }
            .mapStyle(
                isHybridMap
                    ? .hybrid(elevation: .realistic)
                    : .standard(elevation: .realistic)
            )
            .mapControls {
                MapCompass()
                MapScaleView()
            }
            .onMapCameraChange(frequency: .onEnd) { context in
                let center = context.region.center
                currentCenter = center
                viewModel.inspectMapCoordinate(latitude: center.latitude, longitude: center.longitude)
            }
            .ignoresSafeArea()

            // 屏幕中央精密十字准星
            ZStack {
                Circle()
                    .strokeBorder(compassRed.opacity(0.9), lineWidth: 1.5)
                    .frame(width: 28, height: 28)

                Rectangle()
                    .fill(compassRed)
                    .frame(width: 14, height: 1.5)
                Rectangle()
                    .fill(compassRed)
                    .frame(width: 1.5, height: 14)
            }
            .allowsHitTesting(false)
            .shadow(color: .black.opacity(0.65), radius: 3)

            // 顶部浮动 Liquid Glass 控制层 & 底部同心圆角玻璃 HUD
            VStack {
                AdaptiveGlassContainer(spacing: 10) {
                    HStack {
                        Button {
                            dismiss()
                        } label: {
                            Image(systemName: "xmark")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundStyle(.white)
                                .frame(width: 44, height: 44)
                        }
                        .buttonStyle(.plain)
                        .adaptiveGlassCircle(interactive: true)
                        .adaptiveGlassID("map-close", in: mapControlsNamespace)
                        .accessibilityLabel("关闭全屏地图")

                        Spacer()

                        HStack(spacing: 10) {
                            Button {
                                withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) {
                                    isHybridMap.toggle()
                                }
                            } label: {
                                HStack(spacing: 6) {
                                    Image(systemName: isHybridMap ? "globe.asia.australia.fill" : "map.fill")
                                        .font(.system(size: 13, weight: .semibold))
                                    Text(isHybridMap ? "卫星 3D" : "标准 3D")
                                        .font(.system(size: 13, weight: .semibold))
                                }
                                .foregroundStyle(.white)
                                .padding(.horizontal, 14)
                                .frame(height: 44)
                            }
                            .buttonStyle(.plain)
                            .adaptiveGlassCapsule(interactive: true)
                            .adaptiveGlassID("map-style", in: mapControlsNamespace)

                            if viewModel.snapshot.coordinate != nil {
                                Button {
                                    recenterOnUser()
                                } label: {
                                    Image(systemName: "location.fill")
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundStyle(.white)
                                        .frame(width: 44, height: 44)
                                }
                                .buttonStyle(.plain)
                                .adaptiveGlassCircle(interactive: true)
                                .adaptiveGlassID("map-recenter", in: mapControlsNamespace)
                                .accessibilityLabel("回到当前位置")
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)

                Spacer()

                bottomInspectorHUD
                    .padding(.horizontal, 16)
                    .padding(.bottom, 16)
            }
        }
        .preferredColorScheme(.dark)
        .onAppear {
            recenterOnUser()
            if let coord = viewModel.snapshot.coordinate {
                currentCenter = coord
                viewModel.inspectMapCoordinate(latitude: coord.latitude, longitude: coord.longitude)
            }
        }
    }

    private var bottomInspectorHUD: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                VStack(alignment: .leading, spacing: 3) {
                    Text("准星位置地形高程")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(Color(white: 0.68))

                    if viewModel.isInspectingPin {
                        HStack(spacing: 8) {
                            ProgressView()
                                .tint(.white)
                                .scaleEffect(0.8)
                            Text("查询 DEM 高程...")
                                .font(.system(size: 18, weight: .medium))
                                .foregroundStyle(Color(white: 0.78))
                        }
                    } else if let pin = viewModel.inspectedPin {
                        Text(viewModel.unit.formatPrecise(meters: pin.elevationMeters))
                            .font(.system(size: 32, weight: .semibold, design: .rounded).monospacedDigit())
                            .foregroundStyle(.white)
                            .contentTransition(.numericText(value: pin.elevationMeters))
                    } else if let err = viewModel.pinInspectErrorMessage {
                        Text(err)
                            .font(.system(size: 13))
                            .foregroundStyle(compassRed)
                    } else {
                        Text("拖动地图查询任意点高程")
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(Color(white: 0.72))
                    }
                }

                Spacer()

                if let pin = viewModel.inspectedPin {
                    Text(pin.providerName)
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(Color(white: 0.66))
                        .padding(.horizontal, 9)
                        .padding(.vertical, 4)
                        .background(Color.white.opacity(0.10), in: Capsule())
                }
            }

            if let center = currentCenter {
                Text(viewModel.coordinateFormat.format(latitude: center.latitude, longitude: center.longitude))
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundStyle(Color(white: 0.64))
            }

            if let pin = viewModel.inspectedPin {
                Button {
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.78)) {
                        viewModel.calibrateToPin(pin)
                        showCalibratedToast = true
                    }
                    Task {
                        try? await Task.sleep(nanoseconds: 1_200_000_000)
                        withAnimation(.easeOut(duration: 0.25)) {
                            showCalibratedToast = false
                        }
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: showCalibratedToast ? "checkmark.circle.fill" : "scope")
                            .font(.system(size: 14, weight: .semibold))
                        Text(showCalibratedToast ? "已用该点高程校准气压计" : "以此点高程校准气压计")
                            .font(.system(size: 14, weight: .semibold))
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                }
                .adaptiveGlassButton(
                    prominent: true,
                    tint: showCalibratedToast ? Color(red: 0.19, green: 0.82, blue: 0.35) : compassRed
                )
            }
        }
        // 外层同心圆角 28pt，内部 16pt 内边距形成规范同心圆角几何
        .padding(16)
        .adaptiveGlassPanel(cornerRadius: 28, interactive: false)
    }

    private func recenterOnUser() {
        guard let coord = viewModel.snapshot.coordinate else { return }
        let region = MKCoordinateRegion(
            center: coord,
            span: MKCoordinateSpan(latitudeDelta: 0.015, longitudeDelta: 0.015)
        )
        withAnimation(.easeInOut(duration: 0.4)) {
            cameraPosition = .region(region)
        }
    }
}
