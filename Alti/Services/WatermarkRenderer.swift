import CoreGraphics
import Foundation
import ImageIO
import UIKit
import UniformTypeIdentifiers

/// 基于 CoreGraphics + ImageIO 的高分辨率水印合成与 EXIF GPS/海拔写入引擎（零第三方依赖）
enum WatermarkRenderer {

    private static let accentRed = UIColor(red: 1.0, green: 0.27, blue: 0.23, alpha: 1.0)
    private static let maxOutputEdgePx: CGFloat = 4096

    /// 将相机拍摄的原始 UIImage 规范化为正向坐标系，前置自拍按需镜像人像后再绘制正向水印，并输出带 EXIF 的 JPEG Data
    static func renderJPEG(
        sourceImage: UIImage,
        metadata: WatermarkMetadata,
        style: WatermarkStyle,
        mirrorPortraitBeforeWatermark: Bool,
        compressionQuality: CGFloat = 0.93
    ) -> (image: UIImage, jpegData: Data)? {
        let normalized = normalizeOrientationAndScale(
            sourceImage,
            mirrorHorizontally: mirrorPortraitBeforeWatermark,
            maxEdge: maxOutputEdgePx
        )
        let watermarked = renderWatermark(on: normalized, metadata: metadata, style: style)
        guard let jpegData = encodeJPEGWithExif(
            image: watermarked,
            metadata: metadata,
            compressionQuality: compressionQuality
        ) else {
            return nil
        }
        return (watermarked, jpegData)
    }

