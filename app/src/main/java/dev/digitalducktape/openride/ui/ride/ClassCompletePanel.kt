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
import androidx.compose.ui.unit.dp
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
        val show = rememberCelebration(celebrate, record)
        if (choosing && record != null) {
            Fireworks(record, show, centerY = 0.365f, modifier = Modifier.fillMaxSize())
            record.banner(lengthLabel)?.let { BannerPlane(it, show) }
        }
        Column(
            // A record sits lower, to leave the sky to the plane.
            modifier = Modifier.fillMaxSize().padding(OrSpacing.xl).padding(top = if (choosing && record != null) 80.dp else 0.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val stillRecording = "your ride is still recording. It saves by itself if you stop pedaling for a minute."
            when {
                !choosing -> Message("Cooldown", "The class is over and your ride goes on. Finish whenever you're ready.")
                record != null -> RecordMessage(record, lengthLabel, show)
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

@Composable
private fun Message(title: String, text: String) {
    Text(title, style = OrType.ScreenTitle, color = OrColors.OnBackground)
    Spacer(Modifier.height(OrSpacing.sm))
    Text(text, style = OrType.Body, color = OrColors.OnSurfaceMuted, textAlign = TextAlign.Center)
}

/** The words are there from the start, and only the crown moves. It flies in behind them. */
@Composable
private fun RecordMessage(record: NewRecord, lengthLabel: String, show: Celebration) {
    HappyCrown(show, modifier = Modifier.zIndex(-1f))
    Spacer(Modifier.height(OrSpacing.md))
    Text(record.headline, style = OrType.MetricTimerCompact, color = OrColors.OnBackground)
    Spacer(Modifier.height(OrSpacing.sm))
    Text("%.0f kJ · %s".format(record.kj, record.detail(lengthLabel)), style = OrType.Title, color = OrColors.OnBackground)
}
