package dev.digitalducktape.openride.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class IntervalSetupTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** Sets up 5 rounds from the 4x4 and uses it; also writes PNGs with -Popenride.snapshots=<dir>. */
    @Test
    fun `the Intervals button sets up a workout`() {
        var used: IntervalWorkout? = null
        compose.setContent {
            OpenRideTheme {
                HomeScreen(
                    uiState = HomeUiState(goal = RideGoal.Intervals(IntervalWorkout.FourByFour)),
                    onStartRide = {}, onSetGoal = {}, onRideAgain = {}, onOpenClass = {}, onBrowseClasses = {}, onOpenGames = {},
                    modifier = Modifier.width(1280.dp).height(528.dp),
                    onUseIntervals = { used = it },
                )
            }
        }
        compose.onNodeWithText("4 × 4 min").assertIsDisplayed()
        val dir = System.getProperty("openride.snapshots")
        if (dir != null) {
            save(dir, "home", compose.activity.window.decorView)
        }
        compose.onNodeWithText("4 × 4 min").performClick()
        compose.waitForIdle()
        if (dir != null) save(dir, "home-dialog", ShadowDialog.getLatestDialog().window!!.decorView)
        compose.onNode(hasContentDescription("More Rounds")).performClick()
        compose.onNodeWithText("Total 52 min").assertExists()
        compose.onNodeWithText("Use workout").performClick()
        assertEquals(IntervalWorkout.FourByFour.copy(rounds = 5), used)
    }

    private fun save(dir: String, name: String, view: View) {
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        File(dir, "$name.png").apply { parentFile?.mkdirs() }.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
