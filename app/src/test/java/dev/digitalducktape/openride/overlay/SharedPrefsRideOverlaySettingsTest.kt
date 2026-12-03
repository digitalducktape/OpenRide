package dev.digitalducktape.openride.overlay

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import dev.digitalducktape.openride.ui.floating.FloatingBackground
import dev.digitalducktape.openride.ui.floating.FloatingMetricId
import dev.digitalducktape.openride.ui.floating.FloatingMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedPrefsRideOverlaySettingsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `a fresh install has the card on, compact, medium, unplaced, with the default row`() {
        assertEquals(RideOverlayPrefs(), SharedPrefsRideOverlaySettings(context).prefs.value)
    }

    @Test
    fun `what the rider sets survives a restart`() {
        val wanted = RideOverlayPrefs(
            enabled = false,
            mode = FloatingMode.Expanded,
            scale = 1.35f,
            row = listOf(FloatingMetricId.Output, FloatingMetricId.Distance),
            details = true,
            background = FloatingBackground.Clear,
            x = 640,
            y = 48,
        )
        SharedPrefsRideOverlaySettings(context).update { wanted }

        assertEquals(wanted, SharedPrefsRideOverlaySettings(context).prefs.value)
    }
}
