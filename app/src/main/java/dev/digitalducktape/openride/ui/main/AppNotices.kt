package dev.digitalducktape.openride.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrBanner
import dev.digitalducktape.openride.ui.designsystem.component.OrBannerTone
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton

/** The sensors-offline notice (issue #56): what's wrong and what to try, in one line. */
const val SensorOfflineText = "Bike sensors aren't responding. Switch the bike off for 30 s, then check the tablet cable."

/** Shown when another AfferFree provider holds the board and Android denied OpenRide permission to bind it. */
const val SensorProviderPermissionText =
    "OpenRide can't share sensors with AfferFree or Grupetto due to Android permissions. Reinstall OpenRide (without uninstalling) to fix."

/** Shown when Bike+ direct USB reading is waiting for the rider to grant Android USB access. */
const val SensorUsbPermissionText =
    "Bike+ USB access is needed to read live sensors."

/**
 * The app-wide notices, under the shared top bar on every tab, so each screen is laid out to
 * leave room for them rather than drawing its own: sensors offline / USB access (warning, first),
 * then an available update (info, dismissible). Draws nothing when there's nothing to say.
 */
@Composable
fun AppNotices(
    sensorsOffline: Boolean,
    updateVersionName: String?,
    onOpenUpdate: () -> Unit,
    onDismissUpdate: () -> Unit,
    modifier: Modifier = Modifier,
    sensorOfflineText: String = SensorOfflineText,
    usbPermissionNeeded: Boolean = false,
    onRequestUsbPermission: () -> Unit = {},
) {
    if (!usbPermissionNeeded && !sensorsOffline && updateVersionName == null) return
    Column(
        modifier = modifier.padding(start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter, bottom = OrSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        if (usbPermissionNeeded) {
            OrBanner(text = SensorUsbPermissionText, tone = OrBannerTone.Warning) {
                OrAccentButton(text = "Allow USB", onClick = onRequestUsbPermission)
            }
        } else if (sensorsOffline) {
            OrBanner(text = sensorOfflineText, tone = OrBannerTone.Warning)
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
