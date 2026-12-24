package dev.digitalducktape.openride.ui.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Just Ride's music panel with no song, before and after OpenRide has access to the music. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingPanelTest {
    @get:Rule val compose = createComposeRule()

    private fun show(text: String, buttonLabel: String) = compose.setContent {
        OpenRideTheme {
            // NowPlayingPanel's 392 dp less its padding.
            Row(Modifier.width(360.dp).testTag("panel"), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                NowPlayingPanelIdle(
                    text = text,
                    button = { OrSecondaryButton(buttonLabel, onClick = {}, icon = OrIcons.MusicNote, modifier = it) },
                )
            }
        }
    }

    /** The label, at its full length, ends inside its button; past the edge it's cut off. */
    private fun assertWholeLabelShows(text: String) {
        val button = compose.onNode(hasText(text) and hasClickAction()).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val layouts = mutableListOf<TextLayoutResult>()
        val label = compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            .fetchSemanticsNode().boundsInRoot
        val labelEnd = label.left + layouts.single().multiParagraph.maxIntrinsicWidth
        assertTrue("\"$text\" ends at $labelEnd, its button at ${button.right}", labelEnd <= button.right)
    }

    @Test
    fun `every button shows its whole label at the same panel height`() {
        var label by mutableStateOf(MusicSetupLabels.SET_UP)
        compose.setContent {
            OpenRideTheme {
                Row(Modifier.width(360.dp).testTag("panel"), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    NowPlayingPanelIdle(
                        text = MusicSetupLabels.idle(MusicPrompt.OpenApp, hasAccess = false),
                        button = { OrSecondaryButton(label, onClick = {}, icon = OrIcons.MusicNote, modifier = it) },
                    )
                }
            }
        }
        for (text in listOf(MusicSetupLabels.SET_UP, MusicSetupLabels.CHOOSE, "Open Apple Music")) {
            label = text
            compose.waitForIdle()
            assertWholeLabelShows(text)
            // The same height as with a song, so the ride screen never shifts.
            compose.onNodeWithTag("panel").assertHeightIsEqualTo(128.dp)
        }
    }

    @Test
    fun `with music access and no song it says so`() {
        show(MusicSetupLabels.idle(MusicPrompt.OpenApp, hasAccess = true), "Open Apple Music")
        compose.onNodeWithText("Nothing playing").assertIsDisplayed()
    }
}
