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
 * - 支持「极简悬浮」「画廊底栏」「户外胶囊」三种风格。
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

        // 1. 底部柔和暗角保护层（提升强光画面上白字可读性，不破坏中上部构图）
        val scrimHeight = max(250f * s, h * 0.24f)
        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, h - scrimHeight, 0f, h,
                intArrayOf(Color.TRANSPARENT, 0x38000000, 0xA8000000.toInt()),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, h - scrimHeight, w, h, scrimPaint)

        // 文字排版参数
        val sansMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val sansBold = Typeface.create("sans-serif", Typeface.BOLD)
        val monoRegular = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            textSize = 25f * s
            typeface = sansMedium
            setShadowLayer(4f * s, 0f, 1.5f * s, 0x70000000)
        }
        val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEBFFFFFF.toInt()
            textSize = 27f * s
            typeface = monoRegular
            setShadowLayer(4f * s, 0f, 1.5f * s, 0x70000000)
        }
        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 86f * s
            typeface = sansBold
            letterSpacing = -0.03f
            setShadowLayer(8f * s, 0f, 2f * s, 0x66000000)
        }
        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD8FFFFFF.toInt()
            textSize = 36f * s
            typeface = sansMedium
            setShadowLayer(6f * s, 0f, 2f * s, 0x66000000)
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6FFFFFF.toInt()
            textSize = 24f * s
            typeface = sansMedium
        }

        // 从下往上排布左下角三层信息，确保边距严丝合缝
        val metaText = WatermarkFormatter.metaLine(payload)
        val coordText = WatermarkFormatter.coordinateText(payload)
        val heroNumber = WatermarkFormatter.altitudeNumber(payload)
        val unitText = WatermarkFormatter.altitudeUnitSymbol(payload)
        val sourceText = WatermarkFormatter.sourceLabel(payload.source)

        val metaBaseline = h - pad
        canvas.drawText(metaText, pad, metaBaseline, metaPaint)

        val coordBaseline = metaBaseline - 38f * s
        canvas.drawText(coordText, pad, coordBaseline, coordPaint)

        val heroBaseline = coordBaseline - 46f * s
        canvas.drawText(heroNumber, pad, heroBaseline, heroPaint)
        if (unitText.isNotEmpty()) {
            val numW = heroPaint.measureText(heroNumber)
            canvas.drawText(unitText, pad + numW + 10f * s, heroBaseline, unitPaint)
        }

        // 顶部朱红圆点 + 来源标签
        val pillCenterY = heroBaseline - 88f * s
        val dotRadius = 7.5f * s
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ACCENT_RED }
        canvas.drawCircle(pad + dotRadius, pillCenterY, dotRadius, dotPaint)
        val fm = badgePaint.fontMetrics
        val badgeBaseline = pillCenterY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(sourceText, pad + dotRadius * 2f + 10f * s, badgeBaseline, badgePaint)

        // 右下角低调 Alti 山峰徽标
        drawBrandMark(
            canvas = canvas,
            rightX = w - pad,
            baselineY = metaBaseline,
            scale = s,
            isDarkContent = false
        )

        return out
    }

    // -------------------------------------------------------------------------
    // Style 2: 画廊底栏 (Gallery Frame — 不遮挡原图一像素)
    // -------------------------------------------------------------------------

    private fun renderGalleryFrame(source: Bitmap, payload: WatermarkPayload): Bitmap {
        val w = source.width
        val h = source.height
        val s = min(w, h) / 1080f
        val barH = (184f * s).roundToInt().coerceAtLeast(120)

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

        val padX = 42f * s
        val centerY = barTop + barH / 2f

        val sansBold = Typeface.create("sans-serif", Typeface.BOLD)
        val sansMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val monoMedium = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        // 左侧：Alti 几何山峰微标 + 主海拔大字 + 来源与精度
        val iconSize = 52f * s
        drawAltiPeakEmblem(
            canvas = canvas,
            left = padX,
            centerY = centerY,
            size = iconSize,
            isDarkContent = true
        )

        val leftTextX = padX + iconSize + 22f * s
        val heroNumber = WatermarkFormatter.altitudeNumber(payload)
        val unitText = WatermarkFormatter.altitudeUnitSymbol(payload)

        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF141820.toInt()
            textSize = 56f * s
            typeface = sansBold
            letterSpacing = -0.02f
        }
        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF5A6374.toInt()
            textSize = 27f * s
            typeface = sansMedium
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF6B7384.toInt()
            textSize = 22f * s
            typeface = sansMedium
        }

        val heroBaseline = centerY + 4f * s
        canvas.drawText(heroNumber, leftTextX, heroBaseline, heroPaint)
        if (unitText.isNotEmpty()) {
            canvas.drawText(unitText, leftTextX + heroPaint.measureText(heroNumber) + 8f * s, heroBaseline, unitPaint)
        }

        val acc = WatermarkFormatter.compactAccuracy(payload)
        val leftSub = buildString {
            append(WatermarkFormatter.sourceLabel(payload.source))
            if (acc != null && payload.altitudeMeters != null) {
                append("  ·  ")
                append(acc)
            }
        }
        canvas.drawText(leftSub, leftTextX, centerY + 38f * s, subPaint)

        // 右侧：右对齐 GPS 经纬度 + 时间与航向
        val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1E2430.toInt()
            textSize = 24f * s
            typeface = monoMedium
            textAlign = Paint.Align.RIGHT
        }
        val rightSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF6B7384.toInt()
            textSize = 22f * s
            typeface = sansMedium
            textAlign = Paint.Align.RIGHT
        }

        val rightX = w.toFloat() - padX
        val coordText = WatermarkFormatter.coordinateText(payload)
        val rightMetaParts = listOfNotNull(
            WatermarkFormatter.timestampText(payload),
            WatermarkFormatter.headingText(payload)
        )
        val rightMeta = if (rightMetaParts.isEmpty()) "Alti 海拔" else rightMetaParts.joinToString("  ·  ")

        canvas.drawText(coordText, rightX, centerY - 6f * s, coordPaint)
        canvas.drawText(rightMeta, rightX, centerY + 32f * s, rightSubPaint)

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
            color = 0xFFD0D8E8.toInt()
            textSize = 22f * s
            typeface = sansMedium
        }
        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 70f * s
            typeface = sansBold
            letterSpacing = -0.02f
        }
        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFA4AEC2.toInt()
            textSize = 30f * s
            typeface = sansMedium
        }
        val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xF0FFFFFF.toInt()
            textSize = 23f * s
            typeface = monoRegular
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFAAB4C8.toInt()
            textSize = 21f * s
            typeface = sansMedium
        }

        val sourceText = WatermarkFormatter.sourceLabel(payload.source)
        val heroNumber = WatermarkFormatter.altitudeNumber(payload)
        val unitText = WatermarkFormatter.altitudeUnitSymbol(payload)
        val coordText = WatermarkFormatter.coordinateText(payload)
        val metaText = WatermarkFormatter.metaLine(payload)

        val heroWidth = heroPaint.measureText(heroNumber) +
            if (unitText.isNotEmpty()) unitPaint.measureText(unitText) + 12f * s else 0f
        val contentW = maxOf(
            heroWidth,
            coordPaint.measureText(coordText),
            metaPaint.measureText(metaText),
            340f * s
        )

        val innerPadX = 30f * s
        val innerPadY = 26f * s
        val cardW = min(contentW + innerPadX * 2f, w - margin * 2f)
        val cardH = 224f * s
        val rect = RectF(margin, h - margin - cardH, margin + cardW, h - margin)
        val radius = 32f * s

        // 磨砂暗色仪表卡片底 + 细高光描边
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

        // 第一行：朱红峰顶圆点 + 来源标签 + 右上 Alti
        val dotR = 6.5f * s
        val topRowY = rect.top + innerPadY + 12f * s
        canvas.drawCircle(textX + dotR, topRowY, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ACCENT_RED })
        val bfm = badgePaint.fontMetrics
        canvas.drawText(sourceText, textX + dotR * 2f + 10f * s, topRowY - (bfm.ascent + bfm.descent) / 2f, badgePaint)

        val brandRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x80FFFFFF.toInt()
            textSize = 20f * s
            typeface = sansBold
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("ALTI", rect.right - innerPadX, topRowY - (bfm.ascent + bfm.descent) / 2f, brandRightPaint)

        // 第二行：大号海拔读数 + 基线单位
        val heroBaseline = topRowY + 78f * s
        canvas.drawText(heroNumber, textX, heroBaseline, heroPaint)
        if (unitText.isNotEmpty()) {
            canvas.drawText(unitText, textX + heroPaint.measureText(heroNumber) + 8f * s, heroBaseline, unitPaint)
        }

        // 海平面细分割线
        val horizonY = heroBaseline + 22f * s
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x24FFFFFF
            strokeWidth = max(1f, 1.2f * s)
        }
        canvas.drawLine(textX, horizonY, rect.right - innerPadX, horizonY, linePaint)

        // 第三、四行：GPS 坐标 + 时间与航向
        val coordBaseline = horizonY + 34f * s
        canvas.drawText(coordText, textX, coordBaseline, coordPaint)
        canvas.drawText(metaText, textX, coordBaseline + 32f * s, metaPaint)

        return out
    }

    // -------------------------------------------------------------------------
    // Shared Alti Peak & Brand Helpers
    // -------------------------------------------------------------------------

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

        // 右侧受光切面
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

        // 海平面切割线
        val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkContent) 0x441A202C else 0x66FFFFFF
            strokeWidth = max(1.5f, size * 0.045f)
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(left, horizonY, left + size, horizonY, horizonPaint)

        // 朱红峰顶圆点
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
