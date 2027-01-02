package com.alti.android.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 高分辨率水印图像渲染引擎：
 * - 先规范化相机方向与前置自拍镜像，再叠加正向高清晰度文字水印（确保文字永不镜像倒写）；
 * - 按照片短边自适应等比缩放字号与边距，兼容 1080p / 4K / 竖屏 / 横屏照片；
 * - 支持「极简悬浮」「画廊底栏」「户外胶囊」三种风格，完整呈现中文地名与自定义备注并内置防碰撞缩字保护。
 */
object WatermarkBitmapRenderer {

    private const val COLOR_ACCENT_RED = 0xFFFF453A.toInt()
    private const val MAX_OUTPUT_EDGE_PX = 4096

    /**
     * 解码相机 JPEG 字节流，自动控内存下采样（避免高像素传感器 OOM），
     * 按传感器旋转角度摆正，并按需为前置摄像头执行水平镜像。
     */
    fun decodeAndNormalize(
        jpegBytes: ByteArray,
        rotationDegrees: Int,
        mirrorHorizontally: Boolean,
        maxEdgePx: Int = MAX_OUTPUT_EDGE_PX
    ): Bitmap {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, boundsOpts)

        var sampleSize = 1
        val maxDim = max(boundsOpts.outWidth, boundsOpts.outHeight)
        while (maxDim / sampleSize > maxEdgePx) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = requireNotNull(
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, decodeOpts)
        ) { "无法解码拍摄的 JPEG 图像" }

        val needsTransform = (rotationDegrees % 360 != 0) || mirrorHorizontally
        if (!needsTransform) return raw

        val matrix = Matrix()
        if (rotationDegrees % 360 != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        if (mirrorHorizontally) {
            matrix.postScale(-1f, 1f)
        }
        val transformed = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (transformed !== raw) {
            raw.recycle()
        }
        return transformed
    }

    /** 将指定风格的水印渲染到已摆正的照片上，返回最终成品 Bitmap */
    fun renderWatermark(
        source: Bitmap,
        payload: WatermarkPayload,
        style: WatermarkStyle
    ): Bitmap = when (style) {
        WatermarkStyle.MINIMAL_OVERLAY -> renderMinimalOverlay(source, payload)
        WatermarkStyle.GALLERY_FRAME -> renderGalleryFrame(source, payload)
        WatermarkStyle.TRAIL_BADGE -> renderTrailBadge(source, payload)
    }

    /** 生成用于相机左下角回看的轻量缩略图 */
    fun createThumbnail(bitmap: Bitmap, maxDim: Int = 320): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDim) {
            return bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    // -------------------------------------------------------------------------
    // Style 1: 极简悬浮 (Minimal Overlay)
    // -------------------------------------------------------------------------

    private fun renderMinimalOverlay(source: Bitmap, payload: WatermarkPayload): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()
        val s = min(w, h) / 1080f
        val pad = 44f * s

        val placeText = WatermarkFormatter.displayPlaceName(payload)
        val scrimHeight = max(if (placeText != null) 295f * s else 255f * s, h * 0.27f)
        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, h - scrimHeight, 0f, h,
                intArrayOf(Color.TRANSPARENT, 0x3A000000, 0xB0000000.toInt()),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, h - scrimHeight, w, h, scrimPaint)

        val sansMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val sansBold = Typeface.create("sans-serif", Typeface.BOLD)
        val monoRegular = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            textSize = 24f * s
            typeface = sansMedium
            setShadowLayer(4f * s, 0f, 1.5f * s, 0x70000000)
        }
        val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEBFFFFFF.toInt()
            textSize = 26f * s
            typeface = monoRegular
            setShadowLayer(4f * s, 0f, 1.5f * s, 0x70000000)
        }
        val placePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xF5FFFFFF.toInt()
            textSize = 28f * s
            typeface = sansMedium
            setShadowLayer(5f * s, 0f, 1.5f * s, 0x70000000)
        }
        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 84f * s
            typeface = sansBold
            letterSpacing = -0.03f
            setShadowLayer(8f * s, 0f, 2f * s, 0x66000000)
        }
        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD8FFFFFF.toInt()
            textSize = 35f * s
            typeface = sansMedium
            setShadowLayer(6f * s, 0f, 2f * s, 0x66000000)
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEEFFFFFF.toInt()
            textSize = 25f * s
            typeface = sansMedium
            setShadowLayer(4f * s, 0f, 1.5f * s, 0x70000000)
        }

        val maxLeftW = w - pad * 2f - 170f * s
        val metaText = ellipsizeToWidth(WatermarkFormatter.metaLine(payload), metaPaint, maxLeftW)
        val coordText = ellipsizeToWidth(WatermarkFormatter.coordinateText(payload), coordPaint, maxLeftW)
        val heroNumber = WatermarkFormatter.altitudeNumber(payload)
        val unitText = WatermarkFormatter.altitudeUnitSymbol(payload)
        val topBadge = ellipsizeToWidth(WatermarkFormatter.topBadgeLine(payload), badgePaint, w - pad * 2f - 30f * s)

        // 从下往上排布左下角层级，确保边距与层级间距严丝合缝
        var cursorBaseline = h - pad
        canvas.drawText(metaText, pad, cursorBaseline, metaPaint)

        cursorBaseline -= 36f * s
        canvas.drawText(coordText, pad, cursorBaseline, coordPaint)

        if (placeText != null) {
            cursorBaseline -= 38f * s
            val fittedPlace = ellipsizeToWidth(placeText, placePaint, maxLeftW)
            canvas.drawText(fittedPlace, pad, cursorBaseline, placePaint)
        }

        val heroBaseline = cursorBaseline - 44f * s
        canvas.drawText(heroNumber, pad, heroBaseline, heroPaint)
        if (unitText.isNotEmpty()) {
            val numW = heroPaint.measureText(heroNumber)
            canvas.drawText(unitText, pad + numW + 10f * s, heroBaseline, unitPaint)
        }

        // 顶部朱红圆点 + 备注/来源标签
        val pillCenterY = heroBaseline - 86f * s
        val dotRadius = 7.5f * s
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ACCENT_RED }
        canvas.drawCircle(pad + dotRadius, pillCenterY, dotRadius, dotPaint)
        val fm = badgePaint.fontMetrics
        val badgeBaseline = pillCenterY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(topBadge, pad + dotRadius * 2f + 10f * s, badgeBaseline, badgePaint)

        // 右下角低调 Alti 山峰徽标
        drawBrandMark(
            canvas = canvas,
            rightX = w - pad,
            baselineY = h - pad,
            scale = s,
            isDarkContent = false
        )

        return out
    }

    // -------------------------------------------------------------------------
    // Style 2: 画廊底栏 (Gallery Frame — 不遮挡原图一像素 + 左右防重叠自适应)
    // -------------------------------------------------------------------------

    private fun renderGalleryFrame(source: Bitmap, payload: WatermarkPayload): Bitmap {
        val w = source.width
        val h = source.height
        val s = min(w, h) / 1080f
        val placeText = WatermarkFormatter.displayPlaceName(payload)
        val barH = ((if (placeText != null) 204f else 184f) * s).roundToInt().coerceAtLeast(132)

        val out = Bitmap.createBitmap(w, h + barH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // 1. 完整无裁切绘制原图
        canvas.drawBitmap(source, 0f, 0f, null)

        // 2. 纯净画廊留白底栏 + 顶部极细分割线
        val barTop = h.toFloat()
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFAFAFC.toInt() }
        canvas.drawRect(0f, barTop, w.toFloat(), (h + barH).toFloat(), bgPaint)

        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x1A141820
            strokeWidth = max(1f, 1.5f * s)
        }
        canvas.drawLine(0f, barTop, w.toFloat(), barTop, dividerPaint)

        val padX = 40f * s
        val centerY = barTop + barH / 2f

        val sansBold = Typeface.create("sans-serif", Typeface.BOLD)
        val sansMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val monoMedium = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        // 左侧：Alti 几何山峰微标 + 主海拔大字 + 自定义备注或来源/精度
        val iconSize = 50f * s
        drawAltiPeakEmblem(
            canvas = canvas,
            left = padX,
            centerY = centerY,
            size = iconSize,
            isDarkContent = true
        )

        val leftTextX = padX + iconSize + 20f * s
        val heroNumber = WatermarkFormatter.altitudeNumber(payload)
        val unitText = WatermarkFormatter.altitudeUnitSymbol(payload)

        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF141820.toInt()
            textSize = 54f * s
            typeface = sansBold
            letterSpacing = -0.02f
        }
        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF5A6374.toInt()
            textSize = 26f * s
            typeface = sansMedium
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF6B7384.toInt()
            textSize = 22f * s
            typeface = sansMedium
        }

        val maxLeftTextW = (w.toFloat() - padX * 2f) * 0.44f
        val heroCombinedW = heroPaint.measureText(heroNumber) +
            if (unitText.isNotEmpty()) unitPaint.measureText(unitText) + 8f * s else 0f
        if (heroCombinedW > maxLeftTextW && heroCombinedW > 0f) {
            val ratio = (maxLeftTextW / heroCombinedW).coerceIn(0.72f, 1f)
            heroPaint.textSize *= ratio
            unitPaint.textSize *= ratio
        }

        val leftSubRaw = WatermarkFormatter.galleryLeftSubtitle(payload)
        val leftSub = ellipsizeToWidth(leftSubRaw, subPaint, maxLeftTextW)

        val heroBaseline = centerY + 3f * s
        canvas.drawText(heroNumber, leftTextX, heroBaseline, heroPaint)
        val actualHeroW = heroPaint.measureText(heroNumber)
        val actualLeftRightEdge = leftTextX + max(
            actualHeroW + if (unitText.isNotEmpty()) unitPaint.measureText(unitText) + 8f * s else 0f,
            subPaint.measureText(leftSub)
        )
        if (unitText.isNotEmpty()) {
            canvas.drawText(unitText, leftTextX + actualHeroW + 8f * s, heroBaseline, unitPaint)
        }
        canvas.drawText(leftSub, leftTextX, centerY + 38f * s, subPaint)

        // 右侧：防重叠安全宽度自适应缩放（确保与左侧海拔至少留 28*s 呼吸间距）
        val rightX = w.toFloat() - padX
        val maxRightW = (rightX - actualLeftRightEdge - 28f * s).coerceAtLeast(120f * s)

        val placePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF141820.toInt()
            textSize = 25f * s
            typeface = sansBold
            textAlign = Paint.Align.RIGHT
        }
        val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (placeText != null) 0xFF3E4656.toInt() else 0xFF1E2430.toInt()
            textSize = if (placeText != null) 21f * s else 23f * s
            typeface = monoMedium
            textAlign = Paint.Align.RIGHT
        }
        val rightSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF6B7384.toInt()
            textSize = 20.5f * s
            typeface = sansMedium
            textAlign = Paint.Align.RIGHT
        }

        val coordText = WatermarkFormatter.coordinateText(payload)
        val rightMeta = WatermarkFormatter.galleryRightMetaLine(payload)

        // 若单行超宽，先等比微缩字号（最低 0.78 倍），再安全省略
        fitPaintToMaxWidth(coordPaint, coordText, maxRightW, minScale = 0.78f)
        fitPaintToMaxWidth(rightSubPaint, rightMeta, maxRightW, minScale = 0.80f)
        if (placeText != null) {
            fitPaintToMaxWidth(placePaint, placeText, maxRightW, minScale = 0.80f)
        }

        val fittedCoord = ellipsizeToWidth(coordText, coordPaint, maxRightW)
        val fittedMeta = ellipsizeToWidth(rightMeta, rightSubPaint, maxRightW)

        if (placeText != null) {
            val fittedPlace = ellipsizeToWidth(placeText, placePaint, maxRightW)
            canvas.drawText(fittedPlace, rightX, centerY - 26f * s, placePaint)
            canvas.drawText(fittedCoord, rightX, centerY + 10f * s, coordPaint)
            canvas.drawText(fittedMeta, rightX, centerY + 42f * s, rightSubPaint)
        } else {
            canvas.drawText(fittedCoord, rightX, centerY - 6f * s, coordPaint)
            canvas.drawText(fittedMeta, rightX, centerY + 32f * s, rightSubPaint)
        }

        return out
    }

    // -------------------------------------------------------------------------
    // Style 3: 户外胶囊 (Trail Badge — 雪山/强逆光高对比仪表卡)
    // -------------------------------------------------------------------------

    private fun renderTrailBadge(source: Bitmap, payload: WatermarkPayload): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()
        val s = min(w, h) / 1080f
        val margin = 40f * s

        val sansBold = Typeface.create("sans-serif", Typeface.BOLD)
        val sansMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val monoRegular = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD6DEEE.toInt()
            textSize = 22f * s
            typeface = sansMedium
        }
        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 68f * s
            typeface = sansBold
            letterSpacing = -0.02f
        }
        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFA4AEC2.toInt()
            textSize = 29f * s
            typeface = sansMedium
        }
        val placePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f * s
            typeface = sansMedium
        }
        val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6FFFFFF.toInt()
            textSize = 22f * s
            typeface = monoRegular
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFAAB4C8.toInt()
            textSize = 20.5f * s
            typeface = sansMedium
        }

        val placeText = WatermarkFormatter.displayPlaceName(payload)
        val topBadge = WatermarkFormatter.topBadgeLine(payload)
        val heroNumber = WatermarkFormatter.altitudeNumber(payload)
        val unitText = WatermarkFormatter.altitudeUnitSymbol(payload)
        val coordText = WatermarkFormatter.coordinateText(payload)
        val metaText = WatermarkFormatter.metaLine(payload)

        val innerPadX = 30f * s
        val innerPadY = 24f * s
        val maxCardW = w - margin * 2f
        val maxInnerW = maxCardW - innerPadX * 2f

        val fittedTopBadge = ellipsizeToWidth(topBadge, badgePaint, maxInnerW - 100f * s)
        val fittedPlace = placeText?.let { ellipsizeToWidth(it, placePaint, maxInnerW) }
        val fittedCoord = ellipsizeToWidth(coordText, coordPaint, maxInnerW)
        val fittedMeta = ellipsizeToWidth(metaText, metaPaint, maxInnerW)

        val heroWidth = heroPaint.measureText(heroNumber) +
            if (unitText.isNotEmpty()) unitPaint.measureText(unitText) + 12f * s else 0f
        val contentW = maxOf(
            heroWidth,
            badgePaint.measureText(fittedTopBadge) + 90f * s,
            fittedPlace?.let { placePaint.measureText(it) } ?: 0f,
            coordPaint.measureText(fittedCoord),
            metaPaint.measureText(fittedMeta),
            350f * s
        )

        val cardW = min(contentW + innerPadX * 2f, maxCardW)
        val cardH = if (fittedPlace != null) 254f * s else 222f * s
        val rect = RectF(margin, h - margin - cardH, margin + cardW, h - margin)
        val radius = 32f * s

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCC141822.toInt()
            setShadowLayer(16f * s, 0f, 6f * s, 0x55000000)
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x33FFFFFF
            strokeWidth = max(1f, 1.8f * s)
        }
        canvas.drawRoundRect(rect, radius, radius, strokePaint)

        val textX = rect.left + innerPadX

        val dotR = 6.5f * s
        val topRowY = rect.top + innerPadY + 12f * s
        canvas.drawCircle(textX + dotR, topRowY, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ACCENT_RED })
        val bfm = badgePaint.fontMetrics
        canvas.drawText(fittedTopBadge, textX + dotR * 2f + 10f * s, topRowY - (bfm.ascent + bfm.descent) / 2f, badgePaint)

        val brandRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x80FFFFFF.toInt()
            textSize = 20f * s
            typeface = sansBold
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("ALTI", rect.right - innerPadX, topRowY - (bfm.ascent + bfm.descent) / 2f, brandRightPaint)

        val heroBaseline = topRowY + 76f * s
        canvas.drawText(heroNumber, textX, heroBaseline, heroPaint)
        if (unitText.isNotEmpty()) {
            canvas.drawText(unitText, textX + heroPaint.measureText(heroNumber) + 8f * s, heroBaseline, unitPaint)
        }

        val horizonY = heroBaseline + 20f * s
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x24FFFFFF
            strokeWidth = max(1f, 1.2f * s)
        }
        canvas.drawLine(textX, horizonY, rect.right - innerPadX, horizonY, linePaint)

        var yCursor = horizonY + 34f * s
        if (fittedPlace != null) {
            canvas.drawText(fittedPlace, textX, yCursor, placePaint)
            yCursor += 33f * s
        }
        canvas.drawText(fittedCoord, textX, yCursor, coordPaint)
        canvas.drawText(fittedMeta, textX, yCursor + 30f * s, metaPaint)

        return out
    }

    // -------------------------------------------------------------------------
    // Text Fitting & Alti Peak Helpers
    // -------------------------------------------------------------------------

    private fun fitPaintToMaxWidth(paint: Paint, text: String, maxWidth: Float, minScale: Float) {
        val measured = paint.measureText(text)
        if (measured > maxWidth && measured > 0f) {
            val scale = (maxWidth / measured).coerceIn(minScale, 1f)
            paint.textSize *= scale
        }
    }

    private fun ellipsizeToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 0f || paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellipsisW = paint.measureText(ellipsis)
        val count = paint.breakText(text, true, (maxWidth - ellipsisW).coerceAtLeast(0f), null)
        return if (count > 0) text.substring(0, count).trimEnd() + ellipsis else ellipsis
    }

    private fun drawAltiPeakEmblem(
        canvas: Canvas,
        left: Float,
        centerY: Float,
        size: Float,
        isDarkContent: Boolean
    ) {
        val top = centerY - size / 2f
        val bottom = centerY + size / 2f
        val horizonY = bottom - size * 0.14f

        val peakFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkContent) 0xFF1A202C.toInt() else 0xF0FFFFFF.toInt()
        }
        val peakPath = Path().apply {
            moveTo(left + size * 0.08f, horizonY)
            lineTo(left + size * 0.50f, top + size * 0.18f)
            lineTo(left + size * 0.92f, horizonY)
            close()
        }
        canvas.drawPath(peakPath, peakFill)

        val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkContent) 0x33FFFFFF else 0x33000000
        }
        val shadePath = Path().apply {
            moveTo(left + size * 0.50f, top + size * 0.18f)
            lineTo(left + size * 0.92f, horizonY)
            lineTo(left + size * 0.56f, horizonY)
            close()
        }
        canvas.drawPath(shadePath, shadePaint)

        val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkContent) 0x441A202C else 0x66FFFFFF
            strokeWidth = max(1.5f, size * 0.045f)
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(left, horizonY, left + size, horizonY, horizonPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ACCENT_RED }
        canvas.drawCircle(left + size * 0.50f, top + size * 0.14f, size * 0.10f, dotPaint)
    }

    private fun drawBrandMark(
        canvas: Canvas,
        rightX: Float,
        baselineY: Float,
        scale: Float,
        isDarkContent: Boolean
    ) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkContent) 0xAA141820.toInt() else 0xB3FFFFFF.toInt()
            textSize = 23f * scale
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.08f
            if (!isDarkContent) {
                setShadowLayer(4f * scale, 0f, 1.5f * scale, 0x66000000)
            }
        }
        val label = "Alti 海拔"
        canvas.drawText(label, rightX, baselineY, textPaint)
        val labelWidth = textPaint.measureText(label)
        val fm = textPaint.fontMetrics
        val centerY = baselineY + (fm.ascent + fm.descent) / 2f
        val emblemSize = 26f * scale
        drawAltiPeakEmblem(
            canvas = canvas,
            left = rightX - labelWidth - emblemSize - 10f * scale,
            centerY = centerY,
            size = emblemSize,
            isDarkContent = isDarkContent
        )
    }
}
