package dev.digitalducktape.openride.ui.classes

import dev.digitalducktape.openride.core.data.Ride
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClassTakesTest {
    private fun take(date: String, kj: Double?, finished: Boolean? = true, videoId: String? = "climb") = Ride(
        profileId = 1, startEpochMs = LocalDate.parse(date).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
        durationSec = 1800, avgCadence = 80, maxCadence = 100, avgPower = 150, maxPower = 300, avgResistance = 40,
        outputKj = 999.0, calories = null, videoId = videoId, classFinished = finished, classOutputKj = kj,
    )

    private fun of(vararg newestFirst: Ride) = ClassTakes.of(newestFirst.toList(), "climb", ZoneOffset.UTC)

    @Test
    fun `lists this class's rides and marks the best`() {
        val takes = of(take("2026-12-09", 254.2), take("2026-12-01", 300.0, videoId = "other"), take("2026-11-22", 268.4))

        assertEquals(ClassTake("Nov 22", "268 kJ", isBest = true), takes.best)
        assertEquals(listOf(ClassTake("Dec 9", "254 kJ"), takes.best), takes.recent)
    }

    @Test
    fun `an old best stays in the short list`() {
        val takes = of(take("2026-12-09", 200.0), take("2026-12-08", 201.0), take("2026-12-07", 202.0), take("2026-01-05", 268.0))

        assertEquals(listOf("Dec 9", "Dec 8", "Jan 5"), takes.recent.map { it.date })
        assertEquals("Jan 5", takes.best?.date)
    }

    @Test
    fun `a ride cut short or from before outputs were kept is listed, never the best`() {
        val takes = of(take("2026-12-09", 300.0, finished = false), take("2026-12-01", null, finished = null))

        assertNull(takes.best)
        assertEquals(listOf("Ended early", "Taken"), takes.recent.map { it.result })
    }

    @Test
    fun `a class never ridden has nothing to show`() {
        assertEquals(ClassTakes(emptyList(), null), of(take("2026-12-09", 200.0, videoId = null)))
    }

    @Test
    fun `a ride from before a reset is listed, never the best`() {
        val before = take("2026-12-01", 300.0).copy(countsForPr = false)

        assertNull(of(before).best)
        val takes = of(take("2026-12-09", 200.0), before)
        assertEquals("Dec 9", takes.best?.date)
        assertEquals(listOf("200 kJ", "300 kJ"), takes.recent.map { it.result })
    }
}
