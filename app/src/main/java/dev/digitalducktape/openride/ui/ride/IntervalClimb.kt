package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.IntervalSegment
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrType

/**
 * The workout's shape as a cycling stage profile: each hard part climbs to a summit, its recovery is the
 * way down. Distance across is time, so the climb left is the effort left. Heights are 0 to 1.
 */
internal object ClimbProfile {
    data class Point(val sec: Float, val height: Float)

    private const val VALLEY = 0.28f
    private val Summits = listOf(0.92f, 1f, 0.95f, 0.98f)

    /** Uneven on purpose, so it reads as a mountain and not a chart. Pairs of (time, height), each 0 to 1. */
    private val Up = listOf(0.22f to 0.16f, 0.45f to 0.47f, 0.62f to 0.58f, 0.84f to 0.90f, 1f to 1f)
    private val Down = listOf(0.18f to 0.62f, 0.42f to 0.38f, 0.66f to 0.22f, 1f to 0f)
    private val WarmUp = listOf(0f to 0.12f, 0.30f to 0.20f, 0.55f to 0.23f, 0.80f to 0.31f, 1f to VALLEY)
    private val Cooldown = listOf(0.30f to 0.23f, 0.60f to 0.17f, 1f to 0.10f)

    /** Each segment's own stretch of the ridge, from its first second to its last. */
    fun ridges(workout: IntervalWorkout): List<List<Point>> {
        var last = VALLEY
        return workout.segments.map { segment ->
            val from = last
            val summit = Summits[((segment.round ?: 1) - 1) % Summits.size]
            fun at(t: Float, height: Float) = Point(segment.startSec + t * segment.durationSec, height)
            val points = when (segment.kind) {
                IntervalKind.WarmUp -> WarmUp.map { (t, h) -> at(t, h) }
                IntervalKind.Hard -> listOf(at(0f, from)) + Up.map { (t, h) -> at(t, from + (summit - from) * h) }
                IntervalKind.Recovery -> listOf(at(0f, from)) + Down.map { (t, h) -> at(t, VALLEY + (from - VALLEY) * h) }
                IntervalKind.Cooldown -> listOf(at(0f, from)) + Cooldown.map { (t, h) -> at(t, h) }
            }
            last = points.last().height
            points
        }
    }

    /** The ridge's height at [sec]. */
    fun heightAt(ridges: List<List<Point>>, sec: Float): Float {
        ridges.flatten().zipWithNext { a, b ->
            if (sec in a.sec..b.sec && b.sec > a.sec) return a.height + (b.height - a.height) * (sec - a.sec) / (b.sec - a.sec)
        }
        return ridges.lastOrNull()?.last()?.height ?: 0f
    }
}

/**
 * [workout] as a stage profile, with a flag at [positionSec]; `null` shows the whole of it with no flag, as
 * when setting it up. What's ridden fades, this part stands out, and [lengths] names the hard parts to come.
 */
@Composable
internal fun IntervalClimb(
    workout: IntervalWorkout,
    positionSec: Int?,
    modifier: Modifier = Modifier,
    ground: Color = OrColors.Background,
    lengths: Boolean = false,
) {
    val ridges = remember(workout) { ClimbProfile.ridges(workout) }
    val measurer = rememberTextMeasurer()
    val cue = positionSec?.let(workout::cueAt)
    val description = "${workout.rounds} rounds, ${IntervalLabels.length(workout.totalSec)}" +
        (cue?.let { ". Now ${IntervalLabels.name(it.segment, workout)}" } ?: "")
    Spacer(
        modifier.semantics { contentDescription = description }.drawWithCache {
            val total = workout.totalSec.coerceAtLeast(1)
            val headroom = if (positionSec != null) size.height * 0.16f else 2.dp.toPx()
            fun x(sec: Float) = sec / total * size.width
            fun y(height: Float) = size.height - height * (size.height - headroom)
            val edges = ridges.map { points ->
                Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.sec), y(p.height)) else lineTo(x(p.sec), y(p.height)) } }
            }
            val fills = ridges.mapIndexed { i, points ->
                Path().apply {
                    addPath(edges[i])
                    lineTo(x(points.last().sec), size.height)
                    lineTo(x(points.first().sec), size.height)
                    close()
                }
            }
            val edge = Stroke(2.dp.toPx(), join = StrokeJoin.Round)
            val hardLabel = measurer.measure(IntervalLabels.length(workout.hardSec), OrType.Caption, maxLines = 1)
            val at = positionSec?.toFloat()?.coerceIn(0f, total.toFloat())
            val atHeight = at?.let { ClimbProfile.heightAt(ridges, it) } ?: 0f

            onDrawBehind {
                workout.segments.forEachIndexed { i, segment ->
                    val color = intervalColor(segment.kind)
                    val ridden = lerp(ground, color, 0.2f)
                    when {
                        at != null && segment.endSec <= at -> drawPath(fills[i], ridden)
                        i == cue?.index && at != null -> {
                            clipRect(right = x(at)) { drawPath(fills[i], lerp(ground, color, 0.42f)) }
                            clipRect(left = x(at)) { drawPath(fills[i], color) }
                        }
                        else -> {
                            drawPath(fills[i], lerp(ground, color, 0.36f))
                            drawPath(edges[i], color, style = edge)
                            if (lengths && segment.fits(hardLabel.size.width, x(segment.durationSec.toFloat()))) {
                                val left = x(segment.startSec + segment.durationSec * 0.66f) - hardLabel.size.width / 2f
                                drawText(hardLabel, OrColors.OnBackground, Offset(left, size.height - hardLabel.size.height - 8.dp.toPx()))
                            }
                        }
                    }
                }
                if (at != null) flag(x(at), y(atHeight))
            }
        },
    )
}

/** The hard parts' label, while the climb is wide enough to hold it. */
private fun IntervalSegment.fits(labelPx: Int, widthPx: Float): Boolean = kind == IntervalKind.Hard && widthPx > labelPx * 1.6f

/** The rider's place: a pole down through the hill, with a pennant that turns back at the far edge. */
private fun DrawScope.flag(x: Float, ridge: Float) {
    val rise = (size.height * 0.16f).coerceAtMost(28.dp.toPx())
    val pole = (size.height * 0.02f).coerceIn(2.dp.toPx(), 3.dp.toPx())
    val left = (x - pole / 2).coerceIn(0f, size.width - pole)
    val top = (ridge - rise).coerceAtLeast(0f)
    drawRect(Color.White, Offset(left, top), Size(pole, size.height - top))
    val length = rise * 0.95f * if (left + rise > size.width) -1 else 1
    drawPath(
        Path().apply {
            moveTo(left + pole / 2, top)
            lineTo(left + pole / 2 + length, top + rise * 0.3f)
            lineTo(left + pole / 2, top + rise * 0.6f)
            close()
        },
        Color.White,
    )
}
