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
enum CameraFlashOption: CaseIterable {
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

/// 基于 AVFoundation 的前后置水印相机控制器：
/// - 仅在相机页面显示期间运行 AVCaptureSession，关闭页面即刻停止释放硬件（零后台耗电）；
/// - 支持前后置无缝切换、后置闪光灯、点按对焦与曝光；
/// - 拍摄后在后台渲染水印并写入系统「照片」（仅需 addOnly 写入权限）。
@MainActor
@Observable
final class CameraSessionManager: NSObject {

    enum AuthorizationState: Equatable {
        case undetermined
        case authorized
        case denied
    }

    let session = AVCaptureSession()

    private(set) var authState: AuthorizationState = .undetermined
    private(set) var position: AVCaptureDevice.Position = .back
    private(set) var isCapturing = false
    private(set) var lastAsset: CapturedWatermarkAsset?
    private(set) var statusBanner: String?
    private(set) var canSwitchCamera = false

    var flashOption: CameraFlashOption = .auto

    private let sessionQueue = DispatchQueue(label: "com.alti.camera.session")
    private let photoOutput = AVCapturePhotoOutput()
    private var currentInput: AVCaptureDeviceInput?
    private var isConfigured = false

    private var pendingCaptureContext: (metadata: WatermarkMetadata, style: WatermarkStyle, isFront: Bool)?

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
        sessionQueue.async { [session] in
            if session.isRunning {
                session.stopRunning()
            }
        }
    }

    func switchCamera() {
        guard canSwitchCamera, !isCapturing else { return }
        let target: AVCaptureDevice.Position = (position == .back) ? .front : .back
        sessionQueue.async { [weak self] in
            guard let self else { return }
            self.reconfigureInput(for: target)
        }
    }

    func cycleFlash() {
        flashOption = flashOption.next
    }

    func focus(at normalizedDevicePoint: CGPoint) {
        sessionQueue.async { [weak self] in
            guard let device = self?.currentInput?.device else { return }
            do {
                try device.lockForConfiguration()
                if device.isFocusPointOfInterestSupported {
                    device.focusPointOfInterest = normalizedDevicePoint
                    if device.isFocusModeSupported(.autoFocus) {
                        device.focusMode = .autoFocus
                    }
                }
                if device.isExposurePointOfInterestSupported {
                    device.exposurePointOfInterest = normalizedDevicePoint
                    if device.isExposureModeSupported(.autoExpose) {
                        device.exposureMode = .autoExpose
                    }
                }
                device.unlockForConfiguration()
            } catch {
                // 忽略不支持锁定对焦的设备
            }
        }
    }

    func capturePhoto(metadata: WatermarkMetadata, style: WatermarkStyle) {
        guard authState == .authorized, !isCapturing else { return }
        isCapturing = true
        let isFront = (position == .front)
        pendingCaptureContext = (metadata, style, isFront)

        let desiredFlash = isFront ? AVCaptureDevice.FlashMode.off : flashOption.avMode

        sessionQueue.async { [weak self] in
            guard let self else { return }
            let settings = AVCapturePhotoSettings(format: [AVVideoCodecKey: AVVideoCodecType.jpeg])
            if self.photoOutput.supportedFlashModes.contains(desiredFlash) {
                settings.flashMode = desiredFlash
            }
            if let connection = self.photoOutput.connection(with: .video) {
                if connection.isVideoRotationAngleSupported(90) {
                    connection.videoRotationAngle = 90
                }
            }
            self.photoOutput.capturePhoto(with: settings, delegate: self)
        }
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

    // MARK: - Private Session Configuration

    private func startSessionIfNeeded() {
        let hasBack = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) != nil
        let hasFront = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .front) != nil
        canSwitchCamera = hasBack && hasFront
        let initialPosition: AVCaptureDevice.Position = hasBack ? .back : .front

        sessionQueue.async { [weak self] in
            guard let self else { return }
            if !self.isConfigured {
                self.session.beginConfiguration()
                self.session.sessionPreset = .photo

                if let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: initialPosition),
                   let input = try? AVCaptureDeviceInput(device: device),
                   self.session.canAddInput(input) {
                    self.session.addInput(input)
                    self.currentInput = input
                    Task { @MainActor in self.position = initialPosition }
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

    private func reconfigureInput(for targetPosition: AVCaptureDevice.Position) {
        guard let newDevice = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: targetPosition),
              let newInput = try? AVCaptureDeviceInput(device: newDevice) else {
            return
        }
        session.beginConfiguration()
        if let existing = currentInput {
            session.removeInput(existing)
        }
        if session.canAddInput(newInput) {
            session.addInput(newInput)
            currentInput = newInput
            Task { @MainActor in self.position = targetPosition }
        } else if let existing = currentInput, session.canAddInput(existing) {
            session.addInput(existing)
        }
        session.commitConfiguration()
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
                    mirrorPortraitBeforeWatermark: ctx.isFront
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
