import CoreLocation
import MapKit
import SwiftUI

/// 主屏底部内嵌的深色 3D 地形地图预览卡
struct EmbeddedMapCard: View {
    let coordinate: CLLocationCoordinate2D?
    let terrainElevationMeters: Double?
    let unit: AltitudeUnit
    let onExpand: () -> Void

    @State private var cameraPosition: MapCameraPosition = .automatic
    @State private var hasCenteredOnce = false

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
            .frame(height: 172)
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 20, style: .continuous)
                    .strokeBorder(Color.white.opacity(0.10), lineWidth: 0.75)
            )
            .onTapGesture { onExpand() }

            // 顶部渐变与功能条
            HStack {
                HStack(spacing: 5) {
                    Image(systemName: "map.fill")
                        .font(.system(size: 11, weight: .semibold))
                    Text(terrainTitle)
                        .font(.system(size: 12, weight: .semibold).monospacedDigit())
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(.ultraThinMaterial, in: Capsule())

                Spacer()

                Button(action: onExpand) {
                    HStack(spacing: 4) {
                        Text("选点查高程")
                            .font(.system(size: 11, weight: .semibold))
                        Image(systemName: "arrow.up.left.and.arrow.down.right")
                            .font(.system(size: 10, weight: .bold))
                    }
                    .foregroundStyle(.white)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(.ultraThinMaterial, in: Capsule())
                }
                .buttonStyle(.plain)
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

/// 全屏交互式 3D 地形高程探索与校准视图
struct FullScreenMapElevationView: View {
    @Bindable var viewModel: AltimeterViewModel
    @Environment(\.dismiss) private var dismiss

    @State private var cameraPosition: MapCameraPosition = .automatic
    @State private var isHybridMap = false
    @State private var currentCenter: CLLocationCoordinate2D?
    @State private var showCalibratedToast = false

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

            // 屏幕中央精密十字准星（拖动地图瞄准任意地点）
            ZStack {
                Circle()
                    .strokeBorder(compassRed.opacity(0.85), lineWidth: 1.5)
                    .frame(width: 28, height: 28)

                Rectangle()
                    .fill(compassRed)
                    .frame(width: 14, height: 1.5)
                Rectangle()
                    .fill(compassRed)
                    .frame(width: 1.5, height: 14)
            }
            .allowsHitTesting(false)
            .shadow(color: .black.opacity(0.6), radius: 3)

            // 顶部控制栏 & 底部高程 HUD
            VStack {
                HStack {
                    Button {
                        dismiss()
                    } label: {
                        Image(systemName: "xmark")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(.white)
                            .frame(width: 40, height: 40)
                            .background(.ultraThinMaterial, in: Circle())
                    }

                    Spacer()

                    HStack(spacing: 8) {
                        Button {
                            withAnimation(.easeInOut(duration: 0.2)) {
                                isHybridMap.toggle()
                            }
                        } label: {
                            HStack(spacing: 5) {
                                Image(systemName: isHybridMap ? "globe.asia.australia.fill" : "map.fill")
                                    .font(.system(size: 12, weight: .semibold))
                                Text(isHybridMap ? "卫星 3D" : "标准 3D")
                                    .font(.system(size: 12, weight: .semibold))
                            }
                            .foregroundStyle(.white)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 9)
                            .background(.ultraThinMaterial, in: Capsule())
                        }

                        if viewModel.snapshot.coordinate != nil {
                            Button {
                                recenterOnUser()
                            } label: {
                                Image(systemName: "location.fill")
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .frame(width: 40, height: 40)
                                    .background(.ultraThinMaterial, in: Circle())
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
                        .foregroundStyle(Color(white: 0.62))

                    if viewModel.isInspectingPin {
                        HStack(spacing: 8) {
                            ProgressView()
                                .tint(.white)
                                .scaleEffect(0.8)
                            Text("查询 DEM 高程...")
                                .font(.system(size: 18, weight: .medium))
                                .foregroundStyle(Color(white: 0.75))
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
                            .foregroundStyle(Color(white: 0.7))
                    }
                }

                Spacer()

                if let pin = viewModel.inspectedPin {
                    Text(pin.providerName)
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(Color(white: 0.55))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(Color.white.opacity(0.08), in: Capsule())
                }
            }

            if let center = currentCenter {
                Text(viewModel.coordinateFormat.format(latitude: center.latitude, longitude: center.longitude))
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundStyle(Color(white: 0.58))
            }

            if let pin = viewModel.inspectedPin {
                Button {
                    viewModel.calibrateToPin(pin)
                    showCalibratedToast = true
                    Task {
                        try? await Task.sleep(nanoseconds: 1_200_000_000)
                        showCalibratedToast = false
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: showCalibratedToast ? "checkmark.circle.fill" : "scope")
                            .font(.system(size: 14, weight: .semibold))
                        Text(showCalibratedToast ? "已用该点高程校准气压计" : "以此点高程校准气压计")
                            .font(.system(size: 14, weight: .semibold))
                    }
                    .foregroundStyle(.black)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .background(showCalibratedToast ? Color(red: 0.19, green: 0.82, blue: 0.35) : .white, in: RoundedRectangle(cornerRadius: 13, style: .continuous))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(16)
        .background(Color(white: 0.08).opacity(0.94), in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .strokeBorder(Color.white.opacity(0.12), lineWidth: 0.75)
        )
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
