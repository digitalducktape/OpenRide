package dev.digitalducktape.openride.ui.ride

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.IntervalCue
import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.IntervalSegment
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrHeartRateZoneColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton

/** The interval workout's text, kept out of the composables so it's plain-JUnit testable. */
object IntervalLabels {
    /** "3:07", "0:42": what's left of a segment. */
    fun countdown(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)

    /** "4 min", "30 s", "1:30": a segment's length. */
    fun length(sec: Int): String = when {
        sec < 60 -> "$sec s"
        sec % 60 == 0 -> "${sec / 60} min"
        else -> countdown(sec)
    }

    /** "Hard 2 of 4", "Warm-up". */
    fun name(segment: IntervalSegment, workout: IntervalWorkout): String =
        segment.round?.let { "${segment.kind.label} $it of ${workout.rounds}" } ?: segment.kind.label

    /** "Effort 8–9 / 10, then 3 min recovery": what this part asks for and what follows it. */
    fun ask(cue: IntervalCue): String {
        val kind = cue.segment.kind
        val effort = if (kind.effort.first().isDigit()) "Effort ${kind.effort}" else kind.effort
        return effort + (cue.next?.let { ", then ${length(it.durationSec)} ${it.kind.label.lowercase()}" } ?: ", last part")
    }

    /** "4 × 4 min", for Home's goal button. */
    fun short(workout: IntervalWorkout): String = "${workout.rounds} × ${length(workout.hardSec)}"

    /** "Hard 2 of 4 · 3:07 left", or null without a workout or once it's complete. */
    fun left(ride: InRideUiState): String? {
        val workout = ride.intervalWorkout ?: return null
        return ride.intervalCue?.let { "${name(it.segment, workout)} · ${countdown(it.remainingSec)} left" }
    }

    fun cadence(kind: IntervalKind): String = "${kind.cadence.first}–${kind.cadence.last}"

    /** The one-line version for the class player's narrow side strip: "HARD 3:07". */
    fun strip(ride: InRideUiState): String? {
        ride.intervalWorkout ?: return null
        val cue = ride.intervalCue ?: return "WORKOUT DONE"
        return "${cue.segment.kind.label.uppercase()} ${countdown(cue.remainingSec)}"
    }
}

/** Colours for large numerals and bars, from the design system's verified ramp. */
fun intervalColor(kind: IntervalKind): Color = when (kind) {
    IntervalKind.WarmUp, IntervalKind.Cooldown -> OrHeartRateZoneColors[1]
    IntervalKind.Hard -> OrHeartRateZoneColors[4]
    IntervalKind.Recovery -> OrHeartRateZoneColors[2]
}

/** An interval workout in the timer's place: what's left of this part, what it asks for, and what's next. */
@Composable
internal fun IntervalHeader(uiState: InRideUiState, cue: IntervalCue) {
    val workout = uiState.intervalWorkout ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
        Text(IntervalLabels.countdown(cue.remainingSec), style = OrType.MetricPrimary, color = intervalColor(cue.segment.kind), maxLines = 1)
        Column {
            Text(IntervalLabels.name(cue.segment, workout), style = OrType.ScreenTitle, color = OrColors.OnBackground, maxLines = 1)
            Text(IntervalLabels.ask(cue), style = OrType.Body, color = OrColors.OnSurfaceMuted, maxLines = 1)
            Row(Modifier.padding(top = OrSpacing.xs), Arrangement.spacedBy(OrSpacing.md)) {
                OrEyebrow("Elapsed ${TimeFormat.elapsed(uiState.elapsedSec)}", modifier = Modifier.alignByBaseline())
                if (uiState.sessionState == RideSessionState.Active) OrEyebrow("● Recording", color = OrColors.Success, modifier = Modifier.alignByBaseline())
            }
        }
    }
}

/**
 * Steps through the workout's parts, beside the countdown it changes and well away from End. The labels say
 * "interval" because a plain Back and Skip read as the music's (bike test, 2026-12-29).
 */
@Composable
internal fun IntervalSkipButtons(onSkip: (forward: Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(OrSpacing.md)) {
        OrSecondaryButton("Previous interval", onClick = { onSkip(false) })
        OrSecondaryButton("Next interval", onClick = { onSkip(true) })
    }
}

/**
 * The cadence to aim for, under the rider's own, in the shape of the power zone beside it: the range in a
 * pill, then where the rider is against it. A tick as well as green while they are in range.
 */
@Composable
internal fun CadenceTarget(kind: IntervalKind, cadenceRpm: Int) {
    val inRange = cadenceRpm in kind.cadence
    Text(
        (if (inRange) "✓ " else "Aim for ") + IntervalLabels.cadence(kind),
        style = OrType.Subtitle,
        color = if (inRange) OrColors.Success else OrColors.OnBackground,
        maxLines = 1,
        modifier = Modifier.background(OrColors.Surface, OrShapes.Pill).padding(horizontal = OrSpacing.md, vertical = OrSpacing.sm),
    )
    val at by animateFloatAsState(CadenceScale.at(cadenceRpm), label = "cadence")
    Canvas(Modifier.padding(top = OrSpacing.sm).width(176.dp).height(12.dp)) {
        val bar = 6.dp.toPx()
        val top = (size.height - bar) / 2
        val round = CornerRadius(bar / 2)
        drawRoundRect(OrColors.Outline, Offset(0f, top), Size(size.width, bar), round)
        val from = CadenceScale.at(kind.cadence.first) * size.width
        val to = CadenceScale.at(kind.cadence.last) * size.width
        drawRoundRect(OrColors.Success, Offset(from, top), Size(to - from, bar), round)
        val marker = 3.dp.toPx()
        drawRoundRect(Color.White, Offset(at * (size.width - marker), 0f), Size(marker, size.height), CornerRadius(marker / 2))
    }
}

/** Where a cadence sits along the target's bar, 0 to 1. */
internal object CadenceScale {
    private const val LOW = 60
    private const val HIGH = 120
    fun at(rpm: Int): Float = ((rpm - LOW).toFloat() / (HIGH - LOW)).coerceIn(0f, 1f)
}
