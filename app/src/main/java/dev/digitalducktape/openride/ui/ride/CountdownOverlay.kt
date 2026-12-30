package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.ride.GuidedWorkout
import dev.digitalducktape.openride.core.ride.IntervalCue
import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import kotlin.math.abs

/** Pure state & curve math for the 3-2-1-GO zoom-fade countdown above the 3 ride metrics. */
internal object CountdownBurstMath {
    const val NEXT_UP_LEAD_SEC = 10
    const val NUMBER_BEAT_MS = 820
    const val FINAL_BEAT_MS = 1_150

    data class Beat(
        val id: Int,
        val heroText: String,
        val subLabel: String,
        val isFinal: Boolean,
        val tintKind: IntervalKind?,
    )

    fun finalWordFor(kind: IntervalKind?): String = when (kind) {
        IntervalKind.Hard, IntervalKind.Scored -> "GO!"
        IntervalKind.Recovery -> "EASE OFF"
        IntervalKind.Cooldown -> "COOL DOWN"
        IntervalKind.WarmUp -> "WARM UP"
        null -> "DONE!"
    }

    /** Size hero bursts by length so "GO!" lands with climax impact while longer phrases stay single-line. */
    fun heroFontSize(beat: Beat): TextUnit = when {
        !beat.isFinal -> 124.sp
        beat.heroText.length <= 5 -> 116.sp
        else -> 80.sp
    }

    /**
     * Resolves what beat (if any) corresponds to a transition/countdown moment at [positionSec].
     * Uses [positionSec] as the unique monotonic beat ID so each second triggers one fresh burst.
     */
    fun beatAt(
        workout: GuidedWorkout,
        cue: IntervalCue?,
        positionSec: Int,
        suppressFinalLabel: Boolean = false,
    ): Beat? {
        if (positionSec <= 0 || positionSec > workout.totalSec) return null
        if (cue == null) {
            return Beat(
                id = positionSec,
                heroText = "DONE!",
                subLabel = "Workout complete",
                isFinal = true,
                tintKind = null,
            )
        }
        val seg = cue.segment
        if (positionSec == seg.startSec) {
            if (seg.quietTransition || suppressFinalLabel) return null
            return Beat(
                id = positionSec,
                heroText = finalWordFor(seg.kind),
                subLabel = IntervalLabels.name(seg, workout),
                isFinal = true,
                tintKind = seg.kind,
            )
        }
        if (cue.remainingSec in 1..GuidedWorkout.COUNTDOWN_SEC && cue.next?.quietTransition != true) {
            val next = cue.next
            val nextLabel = next?.let { "Next: ${IntervalLabels.name(it, workout)}" } ?: "Workout ending"
            return Beat(
                id = positionSec,
                heroText = cue.remainingSec.toString(),
                subLabel = nextLabel,
                isFinal = false,
                tintKind = next?.kind,
            )
        }
        return null
    }

    /**
     * Punch-in (0.70 -> 0.94 in first 14% with ease-out) followed by steady zoom-bigger drift
     * up to 1.08 (or 1.12 on GO!/EASE OFF) so the rendered max-size glyph stays razor-sharp.
     */
    fun scale(p: Float, isFinal: Boolean): Float {
        val clamped = p.coerceIn(0f, 1f)
        val peak = if (isFinal) 1.12f else 1.08f
        return if (clamped < 0.14f) {
            val t = clamped / 0.14f
            val easeOut = 1f - (1f - t) * (1f - t)
            0.70f + (0.94f - 0.70f) * easeOut
        } else {
            val t = ((clamped - 0.14f) / 0.86f).coerceIn(0f, 1f)
            0.94f + (peak - 0.94f) * t
        }
    }

    /** Crisp fade-in on the beat, brief solid hold, then smooth fade-out leaving rhythm air. */
    fun alpha(p: Float, isFinal: Boolean): Float {
        val clamped = p.coerceIn(0f, 1f)
        val holdEnd = if (isFinal) 0.56f else 0.44f
        return when {
            clamped < 0.09f -> clamped / 0.09f
            clamped < holdEnd -> 1f
            else -> (1f - (clamped - holdEnd) / (1f - holdEnd)).coerceIn(0f, 1f)
        }
    }
}

/**
 * Occupies the open upper-center space above Cadence / Output / Resistance during guided workouts:
 * - 10 s..4 s before a boundary: quiet tinted `"COMING UP"` preview pill.
 * - 3, 2, 1, GO! / EASE OFF / DONE!: large animated zoom-bigger & fade-away hero beat synced to
 *   the workout clock, rendered in layer phase (`graphicsLayer`) with a steady sub-label during
 *   3-2-1 so it never blinks between beats.
 */
