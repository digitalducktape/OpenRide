package dev.digitalducktape.openride.ui.ride

import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.games.session.GameLabels
import dev.digitalducktape.openride.ui.designsystem.component.OrStatValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideSummaryUiStateTest {

    private val ride = Ride(
        id = 1, profileId = 1, startEpochMs = 0, durationSec = 45 * 60 + 12, avgCadence = 80, maxCadence = 100,
        avgPower = 150, maxPower = 300, avgResistance = 40, outputKj = 412.4, calories = null,
    )

    @Test
    fun `subtitle prefers calories and falls back to whole kJ`() {
        assertEquals("45:12 · 412 kJ", RideSummaryUiState.subtitle(ride))
        assertEquals("45:12 · 380 kcal", RideSummaryUiState.subtitle(ride.copy(calories = 380)))
    }

    @Test
    fun `the FTP suggestion says what it would replace`() {
        assertEquals("Up from 200 W\n95% of your best 20 minutes", RideSummaryUiState.ftpBasis(200))
        assertEquals("95% of your best 20 minutes", RideSummaryUiState.ftpBasis(null))
    }

    @Test
    fun `side column only when there are games or an FTP suggestion`() {
        assertFalse(RideSummaryUiState(ride = ride).hasSideColumn)
        assertTrue(RideSummaryUiState(ride = ride, suggestedFtp = 210).hasSideColumn)
        val game = GameLabels.ResultRow("Tug of War", "Work", 2, skipped = false)
        assertTrue(RideSummaryUiState(ride = ride, gameResults = listOf(game)).hasSideColumn)
    }

    @Test
    fun `heart rate tab only for rides that recorded it`() {
        val plain = RideSample(1, 0, 80, 40, 150)
        assertEquals(3, RideSummaryUiState(ride = ride, samples = listOf(plain)).metrics.size)
        val withHr = RideSummaryUiState(ride = ride, samples = listOf(plain.copy(heartRateBpm = 120)))
        assertEquals(RideMetric.HeartRate, withHr.metrics.last())
    }

    @Test
    fun `stats become stat values with their units`() {
        assertEquals(
            listOf(
                OrStatValue("TOTAL OUTPUT", "412", "KJ"),
                OrStatValue("AVG OUTPUT", "150", "WATTS"),
                OrStatValue("MAX OUTPUT", "300", "WATTS"),
            ),
            RideSummaryUiState.stats(RideMetric.Output, ride, emptyList()),
        )
    }

    @Test
    fun `graph axis rounds up to a friendly maximum`() {
        assertEquals(4, niceCeiling(0))
        assertEquals(500, niceCeiling(437))
        assertEquals(1000, niceCeiling(1000))
        assertEquals(1200, niceCeiling(1001))
    }

    @Test
    fun `HR zone summary appears only when the ride snapshotted a max HR`() {
        val samples = listOf(
            RideSample(1, 0, 80, 40, 150, heartRateBpm = 130),
            RideSample(1, 1, 80, 40, 150, heartRateBpm = 150),
        )
        // Older pre-v10 ride with HR samples but no maxHeartRateBpm snapshot stays null.
        assertNull(RideSummaryUiState(ride = ride, samples = samples).hrZoneSummary)

        val zonedRide = ride.copy(maxHeartRateBpm = 200)
        val summary = RideSummaryUiState(ride = zonedRide, samples = samples).hrZoneSummary
        assertNotNull(summary)
        assertEquals(1, summary!!.secondsIn(HeartRateZone.EASY))
        assertEquals(1, summary.secondsIn(HeartRateZone.AEROBIC))
    }

    @Test
    fun `a class says whose it was, and that it was cut short`() {
        val classRide = ride.copy(classCreator = "Sam Rider", classFinished = true)
        assertEquals("45:12 · 412 kJ · Sam Rider", RideSummaryUiState.subtitle(classRide))
        assertEquals("45:12 · 412 kJ · Sam Rider · Ended early", RideSummaryUiState.subtitle(classRide.copy(classFinished = false)))
    }

    @Test
    fun `a finished class is compared with the last take, and with the best`() {
        fun take(kj: Double?, finished: Boolean? = true) = ride.copy(classFinished = finished, classOutputKj = kj)
        fun compare(now: Ride, vararg earlier: Ride) = RideSummaryUiState.comparison(now, earlier.toList())

        assertEquals("Your best on this class · 12 kJ more than last time", compare(take(230.0), take(218.0), take(225.0)))
        assertEquals("5 kJ more than last time", compare(take(223.0), take(218.0), take(225.0)))
        assertEquals("8 kJ less than last time", compare(take(210.0), take(218.0)))
        assertEquals("Same output as last time", compare(take(218.2), take(217.9)))
        assertNull("nothing to compare with", compare(take(230.0)))
        assertNull("cut short", compare(take(230.0, finished = false), take(218.0)))
        assertNull("sensors were down", compare(take(0.0), take(218.0)))
        assertNull("sensors were down last time", compare(take(230.0), take(0.0)))
    }
}
