package dev.digitalducktape.openride.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.digitalducktape.openride.R
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton

/** The overlay explainer's words, kept out of the composable. */
object OverlayInfoLabels {
    const val TITLE = "OpenRide overlay on other apps"
    const val BODY = "OpenRide keeps recording your ride details while you use other apps for video or " +
        "productivity. Use the mini overlay for your key numbers, or open the larger overlay for more stats."
}

/**
 * What "Display OpenRide in other apps" does (#100), shown from its ⓘ: a real bike screenshot of
 * a ride's overlay over a full-screen video and a line of explanation. The video's CC BY credit is in
 * THIRD_PARTY_NOTICES.md and goes in the release notes of the version that ships this.
 */
@Composable
fun OverlayInfoDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .width(720.dp)
                .clip(OrShapes.Medium)
                .background(OrColors.Surface)
                .padding(OrSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
        ) {
            Text(text = OverlayInfoLabels.TITLE, style = OrType.Title, color = OrColors.OnBackground)
            Image(
                painter = painterResource(R.drawable.overlay_demo),
                contentDescription = "A ride's metrics floating over a full-screen video of a dirt road",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1920f / 1008f)
                    .clip(OrShapes.Small),
            )
            Text(text = OverlayInfoLabels.BODY, style = OrType.Body, color = OrColors.OnSurfaceMuted)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OrAccentButton(text = "Got it", onClick = onDismiss)
            }
        }
    }
}
