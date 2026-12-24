package dev.digitalducktape.openride.core.ride

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RaceSettingsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `the race shows until the rider hides it, and stays hidden`() {
        assertFalse(SharedPrefsRaceSettings(context).hidden.value)
        SharedPrefsRaceSettings(context).set(true)
        assertTrue(SharedPrefsRaceSettings(context).hidden.value)
    }
}
