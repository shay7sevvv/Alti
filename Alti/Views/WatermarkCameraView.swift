import AVFoundation
import SwiftUI
import UIKit

/// 全屏沉浸式前后置海拔 & GPS 水印相机（AVFoundation + iOS 26 Liquid Glass 极简规范）：
/// - 顶栏精简至「关闭 ×」「闪光灯（后置）」「水印设置」；
/// - 取景器支持双指平滑变焦、动态多摄焦段（0.5× / 1× / 2×）与点按对焦 + 拖拽调曝光（EV）；
/// - 水印细节（中文地点、自定义备注、时间、航向、前置镜像）统一收纳于原生半屏 Liquid Glass Sheet，偏好持久化；
/// - 「画廊底栏」使用 layoutPriority(1) 确保小屏与大字体下绝不裁切。
struct WatermarkCameraView: View {
    @Bindable var viewModel: AltimeterViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    @State private var camera = CameraSessionManager()
    @State private var prefs = CameraWatermarkPreferences.load()
    @State private var showWatermarkSheet = false
    @State private var showShutterFlash = false
    @State private var focusIndicator: CGPoint?
    @State private var focusDismissTask: Task<Void, Never>?
    @State private var viewingAsset: CapturedWatermarkAsset?
    @State private var flipTurns: Double = 0
    @State private var clockNow = Date()
    @State private var hapticCount: Int = 0

    // 按需中文逆地理编码（150 m 空间缓存，零后台轮询）
    @State private var geocodingService = ReverseGeocodingService()
    @State private var resolvedPlaceName: String?
    @State private var isResolvingPlace = false
    @State private var placeRefreshToken = 0

    @Namespace private var glassNamespace

    private let accentRed = Color(red: 1.0, green: 0.27, blue: 0.23)
    private let focusGold = Color(red: 1.0, green: 0.84, blue: 0.04)

    private var zoomPresets: [Double] {
        CameraZoomPolicy.presets(minZoom: camera.minDisplayZoom, maxZoom: camera.maxDisplayZoom)
    }

    private var liveMetadata: WatermarkMetadata {
        WatermarkMetadata(
            snapshot: viewModel.snapshot,
            unit: viewModel.unit,
            coordinateFormat: viewModel.coordinateFormat,
            showTimestamp: prefs.showTimestamp,
            showHeading: prefs.showHeading,
            placeName: resolvedPlaceName,
            showPlaceName: prefs.showPlaceName,
            customNote: prefs.customNote,
            capturedAt: clockNow
        )
    }

