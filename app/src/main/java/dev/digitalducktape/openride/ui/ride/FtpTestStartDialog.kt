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
                text = "Your FTP comes from the 20-minute test only. We take your average power for those 20 minutes and use 95% of it. The warm-up and cooldown don't count.",
                style = OrType.Body,
                color = OrColors.OnBackground,
            )
            Text(
                text = "Your FTP sets your power zones.",
                style = OrType.Body,
                color = OrColors.OnSurfaceMuted,
            )
            OrEyebrow("Before you clip in", modifier = Modifier.padding(top = OrSpacing.xs))
            ChecklistLine("Rested, fueled, fan on, and water within reach.")
            ChecklistLine("About 39 minutes in total: 14 min warm-up (you can skip it), 20 min test, 5 min cooldown.")
            ChecklistLine(
                if (targetWatts != null) {
                    "Aim for about $targetWatts W across the 20 minutes, based on your current FTP of $currentFtp W. Go a bit easier for the first few minutes, then build."
                } else {
                    "Ride steady and hard (8/10) across the 20 minutes to set your baseline. Go a bit easier for the first few minutes, then build."
                },
            )
            ChecklistLine("Auto-pause is off during the test.")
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
