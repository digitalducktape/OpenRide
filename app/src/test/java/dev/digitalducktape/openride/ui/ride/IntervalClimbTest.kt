package dev.digitalducktape.openride.ui.ride

import dev.digitalducktape.openride.core.ride.IntervalKind
import dev.digitalducktape.openride.core.ride.IntervalWorkout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalClimbTest {
    private val workouts = IntervalWorkout.PRESETS.map { it.second } +
        IntervalWorkout(warmUpSec = 0, rounds = 1, hardSec = 10, recoverySec = 10, cooldownSec = 0) +
        IntervalWorkout(warmUpSec = 60, rounds = 20, hardSec = 1_200, recoverySec = 1_200, cooldownSec = 1_800)

    @Test
    fun `the ridge is one unbroken line from the workout's first second to its last`() = workouts.forEach { workout ->
        val ridges = ClimbProfile.ridges(workout)
        assertEquals(workout.segments.size, ridges.size)
        assertEquals(0f, ridges.first().first().sec, 0.01f)
        assertEquals(workout.totalSec.toFloat(), ridges.last().last().sec, 0.01f)
        ridges.zipWithNext { a, b -> assertEquals(a.last(), b.first()) }
        assertTrue(ridges.flatten().all { it.height in 0f..1f })
    }

    @Test
    fun `hard parts only climb and recoveries only descend`() = workouts.forEach { workout ->
        ClimbProfile.ridges(workout).zip(workout.segments).forEach { (points, segment) ->
            points.zipWithNext { a, b ->
                if (segment.kind == IntervalKind.Hard) assertTrue(b.height > a.height)
                if (segment.kind == IntervalKind.Recovery) assertTrue(b.height < a.height)
            }
        }
    }

    @Test
    fun `the flag stands on the ridge`() {
        val workout = IntervalWorkout.FourByFour
        val ridges = ClimbProfile.ridges(workout)
        ridges.flatten().forEach { assertEquals(it.height, ClimbProfile.heightAt(ridges, it.sec), 0.001f) }
        val foot = workout.segments.first { it.kind == IntervalKind.Hard }
        assertTrue(ClimbProfile.heightAt(ridges, foot.endSec - 5f) > ClimbProfile.heightAt(ridges, foot.startSec + 5f))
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
