package dev.digitalducktape.openride.ui.ride

import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrType
import kotlin.math.abs

/** One horizontal shaded band behind [MetricGraph] (e.g. a heart-rate zone range). */
data class MetricZoneBand(
    val minValue: Int,
    val maxValue: Int?,
    val color: Color,
)

/** One vertical shaded time band behind [MetricGraph] (e.g. an interval or FTP test segment). */
data class MetricSegmentBand(
    val startSec: Int,
    val endSec: Int,
    val label: String,
    val color: Color,
    val alpha: Float = 0.14f,
)

/**
 * Metric-over-time line graph for the ride detail screen (v2 metrics spec, after the
 * original bike UI's per-ride chart): horizontal gridlines with value labels on the right,
 * minute labels along the bottom, and the series drawn in the rider's accent ([OrColors]) — or
 * in [OrColors.OnBackground] white when [zoneBands] or [segmentBands] are drawn behind the trace
 * so it keeps high contrast over every shaded band. Plain [Canvas], no charting library.
 */
@Composable
fun MetricGraph(
    points: List<Pair<Int, Int>>,
    modifier: Modifier = Modifier,
    zoneBands: List<MetricZoneBand> = emptyList(),
    segmentBands: List<MetricSegmentBand> = emptyList(),
    referenceLineValue: Int? = null,
    referenceLineLabel: String? = null,
) {
    if (points.size < 2) {
        Box(modifier = modifier.fillMaxWidth().heightIn(min = GraphMinHeight), contentAlignment = Alignment.Center) {
            Text(
                text = "Not enough data for a graph",
                style = OrType.Body,
                color = OrColors.OnSurfaceMuted,
            )
        }
        return
    }

    val maxValue = niceCeiling(maxOf(points.maxOf { it.second }, referenceLineValue ?: 0))
    val minTSec = points.first().first
    val maxTSec = points.last().first.coerceAtLeast(minTSec + 1)
    val lineColor = if (zoneBands.isNotEmpty() || segmentBands.isNotEmpty()) OrColors.OnBackground else OrColors.Accent
    val accentColor = OrColors.Accent
    val onAccentColor = OrColors.OnAccent
    val gridColor = OrColors.Divider
    val labelColor = OrColors.OnSurfaceMuted

    Canvas(modifier = modifier.fillMaxWidth().heightIn(min = GraphMinHeight)) {
        val labelPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.argb(
                (labelColor.alpha * 255).toInt(),
                (labelColor.red * 255).toInt(),
                (labelColor.green * 255).toInt(),
                (labelColor.blue * 255).toInt(),
            )
            // Axis labels at the caption size (16 sp, the floor for any text; §0 rule 3).
            textSize = OrType.Caption.fontSize.toPx()
            isAntiAlias = true
        }
        val bottomInset = OrType.Caption.lineHeight.toPx()
        val width = size.width
        val plotHeight = size.height - bottomInset

        fun xFor(tSec: Int) = width * (tSec - minTSec).toFloat() / (maxTSec - minTSec).toFloat()
        fun yFor(value: Int) = plotHeight - (plotHeight * value.toFloat() / maxValue.toFloat())

        val refY = referenceLineValue?.takeIf { it in 1..maxValue }?.let(::yFor)

        // Optional vertical guided-workout segment bands behind the gridlines and trace.
        val segmentLabelPaint = if (segmentBands.isNotEmpty()) {
            android.graphics.Paint(labelPaint).apply {
                textSize = OrType.Caption.fontSize.toPx()
                typeface = Typeface.DEFAULT_BOLD
            }
        } else {
            null
        }
        val topYLabelWidth = labelPaint.measureText("$maxValue")
        val maxBandLabelRight = width - topYLabelWidth - 26.dp.toPx()
        val bandLabelBottom = segmentLabelPaint?.let { it.textSize + 8.dp.toPx() } ?: 4.dp.toPx()
        for (band in segmentBands) {
            val loT = band.startSec.coerceIn(minTSec, maxTSec)
            val hiT = band.endSec.coerceIn(minTSec, maxTSec)
            if (hiT <= loT) continue
            val left = xFor(loT)
            val right = xFor(hiT)
            val bandW = (right - left).coerceAtLeast(0f)
            drawRect(
                color = band.color.copy(alpha = band.alpha),
                topLeft = Offset(left, 0f),
                size = Size(bandW, plotHeight),
            )
            if (left > 0f) {
                drawLine(
                    color = gridColor.copy(alpha = 0.7f),
                    start = Offset(left, 0f),
                    end = Offset(left, plotHeight),
                    strokeWidth = 1f,
                )
            }
            if (segmentLabelPaint != null && band.label.isNotEmpty()) {
                val textW = segmentLabelPaint.measureText(band.label)
                val usableRight = minOf(right - 3.dp.toPx(), maxBandLabelRight)
                val usableLeft = left + 3.dp.toPx()
                if (usableRight - usableLeft >= textW) {
                    val centered = left + (bandW - textW) / 2f
                    val drawX = centered.coerceIn(usableLeft, usableRight - textW)
                    drawContext.canvas.nativeCanvas.drawText(
                        band.label,
                        drawX,
                        segmentLabelPaint.textSize + 4.dp.toPx(),
                        segmentLabelPaint,
                    )
                }
            }
        }

        // Optional low-opacity horizontal zone bands behind the gridlines and trace.
        for (band in zoneBands) {
            val lo = band.minValue.coerceIn(0, maxValue)
            val hi = (band.maxValue ?: maxValue).coerceIn(0, maxValue)
            if (hi <= lo) continue
            val top = yFor(hi)
            val bottom = yFor(lo)
            drawRect(
                color = band.color.copy(alpha = ZoneBandAlpha),
                topLeft = Offset(0f, top),
                size = Size(width, (bottom - top).coerceAtLeast(0f)),
            )
        }

        // Horizontal gridlines at quarters of the (nice-rounded) max, value labels right.
        val refCollisionMarginPx = 20.dp.toPx()
        for (step in 0..4) {
            val value = maxValue * step / 4
            val y = yFor(value)
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(width, y),
                strokeWidth = 1f,
            )
            val collidesWithRef = refY != null && abs(y - refY) < refCollisionMarginPx
            if (step > 0 && !collidesWithRef) {
                // Keep the top gridline label inside the canvas below y = 0 rather than clipping above it.
                val textBaseline = if (step == 4) {
                    y + labelPaint.textSize + 3.dp.toPx()
                } else {
                    y - 4.dp.toPx()
                }
                drawContext.canvas.nativeCanvas.drawText(
                    "$value",
                    width - labelPaint.measureText("$value") - 4.dp.toPx(),
                    textBaseline,
                    labelPaint,
                )
            }
        }

        // Elapsed-time labels along the bottom, roughly quartering the ride.
        for (step in 0..4) {
            val tSec = minTSec + (maxTSec - minTSec) * step / 4
            val label = TimeFormat.elapsed(tSec)
            val x = when (step) {
                0 -> 0f
                4 -> width - labelPaint.measureText(label)
                else -> xFor(tSec) - labelPaint.measureText(label) / 2
            }
            drawContext.canvas.nativeCanvas.drawText(label, x, size.height, labelPaint)
        }

        // Draw optional dashed reference line BEFORE the trace so the white power trace stays crisp on top,
        // then draw the reference label pill AFTER the trace so spikes never slice through the pill text.
        if (refY != null) {
            drawLine(
                color = accentColor,
                start = Offset(0f, refY),
                end = Offset(width, refY),
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
            )
        }

        val path = Path().apply {
            moveTo(xFor(points.first().first), yFor(points.first().second))
            for ((tSec, value) in points.drop(1)) {
                lineTo(xFor(tSec), yFor(value))
            }
        }
        drawPath(path = path, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))

        if (refY != null && !referenceLineLabel.isNullOrBlank()) {
            val pillPaint = android.graphics.Paint().apply {
                color = android.graphics.Color.argb(
                    (onAccentColor.alpha * 255).toInt(),
                    (onAccentColor.red * 255).toInt(),
                    (onAccentColor.green * 255).toInt(),
                    (onAccentColor.blue * 255).toInt(),
                )
                textSize = OrType.Caption.fontSize.toPx()
                typeface = Typeface.DEFAULT_BOLD
                isAntiAlias = true
            }
            val padX = 6.dp.toPx()
            val padY = 3.dp.toPx()
            val textW = pillPaint.measureText(referenceLineLabel)
            val fm = pillPaint.fontMetrics
            val textH = fm.descent - fm.ascent
            val pillW = textW + padX * 2
            val pillH = textH + padY * 2
            val minPillTop = if (segmentBands.isNotEmpty()) bandLabelBottom + 4.dp.toPx() else 4.dp.toPx()
            val pillTop = (refY - pillH - 4.dp.toPx()).coerceAtLeast(minPillTop)
            val pillLeft = 6.dp.toPx()
            drawRoundRect(
                color = accentColor.copy(alpha = 0.92f),
                topLeft = Offset(pillLeft, pillTop),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
            drawContext.canvas.nativeCanvas.drawText(
                referenceLineLabel,
                pillLeft + padX,
                pillTop + padY - fm.ascent,
                pillPaint,
            )
        }
    }
}

/** Subtle background tint for HR zone bands so the white HR trace and grid labels stay crisp. */
private const val ZoneBandAlpha = 0.08f

/** The graph takes the height its caller gives it (the summary fills its column), never less. */
private val GraphMinHeight = 160.dp

/** Rounds up to a friendly axis maximum (e.g. 437 → 500), so gridline labels stay clean. */
internal fun niceCeiling(value: Int): Int {
    if (value <= 0) return 4
    val candidates = sequenceOf(4, 8, 20, 40, 80, 100, 120, 160, 200, 240, 300, 400, 500, 600, 800, 1000)
    candidates.firstOrNull { it >= value }?.let { return it }
    // Beyond the table: round up to the next multiple of 200.
    return ((value + 199) / 200) * 200
}

