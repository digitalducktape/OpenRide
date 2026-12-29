package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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

    fun next(segment: IntervalSegment?): String =
        segment?.let { "Next: ${it.kind.label} · ${length(it.durationSec)}" } ?: "Last part"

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
    val kind = cue.segment.kind
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg)) {
        Text(IntervalLabels.countdown(cue.remainingSec), style = OrType.MetricTimer, color = intervalColor(kind), maxLines = 1)
        Column {
            Text(IntervalLabels.name(cue.segment, workout), style = OrType.ScreenTitle, color = OrColors.OnBackground, maxLines = 1)
            Text("Effort ${kind.effort}  ·  ${IntervalLabels.next(cue.next)}", style = OrType.Body, color = OrColors.OnSurfaceMuted, maxLines = 1)
        }
    }
    OrEyebrow("Elapsed ${TimeFormat.elapsed(uiState.elapsedSec)}")
    if (uiState.sessionState == RideSessionState.Active) OrEyebrow("● Recording", color = OrColors.Success)
}

/** The cadence to aim for, under the rider's own; a tick as well as green while they are in range. */
@Composable
internal fun CadenceTarget(kind: IntervalKind, cadenceRpm: Int) {
    val inRange = cadenceRpm in kind.cadence
    Text(
        (if (inRange) "✓ " else "Aim for ") + IntervalLabels.cadence(kind),
        style = OrType.Title,
        color = if (inRange) OrColors.Success else OrColors.OnBackground,
        maxLines = 1,
    )
}

/** The workout along the bottom, with Back and Skip at its ends, well away from End. Gone once it's complete. */
@Composable
internal fun IntervalRow(uiState: InRideUiState, onSkip: (forward: Boolean) -> Unit, modifier: Modifier = Modifier) {
    if (uiState.intervalCue == null) return
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OrSecondaryButton("Back", onClick = { onSkip(false) })
        IntervalBars(uiState, Modifier.weight(1f))
        OrSecondaryButton("Skip", onClick = { onSkip(true) })
    }
}

/** The whole workout as bars: width is time, height is effort, filled up to where the rider is. */
@Composable
internal fun IntervalBars(uiState: InRideUiState, modifier: Modifier = Modifier) {
    val workout = uiState.intervalWorkout ?: return
    val position = uiState.intervalPositionSec
    val current = uiState.intervalCue?.index
    Row(modifier.height(48.dp), Arrangement.spacedBy(2.dp), Alignment.Bottom) {
        workout.segments.forEachIndexed { i, segment ->
            val height = when (segment.kind) {
                IntervalKind.Hard -> 1f
                IntervalKind.Recovery -> 0.35f
                IntervalKind.WarmUp, IntervalKind.Cooldown -> 0.5f
            }
            val done = ((position - segment.startSec).toFloat() / segment.durationSec).coerceIn(0f, 1f)
            Box(
                Modifier
                    .weight(segment.durationSec.toFloat())
                    .fillMaxHeight(height)
                    .alpha(if (i == current) 1f else 0.5f)
                    .clip(OrShapes.Small)
                    .background(intervalColor(segment.kind)),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(done).background(Color.White.copy(alpha = 0.55f)))
            }
        }
    }
}
