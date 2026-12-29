package dev.digitalducktape.openride.core.ride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntervalWorkoutTest {
    private val w = IntervalWorkout.FourByFour

    @Test
    fun `the 4x4 is 45 minutes in ten parts`() {
        assertEquals(45 * 60, w.totalSec)
        assertEquals(10, w.segments.size)
        assertEquals(listOf(1, 2, 3, 4), w.segments.filter { it.kind == IntervalKind.Hard }.map { it.round })
    }

    @Test
    fun `cues change exactly on the boundary and end with the workout`() {
        assertEquals(600, w.cueAt(0)!!.remainingSec)
        assertEquals(1, w.cueAt(599)!!.remainingSec)
        val hard = w.cueAt(600)!!
        assertEquals(IntervalKind.Hard to 240, hard.segment.kind to hard.remainingSec)
        assertEquals(IntervalKind.Recovery, hard.next!!.kind)
        assertNull(w.cueAt(2_699)!!.next)
        assertNull(w.cueAt(2_700))
    }

    @Test
    fun `beeps count down three, then mark every change and the end`() {
        assertEquals(
            listOf(null, IntervalBeep.Countdown, IntervalBeep.Countdown, IntervalBeep.Countdown, IntervalBeep.Change, null),
            (596..601).map(w::beepAt),
        )
        assertEquals(IntervalBeep.Change, w.beepAt(2_700))
        assertNull(w.beepAt(2_701))
        assertNull(w.beepAt(0))
        assertEquals(10, (0..3_000).count { w.beepAt(it) == IntervalBeep.Change })
        assertEquals(30, (0..3_000).count { w.beepAt(it) == IntervalBeep.Countdown })
    }

    @Test
    fun `skip and back move by whole parts`() {
        assertEquals(600, w.skipForward(10))
        assertEquals(2_700, w.skipForward(2_500))
        assertEquals(600, w.skipBack(700))
        assertEquals(0, w.skipBack(603))
        assertEquals(0, w.skipBack(3))
        assertEquals(2_280, w.skipBack(2_800))
    }

    @Test
    fun `a zero-length part is left out`() {
        val short = w.copy(warmUpSec = 0, cooldownSec = 0)
        assertEquals(8, short.segments.size)
        assertEquals(IntervalKind.Hard, short.cueAt(0)!!.segment.kind)
    }
}
