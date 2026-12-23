package dev.digitalducktape.openride.ui.profile

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.overlay.InMemoryRideOverlaySettings
import dev.digitalducktape.openride.overlay.RideOverlayPrefs
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The one-time question about showing the card over other apps (#124). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class OverlayAskTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var permitted by mutableStateOf(false)
    private var opened = 0

    private fun show(prefs: RideOverlayPrefs = RideOverlayPrefs()) = InMemoryRideOverlaySettings(prefs).also {
        compose.setContent { OpenRideTheme { OverlayAsk(it, permitted, onOpenSettings = { opened++ }) } }
    }

    private fun assertAsking(asking: Boolean) {
        compose.waitForIdle()
        assertEquals(if (asking) 1 else 0, compose.onAllNodes(isDialog()).fetchSemanticsNodes().size)
    }

    @Test
    fun `turning it on opens Android's settings and never asks again`() {
        val settings = show()
        assertAsking(true)
        compose.onNodeWithText(OverlayInfoLabels.ASK_YES).performClick()
        assertAsking(false)
        assertEquals(1, opened)
        assertEquals(RideOverlayPrefs(asked = true), settings.prefs.value)
    }

    @Test
    fun `not now leaves the card's setting alone and never asks again`() {
        val settings = show()
        compose.onNodeWithText(OverlayInfoLabels.ASK_NO).performClick()
        assertAsking(false)
        assertEquals(0, opened)
        assertEquals(RideOverlayPrefs(asked = true), settings.prefs.value)
    }

    @Test
    fun `a rider who already allowed it is not asked`() {
        permitted = true
        show()
        assertAsking(false)
    }

    @Test
    fun `a rider who turned the card off is not asked`() {
        show(RideOverlayPrefs(enabled = false))
        assertAsking(false)
    }

    @Test
    fun `the question and its buttons fit on the bike's screen`() {
        show()
        for (text in listOf(OverlayInfoLabels.ASK_TITLE, OverlayInfoLabels.ASK_BODY, OverlayInfoLabels.ASK_YES, OverlayInfoLabels.ASK_NO)) {
            val node = compose.onNodeWithText(text).assertIsDisplayed()
            assertTrue("$text ${node.getBoundsInRoot()}", node.getBoundsInRoot().bottom < BikeWindow.Height - 16.dp)
        }
    }
}
