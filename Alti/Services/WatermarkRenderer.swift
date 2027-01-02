import CoreGraphics
import Foundation
import ImageIO
import UIKit
import UniformTypeIdentifiers

/// 基于 CoreGraphics + ImageIO 的高分辨率水印合成与 EXIF GPS/海拔写入引擎（零第三方依赖）
/// 完整呈现中文地名与自定义备注，并在画廊底栏中内置防左右碰撞安全缩放逻辑。
enum WatermarkRenderer {

    private static let accentRed = UIColor(red: 1.0, green: 0.27, blue: 0.23, alpha: 1.0)
    private static let maxOutputEdgePx: CGFloat = 4096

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
        let placeText = metadata.displayPlaceName

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true

        return UIGraphicsImageRenderer(size: source.size, format: format).image { ctx in
            let cg = ctx.cgContext
            source.draw(in: CGRect(origin: .zero, size: source.size))

            let scrimHeight = max(placeText != nil ? 295.0 * s : 255.0 * s, h * 0.27)
            let colors = [
                UIColor.clear.cgColor,
                UIColor.black.withAlphaComponent(0.24).cgColor,
                UIColor.black.withAlphaComponent(0.70).cgColor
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
            let truncStyle = NSMutableParagraphStyle()
            truncStyle.lineBreakMode = .byTruncatingTail

            let metaAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 24.0 * s, weight: .medium),
                .foregroundColor: UIColor.white.withAlphaComponent(0.82),
                .shadow: shadow,
                .paragraphStyle: truncStyle
            ]
            let coordAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.monospacedSystemFont(ofSize: 26.0 * s, weight: .regular),
                .foregroundColor: UIColor.white.withAlphaComponent(0.93),
                .shadow: shadow,
                .paragraphStyle: truncStyle
            ]
            let placeAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 28.0 * s, weight: .semibold),
                .foregroundColor: UIColor.white.withAlphaComponent(0.96),
                .shadow: shadow,
                .paragraphStyle: truncStyle
            ]
            let heroFont = roundedFont(size: 84.0 * s, weight: .bold)
            let unitFont = roundedFont(size: 35.0 * s, weight: .medium)
            let heroAttrs: [NSAttributedString.Key: Any] = [
                .font: heroFont,
                .foregroundColor: UIColor.white,
                .shadow: makeShadow(blur: 8.0 * s, yOffset: 2.0 * s, alpha: 0.42)
            ]
            let unitAttrs: [NSAttributedString.Key: Any] = [
                .font: unitFont,
                .foregroundColor: UIColor.white.withAlphaComponent(0.85),
                .shadow: shadow
            ]
            let badgeAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 25.0 * s, weight: .semibold),
                .foregroundColor: UIColor.white.withAlphaComponent(0.92),
                .shadow: shadow,
                .paragraphStyle: truncStyle
            ]

            let maxLeftW = max(200.0 * s, w - pad * 2.0 - 175.0 * s)

            let metaNS = NSAttributedString(string: metadata.metaLine, attributes: metaAttrs)
            let coordNS = NSAttributedString(string: metadata.coordinateText, attributes: coordAttrs)
            let heroNS = NSAttributedString(string: metadata.altitudeNumberText, attributes: heroAttrs)
            let unitNS = NSAttributedString(string: metadata.altitudeUnitSymbol, attributes: unitAttrs)
            let badgeNS = NSAttributedString(string: metadata.topBadgeLine, attributes: badgeAttrs)

            var yCursor = h - pad - metaNS.size().height
            metaNS.draw(in: CGRect(x: pad, y: yCursor, width: maxLeftW, height: metaNS.size().height + 4))

            yCursor -= (8.0 * s + coordNS.size().height)
            coordNS.draw(in: CGRect(x: pad, y: yCursor, width: maxLeftW, height: coordNS.size().height + 4))

            if let placeText {
                let placeNS = NSAttributedString(string: placeText, attributes: placeAttrs)
                yCursor -= (8.0 * s + placeNS.size().height)
                placeNS.draw(in: CGRect(x: pad, y: yCursor, width: maxLeftW, height: placeNS.size().height + 4))
            }

            let heroSize = heroNS.size()
            let heroY = yCursor - 8.0 * s - heroSize.height
            heroNS.draw(at: CGPoint(x: pad, y: heroY))
            if !metadata.altitudeUnitSymbol.isEmpty {
                let baselineOffset = heroFont.ascender - unitFont.ascender
                unitNS.draw(at: CGPoint(x: pad + heroSize.width + 10.0 * s, y: heroY + baselineOffset))
            }

            let badgeSize = badgeNS.size()
            let badgeY = heroY - 8.0 * s - badgeSize.height
            let dotD = 15.0 * s
            accentRed.setFill()
            cg.fillEllipse(in: CGRect(
                x: pad,
                y: badgeY + (badgeSize.height - dotD) / 2.0,
                width: dotD,
                height: dotD
            ))
            badgeNS.draw(in: CGRect(
                x: pad + dotD + 10.0 * s,
                y: badgeY,
                width: max(120.0 * s, w - pad * 2.0 - dotD - 10.0 * s),
                height: badgeSize.height + 4
            ))

            drawBrandMark(
                in: cg,
                rightX: w - pad,
                bottomY: h - pad,
                scale: s,
                isDarkContent: false
            )
        }
    }

    // MARK: - Style 2: 画廊底栏 (Gallery Frame — 不遮挡原图 + 防左右碰撞自适应)

    private static func renderGalleryFrame(source: UIImage, metadata: WatermarkMetadata) -> UIImage {
        let w = source.size.width
        let h = source.size.height
        let s = min(w, h) / 1080.0
        let placeText = metadata.displayPlaceName
        let barH = max(132.0, round((placeText != nil ? 204.0 : 184.0) * s))
        let outSize = CGSize(width: w, height: h + barH)

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true

        return UIGraphicsImageRenderer(size: outSize, format: format).image { ctx in
            let cg = ctx.cgContext
            source.draw(in: CGRect(origin: .zero, size: source.size))

            UIColor(red: 0.98, green: 0.98, blue: 0.99, alpha: 1.0).setFill()
            cg.fill(CGRect(x: 0, y: h, width: w, height: barH))

            UIColor(red: 0.08, green: 0.09, blue: 0.13, alpha: 0.10).setStroke()
            cg.setLineWidth(max(1.0, 1.5 * s))
            cg.move(to: CGPoint(x: 0, y: h))
            cg.addLine(to: CGPoint(x: w, y: h))
            cg.strokePath()

            let padX = 40.0 * s
            let centerY = h + barH / 2.0

            let iconSize = 50.0 * s
            drawAltiPeakEmblem(in: cg, left: padX, centerY: centerY, size: iconSize, isDarkContent: true)

            let leftX = padX + iconSize + 20.0 * s
            let maxLeftW = (w - padX * 2.0) * 0.44

            var heroFontSize = 54.0 * s
            var unitFontSize = 26.0 * s
            let rawHeroW = NSAttributedString(
                string: metadata.altitudeNumberText,
                attributes: [.font: roundedFont(size: heroFontSize, weight: .bold)]
            ).size().width
            let rawUnitW = metadata.altitudeUnitSymbol.isEmpty ? 0 : NSAttributedString(
                string: metadata.altitudeUnitSymbol,
                attributes: [.font: roundedFont(size: unitFontSize, weight: .medium)]
            ).size().width + 8.0 * s
            if rawHeroW + rawUnitW > maxLeftW && (rawHeroW + rawUnitW) > 0 {
                let ratio = max(0.72, min(1.0, maxLeftW / (rawHeroW + rawUnitW)))
                heroFontSize *= ratio
                unitFontSize *= ratio
            }

            let heroFont = roundedFont(size: heroFontSize, weight: .bold)
            let unitFont = roundedFont(size: unitFontSize, weight: .medium)
            let truncStyle = NSMutableParagraphStyle()
            truncStyle.lineBreakMode = .byTruncatingTail

            let heroNS = NSAttributedString(string: metadata.altitudeNumberText, attributes: [
                .font: heroFont,
                .foregroundColor: UIColor(red: 0.08, green: 0.09, blue: 0.13, alpha: 1.0)
            ])
            let unitNS = NSAttributedString(string: metadata.altitudeUnitSymbol, attributes: [
                .font: unitFont,
                .foregroundColor: UIColor(red: 0.35, green: 0.39, blue: 0.45, alpha: 1.0)
            ])
            let subNS = NSAttributedString(string: metadata.galleryLeftSubtitle, attributes: [
                .font: UIFont.systemFont(ofSize: 22.0 * s, weight: .medium),
                .foregroundColor: UIColor(red: 0.42, green: 0.45, blue: 0.52, alpha: 1.0),
                .paragraphStyle: truncStyle
            ])

            let heroSize = heroNS.size()
            let subSize = subNS.size()
            let leftBlockH = heroSize.height + 4.0 * s + subSize.height
            let heroY = centerY - leftBlockH / 2.0

            heroNS.draw(at: CGPoint(x: leftX, y: heroY))
            let unitAddedW = metadata.altitudeUnitSymbol.isEmpty ? 0 : (8.0 * s + unitNS.size().width)
            if !metadata.altitudeUnitSymbol.isEmpty {
                let baselineOffset = heroFont.ascender - unitFont.ascender
                unitNS.draw(at: CGPoint(x: leftX + heroSize.width + 8.0 * s, y: heroY + baselineOffset))
            }
            let drawnSubW = min(subSize.width, maxLeftW)
            subNS.draw(in: CGRect(x: leftX, y: heroY + heroSize.height + 4.0 * s, width: maxLeftW, height: subSize.height + 4))

            let leftRightEdge = leftX + max(heroSize.width + unitAddedW, drawnSubW)
            let maxRightW = max(120.0 * s, (w - padX) - leftRightEdge - 28.0 * s)

            let rightStyle = NSMutableParagraphStyle()
            rightStyle.alignment = .right
            rightStyle.lineBreakMode = .byTruncatingTail

            let coordFontSize = fitFontSize(
                text: metadata.coordinateText,
                baseSize: (placeText != nil ? 21.0 : 23.0) * s,
                minScale: 0.78,
                maxWidth: maxRightW,
                makeFont: { UIFont.monospacedSystemFont(ofSize: $0, weight: .semibold) }
            )
            let rightMetaFontSize = fitFontSize(
                text: metadata.galleryRightMetaLine,
                baseSize: 20.5 * s,
                minScale: 0.80,
                maxWidth: maxRightW,
                makeFont: { UIFont.systemFont(ofSize: $0, weight: .medium) }
            )

            let coordNS = NSAttributedString(string: metadata.coordinateText, attributes: [
                .font: UIFont.monospacedSystemFont(ofSize: coordFontSize, weight: .semibold),
                .foregroundColor: placeText != nil
                    ? UIColor(red: 0.24, green: 0.27, blue: 0.34, alpha: 1.0)
                    : UIColor(red: 0.12, green: 0.14, blue: 0.19, alpha: 1.0),
                .paragraphStyle: rightStyle
            ])
            let rightMetaNS = NSAttributedString(string: metadata.galleryRightMetaLine, attributes: [
                .font: UIFont.systemFont(ofSize: rightMetaFontSize, weight: .medium),
                .foregroundColor: UIColor(red: 0.42, green: 0.45, blue: 0.52, alpha: 1.0),
                .paragraphStyle: rightStyle
            ])

            let rightRectX = w - padX - maxRightW
            if let placeText {
                let placeFontSize = fitFontSize(
                    text: placeText,
                    baseSize: 25.0 * s,
                    minScale: 0.80,
                    maxWidth: maxRightW,
                    makeFont: { UIFont.systemFont(ofSize: $0, weight: .bold) }
                )
                let placeNS = NSAttributedString(string: placeText, attributes: [
                    .font: UIFont.systemFont(ofSize: placeFontSize, weight: .bold),
                    .foregroundColor: UIColor(red: 0.08, green: 0.09, blue: 0.13, alpha: 1.0),
                    .paragraphStyle: rightStyle
                ])
                let totalH = placeNS.size().height + coordNS.size().height + rightMetaNS.size().height + 12.0 * s
                var y = centerY - totalH / 2.0
                placeNS.draw(in: CGRect(x: rightRectX, y: y, width: maxRightW, height: placeNS.size().height + 4))
                y += placeNS.size().height + 6.0 * s
                coordNS.draw(in: CGRect(x: rightRectX, y: y, width: maxRightW, height: coordNS.size().height + 4))
                y += coordNS.size().height + 6.0 * s
                rightMetaNS.draw(in: CGRect(x: rightRectX, y: y, width: maxRightW, height: rightMetaNS.size().height + 4))
            } else {
                let totalH = coordNS.size().height + rightMetaNS.size().height + 10.0 * s
                var y = centerY - totalH / 2.0
                coordNS.draw(in: CGRect(x: rightRectX, y: y, width: maxRightW, height: coordNS.size().height + 4))
                y += coordNS.size().height + 10.0 * s
                rightMetaNS.draw(in: CGRect(x: rightRectX, y: y, width: maxRightW, height: rightMetaNS.size().height + 4))
            }
        }
    }

    // MARK: - Style 3: 户外胶囊 (Trail Badge)

    private static func renderTrailBadge(source: UIImage, metadata: WatermarkMetadata) -> UIImage {
        let w = source.size.width
        let h = source.size.height
        let s = min(w, h) / 1080.0
        let margin = 40.0 * s
        let placeText = metadata.displayPlaceName

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true

        return UIGraphicsImageRenderer(size: source.size, format: format).image { ctx in
            let cg = ctx.cgContext
            source.draw(in: CGRect(origin: .zero, size: source.size))

            let truncStyle = NSMutableParagraphStyle()
            truncStyle.lineBreakMode = .byTruncatingTail

            let badgeNS = NSAttributedString(string: metadata.topBadgeLine, attributes: [
                .font: UIFont.systemFont(ofSize: 22.0 * s, weight: .semibold),
                .foregroundColor: UIColor(red: 0.84, green: 0.87, blue: 0.93, alpha: 1.0),
                .paragraphStyle: truncStyle
            ])
            let heroFont = roundedFont(size: 68.0 * s, weight: .bold)
            let unitFont = roundedFont(size: 29.0 * s, weight: .medium)
            let heroNS = NSAttributedString(string: metadata.altitudeNumberText, attributes: [
                .font: heroFont,
                .foregroundColor: UIColor.white
            ])
            let unitNS = NSAttributedString(string: metadata.altitudeUnitSymbol, attributes: [
                .font: unitFont,
                .foregroundColor: UIColor(red: 0.64, green: 0.68, blue: 0.76, alpha: 1.0)
            ])
            let placeNS = placeText.map {
                NSAttributedString(string: $0, attributes: [
                    .font: UIFont.systemFont(ofSize: 24.0 * s, weight: .semibold),
                    .foregroundColor: UIColor.white,
                    .paragraphStyle: truncStyle
                ])
            }
            let coordNS = NSAttributedString(string: metadata.coordinateText, attributes: [
                .font: UIFont.monospacedSystemFont(ofSize: 22.0 * s, weight: .regular),
                .foregroundColor: UIColor.white.withAlphaComponent(0.92),
                .paragraphStyle: truncStyle
            ])
            let metaNS = NSAttributedString(string: metadata.metaLine, attributes: [
                .font: UIFont.systemFont(ofSize: 20.5 * s, weight: .medium),
                .foregroundColor: UIColor(red: 0.67, green: 0.71, blue: 0.78, alpha: 1.0),
                .paragraphStyle: truncStyle
            ])
            let brandNS = NSAttributedString(string: "ALTI", attributes: [
                .font: UIFont.systemFont(ofSize: 20.0 * s, weight: .bold),
                .foregroundColor: UIColor.white.withAlphaComponent(0.50)
            ])

            let padX = 30.0 * s
            let padY = 24.0 * s
            let maxCardW = w - margin * 2.0
            let heroTotalW = heroNS.size().width + (metadata.altitudeUnitSymbol.isEmpty ? 0 : unitNS.size().width + 10.0 * s)
            let contentW = max(
                heroTotalW,
                badgeNS.size().width + 90.0 * s,
                placeNS?.size().width ?? 0,
                coordNS.size().width,
                metaNS.size().width,
                350.0 * s
            )
            let cardW = min(contentW + padX * 2.0, maxCardW)
            let innerW = cardW - padX * 2.0
            let cardH = (placeNS != nil ? 256.0 : 224.0) * s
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
                y: topY + (badgeNS.size().height - dotD) / 2.0,
                width: dotD,
                height: dotD
            ))
            badgeNS.draw(in: CGRect(
                x: tx + dotD + 10.0 * s,
                y: topY,
                width: max(80.0 * s, innerW - dotD - brandNS.size().width - 20.0 * s),
                height: badgeNS.size().height + 4
            ))
            brandNS.draw(at: CGPoint(x: cardRect.maxX - padX - brandNS.size().width, y: topY))

            let heroY = topY + badgeNS.size().height + 6.0 * s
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

            var yCursor = horizonY + 12.0 * s
            if let placeNS {
                placeNS.draw(in: CGRect(x: tx, y: yCursor, width: innerW, height: placeNS.size().height + 4))
                yCursor += placeNS.size().height + 5.0 * s
            }
            coordNS.draw(in: CGRect(x: tx, y: yCursor, width: innerW, height: coordNS.size().height + 4))
            yCursor += coordNS.size().height + 5.0 * s
            metaNS.draw(in: CGRect(x: tx, y: yCursor, width: innerW, height: metaNS.size().height + 4))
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

    // MARK: - Helpers

    private static func fitFontSize(
        text: String,
        baseSize: CGFloat,
        minScale: CGFloat,
        maxWidth: CGFloat,
        makeFont: (CGFloat) -> UIFont
    ) -> CGFloat {
        let measured = NSAttributedString(string: text, attributes: [.font: makeFont(baseSize)]).size().width
        guard measured > maxWidth, measured > 0 else { return baseSize }
        return baseSize * max(minScale, min(1.0, maxWidth / measured))
    }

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
