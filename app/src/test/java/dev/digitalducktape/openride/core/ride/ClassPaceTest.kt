package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.RideSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClassPaceTest {

    /** A take at [watts], with the class at each of [classSecs] in turn. */
    private fun take(classSecs: Iterable<Int?>, watts: Int) = classSecs.mapIndexed { t, sec ->
        RideSample(rideId = 1, tSec = t, cadence = 80, resistance = 40, power = watts, classSec = sec)
    }

    /** Rides [samples] against [best], and returns the lead at the end of them. */
    private fun lead(best: List<RideSample>, samples: List<RideSample>): Double? {
        val effort = ClassEffort()
        samples.forEach { effort.add(it.classSec, it.power) }
        return ClassPace.of(best)!!.leadKj(LiveAggregates(classSec = effort.second, classOutputKj = effort.joules / 1000.0))
    }

    @Test
    fun `the lead is the difference in output at the same point of the class`() {
        val best = take(0 until 600, watts = 200)
        assertEquals(0.0, lead(best, take(0 until 300, watts = 200))!!, 0.001)
        assertEquals(6.0, lead(best, take(0 until 300, watts = 220))!!, 0.001)
        assertEquals(-6.0, lead(best, take(0 until 300, watts = 180))!!, 0.001)
    }

    @Test
    fun `time the video stood still changes nothing, on either side`() {
        val smooth = take(0 until 300, watts = 200)
        val withAds = take(List(30) { null } + (0 until 100) + List(60) { null } + (100 until 300), watts = 200)
        assertEquals(0.0, lead(smooth, withAds)!!, 0.001)
        assertEquals(0.0, lead(withAds, smooth)!!, 0.001)
    }

    @Test
    fun `skipping ahead costs the output that was skipped`() {
        val best = take(0 until 600, watts = 200)
        assertEquals(-40.0, lead(best, take((0 until 100) + (300 until 400), watts = 200))!!, 0.001)
        // And a best that skipped is easy to beat from there on.
        val skipped = take((0 until 100) + (300 until 600), watts = 200)
        assertEquals(20.0, lead(skipped, take(0 until 200, watts = 200))!!, 0.001)
        assertEquals(40.0, lead(skipped, take(0 until 400, watts = 200))!!, 0.001)
    }

    @Test
    fun `a stretch played again counts once`() {
        val best = take(0 until 600, watts = 200)
        val replayed = (0 until 200) + (100 until 198) + (198 until 300)
        // Only 197, 198 and 199 count twice: the slack an estimated place needs.
        assertEquals(0.6, lead(best, take(replayed, watts = 200))!!, 0.001)
    }

    @Test
    fun `an uneven clock doesn't lose output`() {
        // The place is estimated between reports, so a second can repeat and the next be missed.
        val best = take(0 until 600, watts = 200)
        val uneven = (0 until 300).map { if (it % 7 == 3) it - 1 else it }
        assertEquals(0.0, lead(best, take(uneven, watts = 200))!!, 0.001)
    }

    @Test
    fun `a best that left before the end is raced on its total from there`() {
        val best = take(0 until 550, watts = 200)
        assertEquals(10.0, lead(best, take(0 until 600, watts = 200))!!, 0.001)
    }

    @Test
    fun `there is no race before the class plays, or against a ride that didn't record its place`() {
        assertNull(lead(take(0 until 600, watts = 200), take(List(5) { null }, watts = 200)))
        assertNull(ClassPace.of(take(List(600) { null }, watts = 200)))
        assertNull(ClassPace.of(emptyList()))
    }
}
