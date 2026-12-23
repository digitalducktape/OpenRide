package dev.digitalducktape.openride.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.digitalducktape.openride.R
import dev.digitalducktape.openride.overlay.RideOverlaySettings
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton

/** The overlay explainer's words, kept out of the composable. */
object OverlayInfoLabels {
    const val TITLE = "OpenRide overlay on other apps"
    const val BODY = "OpenRide keeps recording your ride details while you use other apps for video or " +
        "productivity. Use the mini overlay for your key numbers, or open the larger overlay for more stats."

    const val ASK_TITLE = "See your ride over other apps?"
    const val ASK_BODY = "OpenRide can show your numbers on top of other apps while you ride. Android will ask you to " +
        "allow it: if you see a list, choose OpenRide. Turn the switch on, then go back. " +
        "You can change this later in OpenRide's Settings."
    const val ASK_YES = "Turn on"
    const val ASK_NO = "Not now"
}

/**
 * What "Display OpenRide in other apps" does (#100), shown from its ⓘ: a real bike screenshot of
 * a ride's overlay over a full-screen video and a line of explanation. The video's CC BY credit is in
 * THIRD_PARTY_NOTICES.md and goes in the release notes of the version that ships this.
 */
@Composable
fun OverlayInfoDialog(onDismiss: () -> Unit) {
    OverlayDialog(title = OverlayInfoLabels.TITLE, body = OverlayInfoLabels.BODY, onDismiss = onDismiss) {
        OrAccentButton(text = "Got it", onClick = onDismiss)
    }
}

/**
 * Asks once for Android's "display over other apps" permission (jimbasilio's idea, #124), so riders
 * find the card without going through Settings. Any answer counts, tapping outside included; the
 * switch in Settings stays for later.
 */
@Composable
fun OverlayAsk(settings: RideOverlaySettings, permitted: Boolean, onOpenSettings: () -> Unit) {
    val prefs by settings.prefs.collectAsState()
    if (!prefs.shouldAsk(permitted)) return
    val answered = { settings.update { it.copy(asked = true) } }
    OverlayDialog(title = OverlayInfoLabels.ASK_TITLE, body = OverlayInfoLabels.ASK_BODY, onDismiss = answered) {
        OrSecondaryButton(text = OverlayInfoLabels.ASK_NO, onClick = answered)
        OrAccentButton(text = OverlayInfoLabels.ASK_YES, onClick = {
            answered()
            onOpenSettings()
        })
    }
}

@Composable
private fun OverlayDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .width(720.dp)
                .clip(OrShapes.Medium)
                .background(OrColors.Surface)
                .padding(OrSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
        ) {
            Text(text = title, style = OrType.Title, color = OrColors.OnBackground)
            Image(
                painter = painterResource(R.drawable.overlay_demo),
                contentDescription = "A ride's metrics floating over a full-screen video of a dirt road",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1920f / 1008f)
                    .clip(OrShapes.Small),
            )
            Text(text = body, style = OrType.Body, color = OrColors.OnSurfaceMuted)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.md, Alignment.End),
                content = buttons,
            )
        }
    }
}
