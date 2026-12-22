package dev.digitalducktape.openride.ui.profile

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** The room the profile editor leaves for the on-screen keyboard, so no field ends up under it. */
class EditorKeyboardClearanceTest {
    @Test
    fun `a reported keyboard gets exactly its height, whatever the Android version`() {
        assertEquals(305.dp, editorKeyboardClearance(imeBottom = 305.dp, fieldFocused = true, sdk = 30))
        assertEquals(305.dp, editorKeyboardClearance(imeBottom = 305.dp, fieldFocused = true, sdk = 29))
    }

    @Test
    fun `Android 10 reserves a fixed height for a focused field, as it reports no keyboard`() {
        assertEquals(310.dp, editorKeyboardClearance(imeBottom = 0.dp, fieldFocused = true, sdk = 29))
        assertEquals(0.dp, editorKeyboardClearance(imeBottom = 0.dp, fieldFocused = false, sdk = 29))
    }

    @Test
    fun `from Android 11 the room goes when the keyboard closes, field focused or not`() {
        assertEquals(0.dp, editorKeyboardClearance(imeBottom = 0.dp, fieldFocused = true, sdk = 30))
    }
}
