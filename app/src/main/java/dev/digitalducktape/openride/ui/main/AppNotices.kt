package dev.digitalducktape.openride.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.digitalducktape.openride.core.sensor.DirConOfflineReason
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrBanner
import dev.digitalducktape.openride.ui.designsystem.component.OrBannerTone
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton

/** Generic fallback when sensors are offline without a more specific DirCon reason (e.g. mock faults). */
const val SensorOfflineText =
    "Bike sensors aren't responding. Open Grupetto and check the bike connection."

/** Shown when neither Grupetto release nor beta is installed on the tablet. */
const val GrupettoNotInstalledText =
    "Bike data needs Grupetto. Install Grupetto and turn on Direct Connect."

/** Shown when Grupetto is installed, but `127.0.0.1:8081` is unreachable (stopped or DirCon off). */
const val GrupettoUnreachableText =
    "Can't reach Grupetto. Open Grupetto and make sure Direct Connect is on."

/** Shown when DirCon is connected to Grupetto, but no fresh bike readings are arriving. */
const val GrupettoNoBikeDataText =
    "Grupetto isn't receiving bike data. Check the bike sensor connection in Grupetto."

fun sensorOfflineMessage(reason: DirConOfflineReason): String = when (reason) {
    DirConOfflineReason.GRUPETTO_NOT_INSTALLED -> GrupettoNotInstalledText
    DirConOfflineReason.GRUPETTO_UNREACHABLE -> GrupettoUnreachableText
    DirConOfflineReason.BIKE_NO_DATA -> GrupettoNoBikeDataText
    DirConOfflineReason.NONE -> SensorOfflineText
}

/**
 * The app-wide notices, under the shared top bar on every tab, so each screen is laid out to
 * leave room for them rather than drawing its own: sensors offline (warning, first), then an
 * available update (info, dismissible). Draws nothing when there's nothing to say.
 */
@Composable
fun AppNotices(
    sensorsOffline: Boolean,
    updateVersionName: String?,
    onOpenUpdate: () -> Unit,
    onDismissUpdate: () -> Unit,
    modifier: Modifier = Modifier,
    sensorOfflineText: String = SensorOfflineText,
    onOpenGrupetto: (() -> Unit)? = null,
) {
    if (!sensorsOffline && updateVersionName == null) return
    Column(
        modifier = modifier.padding(start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter, bottom = OrSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        if (sensorsOffline) {
            OrBanner(text = sensorOfflineText, tone = OrBannerTone.Warning) {
                if (onOpenGrupetto != null) {
                    OrSecondaryButton(text = "Open Grupetto", onClick = onOpenGrupetto)
                }
            }
        }
        if (updateVersionName != null) {
            // PRD #22/T22: nothing installs without an explicit tap on the App updates screen.
            OrBanner(text = "OpenRide $updateVersionName is available") {
                OrSecondaryButton(text = "Dismiss", onClick = onDismissUpdate)
                OrAccentButton(text = "Update", onClick = onOpenUpdate)
            }
        }
    }
}
