package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.GuidedWorkout
import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrType

/** The workout as square blocks: width is time and height is effort. */
internal object BlockProfile {
    /** One flat stretch, in the workout's seconds. [segment] is its part's index; [height] is 0 to 1. */
    data class Block(val segment: Int, val startSec: Float, val endSec: Float, val height: Float)

    /** A part's levels, in equal steps: the warm-up builds and the cooldown winds down. */
    private fun levels(kind: IntervalKind): List<Float> = when (kind) {
        IntervalKind.WarmUp -> listOf(0.24f, 0.34f, 0.44f)
        IntervalKind.Hard -> listOf(1f)
        IntervalKind.Scored -> listOf(0.88f)
        IntervalKind.Recovery -> listOf(0.30f)
        IntervalKind.Cooldown -> listOf(0.34f, 0.24f)
    }

    fun blocks(workout: GuidedWorkout): List<Block> = workout.segments.flatMapIndexed { i, segment ->
        val levels = segment.blockHeightOverride?.let(::listOf) ?: levels(segment.kind)
        val step = segment.durationSec.toFloat() / levels.size
        levels.mapIndexed { n, height -> Block(i, segment.startSec + n * step, segment.startSec + (n + 1) * step, height) }
    }
}

/**
 * [workout] as square blocks, with a marker at [positionSec]; `null` shows the whole of it with no marker,
 * as when setting it up. What's ridden fades, this part stands out, and [lengths] names the parts to come.
 */
@Composable
internal fun IntervalBlocks(
    workout: GuidedWorkout,
    positionSec: Int?,
    modifier: Modifier = Modifier,
    ground: Color = OrColors.Background,
    lengths: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    val cue = positionSec?.let(workout::cueAt)
    val prefix = if (workout is IntervalWorkout) {
        "${workout.rounds} rounds, ${IntervalLabels.length(workout.totalSec)}"
    } else {
        workout.summaryLabel
    }
    val description = prefix + (cue?.let { ". Now ${IntervalLabels.name(it.segment, workout)}" } ?: "")
    Spacer(
        modifier.semantics { contentDescription = description }.drawWithCache {
            val total = workout.totalSec.coerceAtLeast(1)
            val blocks = BlockProfile.blocks(workout)
            val labels = workout.segments.map { measurer.measure(IntervalLabels.length(it.durationSec), OrType.Subtitle, maxLines = 1) }
            val edge = 3.dp.toPx()
            // The gap comes off a part's end, and never eats a short one.
            val gap = 3.dp.toPx()
            val inset = 12.dp.toPx()
            fun x(sec: Float) = sec / total * size.width
            val at = positionSec?.toFloat()?.coerceIn(0f, total.toFloat())

            onDrawBehind {
                blocks.forEach { block ->
                    val segment = workout.segments[block.segment]
                    val color = intervalColor(segment.kind)
                    val left = x(block.startSec)
                    val end = x(block.endSec)
                    val nextSegment = workout.segments.getOrNull(block.segment + 1)
                    val flushWithNext = nextSegment != null && nextSegment.quietTransition
                    val last = block.endSec >= segment.endSec && segment.endSec < total && !flushWithNext
                    val right = if (last) end - gap.coerceAtMost((end - left) * 0.25f) else end
                    val height = block.height * size.height
                    val top = size.height - height
                    fun fill(from: Float, to: Float, shade: Color) {
                        if (to > from) drawRect(shade, Offset(from, top), Size(to - from, height))
                    }
                    when {
                        at != null && segment.endSec <= at -> fill(left, right, lerp(ground, color, 0.2f))
                        at != null && block.segment == cue?.index -> {
                            val split = x(at).coerceIn(left, right)
                            fill(left, split, lerp(ground, color, 0.42f))
                            fill(split, right, color)
                        }
                        else -> {
                            fill(left, right, lerp(ground, color, 0.32f))
                            drawRect(color, Offset(left, top), Size(right - left, edge))
                        }
                    }
                }
                if (lengths) {
                    workout.segments.forEachIndexed { i, segment ->
                        val label = labels[i]
                        val coming = at == null || segment.startSec > at
                        val room = x(segment.durationSec.toFloat()) - gap
                        val lowest = blocks.filter { it.segment == i }.minOf { it.height } * size.height
                        if (coming && room >= label.size.width + inset && lowest >= label.size.height + edge) {
                            val centre = x(segment.startSec.toFloat()) + room / 2
                            val y = if (segment.kind == IntervalKind.Hard) size.height - lowest + inset else size.height - (lowest + label.size.height) / 2
                            drawText(label, OrColors.OnBackground, Offset(centre - label.size.width / 2f, y))
                        }
                    }
                }
                // The same white marker the cadence and power bars have.
                if (at != null) {
                    val width = 4.dp.toPx()
                    drawRect(Color.White, Offset((x(at) - width / 2).coerceIn(0f, size.width - width), 0f), Size(width, size.height))
                }
            }
        },
    )
}
