package dev.digitalducktape.openride.ui.classes

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class ClassPageTest {
    @get:Rule val compose = createComposeRule()

    private val tapped = mutableListOf<String>()

    private fun show(takes: ClassTakes?) = compose.setContent {
        OpenRideTheme { ClassPage(previewVideos.first(), takes, onStart = { tapped += "start" }, onBack = { tapped += "back" }) }
    }

    @Test
    fun showsTheClassAndTheRidersOwnResults() {
        val best = ClassTake("Dec 9", "268 kJ", isBest = true)
        show(ClassTakes(listOf(ClassTake("Dec 20", "254 kJ"), best), best))

        compose.onNodeWithText("45 min climb, steady tempo").assertIsDisplayed()
        compose.onNodeWithText("Hill Club · 45:00").assertIsDisplayed()
        compose.onNodeWithText("254 kJ").assertIsDisplayed()
        compose.onNodeWithText("268 kJ, your best").assertIsDisplayed()
        compose.onNodeWithText("Start class").performClick()
        compose.onNodeWithText("Back").performClick()
        assertEquals(listOf("start", "back"), tapped)
    }

    @Test
    fun aNewClassSaysSoOnlyOnceTheHistoryHasLoaded() {
        show(null)
        compose.onNodeWithText("You haven't taken this class yet").assertDoesNotExist()
        compose.onNodeWithText("Start class").assertIsDisplayed()
    }

    @Test
    fun aClassNeverRiddenSaysSo() {
        show(ClassTakes(emptyList(), null))
        compose.onNodeWithText("You haven't taken this class yet").assertIsDisplayed()
    }
}
