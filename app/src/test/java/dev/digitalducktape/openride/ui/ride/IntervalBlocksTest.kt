package dev.digitalducktape.openride.ui.ride

import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalBlocksTest {
    private val workouts = IntervalWorkout.PRESETS.map { it.second } +
        IntervalWorkout(warmUpSec = 0, rounds = 1, hardSec = 10, recoverySec = 10, cooldownSec = 0) +
        IntervalWorkout(warmUpSec = 60, rounds = 20, hardSec = 1_200, recoverySec = 1_200, cooldownSec = 1_800)

    @Test
    fun `the blocks cover the workout from its first second to its last, with no holes`() = workouts.forEach { workout ->
        val blocks = BlockProfile.blocks(workout)
        assertEquals(0f, blocks.first().startSec, 0.01f)
        assertEquals(workout.totalSec.toFloat(), blocks.last().endSec, 0.01f)
        blocks.zipWithNext { a, b -> assertEquals(a.endSec, b.startSec, 0.01f) }
        assertEquals(workout.segments.indices.toList(), blocks.map { it.segment }.distinct())
        assertTrue(blocks.all { it.endSec > it.startSec })
    }

    @Test
    fun `hard parts stand tallest, and the warm-up builds while the cooldown winds down`() = workouts.forEach { workout ->
        val heights = BlockProfile.blocks(workout).groupBy({ workout.segments[it.segment].kind }, { it.height })
        assertTrue(heights.getValue(IntervalKind.Hard).all { it == 1f })
        assertTrue(heights.filterKeys { it != IntervalKind.Hard }.values.flatten().all { it < 0.5f })
        heights[IntervalKind.WarmUp]?.let { assertEquals(it.sorted(), it) }
        heights[IntervalKind.Cooldown]?.let { assertEquals(it.sortedDescending(), it) }
    }

    @Test
    fun `the line under the part's name says what it asks for and what follows`() {
        val workout = IntervalWorkout.FourByFour
        fun ask(sec: Int) = IntervalLabels.ask(workout.cueAt(sec)!!)
        assertEquals("Easy, building, then 4 min hard", ask(0))
        assertEquals("Effort 8–9 / 10, then 3 min recovery", ask(700))
        assertEquals("Easy, last part", ask(workout.totalSec - 1))
    }

    @Test
    fun `the cadence bar keeps the marker on it`() {
        assertEquals(0f, CadenceScale.at(0), 0f)
        assertEquals(0.5f, CadenceScale.at(90), 0f)
        assertEquals(1f, CadenceScale.at(140), 0f)
    }
}
