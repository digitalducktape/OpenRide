package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.core.ride.PowerZone
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.hrZoneColor
import dev.digitalducktape.openride.ui.designsystem.zoneColor
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Which live metric is plotted inside [RideMetricsDock]'s rolling effort graph.
 *
 * Riders tap Cadence, Output, Resistance, or Heart Rate to focus that series, or tap the graph
 * itself to cycle through the available metrics.
 */
enum class EffortGraphMetric(
    val label: String,
    val accessibleName: String,
    val minCeiling: Int,
) {
    OUTPUT(label = "OUTPUT", accessibleName = "Output", minCeiling = 250),
    CADENCE(label = "CADENCE", accessibleName = "Cadence", minCeiling = 130),
    RESISTANCE(label = "RESISTANCE", accessibleName = "Resistance", minCeiling = 100),
    HEART_RATE(label = "HR", accessibleName = "Heart Rate", minCeiling = 190),
    ;

    /** Cycles to the next selectable metric, skipping [HEART_RATE] when no HR source is visible. */
    fun next(includeHeartRate: Boolean): EffortGraphMetric {
        val available = availableMetrics(includeHeartRate)
        val idx = available.indexOf(this)
        return if (idx < 0) OUTPUT else available[(idx + 1) % available.size]
    }

    /** Extracts this metric's integer reading from a 1 Hz [RideSample], or `null` if absent. */
    fun extract(sample: RideSample): Int? = when (this) {
        OUTPUT -> sample.power
        CADENCE -> sample.cadence
        RESISTANCE -> sample.resistance
        HEART_RATE -> sample.heartRateBpm
    }

    companion object {
        fun availableMetrics(includeHeartRate: Boolean): List<EffortGraphMetric> =
            if (includeHeartRate) listOf(OUTPUT, CADENCE, RESISTANCE, HEART_RATE)
            else listOf(OUTPUT, CADENCE, RESISTANCE)
    }
}

/** Pure formatting, smoothing, and scaling math for [LiveEffortGraph] (plain-JUnit testable). */
object EffortGraphMath {
    private const val MIN_X_SPAN_SAMPLES = 15

    /**
     * 3-point weighted smoothing `(prev + 2 * cur + next) / 4` so raw 1 Hz bike readings form a
     * steady curve without hiding real interval transitions.
     */
    fun smoothSeries(values: List<Int>): List<Float> {
        if (values.isEmpty()) return emptyList()
        if (values.size == 1) return listOf(values[0].toFloat())
        return List(values.size) { i ->
            val prev = values[(i - 1).coerceAtLeast(0)]
            val cur = values[i]
            val next = values[(i + 1).coerceAtMost(values.lastIndex)]
            (prev + cur * 2 + next) / 4f
        }
    }

    /**
     * Vertical `(min, max)` bounds for the rolling window.
     *
     * Heart rate zooms to the active BPM band (`min - 15`, floored at 60) so aerobic drift stays
     * legible; cycling metrics anchor at 0 with at least [EffortGraphMetric.minCeiling] headroom.
     */
    fun yBounds(metric: EffortGraphMetric, values: List<Int>, ftp: Int?): Pair<Float, Float> {
        val minVal = if (metric == EffortGraphMetric.HEART_RATE && values.isNotEmpty()) {
            (values.min() - 15).coerceAtLeast(60).toFloat()
        } else {
            0f
        }
        val peak = values.maxOrNull() ?: 0
        val paddedPeak = ceil(peak * 1.12 / 10.0).toInt() * 10
        val ftpHeadroom = if (metric == EffortGraphMetric.OUTPUT && ftp != null && ftp > 0) {
            ceil(ftp * 1.25 / 10.0).toInt() * 10
        } else {
            0
        }
        val ceiling = max(metric.minCeiling, max(paddedPeak, ftpHeadroom))
            .coerceAtLeast(minVal.toInt() + 10)
            .toFloat()
        return minVal to ceiling
    }

    /**
     * Horizontal slot count so the first few seconds of a ride grow naturally from the left edge
     * instead of stretching 2 samples across the whole cell.
     */
    fun xSpan(sampleCount: Int): Int = max(sampleCount - 1, MIN_X_SPAN_SAMPLES)

    fun headerLabel(
        metric: EffortGraphMetric,
        currentZone: PowerZone?,
        heartRateZone: HeartRateZone? = null,
    ): String = when {
        metric == EffortGraphMetric.OUTPUT && currentZone != null -> "OUTPUT · Z${currentZone.number}"
        metric == EffortGraphMetric.HEART_RATE && heartRateZone != null -> "${metric.label} · Z${heartRateZone.number}"
        else -> metric.label
    }

    fun peakLabel(values: List<Int>): String =
        values.maxOrNull()?.let { "MAX $it" } ?: "MAX --"

