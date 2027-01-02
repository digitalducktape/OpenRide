package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.RideSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerZoneSummaryTest {

    @Test
    fun `summarize returns null when FTP is missing or samples are empty`() {
        val sample = listOf(RideSample(1, 0, 80, 40, 150))
        assertNull(PowerZones.summarize(sample, null))
        assertNull(PowerZones.summarize(sample, 0))
        assertNull(PowerZones.summarize(emptyList(), 200))
    }

    @Test
    fun `summarize bins samples across all 7 Coggan zones and deduplicates timestamps`() {
        val ftp = 200
        // Z1 < 110, Z2 110..149, Z3 150..179, Z4 180..209, Z5 210..239, Z6 240..299, Z7 >= 300
        val watts = listOf(80, 100, 130, 165, 195, 225, 260, 340)
        val samples = watts.mapIndexed { idx, w -> RideSample(1, idx, 85, 45, w) } +
            RideSample(1, 0, 85, 45, 350) // duplicate timestamp ignored

        val summary = PowerZones.summarize(samples, ftp)!!
        assertEquals(200, summary.ftpWatts)
        assertEquals(8, summary.totalSec)
        assertEquals(2, summary.secondsIn(PowerZone.ACTIVE_RECOVERY))
        assertEquals(1, summary.secondsIn(PowerZone.ENDURANCE))
        assertEquals(1, summary.secondsIn(PowerZone.TEMPO))
        assertEquals(1, summary.secondsIn(PowerZone.THRESHOLD))
        assertEquals(1, summary.secondsIn(PowerZone.VO2_MAX))
        assertEquals(1, summary.secondsIn(PowerZone.ANAEROBIC))
        assertEquals(1, summary.secondsIn(PowerZone.NEUROMUSCULAR))
        assertEquals(1f, summary.barFraction(PowerZone.ACTIVE_RECOVERY), 0.001f)
        assertEquals(0.5f, summary.barFraction(PowerZone.TEMPO), 0.001f)
    }

    @Test
    fun `bestEfforts computes rolling peak averages only for windows covered by the ride`() {
        // 120 seconds: baseline 150 W, with a 10-second sprint at 350 W (t=40..49)
        val samples = List(120) { t ->
            val w = if (t in 40..49) 350 else 150
            RideSample(1, t, 85, 45, w)
        }
        val efforts = PowerZones.bestEfforts(samples)
        assertEquals(listOf("5 sec", "1 min"), efforts.map { it.label })
        assertEquals(350, efforts[0].avgWatts)
        // Best 60 s window contains all 10 s of 350 W + 50 s of 150 W = (3500 + 7500) / 60 = 183.33 -> 183 W
        assertEquals(183, efforts[1].avgWatts)
    }

    @Test
    fun `bestEfforts handles unsorted samples and emits all 4 windows for a 30-min ride`() {
        val samples = List(1800) { t ->
            val w = when {
                t in 900 until 905 -> 400
                t in 905 until 960 -> 280
                t in 960 until 1200 -> 220
                else -> 160
            }
            RideSample(1, t, 88, 45, w)
        }.reversed()

        val efforts = PowerZones.bestEfforts(samples)
        assertEquals(listOf("5 sec", "1 min", "5 min", "20 min"), efforts.map { it.label })
        assertEquals(400, efforts[0].avgWatts)
        assertTrue(efforts[0].avgWatts >= efforts[1].avgWatts)
        assertTrue(efforts[1].avgWatts >= efforts[2].avgWatts)
        assertTrue(efforts[2].avgWatts >= efforts[3].avgWatts)
    }

    @Test
    fun `summarize ignores negative power and bestEfforts returns empty for sub-5s or all-zero rides`() {
        val negative = listOf(RideSample(1, 0, 80, 40, -10))
        assertNull(PowerZones.summarize(negative, 200))

        val tooShort = List(4) { t -> RideSample(1, t, 85, 45, 220) }
        assertTrue(PowerZones.bestEfforts(tooShort).isEmpty())

        val allZero = List(60) { t -> RideSample(1, t, 0, 0, 0) }
        assertTrue(PowerZones.bestEfforts(allZero).isEmpty())
    }
}
