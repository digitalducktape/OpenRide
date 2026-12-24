package dev.digitalducktape.openride.ui.ride

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.RaceStandings
import dev.digitalducktape.openride.core.ride.Racer
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class ClassRaceStripTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val behind = RaceStandings(
        listOf(Racer.LENGTH_BEST, Racer.YOU, Racer.THIS_CLASS),
        mapOf(Racer.LENGTH_BEST to 163.0, Racer.THIS_CLASS to 156.0, Racer.YOU to 160.0),
        finalKj = mapOf(Racer.LENGTH_BEST to 327.4, Racer.THIS_CLASS to 312.0),
        gaining = true,
    )
    private var race by mutableStateOf(behind)
    private var hidden by mutableStateOf(false)
    private var finished by mutableStateOf(false)

    private fun show() = compose.setContent {
        OpenRideTheme { ClassRaceStrip(race, "30 min", finished, hidden, { hidden = it }, Modifier.height(390.dp)) }
    }

    private fun top(name: String) = compose.onNodeWithText(name).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `passing the best of this length takes its place and its crown`() {
        show()
        compose.onNodeWithContentDescription("30 MIN PR leads").assertIsDisplayed()
        compose.onNodeWithText("3 to catch").assertIsDisplayed()
        compose.onNodeWithText("/327").assertIsDisplayed()
        compose.onNodeWithText("/312").assertIsDisplayed()
        assertTrue(top("30 MIN PR") < top("YOU") && top("YOU") < top("CLASS PR"))

        race = RaceStandings(
            listOf(Racer.YOU, Racer.LENGTH_BEST, Racer.THIS_CLASS),
            behind.kj + (Racer.YOU to 163.4),
            behind.finalKj,
            gaining = true,
            passes = 1,
        )

        compose.onNodeWithContentDescription("You lead").assertIsDisplayed()
        compose.onNodeWithText("Just ahead").assertIsDisplayed()
        assertTrue(top("YOU") < top("30 MIN PR") && top("30 MIN PR") < top("CLASS PR"))
    }

    @Test
    fun `finishing with more than a past ride did is a new PR, and with less is still you`() {
        show()
        race = race.copy(kj = race.finalKj + (Racer.YOU to 312.0))
        finished = true
        compose.onNodeWithText("YOU").assertIsDisplayed()

        race = race.copy(kj = race.finalKj + (Racer.YOU to 312.1))
        compose.onNodeWithText("NEW PR!").assertIsDisplayed()
        finished = false
        compose.onNodeWithText("YOU").assertIsDisplayed()
    }

    @Test
    fun `the race can be put away and brought back`() {
        show()
        compose.onNodeWithText("Hide race").performClick()
        compose.onNodeWithText("YOU").assertDoesNotExist()
        compose.onNodeWithText("Show race").performClick()
        compose.onNodeWithText("YOU").assertIsDisplayed()
    }
}
