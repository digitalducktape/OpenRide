package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrType

/** One horizontal shaded band behind [MetricGraph] (e.g. a heart-rate zone range). */
data class MetricZoneBand(
    val minValue: Int,
    val maxValue: Int?,
    val color: Color,
)

/**
 * Metric-over-time line graph for the ride detail screen (v2 metrics spec, after the
 * original bike UI's per-ride chart): horizontal gridlines with value labels on the right,
 * minute labels along the bottom, and the series drawn in the rider's accent ([OrColors]) — or
 * in [OrColors.OnBackground] white when [zoneBands] are drawn behind the trace so it keeps high
 * contrast over every shaded band. Plain [Canvas], no charting library. [points] are (tSec, value)
 * pairs ordered by tSec — exactly what [RideMetricStats.points] produces.
 */
@Composable
fun MetricGraph(
    points: List<Pair<Int, Int>>,
    modifier: Modifier = Modifier,
    zoneBands: List<MetricZoneBand> = emptyList(),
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

    val maxValue = niceCeiling(points.maxOf { it.second })
    val minTSec = points.first().first
    val maxTSec = points.last().first.coerceAtLeast(minTSec + 1)
    val lineColor = if (zoneBands.isNotEmpty()) OrColors.OnBackground else OrColors.Accent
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
        for (step in 0..4) {
            val value = maxValue * step / 4
            val y = yFor(value)
            drawLine(
                color = gridColor,
                start = androidx.compose.ui.geometry.Offset(0f, y),
                end = androidx.compose.ui.geometry.Offset(width, y),
                strokeWidth = 1f,
            )
            if (step > 0) {
                drawContext.canvas.nativeCanvas.drawText(
                    "$value",
                    width - labelPaint.measureText("$value") - 4.dp.toPx(),
                    y - 4.dp.toPx(),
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

        val path = Path().apply {
            moveTo(xFor(points.first().first), yFor(points.first().second))
            for ((tSec, value) in points.drop(1)) {
                lineTo(xFor(tSec), yFor(value))
            }
        }
        drawPath(path = path, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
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

