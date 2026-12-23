package dev.digitalducktape.openride.core.content

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClassCaptionsSettingsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `captions start hidden by default`() {
        assertTrue(InMemoryClassCaptionsSettings().hidden.value)
        assertTrue(SharedPrefsClassCaptionsSettings(context).hidden.value)
    }

    @Test
    fun `a rider who wants captions keeps them, and can hide them again`() {
        SharedPrefsClassCaptionsSettings(context).set(false)
        assertFalse(SharedPrefsClassCaptionsSettings(context).hidden.value)
        SharedPrefsClassCaptionsSettings(context).set(true)
        assertTrue(SharedPrefsClassCaptionsSettings(context).hidden.value)
    }
}
