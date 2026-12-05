package dev.digitalducktape.openride.core.telemetry

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayPermissionReporterTest {
    private val telemetry = RecordingTelemetry()

    @Test fun reportsOnlyTheFirstResumeAfterOpeningSettings() {
        val r = OverlayPermissionReporter(telemetry)
        r.onResume(granted = true)
        assertEquals(emptyList<Any>(), telemetry.events)
        r.onSettingsOpened()
        r.onResume(granted = true)
        r.onResume(granted = false)
        assertEquals(listOf<Any>(OverlayPermission(GrantResult.GRANTED)), telemetry.events)
    }
}
