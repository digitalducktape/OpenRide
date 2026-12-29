package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import dev.digitalducktape.openride.core.ride.ClassStage
import dev.digitalducktape.openride.core.ride.NewRecord
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton

/**
 * Takes the player's place once the class is over ([ClassStage.COMPLETE], then
 * [ClassStage.COOLDOWN]). Inline rather than a dialog: the metrics dock and the ride's controls
 * stay usable, and a stray tap or Back can't dismiss the choice.
 *
 * @param record set when this class beat the rider's best, which is then what the panel is about.
 * @param celebrate whether to play the fireworks for it, or only show how they end.
 */
@Composable
internal fun ClassCompletePanel(
    stage: ClassStage,
    elapsedSec: Int,
    onKeepRiding: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    record: NewRecord? = null,
    lengthLabel: String = "",
    celebrate: Boolean = false,
) {
    val choosing = stage == ClassStage.COMPLETE
    Box(modifier.background(OrColors.Background)) {
        val show = if (choosing && record != null) rememberCelebration(celebrate, record) else null
        if (show != null && record != null) Fireworks(record, show, centerY = 0.3f, modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier.fillMaxSize().padding(OrSpacing.xl),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val stillRecording = "your ride is still recording. It saves by itself if you stop pedaling for a minute."
            when {
                !choosing -> Message("Cooldown", "The class is over and your ride goes on. Finish whenever you're ready.")
                show != null && record != null -> RecordMessage(record, lengthLabel, show)
                else -> Message("Class complete", "${VideoHudLabels.elapsed(elapsedSec)} so far, and $stillRecording")
            }
            Spacer(Modifier.height(OrSpacing.lg))
            Row(
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (choosing) OrSecondaryButton(text = "Keep riding", onClick = onKeepRiding, modifier = Modifier.height(OrSize.PrimaryAction))
                OrPrimaryButton(text = "Finish & save", onClick = onFinish)
            }
            if (choosing && record != null) {
                Spacer(Modifier.height(OrSpacing.lg))
                Text("Class complete, and $stillRecording", style = OrType.Caption, color = OrColors.OnSurfaceMuted, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * Inline completion prompt for timed Just Rides, output goals, and guided workouts — matches
 * [ClassCompletePanel]'s calm layout so the metrics dock and timer stay visible while the rider
 * chooses to keep spinning or finish & save (and auto-saves if they stop pedaling for a minute).
 *
 * [celebration] is hoisted in the caller so PR fireworks run strictly once even if the rider taps
 * Keep riding and returns to the live dashboard.
 */
@Composable
internal fun GoalCompletePanel(
    title: String,
    autoPaused: Boolean,
    autoSaveRemainingSec: Int?,
    onKeepRiding: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    record: NewRecord? = null,
    lengthLabel: String = "",
    celebration: Celebration? = null,
) {
    val statusSentence = if (autoPaused) {
        if (autoSaveRemainingSec != null) {
            "Paused — saves in ${VideoHudLabels.elapsed(autoSaveRemainingSec)} unless you pedal."
        } else {
            "Paused — saves by itself in a minute unless you pedal."
        }
    } else {
        "Your ride is still recording. It saves by itself if you stop pedaling for a minute."
    }

    Box(modifier.background(OrColors.Background)) {
        if (celebration != null && record != null) {
            Fireworks(record, celebration, centerY = 0.3f, modifier = Modifier.fillMaxSize())
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(OrSpacing.xl),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (celebration != null && record != null) {
                RecordMessage(record, lengthLabel, celebration, justRide = true)
            } else {
                Message(title, statusSentence)
            }
            Spacer(Modifier.height(OrSpacing.lg))
            Row(
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OrSecondaryButton(text = "Keep riding", onClick = onKeepRiding, modifier = Modifier.height(OrSize.PrimaryAction))
                OrPrimaryButton(text = "Finish & save", onClick = onFinish)
            }
            if (record != null) {
                Spacer(Modifier.height(OrSpacing.lg))
                Text(statusSentence, style = OrType.Caption, color = OrColors.OnSurfaceMuted, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Message(title: String, text: String) {
    Text(title, style = OrType.ScreenTitle, color = OrColors.OnBackground)
    Spacer(Modifier.height(OrSpacing.sm))
    Text(text, style = OrType.Body, color = OrColors.OnSurfaceMuted, textAlign = TextAlign.Center)
}

/** The words are there from the start, and only the crown moves. It flies in behind them. */
@Composable
private fun RecordMessage(record: NewRecord, lengthLabel: String, show: Celebration, justRide: Boolean = false) {
    HappyCrown(show, modifier = Modifier.zIndex(-1f))
    Spacer(Modifier.height(OrSpacing.md))
    Text(record.headline, style = OrType.MetricTimerCompact, color = OrColors.OnBackground)
    Spacer(Modifier.height(OrSpacing.sm))
    Text("%.0f kJ · %s".format(record.kj, record.detail(lengthLabel, justRide = justRide)), style = OrType.Title, color = OrColors.OnBackground)
}