    private var placeTaskID: String {
        let latStr = viewModel.snapshot.latitude.map { String(format: "%.4f", $0) } ?? "nil"
        let lonStr = viewModel.snapshot.longitude.map { String(format: "%.4f", $0) } ?? "nil"
        return "\(latStr),\(lonStr),\(prefs.showPlaceName),\(placeRefreshToken)"
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            if camera.authState == .denied {
                permissionDeniedView
            } else {
                VStack(spacing: 0) {
                    topControls
                        .padding(.horizontal, 14)
                        .padding(.top, 6)
                        .padding(.bottom, 8)

                    viewfinderCard
                        .padding(.horizontal, 10)
                        .frame(maxHeight: .infinity)

                    if !zoomPresets.isEmpty {
                        zoomPresetBar
                            .padding(.top, 10)
                    } else {
                        Spacer().frame(height: 6)
                    }

                    modeSelectorStrip
                        .padding(.top, 8)
                        .padding(.bottom, 6)

                    bottomShutterBar
                        .padding(.horizontal, 28)
                        .padding(.vertical, 10)
                }
            }
        }
        .preferredColorScheme(.dark)
        .sensoryFeedback(.selection, trigger: hapticCount)
        .onChange(of: prefs) { _, newValue in
            newValue.save()
        }
        .onAppear {
            camera.checkAndStart()
        }
        .onDisappear {
            focusDismissTask?.cancel()
            camera.stopSession()
        }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 15_000_000_000)
                clockNow = Date()
            }
        }
        .task(id: placeTaskID) {
            guard prefs.showPlaceName,
                  let lat = viewModel.snapshot.latitude,
                  let lon = viewModel.snapshot.longitude else {
                return
            }
            isResolvingPlace = true
            let name = await geocodingService.resolvePlaceName(
                latitude: lat,
                longitude: lon,
                forceRefresh: placeRefreshToken > 0
            )
            if let name, !name.isEmpty {
                resolvedPlaceName = name
            }
            isResolvingPlace = false
        }
        .sheet(isPresented: $showWatermarkSheet) {
            WatermarkSettingsSheet(
                prefs: $prefs,
                resolvedPlaceName: resolvedPlaceName,
                isResolvingPlace: isResolvingPlace,
                hasCoordinates: viewModel.snapshot.latitude != nil && viewModel.snapshot.longitude != nil,
                onRefreshPlace: { placeRefreshToken += 1 }
            )
            .presentationDetents([.medium, .large])
            .presentationDragIndicator(.visible)
        }
        .fullScreenCover(item: $viewingAsset) { asset in
            CapturedPhotoViewerSheet(asset: asset)
        }
    }

    // MARK: - Minimal Top Liquid Glass Bar (Close | Flash + Watermark Settings)

    private var topControls: some View {
        AdaptiveGlassContainer(spacing: 10) {
            HStack(spacing: 8) {
                Button {
                    dismiss()
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(width: 38, height: 38)
                }
                .buttonStyle(.plain)
                .adaptiveGlassCircle(interactive: true)
                .adaptiveGlassID("cam-close", in: glassNamespace)
                .accessibilityLabel("关闭水印相机")

                Spacer()

                if camera.position == .back {
                    Button {
                        camera.cycleFlash()
                        hapticCount += 1
                    } label: {
                        Image(systemName: camera.flashOption.systemImage)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(camera.flashOption == .on ? focusGold : .white)
                            .frame(width: 38, height: 38)
                    }
                    .buttonStyle(.plain)
                    .adaptiveGlassCircle(interactive: true)
                    .adaptiveGlassID("cam-flash", in: glassNamespace)
                    .accessibilityLabel(camera.flashOption.accessibilityLabel)
                }

                Button {
                    showWatermarkSheet = true
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "slider.horizontal.3")
                            .font(.system(size: 13, weight: .semibold))
                        Text("水印")
                            .font(.system(size: 12, weight: .semibold))
                        if !prefs.customNote.trimmingCharacters(in: .whitespaces).isEmpty {
                            Circle()
                                .fill(accentRed)
                                .frame(width: 5, height: 5)
                        }
                    }
                    .foregroundStyle(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                }
                .buttonStyle(.plain)
                .adaptiveGlassCapsule(interactive: true)
                .adaptiveGlassID("cam-settings", in: glassNamespace)
                .accessibilityLabel("水印设置")
            }
        }
    }

    // MARK: - Live Viewfinder Card (Zero-Clip Gallery Bar + Zoom / Focus / EV Gestures)

    private var viewfinderCard: some View {
        ZStack(alignment: .top) {
            VStack(spacing: 0) {
                GeometryReader { geo in
                    ZStack {
                        CameraPreviewRepresentable(
                            session: camera.session,
                            currentZoomProvider: { camera.currentDisplayZoom },
                            currentExposureProvider: { camera.currentExposureBias },
                            isExposureActiveProvider: { focusIndicator != nil && camera.exposureSupported },
                            onTapToFocus: { viewPoint, devicePoint in
                                camera.focus(at: devicePoint)
                                focusIndicator = viewPoint
                                scheduleFocusAutoHide()
                            },
                            onPinchZoom: { targetZoom in
                                camera.setDisplayZoom(targetZoom)
                            },
                            onExposureDrag: { targetBias in
                                camera.setExposureBias(targetBias)
                                scheduleFocusAutoHide()
                            },
                            exposureRange: (camera.minExposureBias, camera.maxExposureBias)
                        )

                        if prefs.style != .galleryFrame {
                            LiveWatermarkPreviewLayer(
                                metadata: liveMetadata,
                                style: prefs.style,
                                onTapWatermark: { showWatermarkSheet = true }
                            )
                        }

                        if let pt = focusIndicator {
                            FocusAndExposureOverlay(
                                point: pt,
                                containerSize: geo.size,
                                exposureSupported: camera.exposureSupported,
                                exposureBias: camera.currentExposureBias,
                                minBias: camera.minExposureBias,
                                maxBias: camera.maxExposureBias,
                                focusColor: focusGold
                            )
                        }

                        if showShutterFlash {
                            Color.white.opacity(0.75)
                                .allowsHitTesting(false)
                                .transition(.opacity)
                        }
                    }
                    .clipped()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)

                if prefs.style == .galleryFrame {
                    LiveGalleryFrameBar(metadata: liveMetadata) {
                        showWatermarkSheet = true
                    }
                    .fixedSize(horizontal: false, vertical: true)
                    .layoutPriority(1)
                }
            }
            .background(Color(white: 0.06))
            .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))

            if let banner = camera.statusBanner {
                Text(banner)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .adaptiveGlassCapsule(interactive: false)
                    .padding(.top, 12)
                    .transition(.opacity)
            }
        }
        .animation(.easeOut(duration: 0.2), value: camera.statusBanner)
        .animation(.easeOut(duration: 0.14), value: showShutterFlash)
    }

    // MARK: - Dynamic Liquid Glass Zoom Preset Capsule

    private var zoomPresetBar: some View {
        let matchesPreset = zoomPresets.contains {
            CameraZoomPolicy.isPresetActive(currentZoom: camera.currentDisplayZoom, preset: $0)
        }
        return AdaptiveGlassContainer(spacing: 4) {
            HStack(spacing: 2) {
                ForEach(zoomPresets, id: \.self) { preset in
                    let active = CameraZoomPolicy.isPresetActive(currentZoom: camera.currentDisplayZoom, preset: preset)
                    Button {
                        camera.setDisplayZoom(preset)
                        hapticCount += 1
                    } label: {
                        Text(CameraZoomPolicy.formatZoomLabel(preset))
                            .font(.system(size: 11.5, weight: active ? .bold : .medium).monospacedDigit())
                            .foregroundStyle(active ? .black : .white.opacity(0.86))
                            .padding(.horizontal, 10)
                            .frame(height: 28)
                            .background(active ? Color.white : Color.clear, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }

                if !matchesPreset {
                    Text(CameraZoomPolicy.formatZoomLabel(camera.currentDisplayZoom))
                        .font(.system(size: 11.5, weight: .bold).monospacedDigit())
                        .foregroundStyle(.black)
                        .padding(.horizontal, 10)
                        .frame(height: 28)
                        .background(focusGold, in: Capsule())
                }
            }
            .padding(.horizontal, 4)
            .padding(.vertical, 3)
            .adaptiveGlassCapsule(interactive: true)
            .adaptiveGlassID("cam-zoom", in: glassNamespace)
        }
    }

    // MARK: - Native Flat Camera Mode Strip

    private var modeSelectorStrip: some View {
        HStack(spacing: 22) {
            ForEach(WatermarkStyle.allCases) { style in
                let selected = style == prefs.style
                Button {
                    withAnimation(.spring(response: 0.28, dampingFraction: 0.82)) {
                        prefs.style = style
                    }
                    hapticCount += 1
                } label: {
                    VStack(spacing: 4) {
                        Text(style.label)
                            .font(.system(size: 13, weight: selected ? .bold : .medium))
                            .foregroundStyle(selected ? .white : .white.opacity(0.52))
                        Circle()
                            .fill(selected ? accentRed : .clear)
                            .frame(width: 4, height: 4)
                    }
                    .padding(.horizontal, 4)
                    .padding(.vertical, 2)
                }
                .buttonStyle(.plain)
            }
        }
    }

    // MARK: - Bottom Shutter & Front/Back Switch

    private var bottomShutterBar: some View {
        HStack {
            Button {
                if let asset = camera.lastAsset {
                    viewingAsset = asset
                }
            } label: {
                ZStack {
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .fill(Color.white.opacity(0.10))
                    if let thumb = camera.lastAsset?.thumbnail {
                        Image(uiImage: thumb)
                            .resizable()
                            .scaledToFill()
                    } else {
                        Image(systemName: "photo.on.rectangle")
                            .font(.system(size: 18, weight: .medium))
                            .foregroundStyle(.white.opacity(0.45))
                    }
                }
                .frame(width: 52, height: 52)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .strokeBorder(Color.white.opacity(camera.lastAsset != nil ? 0.55 : 0.18), lineWidth: 1.5)
                )
            }
            .buttonStyle(.plain)
            .disabled(camera.lastAsset == nil)
            .accessibilityLabel("查看最近水印照片")

            Spacer()

            Button {
                triggerCapture()
            } label: {
                ZStack {
                    Circle()
                        .strokeBorder(Color.white, lineWidth: 3.5)
                        .frame(width: 74, height: 74)
                    Circle()
                        .fill(camera.isCapturing ? accentRed : Color.white)
                        .frame(width: 60, height: 60)
                    if camera.isCapturing {
                        ProgressView()
                            .tint(.white)
                    }
                }
            }
            .buttonStyle(.plain)
            .disabled(camera.isCapturing)
            .accessibilityLabel("拍摄海拔水印照片")

            Spacer()

            Button {
                flipTurns += 1
                focusIndicator = nil
                camera.switchCamera()
                hapticCount += 1
            } label: {
                Image(systemName: "arrow.triangle.2.circlepath.camera.fill")
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(camera.canSwitchCamera ? .white : .white.opacity(0.35))
                    .rotationEffect(.degrees(flipTurns * 180))
                    .animation(.spring(response: 0.35, dampingFraction: 0.78), value: flipTurns)
                    .frame(width: 52, height: 52)
            }
            .buttonStyle(.plain)
            .adaptiveGlassCircle(interactive: true)
            .disabled(!camera.canSwitchCamera || camera.isCapturing)
            .accessibilityLabel("切换前后摄像头")
        }
    }

    private func scheduleFocusAutoHide() {
        focusDismissTask?.cancel()
        focusDismissTask = Task {
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            if !Task.isCancelled {
                focusIndicator = nil
            }
        }
    }

    private func triggerCapture() {
        hapticCount += 1
        let shutterSnapshot = WatermarkMetadata(
            snapshot: viewModel.snapshot,
            unit: viewModel.unit,
            coordinateFormat: viewModel.coordinateFormat,
            showTimestamp: prefs.showTimestamp,
            showHeading: prefs.showHeading,
            placeName: resolvedPlaceName,
            showPlaceName: prefs.showPlaceName,
            customNote: prefs.customNote,
            capturedAt: Date()
        )
        showShutterFlash = true
        Task {
            try? await Task.sleep(nanoseconds: 110_000_000)
            showShutterFlash = false
        }
        camera.capturePhoto(
            metadata: shutterSnapshot,
            style: prefs.style,
            mirrorFrontPhoto: prefs.mirrorFrontPhoto
        )
    }

    // MARK: - Permission Denied Prompt

    private var permissionDeniedView: some View {
        VStack(spacing: 16) {
            HStack {
                Button {
                    dismiss()
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(width: 40, height: 40)
                }
                .buttonStyle(.plain)
                .adaptiveGlassCircle(interactive: true)
                Spacer()
            }
            .padding(.horizontal, 16)
            .padding(.top, 10)

            Spacer()

            Image(systemName: "camera.fill")
                .font(.system(size: 36, weight: .semibold))
                .foregroundStyle(accentRed)
                .frame(width: 72, height: 72)
                .background(accentRed.opacity(0.16), in: Circle())

            Text("需要相机权限")
                .font(.title2.bold())
                .foregroundStyle(.white)

            Text("拍摄带实时海拔与 GPS 水印的照片需要访问相机。退出拍照页面后相机立即关闭，不消耗后台电量。")
                .font(.subheadline)
                .foregroundStyle(Color(white: 0.68))
                .multilineTextAlignment(.center)
                .padding(.horizontal, 34)

            Button("前往系统设置开启") {
                if let url = URL(string: UIApplication.openSettingsURLString) {
                    openURL(url)
                }
            }
            .adaptiveGlassButton(prominent: true, tint: accentRed)
            .padding(.top, 6)

            Spacer()
        }
    }
}

