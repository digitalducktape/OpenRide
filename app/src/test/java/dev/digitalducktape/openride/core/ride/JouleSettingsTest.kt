package dev.digitalducktape.openride.core.ride

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JouleSettingsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `he is on until the rider turns him off, which is remembered`() {
        assertTrue(SharedPrefsJouleSettings(context).enabled.value)
        SharedPrefsJouleSettings(context).set(false)
        assertFalse(SharedPrefsJouleSettings(context).enabled.value)
    }

    @Test
    fun `he says who he is on the first three rides`() {
        assertEquals(listOf(true, true, true, false, false), List(5) { SharedPrefsJouleSettings(context).introduce() })
    }
}
