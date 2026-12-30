import AVFoundation
import SwiftUI
import UIKit

/// 全屏沉浸式前后置海拔 & GPS 水印相机（AVFoundation + iOS 26 Liquid Glass）
struct WatermarkCameraView: View {
    @Bindable var viewModel: AltimeterViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    @State private var camera = CameraSessionManager()
    @State private var watermarkStyle: WatermarkStyle = .minimalOverlay
    @State private var showTimestamp = true
    @State private var showHeading = true
    @State private var showShutterFlash = false
    @State private var focusIndicator: CGPoint?
    @State private var viewingAsset: CapturedWatermarkAsset?
    @State private var flipTurns: Double = 0
    @State private var clockNow = Date()

    @Namespace private var glassNamespace

    private let accentRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    private var liveMetadata: WatermarkMetadata {
        WatermarkMetadata(
            snapshot: viewModel.snapshot,
            unit: viewModel.unit,
            coordinateFormat: viewModel.coordinateFormat,
            showTimestamp: showTimestamp,
            showHeading: showHeading,
            capturedAt: clockNow
        )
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
                        .padding(.top, 8)
                        .padding(.bottom, 10)

                    viewfinderCard
                        .padding(.horizontal, 10)

                    Spacer(minLength: 8)

                    styleSelectorStrip
                        .padding(.bottom, 12)

                    bottomShutterBar
                        .padding(.horizontal, 28)
                        .padding(.bottom, 18)
                }
            }
        }
        .preferredColorScheme(.dark)
        .onAppear {
            camera.checkAndStart()
        }
        .onDisappear {
            camera.stopSession()
        }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 15_000_000_000)
                clockNow = Date()
            }
        }
        .fullScreenCover(item: $viewingAsset) { asset in
            CapturedPhotoViewerSheet(asset: asset)
        }
    }

    // MARK: - Top Floating Liquid Glass Controls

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

                Text(camera.position == .front ? "前置镜头" : "后置镜头")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(.white.opacity(0.86))
                    .padding(.horizontal, 11)
                    .padding(.vertical, 7)
                    .adaptiveGlassCapsule(interactive: false)
                    .adaptiveGlassID("cam-lens", in: glassNamespace)

                Button {
                    showTimestamp.toggle()
                } label: {
                    Image(systemName: "clock.fill")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(showTimestamp ? .white : .white.opacity(0.45))
                        .frame(width: 36, height: 36)
                }
                .buttonStyle(.plain)
                .adaptiveGlassCircle(interactive: true, tint: showTimestamp ? .white.opacity(0.18) : nil)
                .adaptiveGlassID("cam-time", in: glassNamespace)
                .accessibilityLabel("切换水印时间显示")

                Button {
                    showHeading.toggle()
                } label: {
                    Image(systemName: "safari.fill")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(showHeading ? .white : .white.opacity(0.45))
                        .frame(width: 36, height: 36)
                }
                .buttonStyle(.plain)
                .adaptiveGlassCircle(interactive: true, tint: showHeading ? .white.opacity(0.18) : nil)
                .adaptiveGlassID("cam-heading", in: glassNamespace)
                .accessibilityLabel("切换水印航向显示")

                if camera.position == .back {
                    Button {
                        camera.cycleFlash()
                    } label: {
                        Image(systemName: camera.flashOption.systemImage)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(camera.flashOption == .on ? Color.yellow : .white)
                            .frame(width: 36, height: 36)
                    }
                    .buttonStyle(.plain)
                    .adaptiveGlassCircle(interactive: true)
                    .adaptiveGlassID("cam-flash", in: glassNamespace)
                    .accessibilityLabel(camera.flashOption.accessibilityLabel)
                }
            }
        }
    }

    // MARK: - 3:4 Live Viewfinder + Real-Time WYSIWYG Watermark

    private var viewfinderCard: some View {
        ZStack(alignment: .top) {
            VStack(spacing: 0) {
                ZStack {
                    CameraPreviewRepresentable(session: camera.session) { viewPoint, devicePoint in
                        camera.focus(at: devicePoint)
                        focusIndicator = viewPoint
                        Task {
                            try? await Task.sleep(nanoseconds: 900_000_000)
                            if focusIndicator == viewPoint {
                                focusIndicator = nil
                            }
                        }
                    }

                    if watermarkStyle != .galleryFrame {
                        LiveWatermarkPreviewLayer(metadata: liveMetadata, style: watermarkStyle)
                    }

                    if let pt = focusIndicator {
                        Circle()
                            .strokeBorder(Color.yellow.opacity(0.9), lineWidth: 1.5)
                            .frame(width: 62, height: 62)
                            .position(pt)
                            .allowsHitTesting(false)
                    }

                    if showShutterFlash {
                        Color.white.opacity(0.75)
                            .allowsHitTesting(false)
                            .transition(.opacity)
                    }
                }
                .aspectRatio(3.0 / 4.0, contentMode: .fit)
                .clipped()

                if watermarkStyle == .galleryFrame {
                    LiveGalleryFrameBar(metadata: liveMetadata)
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

    // MARK: - Watermark Style Selector

    private var styleSelectorStrip: some View {
        AdaptiveGlassContainer(spacing: 8) {
            HStack(spacing: 8) {
                ForEach(WatermarkStyle.allCases) { style in
                    let selected = style == watermarkStyle
                    Button {
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.82)) {
                            watermarkStyle = style
                        }
                    } label: {
                        Text(style.label)
                            .font(.system(size: 12, weight: selected ? .bold : .medium))
                            .foregroundStyle(selected ? .black : .white.opacity(0.88))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 7)
                            .background(selected ? Color.white : Color.clear, in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .adaptiveGlassCapsule(interactive: true)
                    .adaptiveGlassID("style-\(style.rawValue)", in: glassNamespace)
                }
            }
        }
    }

    // MARK: - Bottom Shutter & Front/Back Switch

    private var bottomShutterBar: some View {
        HStack {
            // 左：最近成片缩略图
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
                .frame(width: 54, height: 54)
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

            // 中：双环快门按钮
            Button {
                triggerCapture()
            } label: {
                ZStack {
                    Circle()
                        .strokeBorder(Color.white, lineWidth: 3.5)
                        .frame(width: 76, height: 76)
                    Circle()
                        .fill(camera.isCapturing ? accentRed : Color.white)
                        .frame(width: 62, height: 62)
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

            // 右：前后置镜头切换
            Button {
                flipTurns += 1
                camera.switchCamera()
            } label: {
                Image(systemName: "arrow.triangle.2.circlepath.camera.fill")
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(camera.canSwitchCamera ? .white : .white.opacity(0.35))
                    .rotationEffect(.degrees(flipTurns * 180))
                    .animation(.spring(response: 0.35, dampingFraction: 0.78), value: flipTurns)
                    .frame(width: 54, height: 54)
            }
            .buttonStyle(.plain)
            .adaptiveGlassCircle(interactive: true)
            .disabled(!camera.canSwitchCamera || camera.isCapturing)
            .accessibilityLabel("切换前后摄像头")
        }
    }

    private func triggerCapture() {
        let shutterSnapshot = WatermarkMetadata(
            snapshot: viewModel.snapshot,
            unit: viewModel.unit,
            coordinateFormat: viewModel.coordinateFormat,
            showTimestamp: showTimestamp,
            showHeading: showHeading,
            capturedAt: Date()
        )
        showShutterFlash = true
        Task {
            try? await Task.sleep(nanoseconds: 110_000_000)
            showShutterFlash = false
        }
        camera.capturePhoto(metadata: shutterSnapshot, style: watermarkStyle)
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

// MARK: - Live WYSIWYG Watermark Overlay

private struct LiveWatermarkPreviewLayer: View {
    let metadata: WatermarkMetadata
    let style: WatermarkStyle

    private let accentRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            switch style {
            case .minimalOverlay:
                VStack {
                    Spacer()
                    LinearGradient(
                        colors: [.clear, .black.opacity(0.28), .black.opacity(0.72)],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                    .frame(height: 148)
                }

                HStack(alignment: .bottom) {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 5) {
                            Circle()
                                .fill(accentRed)
                                .frame(width: 6, height: 6)
                            Text(metadata.sourceLabel)
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(.white.opacity(0.90))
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
                        Text(metadata.coordinateText)
                            .font(.system(size: 10.5, weight: .regular, design: .monospaced))
                            .foregroundStyle(.white.opacity(0.92))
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

            case .trailBadge:
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Circle()
                            .fill(accentRed)
                            .frame(width: 6, height: 6)
                        Text(metadata.sourceLabel)
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(Color(white: 0.82))
                        Spacer(minLength: 14)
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
                    Text(metadata.coordinateText)
                        .font(.system(size: 10, weight: .regular, design: .monospaced))
                        .foregroundStyle(.white.opacity(0.92))
                        .lineLimit(1)
                    Text(metadata.metaLine)
                        .font(.system(size: 9.5, weight: .medium))
                        .foregroundStyle(Color(white: 0.70))
                        .lineLimit(1)
                }
                .fixedSize(horizontal: true, vertical: false)
                .padding(.horizontal, 13)
                .padding(.vertical, 10)
                .background(Color(red: 0.08, green: 0.09, blue: 0.13).opacity(0.80), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .strokeBorder(Color.white.opacity(0.20), lineWidth: 0.8)
                )
                .padding(14)

            case .galleryFrame:
                EmptyView()
            }
        }
        .allowsHitTesting(false)
    }
}

private struct LiveGalleryFrameBar: View {
    let metadata: WatermarkMetadata
    private let accentRed = Color(red: 1.0, green: 0.27, blue: 0.23)

    var body: some View {
        HStack {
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
                VStack(alignment: .leading, spacing: 1) {
                    HStack(alignment: .firstTextBaseline, spacing: 2) {
                        Text(metadata.altitudeNumberText)
                            .font(.system(size: 20, weight: .bold, design: .rounded).monospacedDigit())
                            .foregroundStyle(Color(red: 0.08, green: 0.09, blue: 0.13))
                        if !metadata.altitudeUnitSymbol.isEmpty {
                            Text(metadata.altitudeUnitSymbol)
                                .font(.system(size: 11, weight: .medium, design: .rounded))
                                .foregroundStyle(Color(red: 0.35, green: 0.39, blue: 0.45))
                        }
                    }
                    Text(leftSub)
                        .font(.system(size: 9.5, weight: .medium))
                        .foregroundStyle(Color(red: 0.42, green: 0.45, blue: 0.52))
                }
            }

            Spacer(minLength: 8)

            VStack(alignment: .trailing, spacing: 2) {
                Text(metadata.coordinateText)
                    .font(.system(size: 10, weight: .semibold, design: .monospaced))
                    .foregroundStyle(Color(red: 0.12, green: 0.14, blue: 0.19))
                    .lineLimit(1)
                Text(metadata.galleryRightMetaLine)
                    .font(.system(size: 9.5, weight: .medium))
                    .foregroundStyle(Color(red: 0.42, green: 0.45, blue: 0.52))
                    .lineLimit(1)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(Color(red: 0.98, green: 0.98, blue: 0.99))
    }

    private var leftSub: String {
        if let acc = metadata.compactAccuracyText, metadata.altitudeMeters != nil {
            return "\(metadata.sourceLabel) · \(acc)"
        }
        return metadata.sourceLabel
    }
}

// MARK: - AVFoundation Preview Representable

private struct CameraPreviewRepresentable: UIViewRepresentable {
    let session: AVCaptureSession
    let onTapToFocus: (CGPoint, CGPoint) -> Void

    func makeUIView(context: Context) -> PreviewContainerView {
        let view = PreviewContainerView()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspectFill
        view.onTap = onTapToFocus
        return view
    }

    func updateUIView(_ uiView: PreviewContainerView, context: Context) {
        uiView.onTap = onTapToFocus
    }

    final class PreviewContainerView: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }

        var previewLayer: AVCaptureVideoPreviewLayer {
            layer as! AVCaptureVideoPreviewLayer
        }

        var onTap: ((CGPoint, CGPoint) -> Void)?

        override init(frame: CGRect) {
            super.init(frame: frame)
            let tap = UITapGestureRecognizer(target: self, action: #selector(handleTap(_:)))
            addGestureRecognizer(tap)
        }

        required init?(coder: NSCoder) {
            fatalError("init(coder:) has not been implemented")
        }

        @objc private func handleTap(_ gesture: UITapGestureRecognizer) {
            let point = gesture.location(in: self)
            let devicePoint = previewLayer.captureDevicePointConverted(fromLayerPoint: point)
            onTap?(point, devicePoint)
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