// MARK: - Focus Ring + Transient Vertical EV Exposure HUD

private struct FocusAndExposureOverlay: View {
    let point: CGPoint
    let containerSize: CGSize
    let exposureSupported: Bool
    let exposureBias: Float
    let minBias: Float
    let maxBias: Float
    let focusColor: Color

    var body: some View {
        let onLeft = point.x + 76 > containerSize.width
        let sliderX = onLeft ? max(22, point.x - 52) : min(containerSize.width - 22, point.x + 52)
        let sliderY = min(max(64, point.y), max(64, containerSize.height - 64))
        let span = max(0.1, maxBias - minBias)
        let fraction = CGFloat(min(max((exposureBias - minBias) / span, 0), 1))

        ZStack {
            Circle()
                .strokeBorder(focusColor.opacity(0.95), lineWidth: 1.5)
                .frame(width: 64, height: 64)
                .position(point)

            if exposureSupported {
                VStack(spacing: 4) {
                    ZStack {
                        Capsule()
                            .fill(focusColor.opacity(0.55))
                            .frame(width: 1.5, height: 84)
                        Image(systemName: "sun.max.fill")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(focusColor)
                            .frame(width: 20, height: 20)
                            .background(Color.black.opacity(0.55), in: Circle())
                            .offset(y: (1.0 - fraction) * 66.0 - 33.0)
                    }
                    .frame(width: 24, height: 90)

                    if abs(exposureBias) >= 0.05 {
                        Text(String(format: "%+.1f", exposureBias))
                            .font(.system(size: 10, weight: .semibold).monospacedDigit())
                            .foregroundStyle(focusColor)
                    }
                }
                .position(x: sliderX, y: sliderY)
            }
        }
        .allowsHitTesting(false)
    }
}

