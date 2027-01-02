import AVFoundation
import Foundation
import Observation
import Photos
import UIKit

/// 拍摄完成并写入系统相册的水印成片摘要
struct CapturedWatermarkAsset: Identifiable, Equatable {
    let id = UUID()
    let thumbnail: UIImage
    let previewImage: UIImage
    let shareFileURL: URL
}

/// 相机闪光灯循环模式
enum CameraFlashOption: CaseIterable, Sendable {
    case auto
    case on
    case off

    var next: CameraFlashOption {
        switch self {
        case .auto: return .on
        case .on: return .off
        case .off: return .auto
        }
    }

    var avMode: AVCaptureDevice.FlashMode {
        switch self {
        case .auto: return .auto
        case .on: return .on
        case .off: return .off
        }
    }

    var systemImage: String {
        switch self {
        case .auto: return "bolt.badge.automatic.fill"
        case .on: return "bolt.fill"
        case .off: return "bolt.slash.fill"
        }
    }

    var accessibilityLabel: String {
        switch self {
        case .auto: return "闪光灯自动"
        case .on: return "闪光灯开启"
        case .off: return "闪光灯关闭"
        }
    }
}

private struct CameraHardwareCaps: Sendable {
    let position: AVCaptureDevice.Position
    let minDisplayZoom: Double
    let maxDisplayZoom: Double
    let currentDisplayZoom: Double
    let exposureSupported: Bool
    let minExposureBias: Float
    let maxExposureBias: Float
}

