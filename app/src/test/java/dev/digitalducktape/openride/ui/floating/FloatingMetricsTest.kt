package dev.digitalducktape.openride.ui.floating

import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.units.UnitSystem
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
        maxHr: Int? = null,
        strap: Boolean = false,
        bpm: Int? = null,
        units: UnitSystem = UnitSystem.Imperial,
    ) = InRideUiState(
        elapsedSec = elapsedSec,
        sessionState = if (paused) RideSessionState.Paused else RideSessionState.Active,
        metrics = BikeMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = watts, speedMph = 18.25),
        aggregates = LiveAggregates(avgCadence = 80, maxCadence = 95, avgPower = 150, maxPower = 260, avgResistance = 38, outputKj = 150 * elapsedSec / 1000.0),
        sensorsOffline = offline,
        distanceMiles = 1.234,
        ftp = ftp,
        maxHeartRateBpm = maxHr,
        heartRateBpm = bpm,
        heartRatePaired = strap,
        heartRateConnectionState = if (bpm != null) ConnectionState.Connected else ConnectionState.Unavailable,
        autoPaused = autoPaused,
        units = units,
    )

    @Test
    fun `speed and distance read in the rider's units`() {
        val imperial = ride()
        assertEquals("1.23", FloatingMetricsLabels.metric(FloatingMetricId.Distance, imperial)!!.value)
        assertEquals("mi", FloatingMetricsLabels.metric(FloatingMetricId.Distance, imperial)!!.unit)
        assertEquals("mph", FloatingMetricsLabels.metric(FloatingMetricId.Speed, imperial)!!.unit)

        val metric = ride(units = UnitSystem.Metric)
        val speed = FloatingMetricsLabels.metric(FloatingMetricId.Speed, metric)!!
        val distance = FloatingMetricsLabels.metric(FloatingMetricId.Distance, metric)!!
        assertEquals("29.4" to "km/h", speed.value to speed.unit)
        assertEquals("1.99" to "km", distance.value to distance.unit)
        assertEquals("1.99 km", FloatingMetricsLabels.details(metric).toMap()["Distance"])
        // Everything else keeps its own unit.
        assertEquals("W", FloatingMetricsLabels.metric(FloatingMetricId.Output, metric)!!.unit)
    }

    @Test
    fun `the compact row shows output, cadence and resistance, and heart rate once a strap is paired`() {
        assertEquals(
            listOf(
                FloatingMetric(FloatingMetricId.Output, "180"),
                FloatingMetric(FloatingMetricId.Cadence, "85"),
                FloatingMetric(FloatingMetricId.Resistance, "40"),
            ),
            FloatingMetricsLabels.compact(ride()),
        )
        assertEquals(FloatingMetric(FloatingMetricId.HeartRate, "142"), FloatingMetricsLabels.compact(ride(strap = true, bpm = 142)).last())
        assertEquals(FloatingMetric(FloatingMetricId.HeartRate, "--"), FloatingMetricsLabels.compact(ride(strap = true)).last())
    }

    @Test
    fun `the compact row shows the rider's choice, in display order`() {
        val row = listOf(FloatingMetricId.Output, FloatingMetricId.Speed, FloatingMetricId.TotalOutput)
        assertEquals(listOf("180", "18.3", "14"), FloatingMetricsLabels.compact(ride(), row).map { it.value })
        assertEquals(listOf("Output", "Speed", "Total output"), FloatingMetricsLabels.compact(ride(), row).map { it.label })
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
        assertEquals("avg 150 · best 260", FloatingMetricsLabels.avgBest(FloatingMetricId.Output, ride()))
        assertEquals("avg 80 · best 95", FloatingMetricsLabels.avgBest(FloatingMetricId.Cadence, ride()))
        assertEquals("avg 38", FloatingMetricsLabels.avgBest(FloatingMetricId.Resistance, ride()))
        assertNull(FloatingMetricsLabels.avgBest(FloatingMetricId.HeartRate, ride()))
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
    fun `the HR zone shows only with a max HR and positive live BPM`() {
        assertNull(FloatingMetricsLabels.hrZone(ride(strap = true, bpm = 150)))
        assertNull(FloatingMetricsLabels.hrZone(ride(strap = true, bpm = null, maxHr = 200)))
        assertNull(FloatingMetricsLabels.hrZone(ride(strap = true, bpm = 0, maxHr = 200)))
        assertEquals("Z1", FloatingMetricsLabels.hrZone(ride(strap = true, bpm = 90, maxHr = 200)))
        assertEquals("Z3", FloatingMetricsLabels.hrZone(ride(strap = true, bpm = 150, maxHr = 200)))
    }

    @Test
    fun `power history adds one reading per ridden second and keeps the last minute`() {
        var history = emptyList<Int>()
        var previous: InRideUiState? = null
        for (sec in 1..70) {
            val next = ride(elapsedSec = sec, watts = sec)
            history = nextHistory(history, previous, next) { it.metrics.powerWatts }
            previous = next
        }
        assertEquals((11..70).toList(), history)

        // The same second again (a heart-rate update, say) adds nothing; nor does a paused clock.
        assertEquals(history, nextHistory(history, previous, ride(elapsedSec = 70, watts = 999)) { it.metrics.powerWatts })
    }

    @Test
    fun `offline seconds are skipped rather than drawn as zero, and a new ride starts afresh`() {
        val watts: (InRideUiState) -> Int = { it.metrics.powerWatts }
        assertEquals(listOf(100), nextHistory(listOf(100), ride(elapsedSec = 5), ride(elapsedSec = 6, offline = true), watts))
        assertEquals(emptyList<Int>(), nextHistory(listOf(100, 120), ride(elapsedSec = 300), ride(elapsedSec = 0), watts))
    }

    @Test
    fun `the flow builds history as the ride ticks`() = runTest {
        val states = flowOf(ride(elapsedSec = 1, watts = 100), ride(elapsedSec = 2, watts = 110), ride(elapsedSec = 3, watts = 120))
            .toFloatingMetrics().toList()
        assertEquals(listOf(emptyList(), listOf(110), listOf(110, 120)), states.map { it.powerHistory })
        assertEquals(listOf(emptyList(), listOf(85), listOf(85, 85)), states.map { it.cadenceHistory })
        assertEquals(3, states.last().ride.elapsedSec)
    }

    @Test
    fun `the size button steps through the presets from wherever a pinch left it`() {
        assertEquals(1f, FloatingScale.next(0.85f))
        assertEquals(1.2f, FloatingScale.next(1f))
        assertEquals(0.85f, FloatingScale.next(1.2f))
        assertEquals(1.2f, FloatingScale.next(1.07f))
        assertEquals(0.85f, FloatingScale.next(1.5f))
        assertEquals(0.85f, FloatingScale.next(0.7f))
    }

    @Test
    fun `the size button names the nearest preset, and a pinch stays in range`() {
        assertEquals("S", FloatingScale.label(0.7f))
        assertEquals("M", FloatingScale.label(1.05f))
        assertEquals("L", FloatingScale.label(1.6f))
        assertEquals(FloatingScale.MIN, FloatingScale.clamp(0.1f))
        assertEquals(FloatingScale.MAX, FloatingScale.clamp(9f))
    }

    @Test
    fun `toggling a metric keeps display order, at least one, and at most five`() {
        val row = listOf(FloatingMetricId.Output, FloatingMetricId.Cadence)
        assertEquals(listOf(FloatingMetricId.Output, FloatingMetricId.Distance, FloatingMetricId.Cadence).sortedBy { it.ordinal },
            FloatingMetricId.toggle(row, FloatingMetricId.Distance))
        assertEquals(listOf(FloatingMetricId.Output), FloatingMetricId.toggle(row, FloatingMetricId.Cadence))
        assertEquals(listOf(FloatingMetricId.Output), FloatingMetricId.toggle(listOf(FloatingMetricId.Output), FloatingMetricId.Output))
        val five = FloatingMetricId.entries.take(5)
        assertEquals(five, FloatingMetricId.toggle(five, FloatingMetricId.TotalOutput))
    }

    @Test
    fun `a saved row reads back, and a broken one falls back to the default`() {
        val row = listOf(FloatingMetricId.Speed, FloatingMetricId.HeartRate)
        assertEquals(row, FloatingMetricId.decode(FloatingMetricId.encode(row)))
        assertEquals(FloatingMetricId.DEFAULT_ROW, FloatingMetricId.decode(null))
        assertEquals(FloatingMetricId.DEFAULT_ROW, FloatingMetricId.decode("Nonsense,,"))
        assertEquals(listOf(FloatingMetricId.Cadence), FloatingMetricId.decode("Cadence,Bogus,Cadence"))
    }
}