// MARK: - Live WYSIWYG Watermark Overlay

private struct LiveWatermarkPreviewLayer: View {
    let metadata: WatermarkMetadata
    let style: WatermarkStyle
    let onTapWatermark: () -> Void

    private let accentRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            switch style {
            case .minimalOverlay:
                VStack {
                    Spacer()
                    LinearGradient(
                        colors: [.clear, .black.opacity(0.28), .black.opacity(0.74)],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                    .frame(height: metadata.displayPlaceName != nil ? 168 : 148)
                }
                .allowsHitTesting(false)

                HStack(alignment: .bottom) {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 5) {
                            Circle()
                                .fill(accentRed)
                                .frame(width: 6, height: 6)
                            Text(metadata.topBadgeLine)
                                .font(.system(size: 10.5, weight: .semibold))
                                .foregroundStyle(.white.opacity(0.92))
                                .lineLimit(1)
                        }
                        HStack(alignment: .firstTextBaseline, spacing: 3) {
                            Text(metadata.altitudeNumberText)
                                .font(.system(size: 32, weight: .bold, design: .rounded).monospacedDigit())
                                .foregroundStyle(.white)
                            if !metadata.altitudeUnitSymbol.isEmpty {
                                Text(metadata.altitudeUnitSymbol)
                                    .font(.system(size: 14, weight: .medium, design: .rounded))
                                    .foregroundStyle(.white.opacity(0.85))
                            }
                        }
                        if let place = metadata.displayPlaceName {
                            Text(place)
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(.white.opacity(0.96))
                                .lineLimit(1)
                        }
                        Text(metadata.coordinateText)
                            .font(.system(size: 10.5, weight: .regular, design: .monospaced))
                            .foregroundStyle(.white.opacity(0.90))
                            .lineLimit(1)
                        Text(metadata.metaLine)
                            .font(.system(size: 10, weight: .medium))
                            .foregroundStyle(.white.opacity(0.78))
                            .lineLimit(1)
                    }

                    Spacer(minLength: 8)

                    HStack(spacing: 4) {
                        Image(systemName: "mountain.2.fill")
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(.white.opacity(0.78))
                        Text("Alti 海拔")
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(.white.opacity(0.74))
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 14)
                .contentShape(Rectangle())
                .onTapGesture(perform: onTapWatermark)

            case .trailBadge:
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Circle()
                            .fill(accentRed)
                            .frame(width: 6, height: 6)
                        Text(metadata.topBadgeLine)
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(Color(white: 0.84))
                            .lineLimit(1)
                        Spacer(minLength: 10)
                        Text("ALTI")
                            .font(.system(size: 9, weight: .bold))
                            .foregroundStyle(.white.opacity(0.50))
                    }
                    HStack(alignment: .firstTextBaseline, spacing: 3) {
                        Text(metadata.altitudeNumberText)
                            .font(.system(size: 27, weight: .bold, design: .rounded).monospacedDigit())
                            .foregroundStyle(.white)
                        if !metadata.altitudeUnitSymbol.isEmpty {
                            Text(metadata.altitudeUnitSymbol)
                                .font(.system(size: 12, weight: .medium, design: .rounded))
                                .foregroundStyle(Color(white: 0.68))
                        }
                    }
                    Rectangle()
                        .fill(Color.white.opacity(0.16))
                        .frame(height: 0.75)
                        .padding(.vertical, 2)
                    if let place = metadata.displayPlaceName {
                        Text(place)
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(.white)
                            .lineLimit(1)
                    }
                    Text(metadata.coordinateText)
                        .font(.system(size: 10, weight: .regular, design: .monospaced))
                        .foregroundStyle(.white.opacity(0.90))
                        .lineLimit(1)
                    Text(metadata.metaLine)
                        .font(.system(size: 9.5, weight: .medium))
                        .foregroundStyle(Color(white: 0.70))
                        .lineLimit(1)
                }
                .frame(maxWidth: 260, alignment: .leading)
                .padding(.horizontal, 13)
                .padding(.vertical, 10)
                .background(Color(red: 0.08, green: 0.09, blue: 0.13).opacity(0.80), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .strokeBorder(Color.white.opacity(0.20), lineWidth: 0.8)
                )
                .padding(14)
                .onTapGesture(perform: onTapWatermark)

            case .galleryFrame:
                EmptyView()
            }
        }
    }
}

