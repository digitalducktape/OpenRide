package dev.digitalducktape.openride.ui.profile

import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bike's Android 11 keyboard never hides the profile field being typed in. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], qualifiers = "w1280dp-h672dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfileEditorKeyboardTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var view: View
    private var state by mutableStateOf(
        ProfileEditorUiState(name = "Sam", birthYearInput = "1986", maxHrInput = "18", currentYear = 2026),
    )

    @Before
    fun setUp() {
        compose.setContent {
            view = LocalView.current
            OpenRideTheme {
                ProfileEditorScreen(
                    uiState = state,
                    title = "Edit profile",
                    cameraError = null,
                    onNameChange = { state = state.copy(name = it) },
                    onWeightChange = {},
                    onFtpChange = {},
                    onBirthYearChange = { state = state.copy(birthYearInput = it) },
                    onMaxHrChange = { state = state.copy(maxHrInput = it) },
                    onTakePhoto = {},
                    onRemovePhoto = {},
                    onColorSelected = {},
                    onEmojiSelected = {},
                    onSave = {},
                    onCancel = {},
                )
            }
        }
    }

    @Test
    fun `max HR sits above the keyboard as soon as it's picked`() {
        maxHr().performClick()
        showKeyboard()

        maxHr().assertIsFocused()
        assertAboveKeyboard()
    }

    @Test
    fun `typing brings max HR back after the page was dragged down over it`() {
        maxHr().performClick()
        showKeyboard()
        page().performTouchInput {
            swipe(start = center.copy(x = width * 0.75f, y = 200f), end = center.copy(x = width * 0.75f, y = 540f))
        }
        compose.waitForIdle()

        maxHr().performTextInput("5")

        maxHr().assertIsFocused()
        assertAboveKeyboard()
    }

    private fun maxHr() = compose.onNode(hasSetTextAction() and hasText("18", substring = true))

    /** The page itself: the text cursor's handle is a second root. */
    private fun page() = compose.onAllNodes(isRoot())[0]

    private fun showKeyboard() {
        compose.runOnUiThread {
            val px = (KEYBOARD.value * view.resources.displayMetrics.density).toInt()
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px))
                .setVisible(WindowInsetsCompat.Type.ime(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        compose.waitForIdle()
    }

    private fun assertAboveKeyboard() {
        val keyboardTop = page().getUnclippedBoundsInRoot().bottom - KEYBOARD
        val field = maxHr().getUnclippedBoundsInRoot()
        assertTrue("field $field is under the keyboard at $keyboardTop", field.bottom <= keyboardTop && field.top >= 0.dp)
    }

    private companion object {
        /** The bike's number keyboard: 457 px at 1.5x. */
        val KEYBOARD = 305.dp
    }
}
