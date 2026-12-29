package dev.digitalducktape.openride.ui.ride

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.telemetry.BackUse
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
class LeaveRideDialogTest {
    @get:Rule val compose = createComposeRule()

    /** Writes the dialog to the `openride.snapshots` folder, when one is given. */
    private fun snapshot(name: String) {
        val dir = System.getProperty("openride.snapshots") ?: return
        val file = File(dir, "$name.png").apply { parentFile?.mkdirs() }
        compose.waitForIdle()
        val view = ShadowDialog.getLatestDialog().window!!.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(image))
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `each leave option invokes its own action`() {
        var action = ""
        compose.setContent {
            OpenRideTheme {
                LeaveRideDialog(
                    isPaused = false,
                    onDismiss = { action = "stay" },
                    onPause = { action = "pause" },
                    onEnd = { action = "end" },
                )
            }
        }
        snapshot("leave-ride")
        compose.onNodeWithText("Stay in ride").performClick()
        assertEquals("stay", action)
        compose.onNodeWithText("Pause ride").performClick()
        assertEquals("pause", action)
        compose.onNodeWithText("End ride").performClick()
        assertEquals("end", action)
    }

    @Test
    fun `a ride that is already paused is left paused`() {
        var left = false
        compose.setContent {
            OpenRideTheme {
                LeaveRideDialog(isPaused = true, onDismiss = {}, onPause = { left = true }, onEnd = {})
            }
        }
        snapshot("leave-ride-paused")
        compose.onNodeWithText("Pause ride").assertDoesNotExist()
        compose.onNodeWithText("End ride").assertIsDisplayed()
        compose.onNodeWithText("Leave it paused").performClick()
        assertEquals(true, left)
    }

    @Test
    fun `a ride under a minute can be discarded, and the choice holds while the clock runs on`() {
        var elapsed by mutableStateOf(SHORT_RIDE_SEC - 1)
        var action = ""
        compose.setContent {
            OpenRideTheme {
                EndRideDialog(elapsed, onSave = { action = "save" }, onDiscard = { action = "discard" }, onDismiss = {})
            }
        }
        snapshot("end-short-ride")
        elapsed = SHORT_RIDE_SEC + 1
        compose.onNodeWithText("Discard ride").performClick()
        assertEquals("discard", action)
        compose.onNodeWithText("Save ride").performClick()
        assertEquals("save", action)
    }

    @Test
    fun `a longer ride is only ever saved`() {
        compose.setContent {
            OpenRideTheme { EndRideDialog(SHORT_RIDE_SEC, onSave = {}, onDiscard = {}, onDismiss = {}) }
        }
        compose.onNodeWithText("This will stop and save your ride.").assertIsDisplayed()
        compose.onNodeWithText("End ride").assertIsDisplayed()
        compose.onNodeWithText("Discard ride").assertDoesNotExist()
    }

    @Test
    fun `back dismisses transient state before offering leave choices`() {
        val owner = object : OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
            private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = registry
        }
        var transient = true
        var pauses = 0
        var minimized = 0
        val answers = mutableListOf<BackUse>()
        compose.setContent {
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
                OpenRideTheme {
                    RideBackHandler(
                        isPaused = false,
                        dismissTransient = { if (transient) { transient = false; true } else false },
                        onPause = { pauses++ },
                        onMinimize = { minimized++ },
                        onEnd = {},
                        onAnswer = { answers += it },
                    )
                }
            }
        }
        compose.runOnIdle { owner.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Leave ride screen?").assertDoesNotExist()
        compose.runOnIdle { owner.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Leave ride screen?").assertIsDisplayed()
        compose.onNodeWithText("Pause ride").performClick()
        compose.runOnIdle { assertEquals(1, pauses); assertEquals(1, minimized) }
        compose.onNodeWithText("Leave ride screen?").assertDoesNotExist()

        for (choice in listOf("Stay in ride", "End ride")) {
            compose.runOnIdle { owner.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText(choice).performClick()
        }
        compose.runOnIdle { assertEquals(listOf(BackUse.PAUSED, BackUse.STAYED, BackUse.END), answers) }
    }
}
