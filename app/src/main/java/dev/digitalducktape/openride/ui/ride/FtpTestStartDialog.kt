package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.digitalducktape.openride.core.ride.FtpTestWorkout
import dev.digitalducktape.openride.core.ride.GuidedAudioPrefs
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrFormDialog

/**
 * Pre-test briefing shown before launching a 20-minute FTP test: explains what FTP is, gives a
 * quick readiness checklist, and lets the rider toggle countdown beep cues or mute.
 */
@Composable
fun FtpTestStartDialog(
    currentFtp: Int?,
    audioPrefs: GuidedAudioPrefs,
    onSetMuted: (Boolean) -> Unit,
    onPreviewSound: (suspend () -> Unit)? = null,
    onDismiss: () -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val targetWatts = FtpTestWorkout(currentFtp).targetScoredAvgWatts

    OrFormDialog(
        title = "20-minute FTP test",
        confirmText = "Start FTP test",
        onConfirm = onStart,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        ) {
            Text(
                text = "Your FTP is 95% of your average power over a steady, all-out 20-minute effort. It sets your 7 power zones and tracks your fitness over time.",
                style = OrType.Body,
                color = OrColors.OnSurfaceMuted,
            )
            OrEyebrow("Before you clip in", modifier = Modifier.padding(top = OrSpacing.xs))
            ChecklistLine("Rested, fueled, fan on, and water within reach.")
            ChecklistLine("~39 min total: 14 min warm-up + openers (skippable), 20 min test, 5 min cooldown.")
            ChecklistLine(
                if (targetWatts != null) {
                    "Aim near $targetWatts W for the 20-min block (based on your $currentFtp W FTP). Auto-pause is off during the test."
                } else {
                    "Ride steady and hard (8/10) for the 20-min block to set your baseline. Auto-pause is off during the test."
                },
            )
            GuidedAudioCueSection(
                leadingContent = { OrEyebrow("Audio cues") },
                audioPrefs = audioPrefs,
                onSetMuted = onSetMuted,
                onPreviewSound = onPreviewSound,
                modifier = Modifier.padding(top = OrSpacing.sm),
            )
        }
    }
}

@Composable
private fun ChecklistLine(text: String) {
    Text(
        text = "• $text",
        style = OrType.Body,
        color = OrColors.OnBackground,
    )
}