/// 专职在串行 sessionQueue 上管理 AVCaptureSession 的线程安全控制器（完全兼容 Swift 5.9 / Swift 6 严格并发）
private final class CaptureSessionController: @unchecked Sendable {
    let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "com.alti.camera.session")
    private let photoOutput = AVCapturePhotoOutput()
    private var currentInput: AVCaptureDeviceInput?
    private var isConfigured = false
    private var wideReferenceFactor: CGFloat = 1.0

    static func bestCameraDevice(for position: AVCaptureDevice.Position) -> AVCaptureDevice? {
        if position == .back {
            let preferredTypes: [AVCaptureDevice.DeviceType] = [
                .builtInTripleCamera,
                .builtInDualWideCamera,
                .builtInDualCamera,
                .builtInWideAngleCamera
            ]
            for type in preferredTypes {
                if let dev = AVCaptureDevice.default(type, for: .video, position: .back) {
                    return dev
                }
            }
        }
        return AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: position)
    }

    private static func wideZoomReference(for device: AVCaptureDevice) -> CGFloat {
        if device.deviceType == .builtInTripleCamera || device.deviceType == .builtInDualWideCamera,
           let firstSwitch = device.virtualDeviceSwitchOverVideoZoomFactors.first?.doubleValue,
           firstSwitch >= 1.5 {
            return CGFloat(firstSwitch)
        }
        return 1.0
    }

    func startIfNeeded(
        initialPosition: AVCaptureDevice.Position,
        onCalibrated: @escaping @Sendable (CameraHardwareCaps) -> Void
    ) {
        queue.async {
            if !self.isConfigured {
                self.session.beginConfiguration()
                self.session.sessionPreset = .photo

                if let device = Self.bestCameraDevice(for: initialPosition),
                   let input = try? AVCaptureDeviceInput(device: device),
                   self.session.canAddInput(input) {
                    self.session.addInput(input)
                    self.currentInput = input
                    let caps = self.calibrate(device: device, position: initialPosition)
                    onCalibrated(caps)
                }

                if self.session.canAddOutput(self.photoOutput) {
                    self.session.addOutput(self.photoOutput)
                }
                self.session.commitConfiguration()
                self.isConfigured = true
            }
            if !self.session.isRunning {
                self.session.startRunning()
            }
        }
    }

    func stop() {
        queue.async {
            if self.session.isRunning {
                self.session.stopRunning()
            }
        }
    }

    func switchPosition(
        to targetPosition: AVCaptureDevice.Position,
        onCalibrated: @escaping @Sendable (CameraHardwareCaps) -> Void
    ) {
        queue.async {
            guard let newDevice = Self.bestCameraDevice(for: targetPosition),
                  let newInput = try? AVCaptureDeviceInput(device: newDevice) else {
                return
            }
            self.session.beginConfiguration()
            if let existing = self.currentInput {
                self.session.removeInput(existing)
            }
            if self.session.canAddInput(newInput) {
                self.session.addInput(newInput)
                self.currentInput = newInput
                let caps = self.calibrate(device: newDevice, position: targetPosition)
                onCalibrated(caps)
            } else if let existing = self.currentInput, self.session.canAddInput(existing) {
                self.session.addInput(existing)
            }
            self.session.commitConfiguration()
        }
    }

    func setDisplayZoom(_ displayZoom: Double) {
        queue.async {
            guard let device = self.currentInput?.device else { return }
            let rawFactor = CGFloat(displayZoom) * self.wideReferenceFactor
            let safeFactor = min(
                max(rawFactor, device.minAvailableVideoZoomFactor),
                device.maxAvailableVideoZoomFactor
            )
            do {
                try device.lockForConfiguration()
                device.videoZoomFactor = safeFactor
                device.unlockForConfiguration()
            } catch {
                // 忽略锁定异常
            }
        }
    }

    func focus(at normalizedPoint: CGPoint) {
        queue.async {
            guard let device = self.currentInput?.device else { return }
            do {
                try device.lockForConfiguration()
                if device.isFocusPointOfInterestSupported {
                    device.focusPointOfInterest = normalizedPoint
                    if device.isFocusModeSupported(.autoFocus) {
                        device.focusMode = .autoFocus
                    }
                }
                if device.isExposurePointOfInterestSupported {
                    device.exposurePointOfInterest = normalizedPoint
                    if device.isExposureModeSupported(.autoExpose) {
                        device.exposureMode = .autoExpose
                    }
                }
                device.setExposureTargetBias(0.0, completionHandler: nil)
                device.unlockForConfiguration()
            } catch {
                // 忽略不支持锁定对焦的设备
            }
        }
    }

    func setExposureBias(_ bias: Float) {
        queue.async {
            guard let device = self.currentInput?.device else { return }
            let clamped = min(max(bias, device.minExposureTargetBias), device.maxExposureTargetBias)
            do {
                try device.lockForConfiguration()
                device.setExposureTargetBias(clamped, completionHandler: nil)
                device.unlockForConfiguration()
            } catch {
                // 忽略锁定异常
            }
        }
    }

    func capturePhoto(
        desiredFlash: AVCaptureDevice.FlashMode,
        delegate: AVCapturePhotoCaptureDelegate
    ) {
        queue.async {
            let settings = AVCapturePhotoSettings(format: [AVVideoCodecKey: AVVideoCodecType.jpeg])
            if self.photoOutput.supportedFlashModes.contains(desiredFlash) {
                settings.flashMode = desiredFlash
            }
            if let connection = self.photoOutput.connection(with: .video),
               connection.isVideoRotationAngleSupported(90) {
                connection.videoRotationAngle = 90
            }
            self.photoOutput.capturePhoto(with: settings, delegate: delegate)
        }
    }

    private func calibrate(device: AVCaptureDevice, position: AVCaptureDevice.Position) -> CameraHardwareCaps {
        let ref = Self.wideZoomReference(for: device)
        wideReferenceFactor = ref

        let minRaw = device.minAvailableVideoZoomFactor
        let maxRaw = min(device.maxAvailableVideoZoomFactor, ref * 8.0)
        let startRaw = min(max(ref, minRaw), maxRaw)

        let minEv = max(device.minExposureTargetBias, -2.0)
        let maxEv = min(device.maxExposureTargetBias, 2.0)
        let expSupported = maxEv > minEv + 0.1

        do {
            try device.lockForConfiguration()
            device.videoZoomFactor = startRaw
            if expSupported {
                device.setExposureTargetBias(0.0, completionHandler: nil)
            }
            device.unlockForConfiguration()
        } catch {
            // 忽略设备配置锁失败
        }

        return CameraHardwareCaps(
            position: position,
            minDisplayZoom: Double(minRaw / ref),
            maxDisplayZoom: Double(maxRaw / ref),
            currentDisplayZoom: Double(startRaw / ref),
            exposureSupported: expSupported,
            minExposureBias: minEv,
            maxExposureBias: maxEv
        )
    }
}

