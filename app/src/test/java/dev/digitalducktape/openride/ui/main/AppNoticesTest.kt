package dev.digitalducktape.openride.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spop.poverlay.ble.BleTransportState
import com.spop.poverlay.dircon.DirConStatus
import dev.digitalducktape.openride.core.ble.BikeBridgeUiStatus
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrTopBar
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The sensor notices are one line, and the end of each says what to do, so none may be cut off. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class AppNoticesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `each sensor notice fits the bike's screen in full`() {
        var text by mutableStateOf(SensorOfflineText)
        compose.setContent {
            OpenRideTheme {
                AppNotices(
                    sensorsOffline = true,
                    updateVersionName = null,
                    onOpenUpdate = {},
                    onDismissUpdate = {},
                    modifier = Modifier.width(BikeWindow.Width),
                    sensorOfflineText = text,
                )
            }
        }
        for (notice in listOf(SensorOfflineText, SensorProviderPermissionText)) {
            text = notice
            compose.waitForIdle()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(notice).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse("cut off: $notice", layouts.single().hasVisualOverflow)
        }
    }

    @Test
    fun `usb permission banner fits on bike screen and triggers Allow USB action`() {
        var requests = 0
        compose.setContent {
            OpenRideTheme {
                AppNotices(
                    sensorsOffline = true,
                    updateVersionName = null,
                    onOpenUpdate = {},
                    onDismissUpdate = {},
                    modifier = Modifier.width(BikeWindow.Width),
                    usbPermissionNeeded = true,
                    onRequestUsbPermission = { requests++ },
                )
            }
        }
        compose.waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(SensorUsbPermissionText).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(layouts)
        }
        assertFalse("cut off: $SensorUsbPermissionText", layouts.single().hasVisualOverflow)
        compose.onNodeWithText("Allow USB").performClick()
        assertEquals(1, requests)
    }

    @Test
    fun `classes top bar with mini player, unified bike chip, HR, and rider chip fits 1280dp`() {
        var barRightPx = 0f
        var riderRightPx = 0f
        val bridge = BikeBridgeUiStatus(
            advertisedName = "Peloton Bike+",
            serialSuffix = "1909",
            bleState = BleTransportState.Advertising,
            bleClientCount = 1,
            dirConStatus = DirConStatus.Listening,
            dirConClientCount = 1,
        )
        compose.setContent {
            OpenRideTheme {
                OrTopBar(
                    title = "Classes",
                    modifier = Modifier
                        .width(BikeWindow.Width)
                        .onGloballyPositioned { barRightPx = it.boundsInRoot().right },
                    actions = { OrAccentButton(text = "Random ride", onClick = {}) },
                    trailing = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Max-width MiniPlayer footprint (440 dp).
                            Box(Modifier.width(440.dp).height(44.dp))
                            BikeStatusChip(sensorsOffline = false, bridgeStatus = bridge, onClick = {})
                            HeartRateStatus(paired = true, state = ConnectionState.Connected, bpm = 158)
                            OrSecondaryButton(
                                text = "Rider",
                                onClick = {},
                                modifier = Modifier.onGloballyPositioned { riderRightPx = it.boundsInRoot().right },
                            )
                        }
                    },
                )
            }
        }
        compose.waitForIdle()
        assertTrue("RiderChip ($riderRightPx) overflowed 1280dp Classes top bar ($barRightPx)", riderRightPx > 0f && riderRightPx <= barRightPx)
    }
}
