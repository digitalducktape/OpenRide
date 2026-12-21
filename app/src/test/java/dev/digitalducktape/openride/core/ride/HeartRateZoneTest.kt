@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.RideSample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartRateZoneTest {

    @Test
    fun `forBpm returns null when bpm or maxHr is missing or non-positive`() {
        assertNull(HeartRateZone.forBpm(bpm = null, maxHeartRateBpm = 180))
        assertNull(HeartRateZone.forBpm(bpm = 0, maxHeartRateBpm = 180))
        assertNull(HeartRateZone.forBpm(bpm = -5, maxHeartRateBpm = 180))
        assertNull(HeartRateZone.forBpm(bpm = 140, maxHeartRateBpm = null))
        assertNull(HeartRateZone.forBpm(bpm = 140, maxHeartRateBpm = 0))
        assertNull(HeartRateZone.forBpm(bpm = 140, maxHeartRateBpm = -10))
    }

    @Test
    fun `forBpm maps exact integer percentage boundaries from rest through above 100 pct`() {
        val maxHr = 200
        assertEquals(HeartRateZone.RECOVERY, HeartRateZone.forBpm(65, maxHr))  // resting / warm-up
        assertEquals(HeartRateZone.RECOVERY, HeartRateZone.forBpm(99, maxHr))  // < 60%
        assertEquals(HeartRateZone.RECOVERY, HeartRateZone.forBpm(119, maxHr)) // < 60%
        assertEquals(HeartRateZone.EASY, HeartRateZone.forBpm(120, maxHr))     // 60%
        assertEquals(HeartRateZone.EASY, HeartRateZone.forBpm(139, maxHr))     // < 70%
        assertEquals(HeartRateZone.AEROBIC, HeartRateZone.forBpm(140, maxHr))  // 70%
        assertEquals(HeartRateZone.AEROBIC, HeartRateZone.forBpm(159, maxHr))  // < 80%
        assertEquals(HeartRateZone.HARD, HeartRateZone.forBpm(160, maxHr))     // 80%
        assertEquals(HeartRateZone.HARD, HeartRateZone.forBpm(179, maxHr))     // < 90%
        assertEquals(HeartRateZone.PEAK, HeartRateZone.forBpm(180, maxHr))     // 90%
        assertEquals(HeartRateZone.PEAK, HeartRateZone.forBpm(200, maxHr))     // 100%
        assertEquals(HeartRateZone.PEAK, HeartRateZone.forBpm(212, maxHr))     // > 100% stays Z5
    }

    @Test
    fun `rangesFor produces exact non-overlapping BPM bounds matching forBpm across odd max HRs`() {
        for (maxHr in listOf(155, 174, 180, 185, 193, 200)) {
            val ranges = HeartRateZones.rangesFor(maxHr)
            assertEquals(5, ranges.size)
            assertEquals(0, ranges.first().minBpm)
            assertEquals(HeartRateZone.RECOVERY, HeartRateZone.forBpm(1, maxHr))
            for (i in ranges.indices) {
                val range = ranges[i]
                if (range.minBpm > 0) {
                    assertEquals(range.zone, HeartRateZone.forBpm(range.minBpm, maxHr))
                }
                val hi = range.maxBpm
                if (hi != null) {
                    assertTrue(hi >= range.minBpm)
                    assertEquals(range.zone, HeartRateZone.forBpm(hi, maxHr))
                    assertEquals(
                        "adjacent ranges for $maxHr must touch without gap or overlap",
                        hi + 1,
                        ranges[i + 1].minBpm,
                    )
                } else {
                    assertEquals(HeartRateZone.PEAK, range.zone)
                    assertEquals(HeartRateZone.PEAK, HeartRateZone.forBpm(maxHr + 15, maxHr))
                }
            }
        }
    }

    @Test
    fun `Tanaka estimate handles adult range, year rollover, and out-of-range ages`() {
        // Age 40 in 2026: round(208 - 28.0) = 180
        assertEquals(180, HeartRateZones.estimateMaxHeartRateBpm(birthYear = 1986, currentYear = 2026))
        // Year rollover to 2027 -> age 41: round(208 - 28.7) = round(179.3) = 179
        assertEquals(179, HeartRateZones.estimateMaxHeartRateBpm(birthYear = 1986, currentYear = 2027))
        // Age 48 in 2026: round(208 - 33.6) = round(174.4) = 174
        assertEquals(174, HeartRateZones.estimateMaxHeartRateBpm(birthYear = 1978, currentYear = 2026))

        // Supported bounds: ages 13..100
        assertEquals(199, HeartRateZones.estimateMaxHeartRateBpm(birthYear = 2013, currentYear = 2026))
        assertEquals(138, HeartRateZones.estimateMaxHeartRateBpm(birthYear = 1926, currentYear = 2026))
        assertNull(HeartRateZones.estimateMaxHeartRateBpm(birthYear = 2014, currentYear = 2026)) // age 12
        assertNull(HeartRateZones.estimateMaxHeartRateBpm(birthYear = 1925, currentYear = 2026)) // age 101
    }

    @Test
    fun `custom max HR overrides birth year and clearing it reverts to estimate`() {
        val base = Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null)
        assertNull(base.effectiveMaxHeartRateBpm(2026))

        val withBirthYear = base.copy(birthYear = 1986)
        assertEquals(180, withBirthYear.effectiveMaxHeartRateBpm(2026))

        val withOverride = withBirthYear.copy(maxHeartRateBpm = 192)
        assertEquals(192, withOverride.effectiveMaxHeartRateBpm(2026))

        val clearedOverride = withOverride.copy(maxHeartRateBpm = null)
        assertEquals(180, clearedOverride.effectiveMaxHeartRateBpm(2026))
    }

    @Test
    fun `summarize counts per-zone seconds, below-Z1 time, ignores missing HR and duplicates`() {
        val maxHr = 200
        val samples = listOf(
            RideSample(1, 0, 80, 30, 100, heartRateBpm = null), // ignored
            RideSample(1, 1, 80, 30, 100, heartRateBpm = 0),    // ignored
            RideSample(1, 2, 80, 30, 100, heartRateBpm = 90),   // below Z1
            RideSample(1, 3, 80, 30, 100, heartRateBpm = 105),  // Z1
            RideSample(1, 3, 80, 30, 100, heartRateBpm = 105),  // duplicate tSec ignored
            RideSample(1, 4, 80, 35, 140, heartRateBpm = 125),  // Z2
            RideSample(1, 5, 85, 40, 170, heartRateBpm = 145),  // Z3
            RideSample(1, 6, 85, 40, 170, heartRateBpm = 155),  // Z3
            RideSample(1, 7, 90, 45, 220, heartRateBpm = 165),  // Z4
            RideSample(1, 8, 95, 50, 280, heartRateBpm = 190),  // Z5
        )

        val summary = HeartRateZones.summarize(samples, maxHr)!!
        assertEquals(maxHr, summary.maxHeartRateBpm)
        assertEquals(7, summary.totalHrSec)
        assertEquals(0, summary.belowZone1Sec)
        assertEquals(2, summary.secondsIn(HeartRateZone.RECOVERY))
        assertEquals(1, summary.secondsIn(HeartRateZone.EASY))
        assertEquals(2, summary.secondsIn(HeartRateZone.AEROBIC))
        assertEquals(1, summary.secondsIn(HeartRateZone.HARD))
        assertEquals(1, summary.secondsIn(HeartRateZone.PEAK))

        // No max HR snapshot (pre-v10 ride) or no valid HR samples -> null
        assertNull(HeartRateZones.summarize(samples, maxHeartRateBpm = null))
        assertNull(HeartRateZones.summarize(listOf(RideSample(1, 0, 80, 30, 100, heartRateBpm = null)), maxHr))
    }

    @Test
    fun `debounceHrZone shows first zone immediately, debounces switches, and clears instantly on drop`() = runTest {
        val input = MutableStateFlow(HrZoneInput(bpm = null, connected = false, maxHeartRateBpm = 200))
        val emitted = mutableListOf<HeartRateZone?>()
        backgroundScope.launch { input.debounceHrZone(debounceMs = 2_000L).collect { emitted.add(it) } }
        runCurrent()
        assertEquals(null, emitted.last())

        // First live reading in Z2 appears immediately.
        input.value = HrZoneInput(bpm = 130, connected = true, maxHeartRateBpm = 200)
        runCurrent()
        assertEquals(HeartRateZone.EASY, emitted.last())

        // Brief excursion into Z3 (< 2s) and back does NOT flicker.
        input.value = HrZoneInput(bpm = 141, connected = true, maxHeartRateBpm = 200)
        advanceTimeBy(1_500L)
        runCurrent()
        assertEquals(HeartRateZone.EASY, emitted.last())

        input.value = HrZoneInput(bpm = 139, connected = true, maxHeartRateBpm = 200)
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(HeartRateZone.EASY, emitted.last())

        // Sustained Z3 for >= 2s commits cleanly.
        input.value = HrZoneInput(bpm = 145, connected = true, maxHeartRateBpm = 200)
        advanceTimeBy(1_999L)
        runCurrent()
        assertEquals(HeartRateZone.EASY, emitted.last())

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(HeartRateZone.AEROBIC, emitted.last())

        // Disconnect clears immediately with zero delay.
        input.value = HrZoneInput(bpm = 145, connected = false, maxHeartRateBpm = 200)
        runCurrent()
        assertNull(emitted.last())

        // Reconnect restores immediately.
        input.value = HrZoneInput(bpm = 165, connected = true, maxHeartRateBpm = 200)
        runCurrent()
        assertEquals(HeartRateZone.HARD, emitted.last())

        // Dropping into Z1 while still connected debounces (2s), and climbing back also debounces.
        input.value = HrZoneInput(bpm = 85, connected = true, maxHeartRateBpm = 200)
        advanceTimeBy(1_500L)
        runCurrent()
        assertEquals(HeartRateZone.HARD, emitted.last())

        advanceTimeBy(500L)
        runCurrent()
        assertEquals(HeartRateZone.RECOVERY, emitted.last())

        input.value = HrZoneInput(bpm = 125, connected = true, maxHeartRateBpm = 200)
        advanceTimeBy(1_500L)
        runCurrent()
        assertEquals(HeartRateZone.RECOVERY, emitted.last())

        advanceTimeBy(500L)
        runCurrent()
        assertEquals(HeartRateZone.EASY, emitted.last())
    }

    @Test
    fun `positionInGauge maps 35 to 60 pct across Z1, 60 to 100 pct across Z2-Z5, and detects pegged max HR`() {
        assertNull(HeartRateZone.positionInGauge(null, 200))
        assertNull(HeartRateZone.positionInGauge(150, null))
        assertEquals(0f, HeartRateZone.positionInGauge(60, 200)!!, 0.001f)    // < 35% clamps to 0
        assertEquals(0f, HeartRateZone.positionInGauge(70, 200)!!, 0.001f)    // 35% -> left edge of Z1
        assertEquals(0.1f, HeartRateZone.positionInGauge(95, 200)!!, 0.001f)  // 47.5% -> mid Z1
        assertEquals(0.2f, HeartRateZone.positionInGauge(120, 200)!!, 0.001f) // 60% -> Z2 start
        assertEquals(0.5f, HeartRateZone.positionInGauge(150, 200)!!, 0.001f) // 75% -> mid Z3
        assertEquals(0.8f, HeartRateZone.positionInGauge(180, 200)!!, 0.001f) // 90% -> Z5 start
        assertEquals(1f, HeartRateZone.positionInGauge(200, 200)!!, 0.001f)   // 100% -> pegged
        assertEquals(1f, HeartRateZone.positionInGauge(212, 200)!!, 0.001f)   // >100% -> pegged

        assertFalse(HeartRateZone.isPeggedAtMax(199, 200))
        assertTrue(HeartRateZone.isPeggedAtMax(200, 200))
        assertTrue(HeartRateZone.isPeggedAtMax(208, 200))
        assertFalse(HeartRateZone.isPeggedAtMax(null, 200))
    }
}
