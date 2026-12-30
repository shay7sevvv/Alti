package com.alti.android.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import com.alti.android.model.AltitudeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/**
 * Material 3 动态海拔精密刻度尺（严格采用 MaterialTheme.colorScheme 语义色与弹性物理动画）
 */
@Composable
fun AltitudeScaleRuler(
    altitudeMeters: Double?,
    unit: AltitudeUnit,
    modifier: Modifier = Modifier
) {
    val targetValue = unit.convertFromMeters(altitudeMeters ?: 0.0).toFloat()
    val animatedValue by animateFloatAsState(
        targetValue = targetValue,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 260f),
        label = "altitude_ruler"
    )

    val majorTickColor = MaterialTheme.colorScheme.onSurface
    val minorTickColor = MaterialTheme.colorScheme.onSurfaceVariant
    val pointerColor = MaterialTheme.colorScheme.primary
    val isActive = altitudeMeters != null

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
    ) {
        val centerX = size.width / 2f
        val midY = size.height * 0.58f
        val minorStep = if (unit == AltitudeUnit.METERS) 2f else 10f
        val majorEvery = 5
        val pixelsPerMinor = 14.dp.toPx()

        val visibleMinors = ceil((size.width / pixelsPerMinor) / 2f).toInt() + 2
        val centerTickIndex = floor(animatedValue / minorStep).toInt()
        val fractionalOffset = (animatedValue / minorStep) - centerTickIndex

        val baseAlpha = if (isActive) 1f else 0.35f

        for (offset in -visibleMinors..visibleMinors) {
            val tickIndex = centerTickIndex + offset
            val dx = (offset - fractionalOffset) * pixelsPerMinor
            val x = centerX + dx
            if (x < -16f || x > size.width + 16f) continue

            val isMajor = tickIndex % majorEvery == 0
            val distRatio = (abs(x - centerX) / (size.width * 0.48f)).coerceIn(0f, 1f)
            val fade = (1f - distRatio.pow(1.6f)).coerceAtLeast(0.08f) * baseAlpha

            val tickHeight = if (isMajor) 20.dp.toPx() else 10.dp.toPx()
            val tickWidth = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx()

            drawRoundRect(
                color = if (isMajor) majorTickColor.copy(alpha = fade * 0.85f)
                else minorTickColor.copy(alpha = fade * 0.48f),
                topLeft = Offset(x - tickWidth / 2f, midY - tickHeight / 2f),
                size = Size(tickWidth, tickHeight),
                cornerRadius = CornerRadius(tickWidth / 2f, tickWidth / 2f)
            )
        }

        // 中央顶部指示三角 + 指针立柱（Material 3 primary 强调色）
        val triW = 9.dp.toPx()
        val triH = 6.dp.toPx()
        val triTop = 4.dp.toPx()
        val triangle = Path().apply {
            moveTo(centerX, triTop + triH)
            lineTo(centerX - triW / 2f, triTop)
            lineTo(centerX + triW / 2f, triTop)
            close()
        }
        drawPath(triangle, color = pointerColor)

        val stemW = 2.5.dp.toPx()
        val stemH = 26.dp.toPx()
        drawRoundRect(
            color = pointerColor,
            topLeft = Offset(centerX - stemW / 2f, triTop + triH + 2.dp.toPx()),
            size = Size(stemW, stemH),
            cornerRadius = CornerRadius(stemW / 2f, stemW / 2f)
        )
    }
}
