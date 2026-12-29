package dev.digitalducktape.openride.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.digitalducktape.openride.core.ride.GuidedAudioPrefs
import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrChip
import dev.digitalducktape.openride.ui.designsystem.component.OrFormDialog
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.ride.GuidedAudioCueSection
import dev.digitalducktape.openride.ui.ride.IntervalBlocks
import dev.digitalducktape.openride.ui.ride.IntervalLabels
import dev.digitalducktape.openride.ui.ride.intervalColor

/** The interval form's steps (plain-JUnit testable): finer for short efforts, never out of range. */
internal object IntervalForm {
    private const val MAX_EFFORT_SEC = 20 * 60
    private const val MAX_EASY_SEC = 30 * 60

    fun rounds(now: Int, up: Boolean): Int = (now + if (up) 1 else -1).coerceIn(1, 20)

    /** Warm-up and cooldown: whole minutes, 0 to leave the part out. */
    fun easy(now: Int, up: Boolean): Int = (now + if (up) 60 else -60).coerceIn(0, MAX_EASY_SEC)

    /** Hard and recovery: 10 s steps up to a minute, 30 s after. */
    fun effort(now: Int, up: Boolean): Int {
        val step = if (now < 60 || (now == 60 && !up)) 10 else 30
        return (now + if (up) step else -step).coerceIn(10, MAX_EFFORT_SEC)
    }
}

/**
 * Sets up an interval workout with big − / + buttons: a preset to start from, live block preview,
 * each part's length, and cue sound preferences (or a quick jump into the 20-minute FTP test).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IntervalDialog(
    initial: IntervalWorkout,
    onDismiss: () -> Unit,
    onUse: (IntervalWorkout) -> Unit,
    modifier: Modifier = Modifier,
    audioPrefs: GuidedAudioPrefs = GuidedAudioPrefs(),
    onSetMuted: (Boolean) -> Unit = {},
    onPreviewSound: (suspend () -> Unit)? = null,
    onStartFtpTest: (() -> Unit)? = null,
) {
    var workout by remember { mutableStateOf(initial) }
    OrFormDialog(
        title = "Interval workout",
        confirmText = "Use workout",
        onConfirm = { onUse(workout) },
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
                modifier = Modifier.fillMaxWidth().padding(bottom = OrSpacing.md),
            ) {
                IntervalWorkout.PRESETS.forEach { (name, preset) ->
                    OrChip(text = name, selected = workout == preset, onClick = { workout = preset })
                }
                if (onStartFtpTest != null) {
                    OrChip(text = "FTP test", selected = false, onClick = onStartFtpTest)
                }
            }
            val w = workout
            // The workout takes shape as it's set up, the way the ride will show it.
            IntervalBlocks(
                w,
                positionSec = null,
                Modifier.fillMaxWidth().padding(bottom = OrSpacing.md).height(84.dp),
                ground = OrColors.Surface,
            )
            Stepper("Warm-up", intervalColor(IntervalKind.WarmUp), IntervalLabels.length(w.warmUpSec)) { workout = w.copy(warmUpSec = IntervalForm.easy(w.warmUpSec, it)) }
            Stepper("Rounds", null, "${w.rounds}") { workout = w.copy(rounds = IntervalForm.rounds(w.rounds, it)) }
            Stepper("Hard", intervalColor(IntervalKind.Hard), IntervalLabels.length(w.hardSec)) { workout = w.copy(hardSec = IntervalForm.effort(w.hardSec, it)) }
            Stepper("Recovery", intervalColor(IntervalKind.Recovery), IntervalLabels.length(w.recoverySec)) { workout = w.copy(recoverySec = IntervalForm.effort(w.recoverySec, it)) }
            Stepper("Cooldown", intervalColor(IntervalKind.Cooldown), IntervalLabels.length(w.cooldownSec)) { workout = w.copy(cooldownSec = IntervalForm.easy(w.cooldownSec, it)) }
            GuidedAudioCueSection(
                leadingContent = {
                    Text(
                        text = "Total ${IntervalLabels.length(w.totalSec)}",
                        style = OrType.Subtitle,
                        color = OrColors.OnBackground,
                    )
                },
                audioPrefs = audioPrefs,
                onSetMuted = onSetMuted,
                onPreviewSound = onPreviewSound,
                modifier = Modifier.padding(top = OrSpacing.sm),
            )
        }
    }
}

/** [color] is the part's own in the blocks above, so each row says which of them it changes. */
@Composable
private fun Stepper(label: String, color: Color?, value: String, onStep: (up: Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(color ?: Color.Transparent, CircleShape))
        Text(label, style = OrType.Body, color = OrColors.OnBackground, modifier = Modifier.weight(1f).padding(start = OrSpacing.sm + OrSpacing.xs))
        OrSecondaryButton("−", onClick = { onStep(false) }, modifier = Modifier.semantics { contentDescription = "Less $label" })
        Text(
            value,
            style = OrType.Subtitle,
            color = OrColors.OnBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.width(96.dp),
        )
        OrSecondaryButton("+", onClick = { onStep(true) }, modifier = Modifier.semantics { contentDescription = "More $label" })
    }
}
