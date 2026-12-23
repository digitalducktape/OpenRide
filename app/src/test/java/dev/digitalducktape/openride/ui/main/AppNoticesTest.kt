package dev.digitalducktape.openride.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertFalse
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
}
