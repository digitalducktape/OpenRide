package dev.digitalducktape.openride.core.content

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassCaptionsSettingsTest {
    @Test
    fun `off by default, so YouTube decides as before`() {
        assertFalse(InMemoryClassCaptionsSettings().hidden.value)
    }

    @Test
    fun `the rider can hide captions and bring them back`() {
        val settings = InMemoryClassCaptionsSettings()
        settings.set(true)
        assertTrue(settings.hidden.value)
        settings.set(false)
        assertFalse(settings.hidden.value)
    }
}
