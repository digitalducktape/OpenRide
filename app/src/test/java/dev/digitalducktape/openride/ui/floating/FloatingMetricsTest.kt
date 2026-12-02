package dev.digitalducktape.openride.ui.floating

import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.ride.InRideUiState
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FloatingMetricsTest {

    private fun ride(
        elapsedSec: Int = 90,
        watts: Int = 180,
        offline: Boolean = false,
        paused: Boolean = false,
        autoPaused: Boolean = false,
        ftp: Int? = null,
        strap: Boolean = false,
        bpm: Int? = null,
    ) = InRideUiState(
        elapsedSec = elapsedSec,
        sessionState = if (paused) RideSessionState.Paused else RideSessionState.Active,
        metrics = BikeMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = watts, speedMph = 18.25),
        aggregates = LiveAggregates(avgCadence = 80, maxCadence = 95, avgPower = 150, maxPower = 260, avgResistance = 38),
        sensorsOffline = offline,
        distanceMiles = 1.234,
        ftp = ftp,
        heartRateBpm = bpm,
        heartRatePaired = strap,
        heartRateConnectionState = if (bpm != null) ConnectionState.Connected else ConnectionState.Unavailable,
        autoPaused = autoPaused,
    )

    @Test
    fun `the compact row shows output, cadence and resistance, and heart rate once a strap is paired`() {
        assertEquals(
            listOf(FloatingMetric("OUTPUT", "180", "W"), FloatingMetric("CADENCE", "85", "RPM"), FloatingMetric("RESIST", "40", "%")),
            FloatingMetricsLabels.compact(ride()),
        )
        assertEquals(FloatingMetric("HEART", "142", "BPM"), FloatingMetricsLabels.compact(ride(strap = true, bpm = 142)).last())
        assertEquals(FloatingMetric("HEART", "--", "BPM"), FloatingMetricsLabels.compact(ride(strap = true)).last())
    }

    @Test
    fun `offline sensors blank the live readings but keep what was ridden`() {
        val offline = ride(offline = true)
        assertEquals(listOf("--", "--", "--"), FloatingMetricsLabels.compact(offline).map { it.value })
        assertEquals(listOf("--", "1.23", "14"), FloatingMetricsLabels.secondary(offline).map { it.value })
        assertEquals("01:30", FloatingMetricsLabels.time(offline))
        assertEquals("Sensors offline", FloatingMetricsLabels.status(offline))
    }

    @Test
    fun `the secondary row is speed, distance and total output`() {
        // 150 W average over 90 s = 13.5 kJ, shown whole.
        assertEquals(listOf("18.3", "1.23", "14"), FloatingMetricsLabels.secondary(ride()).map { it.value })
    }

    @Test
    fun `averages and bests sit under the primary numbers, with no best for resistance`() {
        assertEquals("avg 150 · best 260", FloatingMetricsLabels.avgBest("OUTPUT", ride()))
        assertEquals("avg 80 · best 95", FloatingMetricsLabels.avgBest("CADENCE", ride()))
        assertEquals("avg 38", FloatingMetricsLabels.avgBest("RESIST", ride()))
        assertNull(FloatingMetricsLabels.avgBest("HEART", ride()))
    }

    @Test
    fun `the status line says why the clock has stopped`() {
        assertNull(FloatingMetricsLabels.status(ride()))
        assertEquals("Paused", FloatingMetricsLabels.status(ride(paused = true)))
        assertEquals("Auto-paused", FloatingMetricsLabels.status(ride(paused = true, autoPaused = true)))
    }

    @Test
    fun `the zone shows only with an FTP`() {
        assertNull(FloatingMetricsLabels.zone(ride()))
        assertEquals("Z3 Tempo", FloatingMetricsLabels.zone(ride(watts = 180, ftp = 210)))
    }

    @Test
    fun `power history adds one reading per ridden second and keeps the last minute`() {
        var history = emptyList<Int>()
        var previous: InRideUiState? = null
        for (sec in 1..70) {
            val next = ride(elapsedSec = sec, watts = sec)
            history = nextPowerHistory(history, previous, next)
            previous = next
        }
        assertEquals((11..70).toList(), history)

        // The same second again (a heart-rate update, say) adds nothing; nor does a paused clock.
        assertEquals(history, nextPowerHistory(history, previous, ride(elapsedSec = 70, watts = 999)))
    }

    @Test
    fun `offline seconds are skipped rather than drawn as zero, and a new ride starts afresh`() {
        assertEquals(listOf(100), nextPowerHistory(listOf(100), ride(elapsedSec = 5), ride(elapsedSec = 6, offline = true)))
        assertEquals(emptyList<Int>(), nextPowerHistory(listOf(100, 120), ride(elapsedSec = 300), ride(elapsedSec = 0)))
    }

    @Test
    fun `the flow builds history as the ride ticks`() = runTest {
        val states = flowOf(ride(elapsedSec = 1, watts = 100), ride(elapsedSec = 2, watts = 110), ride(elapsedSec = 3, watts = 120))
            .toFloatingMetrics().toList()
        assertEquals(listOf(emptyList(), listOf(110), listOf(110, 120)), states.map { it.powerHistory })
        assertEquals(3, states.last().ride.elapsedSec)
    }

    @Test
    fun `sizes cycle small, medium, large`() {
        assertEquals(FloatingSize.Medium, FloatingSize.Small.next())
        assertEquals(FloatingSize.Large, FloatingSize.Medium.next())
        assertEquals(FloatingSize.Small, FloatingSize.Large.next())
    }
}
