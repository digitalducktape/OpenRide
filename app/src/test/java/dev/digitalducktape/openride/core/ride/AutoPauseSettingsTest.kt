package dev.digitalducktape.openride.core.ride

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPauseSettingsTest {
    @Test
    fun `on by default, as before the setting existed`() {
        assertTrue(InMemoryAutoPauseSettings().enabled.value)
    }

    @Test
    fun `the rider can turn it off and on`() {
        val settings = InMemoryAutoPauseSettings()
        settings.set(false)
        assertFalse(settings.enabled.value)
        settings.set(true)
        assertTrue(settings.enabled.value)
    }
}