private struct LiveGalleryFrameBar: View {
    let metadata: WatermarkMetadata
    let onTap: () -> Void

    private let accentRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        HStack(alignment: .center, spacing: 10) {
            HStack(spacing: 9) {
                ZStack(alignment: .top) {
                    Image(systemName: "triangle.fill")
                        .font(.system(size: 18))
                        .foregroundStyle(Color(red: 0.10, green: 0.13, blue: 0.17))
                        .padding(.top, 3)
                    Circle()
                        .fill(accentRed)
                        .frame(width: 4.5, height: 4.5)
                }
                VStack(alignment: .leading, spacing: 2) {
                    HStack(alignment: .firstTextBaseline, spacing: 2) {
                        Text(metadata.altitudeNumberText)
                            .font(.system(size: 20, weight: .bold, design: .rounded).monospacedDigit())
                            .foregroundStyle(Color(red: 0.08, green: 0.09, blue: 0.13))
                            .lineLimit(1)
                        if !metadata.altitudeUnitSymbol.isEmpty {
                            Text(metadata.altitudeUnitSymbol)
                                .font(.system(size: 11, weight: .medium, design: .rounded))
                                .foregroundStyle(Color(red: 0.35, green: 0.39, blue: 0.45))
                        }
                    }
                    Text(metadata.galleryLeftSubtitle)
                        .font(.system(size: 10, weight: .medium))
                        .foregroundStyle(Color(red: 0.42, green: 0.45, blue: 0.52))
                        .lineLimit(1)
                }
            }

            Spacer(minLength: 8)

            VStack(alignment: .trailing, spacing: 2) {
                if let place = metadata.displayPlaceName {
                    Text(place)
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(Color(red: 0.08, green: 0.09, blue: 0.13))
                        .lineLimit(1)
                }
                Text(metadata.coordinateText)
                    .font(.system(size: metadata.displayPlaceName != nil ? 9.5 : 10, weight: .semibold, design: .monospaced))
                    .foregroundStyle(metadata.displayPlaceName != nil
                        ? Color(red: 0.24, green: 0.27, blue: 0.34)
                        : Color(red: 0.12, green: 0.14, blue: 0.19))
                    .lineLimit(1)
                Text(metadata.galleryRightMetaLine)
                    .font(.system(size: 9.5, weight: .medium))
                    .foregroundStyle(Color(red: 0.42, green: 0.45, blue: 0.52))
                    .lineLimit(1)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .background(Color(red: 0.98, green: 0.98, blue: 0.99))
        .contentShape(Rectangle())
        .onTapGesture(perform: onTap)
    }
}

// MARK: - Native iOS Liquid Glass Watermark Settings Sheet

private struct WatermarkSettingsSheet: View {
    @Binding var prefs: CameraWatermarkPreferences
    let resolvedPlaceName: String?
    let isResolvingPlace: Bool
    let hasCoordinates: Bool
    let onRefreshPlace: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section("地点与自定义备注") {
                    Toggle(isOn: $prefs.showPlaceName) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("显示中文地点")
                            Text(placeSubtitle)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }

