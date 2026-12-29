package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import dev.digitalducktape.openride.core.ride.ClassStage
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton

/**
 * Takes the player's place once the class is over ([ClassStage.COMPLETE], then
 * [ClassStage.COOLDOWN]). Inline rather than a dialog: the metrics dock and the ride's controls
 * stay usable, and a stray tap or Back can't dismiss the choice.
 */
@Composable
internal fun ClassCompletePanel(
    stage: ClassStage,
    elapsedSec: Int,
    onKeepRiding: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val choosing = stage == ClassStage.COMPLETE
    Column(
        modifier = modifier.background(OrColors.Background).padding(OrSpacing.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (choosing) "Class complete" else "Cooldown",
            style = OrType.ScreenTitle,
            color = OrColors.OnBackground,
        )
        Spacer(Modifier.height(OrSpacing.sm))
        Text(
            text = if (choosing) {
                "${VideoHudLabels.elapsed(elapsedSec)} so far, and your ride is still recording. " +
                    "It saves by itself if you stop pedaling for a minute."
            } else {
                "The class is over and your ride goes on. Finish whenever you're ready."
            },
            style = OrType.Body,
            color = OrColors.OnSurfaceMuted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(OrSpacing.lg))
        Row(
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (choosing) OrPrimaryButton(text = "Keep riding", onClick = onKeepRiding)
            OrSecondaryButton(text = "Finish & save", onClick = onFinish)
        }
    }
}