/// 基于 AVFoundation 的前后置水印相机状态管理器：
/// - 后置优先选取多摄虚拟镜头，按 virtualDeviceSwitchOverVideoZoomFactors 精确校准 1× 基准；
/// - 支持双指捏合变焦、快捷焦段切换、点按对焦与曝光补偿（EV）；
/// - 仅在相机页面显示期间运行 AVCaptureSession，退出即刻释放硬件（零后台耗电）。
@MainActor
@Observable
final class CameraSessionManager: NSObject {

    enum AuthorizationState: Equatable {
        case undetermined
        case authorized
        case denied
    }

    private let controller = CaptureSessionController()

    var session: AVCaptureSession { controller.session }

    private(set) var authState: AuthorizationState = .undetermined
    private(set) var position: AVCaptureDevice.Position = .back
    private(set) var isCapturing = false
    private(set) var lastAsset: CapturedWatermarkAsset?
    private(set) var statusBanner: String?
    private(set) var canSwitchCamera = false

    private(set) var minDisplayZoom: Double = 1.0
    private(set) var maxDisplayZoom: Double = 1.0
    private(set) var currentDisplayZoom: Double = 1.0

    private(set) var exposureSupported = false
    private(set) var minExposureBias: Float = -2.0
    private(set) var maxExposureBias: Float = 2.0
    private(set) var currentExposureBias: Float = 0.0

    var flashOption: CameraFlashOption = .auto

    private var pendingCaptureContext: (metadata: WatermarkMetadata, style: WatermarkStyle, mirrorPortrait: Bool)?

    func checkAndStart() {
        let status = AVCaptureDevice.authorizationStatus(for: .video)
        switch status {
        case .authorized:
            authState = .authorized
            startSessionIfNeeded()
        case .notDetermined:
            authState = .undetermined
            AVCaptureDevice.requestAccess(for: .video) { [weak self] granted in
                Task { @MainActor in
                    guard let self else { return }
                    self.authState = granted ? .authorized : .denied
                    if granted {
                        self.startSessionIfNeeded()
                    }
                }
            }
        case .denied, .restricted:
            authState = .denied
        @unknown default:
            authState = .denied
        }
    }

    func stopSession() {
        controller.stop()
    }

    func switchCamera() {
        guard canSwitchCamera, !isCapturing else { return }
        let target: AVCaptureDevice.Position = (position == .back) ? .front : .back
        controller.switchPosition(to: target) { [weak self] caps in
            Task { @MainActor [weak self] in
                self?.apply(caps: caps)
            }
        }
    }

    func cycleFlash() {
        flashOption = flashOption.next
    }

    func setDisplayZoom(_ targetDisplayZoom: Double) {
        let clamped = min(max(targetDisplayZoom, minDisplayZoom), maxDisplayZoom)
        currentDisplayZoom = clamped
        controller.setDisplayZoom(clamped)
    }

    func focus(at normalizedDevicePoint: CGPoint) {
        currentExposureBias = 0.0
        controller.focus(at: normalizedDevicePoint)
    }

    func setExposureBias(_ bias: Float) {
        guard exposureSupported else { return }
        let clamped = min(max(bias, minExposureBias), maxExposureBias)
        currentExposureBias = clamped
        controller.setExposureBias(clamped)
    }