                    if prefs.showPlaceName && hasCoordinates {
                        Button {
                            onRefreshPlace()
                        } label: {
                            Label(
                                isResolvingPlace ? "正在刷新地点…" : "刷新当前地点",
                                systemImage: "arrow.clockwise"
                            )
                        }
                        .disabled(isResolvingPlace)
                    }

                    HStack {
                        TextField("自定义备注（如：四姑娘山大峰）", text: Binding(
                            get: { prefs.customNote },
                            set: { prefs.customNote = String($0.replacingOccurrences(of: "\n", with: "").prefix(WatermarkMetadata.maxNoteLength)) }
                        ))
                        if !prefs.customNote.isEmpty {
                            Button {
                                prefs.customNote = ""
                            } label: {
                                Image(systemName: "xmark.circle.fill")
                                    .foregroundStyle(.secondary)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                Section("显示字段与镜头偏好") {
                    Toggle("显示拍摄时间", isOn: $prefs.showTimestamp)
                    Toggle("显示指南针航向", isOn: $prefs.showHeading)
                    Toggle(isOn: $prefs.mirrorFrontPhoto) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("前置自拍保持镜像")
                            Text("人像与取景预览一致，水印文字始终正向")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .navigationTitle("水印设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .adaptiveSheetCanvas()
    }

    private var placeSubtitle: String {
        if !prefs.showPlaceName { return "已隐藏地点名称" }
        if isResolvingPlace { return "正在获取所在地点…" }
        if let name = resolvedPlaceName, !name.isEmpty { return name }
        return hasCoordinates ? "暂未获取到地名，可点下方重试" : "等待 GPS 定位后自动填充"
    }
}

// MARK: - AVFoundation Preview Representable (Tap Focus + Pinch Zoom + Vertical EV Pan)

private struct CameraPreviewRepresentable: UIViewRepresentable {
    let session: AVCaptureSession
    let currentZoomProvider: () -> Double
    let currentExposureProvider: () -> Float
    let isExposureActiveProvider: () -> Bool
    let onTapToFocus: (CGPoint, CGPoint) -> Void
    let onPinchZoom: (Double) -> Void
    let onExposureDrag: (Float) -> Void
    let exposureRange: (Float, Float)

    func makeUIView(context: Context) -> PreviewContainerView {
        let view = PreviewContainerView()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspectFill
        bind(to: view)
        return view
    }

    func updateUIView(_ uiView: PreviewContainerView, context: Context) {
        bind(to: uiView)
    }

    private func bind(to view: PreviewContainerView) {
        view.currentZoomProvider = currentZoomProvider
        view.currentExposureProvider = currentExposureProvider
        view.isExposureActiveProvider = isExposureActiveProvider
        view.onTap = onTapToFocus
        view.onPinchZoom = onPinchZoom
        view.onExposureDrag = onExposureDrag
        view.exposureRange = exposureRange
    }

    final class PreviewContainerView: UIView, UIGestureRecognizerDelegate {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }

        var previewLayer: AVCaptureVideoPreviewLayer {
            layer as! AVCaptureVideoPreviewLayer
        }

        var currentZoomProvider: (() -> Double)?
        var currentExposureProvider: (() -> Float)?
        var isExposureActiveProvider: (() -> Bool)?
        var onTap: ((CGPoint, CGPoint) -> Void)?
        var onPinchZoom: ((Double) -> Void)?
        var onExposureDrag: ((Float) -> Void)?
        var exposureRange: (Float, Float) = (-2.0, 2.0)

        private var pinchStartZoom: Double = 1.0
        private var panStartExposure: Float = 0.0

        override init(frame: CGRect) {
            super.init(frame: frame)

            let tap = UITapGestureRecognizer(target: self, action: #selector(handleTap(_:)))
            let pinch = UIPinchGestureRecognizer(target: self, action: #selector(handlePinch(_:)))
            let pan = UIPanGestureRecognizer(target: self, action: #selector(handlePan(_:)))
            pan.maximumNumberOfTouches = 1
            pan.delegate = self

            addGestureRecognizer(tap)
            addGestureRecognizer(pinch)
            addGestureRecognizer(pan)
        }

        required init?(coder: NSCoder) {
            fatalError("init(coder:) has not been implemented")
        }

        override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            if gestureRecognizer is UIPanGestureRecognizer {
                return isExposureActiveProvider?() ?? false
            }
            return true
        }

        @objc private func handleTap(_ gesture: UITapGestureRecognizer) {
            let point = gesture.location(in: self)
            let devicePoint = previewLayer.captureDevicePointConverted(fromLayerPoint: point)
            onTap?(point, devicePoint)
        }

        @objc private func handlePinch(_ gesture: UIPinchGestureRecognizer) {
            switch gesture.state {
            case .began:
                pinchStartZoom = currentZoomProvider?() ?? 1.0
            case .changed:
                let nextZoom = pinchStartZoom * Double(gesture.scale)
                onPinchZoom?(nextZoom)
            default:
                break
            }
        }

        @objc private func handlePan(_ gesture: UIPanGestureRecognizer) {
            guard isExposureActiveProvider?() == true else { return }
            switch gesture.state {
            case .began:
                panStartExposure = currentExposureProvider?() ?? 0.0
            case .changed:
                let translationY = gesture.translation(in: self).y
                let dragSpan = max(bounds.height * 0.42, 180.0)
                let evSpan = exposureRange.1 - exposureRange.0
                let delta = Float(-translationY / dragSpan) * evSpan
                onExposureDrag?(panStartExposure + delta)
            default:
                break
            }
        }
    }
}

// MARK: - Saved Photo Full-Screen Preview & System Share

private struct CapturedPhotoViewerSheet: View {
    let asset: CapturedWatermarkAsset
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            Image(uiImage: asset.previewImage)
                .resizable()
                .scaledToFit()
                .padding(.vertical, 64)

            VStack {
                HStack {
                    Button {
                        dismiss()
                    } label: {
                        Image(systemName: "xmark")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(.white)
                            .frame(width: 40, height: 40)
                    }
                    .buttonStyle(.plain)
                    .adaptiveGlassCircle(interactive: true)

                    Spacer()

                    Text("已保存至系统相册")
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(.white.opacity(0.80))

                    Spacer()

                    Color.clear.frame(width: 40, height: 40)
                }
                .padding(.horizontal, 16)
                .padding(.top, 10)

                Spacer()

                ShareLink(item: asset.shareFileURL) {
                    Label("分享水印照片", systemImage: "square.and.arrow.up")
                        .font(.system(size: 15, weight: .semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                }
                .adaptiveGlassButton(prominent: true, tint: Color(red: 1.0, green: 0.27, blue: 0.23))
                .padding(.horizontal, 24)
                .padding(.bottom, 20)
            }
        }
        .preferredColorScheme(.dark)
    }
}