@Composable
internal fun GuidedCountdownStage(
    uiState: InRideUiState,
    modifier: Modifier = Modifier,
    suppressFinalLabel: Boolean = false,
    showComingUpPill: Boolean = true,
) {
    val workout = uiState.guidedWorkout ?: return
    val cue = uiState.intervalCue
    val position = uiState.intervalPositionSec
    val beat = remember(workout, cue, position, suppressFinalLabel) {
        CountdownBurstMath.beatAt(workout, cue, position, suppressFinalLabel = suppressFinalLabel)
    }

    // Latch each new beat so its full zoom-fade completes even after positionSec advances past the
    // trigger second (e.g. GO! runs 1150 ms across the 1-second boundary), and clear on workout
    // change or manual skip jump away from an old beat.
    var activeBeat by remember(workout) { mutableStateOf<CountdownBurstMath.Beat?>(null) }
    var lastConsumedKey by remember(workout) { mutableStateOf<Pair<Int, String>?>(null) }
    var lastPosition by remember(workout) { mutableStateOf<Int?>(null) }
    val progress = remember(workout) { Animatable(1f) }

    val beatKey = beat?.let { it.id to it.heroText }
    LaunchedEffect(workout, beatKey, position) {
        val prev = lastPosition
        if (prev != null && position < prev) {
            lastConsumedKey = null
        }
        lastPosition = position
        val current = activeBeat
        if (current != null && abs(position - current.id) > 2) {
            activeBeat = null
        }
        if (beat != null && beatKey != lastConsumedKey) {
            lastConsumedKey = beatKey
            activeBeat = beat
        }
    }

    LaunchedEffect(workout, activeBeat?.id, activeBeat?.heroText) {
        val incoming = activeBeat
        if (incoming == null) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        val durationMs = if (incoming.isFinal) {
            CountdownBurstMath.FINAL_BEAT_MS
        } else {
            CountdownBurstMath.NUMBER_BEAT_MS
        }
        progress.animateTo(1f, animationSpec = tween(durationMillis = durationMs, easing = LinearEasing))
        if (activeBeat == incoming) {
            activeBeat = null
        }
    }

    val inCountdownWindow = cue != null &&
        cue.remainingSec in 1..GuidedWorkout.COUNTDOWN_SEC &&
        cue.next?.quietTransition != true
    val steadyCountdownSubLabel = if (inCountdownWindow) {
        cue?.next?.let { "NEXT: ${IntervalLabels.name(it, workout).uppercase()}" } ?: "WORKOUT ENDING"
    } else {
        null
    }
    val showNextUp = showComingUpPill &&
        activeBeat == null &&
        !inCountdownWindow &&
        uiState.ftpTestLive?.inScoredBlock != true &&
        cue != null &&
        cue.next?.quietTransition != true &&
        cue.remainingSec in (GuidedWorkout.COUNTDOWN_SEC + 1)..CountdownBurstMath.NEXT_UP_LEAD_SEC

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val active = activeBeat
        if (active != null || inCountdownWindow) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                // Fixed hero height prevents the sub-label from jumping up during the ~180 ms air gap
                // between 3 -> 2 -> 1 beats or shifting vertically when GO! replaces 1.
                Box(
                    modifier = Modifier.height(132.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (active != null) {
                        val tint = active.tintKind?.let(::intervalColor) ?: OrColors.Success
                        val fontSize = CountdownBurstMath.heroFontSize(active)
                        Text(
                            text = active.heroText,
                            color = tint,
                            fontSize = fontSize,
                            lineHeight = fontSize,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.graphicsLayer {
                                val p = progress.value
                                val s = CountdownBurstMath.scale(p, active.isFinal)
                                scaleX = s
                                scaleY = s
                                alpha = CountdownBurstMath.alpha(p, active.isFinal)
                            },
                        )
                    }
                }
                val subText = if (active?.isFinal == true) active.subLabel.uppercase() else steadyCountdownSubLabel.orEmpty()
                if (subText.isNotEmpty()) {
                    Text(
                        text = subText,
                        style = OrType.Subtitle.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.sp,
                        ),
                        color = OrColors.OnBackground.copy(alpha = 0.90f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier
                            .padding(top = OrSpacing.xs)
                            .graphicsLayer {
                                alpha = if (active?.isFinal == true) {
                                    CountdownBurstMath.alpha(progress.value, isFinal = true)
                                } else {
                                    1f
                                }
                            },
                    )
                }
            }
        } else {
            AnimatedVisibility(
                visible = showNextUp,
                enter = fadeIn(tween(240)),
                exit = fadeOut(tween(180)),
            ) {
                val next = cue?.next
                GuidedComingUpPill(workout = workout, next = next)
            }
        }
    }
}

/** Compact "Coming up" pill rendered in the centered effort-cue slot 10 s..4 s before a segment change. */
@Composable
internal fun GuidedComingUpPill(
    workout: GuidedWorkout,
    next: dev.digitalducktape.openride.core.ride.IntervalSegment?,
    modifier: Modifier = Modifier,
) {
    val tint = next?.kind?.let(::intervalColor) ?: OrColors.Success
    val text = if (next != null) {
        "Next: ${IntervalLabels.name(next, workout)} · ${IntervalLabels.length(next.durationSec)}"
    } else {
        "Workout finishing"
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(OrShapes.Small)
            .background(OrColors.SurfaceRaised)
            .padding(horizontal = OrSpacing.lg, vertical = OrSpacing.sm),
    ) {
        OrEyebrow(text = "Coming up", color = tint)
        Text(
            text = text,
            style = OrType.Subtitle,
            color = OrColors.OnBackground,
            maxLines = 1,
        )
    }
}