    func capturePhoto(
        metadata: WatermarkMetadata,
        style: WatermarkStyle,
        mirrorFrontPhoto: Bool
    ) {
        guard authState == .authorized, !isCapturing else { return }
        isCapturing = true
        let isFront = (position == .front)
        pendingCaptureContext = (metadata, style, isFront && mirrorFrontPhoto)
        let desiredFlash = isFront ? AVCaptureDevice.FlashMode.off : flashOption.avMode
        controller.capturePhoto(desiredFlash: desiredFlash, delegate: self)
    }

    func showBanner(_ message: String) {
        statusBanner = message
        Task { [weak self] in
            try? await Task.sleep(nanoseconds: 2_200_000_000)
            if self?.statusBanner == message {
                self?.statusBanner = nil
            }
        }
    }

    private func startSessionIfNeeded() {
        let hasBack = CaptureSessionController.bestCameraDevice(for: .back) != nil
        let hasFront = CaptureSessionController.bestCameraDevice(for: .front) != nil
        canSwitchCamera = hasBack && hasFront
        let initialPosition: AVCaptureDevice.Position = hasBack ? .back : .front

        controller.startIfNeeded(initialPosition: initialPosition) { [weak self] caps in
            Task { @MainActor [weak self] in
                self?.apply(caps: caps)
            }
        }
    }

    private func apply(caps: CameraHardwareCaps) {
        position = caps.position
        minDisplayZoom = caps.minDisplayZoom
        maxDisplayZoom = caps.maxDisplayZoom
        currentDisplayZoom = caps.currentDisplayZoom
        exposureSupported = caps.exposureSupported
        minExposureBias = caps.minExposureBias
        maxExposureBias = caps.maxExposureBias
        currentExposureBias = 0.0
    }

    private func saveJPEGToPhotoLibrary(_ jpegData: Data) async -> Bool {
        let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard status == .authorized || status == .limited else {
            return false
        }
        return await withCheckedContinuation { continuation in
            PHPhotoLibrary.shared().performChanges({
                let request = PHAssetCreationRequest.forAsset()
                request.addResource(with: .photo, data: jpegData, options: nil)
            }) { success, _ in
                continuation.resume(returning: success)
            }
        }
    }
}

// MARK: - AVCapturePhotoCaptureDelegate

extension CameraSessionManager: AVCapturePhotoCaptureDelegate {
    nonisolated func photoOutput(
        _ output: AVCapturePhotoOutput,
        didFinishProcessingPhoto photo: AVCapturePhoto,
        error: Error?
    ) {
        let rawData = photo.fileDataRepresentation()
        Task { @MainActor [weak self] in
            guard let self else { return }
            defer {
                self.isCapturing = false
                self.pendingCaptureContext = nil
            }
            guard error == nil,
                  let data = rawData,
                  let rawImage = UIImage(data: data),
                  let ctx = self.pendingCaptureContext else {
                self.showBanner("拍摄失败，请重试")
                return
            }

            let rendered = await Task.detached(priority: .userInitiated) {
                WatermarkRenderer.renderJPEG(
                    sourceImage: rawImage,
                    metadata: ctx.metadata,
                    style: ctx.style,
                    mirrorPortraitBeforeWatermark: ctx.mirrorPortrait
                )
            }.value

            guard let rendered else {
                self.showBanner("生成水印照片失败")
                return
            }

            let saved = await self.saveJPEGToPhotoLibrary(rendered.jpegData)
            let tempURL = FileManager.default.temporaryDirectory
                .appendingPathComponent("Alti_\(Int(ctx.metadata.capturedAt.timeIntervalSince1970)).jpg")
            try? rendered.jpegData.write(to: tempURL, options: .atomic)

            let thumb = WatermarkRenderer.makeThumbnail(from: rendered.image)
            self.lastAsset = CapturedWatermarkAsset(
                thumbnail: thumb,
                previewImage: rendered.image,
                shareFileURL: tempURL
            )
            self.showBanner(saved ? "已保存水印照片到相册" : "已生成照片（未授权写入相册，可点击左下角分享）")
        }
    }
}