    /** Metric accent color matching [RideMetricsDock]'s palette. */
    fun seriesColor(metric: EffortGraphMetric, currentZone: PowerZone?, riderAccent: Color): Color = when (metric) {
        EffortGraphMetric.OUTPUT -> currentZone?.let { zoneColor(it) } ?: riderAccent
        EffortGraphMetric.CADENCE -> OrColors.Success
        EffortGraphMetric.RESISTANCE -> OrColors.Warning
        EffortGraphMetric.HEART_RATE -> LiveHeartColor
    }
}

private val GraphHeaderStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.Bold,
    letterSpacing = 1.0.sp,
)

private val GraphPeakStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

/**
 * Compact 96 dp rolling effort graph cell for [RideMetricsDock].
 *
 * Plots up to 2.5 minutes (150 s) of the selected [EffortGraphMetric] in pure Compose [Canvas].
 * When [metric] is [EffortGraphMetric.OUTPUT] and the rider has an FTP configured, each segment
 * and its gradient fill are colored by [PowerZone] with a subtle dashed `FTP` reference line;
 * otherwise it renders in a single crisp series color with a dashed rolling-average line. On
 * [EffortGraphMetric.HEART_RATE], a live [heartRateZone] gives it its color and name.
 */
@Composable
fun EffortGraphDockCell(
    metric: EffortGraphMetric,
    samples: List<RideSample>,
    currentZone: PowerZone?,
    ftp: Int?,
    showRightDivider: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    heartRateZone: HeartRateZone? = null,
    showZoneInHeader: Boolean = true,
) {
    val riderAccent = OrColors.Accent
    val values = remember(samples, metric) { samples.mapNotNull { metric.extract(it) } }
    val smooth = remember(values) { EffortGraphMath.smoothSeries(values) }
    val (minVal, maxVal) = remember(metric, values, ftp) { EffortGraphMath.yBounds(metric, values, ftp) }
    val usePowerZones = metric == EffortGraphMetric.OUTPUT && ftp != null && ftp > 0
    val hrZone = heartRateZone.takeIf { metric == EffortGraphMetric.HEART_RATE }
    val activeColor = hrZone?.let { hrZoneColor(it) } ?: EffortGraphMath.seriesColor(
        metric = metric,
        currentZone = if (usePowerZones) currentZone else null,
        riderAccent = riderAccent,
    )
    val headerText = EffortGraphMath.headerLabel(
        metric = metric,
        currentZone = if (usePowerZones && showZoneInHeader) currentZone else null,
        heartRateZone = if (showZoneInHeader) hrZone else null,
    )
    val peakText = remember(values) { EffortGraphMath.peakLabel(values) }
    val labelMuted = OrColors.OnSurfaceMuted
    val coreDotColor = OrColors.OnBackground
    val fillPath = remember { Path() }
    val linePath = remember { Path() }
    val ftpLabelPaint = remember {
        android.graphics.Paint().apply {
            isFakeBoldText = true
            isAntiAlias = true
        }
    }

    Column(
        modifier = modifier
            .height(DockHeight)
            .dockCellDivider(showRightDivider)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Effort graph showing ${metric.accessibleName}, tap to switch metric"
            }
            .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = headerText,
                style = GraphHeaderStyle.copy(letterSpacing = 0.5.sp),
                color = activeColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = peakText,
                style = GraphPeakStyle,
                color = labelMuted,
                maxLines = 1,
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 2f || h <= 2f) return@Canvas

            val padTop = 4.dp.toPx()
            val padBottom = 3.dp.toPx()
            val padRight = 3.dp.toPx()
            val plotW = (w - padRight).coerceAtLeast(1f)
            val plotH = (h - padTop - padBottom).coerceAtLeast(1f)
            val baseY = h - padBottom
            val range = (maxVal - minVal).coerceAtLeast(1f)

            fun yFor(v: Float): Float {
                val frac = ((v - minVal) / range).coerceIn(0f, 1f)
                return padTop + plotH * (1f - frac)
            }

            // Subtle baseline at the bottom of the plot area so early seconds still feel anchored.
            drawLine(
                color = labelMuted.copy(alpha = 0.16f),
                start = Offset(0f, baseY),
                end = Offset(plotW, baseY),
                strokeWidth = 1.dp.toPx(),
            )

            // Reference line: dashed FTP line when Power Zones are active, else rolling average.
            val ftpValue = ftp?.takeIf { usePowerZones && it > minVal && it < maxVal }
            val refValue = when {
                ftpValue != null -> ftpValue.toFloat()
                values.isNotEmpty() -> values.average().toFloat()
                else -> null
            }
            val ftpRefY = if (refValue != null) {
                val refY = yFor(refValue)
                drawLine(
                    color = if (ftpValue != null) coreDotColor.copy(alpha = 0.30f) else labelMuted.copy(alpha = 0.22f),
                    start = Offset(0f, refY),
                    end = Offset(plotW, refY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
                )
                if (ftpValue != null) refY else null
            } else {
                null
            }

            if (smooth.size < 2) {
                if (smooth.size == 1) {
                    val y = yFor(smooth[0])
                    drawCircle(color = activeColor, radius = 3.dp.toPx(), center = Offset(2.dp.toPx(), y))
                }
                if (ftpRefY != null) {
                    ftpLabelPaint.color = coreDotColor.copy(alpha = 0.65f).toArgb()
                    ftpLabelPaint.textSize = 12.sp.toPx()
                    val fm = ftpLabelPaint.fontMetrics
                    val textW = ftpLabelPaint.measureText("FTP")
                    val textH = fm.descent - fm.ascent
                    val padX = 3.dp.toPx()
                    val padY = 1.dp.toPx()
                    val pillH = textH + padY * 2f
                    val pillTop = (ftpRefY - pillH - 2.dp.toPx()).coerceIn(0f, (h - pillH).coerceAtLeast(0f))
                    drawRoundRect(
                        color = OrColors.Surface.copy(alpha = 0.85f),
                        topLeft = Offset(1.dp.toPx(), pillTop),
                        size = Size(textW + padX * 2f, pillH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                    drawContext.canvas.nativeCanvas.drawText("FTP", 1.dp.toPx() + padX, pillTop + padY - fm.ascent, ftpLabelPaint)
                }
                return@Canvas
            }

            val xSpan = EffortGraphMath.xSpan(smooth.size).toFloat()
            fun xFor(i: Int): Float = (i / xSpan) * plotW

            val strokePx = 2.25.dp.toPx()

            if (usePowerZones) {
                val zoneFtp = ftp!!
                fillPath.rewind()
                fillPath.moveTo(xFor(0), baseY)
                for (i in smooth.indices) {
                    fillPath.lineTo(xFor(i), yFor(smooth[i]))
                }
                fillPath.lineTo(xFor(smooth.lastIndex), baseY)
                fillPath.close()
                val colorStops = Array(smooth.size) { i ->
                    val frac = (i.toFloat() / smooth.lastIndex.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val zColor = zoneColor(PowerZone.forPower(smooth[i].roundToInt(), zoneFtp))
                    frac to zColor.copy(alpha = 0.36f)
                }
                val endX = xFor(smooth.lastIndex).coerceAtLeast(1f)
                clipPath(fillPath) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colorStops = colorStops,
                            startX = 0f,
                            endX = endX,
                        ),
                    )
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, OrColors.Surface.copy(alpha = 0.94f)),
                            startY = padTop,
                            endY = baseY,
                        ),
                    )
                }
                for (i in 1 until smooth.size) {
                    val segZone = PowerZone.forPower(smooth[i].roundToInt(), zoneFtp)
                    val segColor = zoneColor(segZone)
                    drawLine(
                        color = segColor,
                        start = Offset(xFor(i - 1), yFor(smooth[i - 1])),
                        end = Offset(xFor(i), yFor(smooth[i])),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                }
            } else {
                fillPath.rewind()
                fillPath.moveTo(xFor(0), baseY)
                for (i in smooth.indices) {
                    fillPath.lineTo(xFor(i), yFor(smooth[i]))
                }
                fillPath.lineTo(xFor(smooth.lastIndex), baseY)
                fillPath.close()
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(activeColor.copy(alpha = 0.30f), activeColor.copy(alpha = 0.02f)),
                        startY = padTop,
                        endY = baseY,
                    ),
                )

                linePath.rewind()
                linePath.moveTo(xFor(0), yFor(smooth[0]))
                for (i in 1 until smooth.size) {
                    linePath.lineTo(xFor(i), yFor(smooth[i]))
                }
                drawPath(
                    path = linePath,
                    color = activeColor,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }

            // Crisp live tip marker on the latest reading.
            val lastOffset = Offset(xFor(smooth.lastIndex), yFor(smooth.last()))
            drawCircle(color = activeColor, radius = 3.dp.toPx(), center = lastOffset)
            drawCircle(color = coreDotColor, radius = 1.3.dp.toPx(), center = lastOffset)

            // Draw the FTP tag AFTER the curve with a subtle backing pill so early watts never cut through it.
            if (ftpRefY != null) {
                ftpLabelPaint.color = coreDotColor.copy(alpha = 0.65f).toArgb()
                ftpLabelPaint.textSize = 12.sp.toPx()
                val fm = ftpLabelPaint.fontMetrics
                val textW = ftpLabelPaint.measureText("FTP")
                val textH = fm.descent - fm.ascent
                val padX = 3.dp.toPx()
                val padY = 1.dp.toPx()
                val pillH = textH + padY * 2f
                val pillTop = (ftpRefY - pillH - 2.dp.toPx()).coerceIn(0f, (h - pillH).coerceAtLeast(0f))
                drawRoundRect(
                    color = OrColors.Surface.copy(alpha = 0.85f),
                    topLeft = Offset(1.dp.toPx(), pillTop),
                    size = Size(textW + padX * 2f, pillH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
                drawContext.canvas.nativeCanvas.drawText("FTP", 1.dp.toPx() + padX, pillTop + padY - fm.ascent, ftpLabelPaint)
            }
        }
    }
}