    static func makeThumbnail(from image: UIImage, maxDimension: CGFloat = 320) -> UIImage {
        let size = image.size
        let longest = max(size.width, size.height)
        guard longest > maxDimension, longest > 0 else { return image }
        let ratio = maxDimension / longest
        let targetSize = CGSize(width: round(size.width * ratio), height: round(size.height * ratio))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: targetSize, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: targetSize))
        }
    }

    // MARK: - Orientation & Mirror Normalization

    private static func normalizeOrientationAndScale(
        _ image: UIImage,
        mirrorHorizontally: Bool,
        maxEdge: CGFloat
    ) -> UIImage {
        let rawSize = image.size
        let longest = max(rawSize.width, rawSize.height)
        let scaleFactor = longest > maxEdge ? (maxEdge / longest) : 1.0
        let targetSize = CGSize(
            width: max(1, round(rawSize.width * scaleFactor)),
            height: max(1, round(rawSize.height * scaleFactor))
        )

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true

        return UIGraphicsImageRenderer(size: targetSize, format: format).image { rendererContext in
            let cg = rendererContext.cgContext
            if mirrorHorizontally {
                cg.translateBy(x: targetSize.width, y: 0)
                cg.scaleBy(x: -1, y: 1)
            }
            image.draw(in: CGRect(origin: .zero, size: targetSize))
        }
    }

    // MARK: - Style Dispatch

    private static func renderWatermark(
        on source: UIImage,
        metadata: WatermarkMetadata,
        style: WatermarkStyle
    ) -> UIImage {
        switch style {
        case .minimalOverlay:
            return renderMinimalOverlay(source: source, metadata: metadata)
        case .galleryFrame:
            return renderGalleryFrame(source: source, metadata: metadata)
        case .trailBadge:
            return renderTrailBadge(source: source, metadata: metadata)
        }
    }

    // MARK: - Style 1: 极简悬浮 (Minimal Overlay)

    private static func renderMinimalOverlay(source: UIImage, metadata: WatermarkMetadata) -> UIImage {
        let w = source.size.width
        let h = source.size.height
        let s = min(w, h) / 1080.0
        let pad = 44.0 * s

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true

        return UIGraphicsImageRenderer(size: source.size, format: format).image { ctx in
            let cg = ctx.cgContext
            source.draw(in: CGRect(origin: .zero, size: source.size))

            // 底部柔和暗角保护层
            let scrimHeight = max(250.0 * s, h * 0.24)
            let colors = [
                UIColor.clear.cgColor,
                UIColor.black.withAlphaComponent(0.24).cgColor,
                UIColor.black.withAlphaComponent(0.68).cgColor
            ] as CFArray
            if let gradient = CGGradient(
                colorsSpace: CGColorSpaceCreateDeviceRGB(),
                colors: colors,
                locations: [0.0, 0.45, 1.0]
            ) {
                cg.drawLinearGradient(
                    gradient,
                    start: CGPoint(x: 0, y: h - scrimHeight),
                    end: CGPoint(x: 0, y: h),
                    options: []
                )
            }

            let shadow = makeShadow(blur: 5.0 * s, yOffset: 1.5 * s, alpha: 0.45)

            let metaAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 25.0 * s, weight: .medium),
                .foregroundColor: UIColor.white.withAlphaComponent(0.82),
                .shadow: shadow
            ]
            let coordAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.monospacedSystemFont(ofSize: 27.0 * s, weight: .regular),
                .foregroundColor: UIColor.white.withAlphaComponent(0.93),
                .shadow: shadow
            ]
            let heroAttrs: [NSAttributedString.Key: Any] = [
                .font: roundedFont(size: 86.0 * s, weight: .bold),
                .foregroundColor: UIColor.white,
                .shadow: makeShadow(blur: 8.0 * s, yOffset: 2.0 * s, alpha: 0.42)
            ]
            let unitAttrs: [NSAttributedString.Key: Any] = [
                .font: roundedFont(size: 36.0 * s, weight: .medium),
                .foregroundColor: UIColor.white.withAlphaComponent(0.85),
                .shadow: shadow
            ]
            let sourceAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 24.0 * s, weight: .semibold),
                .foregroundColor: UIColor.white.withAlphaComponent(0.90),
                .shadow: shadow
            ]

            let metaNS = NSAttributedString(string: metadata.metaLine, attributes: metaAttrs)
            let coordNS = NSAttributedString(string: metadata.coordinateText, attributes: coordAttrs)
            let heroNS = NSAttributedString(string: metadata.altitudeNumberText, attributes: heroAttrs)
            let unitNS = NSAttributedString(string: metadata.altitudeUnitSymbol, attributes: unitAttrs)
            let sourceNS = NSAttributedString(string: metadata.sourceLabel, attributes: sourceAttrs)

            let metaSize = metaNS.size()
            let coordSize = coordNS.size()
            let heroSize = heroNS.size()
            let sourceSize = sourceNS.size()

            let metaY = h - pad - metaSize.height
            metaNS.draw(at: CGPoint(x: pad, y: metaY))

            let coordY = metaY - 10.0 * s - coordSize.height
            coordNS.draw(at: CGPoint(x: pad, y: coordY))

            let heroY = coordY - 10.0 * s - heroSize.height
            heroNS.draw(at: CGPoint(x: pad, y: heroY))

            if !metadata.altitudeUnitSymbol.isEmpty {
                let heroFont = heroAttrs[.font] as! UIFont
                let unitFont = unitAttrs[.font] as! UIFont
                let baselineOffset = heroFont.ascender - unitFont.ascender
                unitNS.draw(at: CGPoint(x: pad + heroSize.width + 10.0 * s, y: heroY + baselineOffset))
            }

            // 朱红圆点 + 来源标签
            let sourceY = heroY - 8.0 * s - sourceSize.height
            let dotD = 15.0 * s
            accentRed.setFill()
            cg.fillEllipse(in: CGRect(
                x: pad,
                y: sourceY + (sourceSize.height - dotD) / 2.0,
                width: dotD,
                height: dotD
            ))
            sourceNS.draw(at: CGPoint(x: pad + dotD + 10.0 * s, y: sourceY))

            // 右下角低调 Alti 山峰徽标
            drawBrandMark(
                in: cg,
                rightX: w - pad,
                bottomY: h - pad,
                scale: s,
                isDarkContent: false
            )
        }
    }

    // MARK: - Style 2: 画廊底栏 (Gallery Frame — 不遮挡原图)

    private static func renderGalleryFrame(source: UIImage, metadata: WatermarkMetadata) -> UIImage {
        let w = source.size.width
        let h = source.size.height
        let s = min(w, h) / 1080.0
        let barH = max(120.0, round(184.0 * s))
        let outSize = CGSize(width: w, height: h + barH)

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true

        return UIGraphicsImageRenderer(size: outSize, format: format).image { ctx in
            let cg = ctx.cgContext
            source.draw(in: CGRect(origin: .zero, size: source.size))

            // 纯净画廊留白底栏
            UIColor(red: 0.98, green: 0.98, blue: 0.99, alpha: 1.0).setFill()
            cg.fill(CGRect(x: 0, y: h, width: w, height: barH))

            UIColor(red: 0.08, green: 0.09, blue: 0.13, alpha: 0.10).setStroke()
            cg.setLineWidth(max(1.0, 1.5 * s))
            cg.move(to: CGPoint(x: 0, y: h))
            cg.addLine(to: CGPoint(x: w, y: h))
            cg.strokePath()

            let padX = 42.0 * s
            let centerY = h + barH / 2.0

            // 左侧山峰徽标
            let iconSize = 52.0 * s
            drawAltiPeakEmblem(in: cg, left: padX, centerY: centerY, size: iconSize, isDarkContent: true)

            let leftX = padX + iconSize + 22.0 * s
            let heroFont = roundedFont(size: 56.0 * s, weight: .bold)
            let unitFont = roundedFont(size: 27.0 * s, weight: .medium)
            let heroNS = NSAttributedString(string: metadata.altitudeNumberText, attributes: [
                .font: heroFont,
                .foregroundColor: UIColor(red: 0.08, green: 0.09, blue: 0.13, alpha: 1.0)
            ])
            let unitNS = NSAttributedString(string: metadata.altitudeUnitSymbol, attributes: [
                .font: unitFont,
                .foregroundColor: UIColor(red: 0.35, green: 0.39, blue: 0.45, alpha: 1.0)
            ])
            let leftSubText: String = {
                if let acc = metadata.compactAccuracyText, metadata.altitudeMeters != nil {
                    return "\(metadata.sourceLabel)  ·  \(acc)"
                }
                return metadata.sourceLabel
            }()
            let subNS = NSAttributedString(string: leftSubText, attributes: [
                .font: UIFont.systemFont(ofSize: 22.0 * s, weight: .medium),
                .foregroundColor: UIColor(red: 0.42, green: 0.45, blue: 0.52, alpha: 1.0)
            ])

            let heroSize = heroNS.size()
            let subSize = subNS.size()
            let leftBlockH = heroSize.height + 4.0 * s + subSize.height
            let heroY = centerY - leftBlockH / 2.0

            heroNS.draw(at: CGPoint(x: leftX, y: heroY))
            if !metadata.altitudeUnitSymbol.isEmpty {
                let baselineOffset = heroFont.ascender - unitFont.ascender
                unitNS.draw(at: CGPoint(x: leftX + heroSize.width + 8.0 * s, y: heroY + baselineOffset))
            }
            subNS.draw(at: CGPoint(x: leftX, y: heroY + heroSize.height + 4.0 * s))

            // 右侧 GPS + 时间与航向
            let coordNS = NSAttributedString(string: metadata.coordinateText, attributes: [
                .font: UIFont.monospacedSystemFont(ofSize: 24.0 * s, weight: .semibold),
                .foregroundColor: UIColor(red: 0.12, green: 0.14, blue: 0.19, alpha: 1.0)
            ])
            let rightMetaNS = NSAttributedString(string: metadata.galleryRightMetaLine, attributes: [
                .font: UIFont.systemFont(ofSize: 22.0 * s, weight: .medium),
                .foregroundColor: UIColor(red: 0.42, green: 0.45, blue: 0.52, alpha: 1.0)
            ])

            let coordSize = coordNS.size()
            let rightMetaSize = rightMetaNS.size()
            let rightBlockH = coordSize.height + 10.0 * s + rightMetaSize.height
            let rightTopY = centerY - rightBlockH / 2.0

            coordNS.draw(at: CGPoint(x: w - padX - coordSize.width, y: rightTopY))
            rightMetaNS.draw(at: CGPoint(x: w - padX - rightMetaSize.width, y: rightTopY + coordSize.height + 10.0 * s))
        }
    }

    // MARK: - Style 3: 户外胶囊 (Trail Badge)

    private static func renderTrailBadge(source: UIImage, metadata: WatermarkMetadata) -> UIImage {
        let w = source.size.width
        let h = source.size.height
        let s = min(w, h) / 1080.0
        let margin = 40.0 * s

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true

        return UIGraphicsImageRenderer(size: source.size, format: format).image { ctx in
            let cg = ctx.cgContext
            source.draw(in: CGRect(origin: .zero, size: source.size))

            let sourceNS = NSAttributedString(string: metadata.sourceLabel, attributes: [
                .font: UIFont.systemFont(ofSize: 22.0 * s, weight: .semibold),
                .foregroundColor: UIColor(red: 0.82, green: 0.85, blue: 0.91, alpha: 1.0)
            ])
            let heroFont = roundedFont(size: 70.0 * s, weight: .bold)
            let unitFont = roundedFont(size: 30.0 * s, weight: .medium)
            let heroNS = NSAttributedString(string: metadata.altitudeNumberText, attributes: [
                .font: heroFont,
                .foregroundColor: UIColor.white
            ])
            let unitNS = NSAttributedString(string: metadata.altitudeUnitSymbol, attributes: [
                .font: unitFont,
                .foregroundColor: UIColor(red: 0.64, green: 0.68, blue: 0.76, alpha: 1.0)
            ])
            let coordNS = NSAttributedString(string: metadata.coordinateText, attributes: [
                .font: UIFont.monospacedSystemFont(ofSize: 23.0 * s, weight: .regular),
                .foregroundColor: UIColor.white.withAlphaComponent(0.94)
            ])
            let metaNS = NSAttributedString(string: metadata.metaLine, attributes: [
                .font: UIFont.systemFont(ofSize: 21.0 * s, weight: .medium),
                .foregroundColor: UIColor(red: 0.67, green: 0.71, blue: 0.78, alpha: 1.0)
            ])
            let brandNS = NSAttributedString(string: "ALTI", attributes: [
                .font: UIFont.systemFont(ofSize: 20.0 * s, weight: .bold),
                .foregroundColor: UIColor.white.withAlphaComponent(0.50)
            ])

            let heroTotalW = heroNS.size().width + (metadata.altitudeUnitSymbol.isEmpty ? 0 : unitNS.size().width + 10.0 * s)
            let contentW = max(heroTotalW, coordNS.size().width, metaNS.size().width, 340.0 * s)
            let padX = 30.0 * s
            let padY = 24.0 * s
            let cardW = min(contentW + padX * 2.0, w - margin * 2.0)
            let cardH = 224.0 * s
            let cardRect = CGRect(x: margin, y: h - margin - cardH, width: cardW, height: cardH)
            let cardPath = UIBezierPath(roundedRect: cardRect, cornerRadius: 32.0 * s)

            cg.saveGState()
            cg.setShadow(offset: CGSize(width: 0, height: 6.0 * s), blur: 18.0 * s, color: UIColor.black.withAlphaComponent(0.35).cgColor)
            UIColor(red: 0.08, green: 0.09, blue: 0.13, alpha: 0.80).setFill()
            cardPath.fill()
            cg.restoreGState()

            UIColor.white.withAlphaComponent(0.20).setStroke()
            cardPath.lineWidth = max(1.0, 1.8 * s)
            cardPath.stroke()

            let tx = cardRect.minX + padX
            let topY = cardRect.minY + padY
            let dotD = 13.0 * s
            accentRed.setFill()
            cg.fillEllipse(in: CGRect(
                x: tx,
                y: topY + (sourceNS.size().height - dotD) / 2.0,
                width: dotD,
                height: dotD
            ))
            sourceNS.draw(at: CGPoint(x: tx + dotD + 10.0 * s, y: topY))
            brandNS.draw(at: CGPoint(x: cardRect.maxX - padX - brandNS.size().width, y: topY))

            let heroY = topY + sourceNS.size().height + 6.0 * s
            heroNS.draw(at: CGPoint(x: tx, y: heroY))
            if !metadata.altitudeUnitSymbol.isEmpty {
                let baselineOffset = heroFont.ascender - unitFont.ascender
                unitNS.draw(at: CGPoint(x: tx + heroNS.size().width + 8.0 * s, y: heroY + baselineOffset))
            }

            let horizonY = heroY + heroNS.size().height + 10.0 * s
            UIColor.white.withAlphaComponent(0.16).setStroke()
            cg.setLineWidth(max(1.0, 1.2 * s))
            cg.move(to: CGPoint(x: tx, y: horizonY))
            cg.addLine(to: CGPoint(x: cardRect.maxX - padX, y: horizonY))
            cg.strokePath()

            let coordY = horizonY + 12.0 * s
            coordNS.draw(at: CGPoint(x: tx, y: coordY))
            metaNS.draw(at: CGPoint(x: tx, y: coordY + coordNS.size().height + 6.0 * s))
        }
    }

    // MARK: - EXIF GPS & Altitude Injection

    private static func encodeJPEGWithExif(
        image: UIImage,
        metadata: WatermarkMetadata,
        compressionQuality: CGFloat
    ) -> Data? {
        guard let cgImage = image.cgImage else { return nil }
        let mutableData = NSMutableData()
        guard let destination = CGImageDestinationCreateWithData(
            mutableData,
            UTType.jpeg.identifier as CFString,
            1,
            nil
        ) else {
            return nil
        }

        let exifDateFormatter = DateFormatter()
        exifDateFormatter.locale = Locale(identifier: "en_US_POSIX")
        exifDateFormatter.dateFormat = "yyyy:MM:dd HH:mm:ss"
        let dateString = exifDateFormatter.string(from: metadata.capturedAt)

        var gpsDict: [CFString: Any] = [:]
        if let lat = metadata.latitude, let lon = metadata.longitude {
            gpsDict[kCGImagePropertyGPSLatitude] = abs(lat)
            gpsDict[kCGImagePropertyGPSLatitudeRef] = metadata.exifLatitudeRef ?? "N"
            gpsDict[kCGImagePropertyGPSLongitude] = abs(lon)
            gpsDict[kCGImagePropertyGPSLongitudeRef] = metadata.exifLongitudeRef ?? "E"
        }
        if let alt = metadata.altitudeMeters {
            gpsDict[kCGImagePropertyGPSAltitude] = abs(alt)
            gpsDict[kCGImagePropertyGPSAltitudeRef] = metadata.exifAltitudeRef
        }

        var properties: [CFString: Any] = [
            kCGImageDestinationLossyCompressionQuality: compressionQuality,
            kCGImagePropertyTIFFDictionary: [
                kCGImagePropertyTIFFSoftware: "Alti",
                kCGImagePropertyTIFFDateTime: dateString
            ],
            kCGImagePropertyExifDictionary: [
                kCGImagePropertyExifDateTimeOriginal: dateString,
                kCGImagePropertyExifDateTimeDigitized: dateString
            ]
        ]
        if !gpsDict.isEmpty {
            properties[kCGImagePropertyGPSDictionary] = gpsDict
        }

        CGImageDestinationAddImage(destination, cgImage, properties as CFDictionary)
        guard CGImageDestinationFinalize(destination) else { return nil }
        return mutableData as Data
    }

    // MARK: - Shared Peak Emblem & Typography Helpers

    private static func roundedFont(size: CGFloat, weight: UIFont.Weight) -> UIFont {
        let base = UIFont.systemFont(ofSize: size, weight: weight)
        if let descriptor = base.fontDescriptor.withDesign(.rounded) {
            return UIFont(descriptor: descriptor, size: size)
        }
        return base
    }

    private static func makeShadow(blur: CGFloat, yOffset: CGFloat, alpha: CGFloat) -> NSShadow {
        let shadow = NSShadow()
        shadow.shadowBlurRadius = blur
        shadow.shadowOffset = CGSize(width: 0, height: yOffset)
        shadow.shadowColor = UIColor.black.withAlphaComponent(alpha)
        return shadow
    }

    private static func drawAltiPeakEmblem(
        in cg: CGContext,
        left: CGFloat,
        centerY: CGFloat,
        size: CGFloat,
        isDarkContent: Bool
    ) {
        let top = centerY - size / 2.0
        let bottom = centerY + size / 2.0
        let horizonY = bottom - size * 0.14

        cg.saveGState()
        let peakColor = isDarkContent
            ? UIColor(red: 0.10, green: 0.13, blue: 0.17, alpha: 1.0)
            : UIColor.white.withAlphaComponent(0.92)
        peakColor.setFill()
        cg.beginPath()
        cg.move(to: CGPoint(x: left + size * 0.08, y: horizonY))
        cg.addLine(to: CGPoint(x: left + size * 0.50, y: top + size * 0.18))
        cg.addLine(to: CGPoint(x: left + size * 0.92, y: horizonY))
        cg.closePath()
        cg.fillPath()

        let horizonColor = isDarkContent
            ? UIColor(red: 0.10, green: 0.13, blue: 0.17, alpha: 0.28)
            : UIColor.white.withAlphaComponent(0.45)
        horizonColor.setStroke()
        cg.setLineWidth(max(1.5, size * 0.045))
        cg.setLineCap(.round)
        cg.move(to: CGPoint(x: left, y: horizonY))
        cg.addLine(to: CGPoint(x: left + size, y: horizonY))
        cg.strokePath()

        accentRed.setFill()
        let dotR = size * 0.10
        cg.fillEllipse(in: CGRect(
            x: left + size * 0.50 - dotR,
            y: top + size * 0.14 - dotR,
            width: dotR * 2.0,
            height: dotR * 2.0
        ))
        cg.restoreGState()
    }

    private static func drawBrandMark(
        in cg: CGContext,
        rightX: CGFloat,
        bottomY: CGFloat,
        scale: CGFloat,
        isDarkContent: Bool
    ) {
        let ns = NSAttributedString(string: "Alti 海拔", attributes: [
            .font: UIFont.systemFont(ofSize: 23.0 * scale, weight: .semibold),
            .foregroundColor: isDarkContent
                ? UIColor(red: 0.08, green: 0.09, blue: 0.13, alpha: 0.65)
                : UIColor.white.withAlphaComponent(0.74),
            .shadow: makeShadow(blur: 4.0 * scale, yOffset: 1.5 * scale, alpha: isDarkContent ? 0 : 0.4)
        ])
        let size = ns.size()
        let textX = rightX - size.width
        let textY = bottomY - size.height
        ns.draw(at: CGPoint(x: textX, y: textY))

        let emblemSize = 26.0 * scale
        drawAltiPeakEmblem(
            in: cg,
            left: textX - emblemSize - 10.0 * scale,
            centerY: textY + size.height / 2.0,
            size: emblemSize,
            isDarkContent: isDarkContent
        )
    }
}
