package dev.digitalducktape.openride.core.ride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassRaceTest {
    private val second = ClassEffort()

    /** Both rivals ride evenly over a 1000-second class: the length's best at 200 W, this class's at 150 W. */
    private fun race(vararg rivals: Pair<Racer, Double> = arrayOf(Racer.LENGTH_BEST to 200.0, Racer.THIS_CLASS to 150.0)) =
        ClassRace(rivals.associate { (racer, kj) -> racer to ClassPace.even(kj, lengthSec = 1000) })

    private fun ClassRace.ride(sec: Int, watts: Int): RaceStandings {
        var standings: RaceStandings? = null
        repeat(sec) {
            second.add((second.second ?: -1) + 1, watts)
            standings = tick(LiveAggregates(classSec = second.second, classOutputKj = second.joules / 1000.0))
        }
        return standings!!
    }

    @Test
    fun `everyone's kJ is what they had at this second of the class`() {
        val standings = race().ride(sec = 100, watts = 180)

        assertEquals(20.0, standings.kj.getValue(Racer.LENGTH_BEST), 0.001)
        assertEquals(18.0, standings.kj.getValue(Racer.YOU), 0.001)
        assertEquals(15.0, standings.kj.getValue(Racer.THIS_CLASS), 0.001)
        assertEquals(listOf(Racer.LENGTH_BEST, Racer.YOU, Racer.THIS_CLASS), standings.order)
        assertEquals(Racer.LENGTH_BEST, standings.target)
        assertEquals(2.0, standings.gapKj(Racer.LENGTH_BEST), 0.001)
        assertEquals("what they finished on", mapOf(Racer.LENGTH_BEST to 200.0, Racer.THIS_CLASS to 150.0), standings.finalKj)
    }

    @Test
    fun `an even pace ends on the whole output`() {
        val pace = ClassPace.even(200.0, lengthSec = 1000)
        assertEquals(0.0, pace.leadKj(LiveAggregates(classSec = 999, classOutputKj = 200.0))!!, 0.001)
        assertEquals(0.0, pace.leadKj(LiveAggregates(classSec = 1000, classOutputKj = 200.0))!!, 0.001)
    }

    @Test
    fun `a pass waits until the lead has lasted, and is celebrated once`() {
        val race = race(Racer.THIS_CLASS to 150.0)
        race.ride(sec = 40, watts = 100) // 2 kJ behind
        val level = race.ride(sec = 20, watts = 250)
        assertFalse(level.leading)
        assertFalse(race.ride(sec = 2, watts = 250).leading)

        val passed = race.ride(sec = 1, watts = 250)
        assertTrue(passed.leading)
        assertEquals(1, passed.passes)
        assertEquals(1, race.ride(sec = 60, watts = 250).passes)
    }

    @Test
    fun `swapping places back and forth isn't celebrated`() {
        val race = race(Racer.THIS_CLASS to 150.0)
        race.ride(sec = 10, watts = 200)
        repeat(4) {
            assertFalse(race.ride(sec = 6, watts = 0).leading)
            val back = race.ride(sec = 10, watts = 400)
            assertTrue(back.leading)
            assertEquals(0, back.passes)
            // Back to a 0.5 kJ lead.
            while (race.ride(sec = 1, watts = 0).let { -it.gapKj(Racer.THIS_CLASS) } > 0.5) Unit
        }
    }

    @Test
    fun `gaining means closing on the next one up, and says nothing when losing ground`() {
        val race = race()
        assertFalse("behind and slower", race.ride(sec = 60, watts = 160).gaining)
        assertFalse("within the noise", race.ride(sec = 10, watts = 205).gaining)
        assertTrue(race.ride(sec = 10, watts = 240).gaining)
        assertFalse("eased off", race.ride(sec = 10, watts = 160).gaining)
    }

    @Test
    fun `in front, gaining is pulling clear, until the race is well won`() {
        val race = race(Racer.THIS_CLASS to 150.0)
        assertTrue(race.ride(sec = 20, watts = 250).gaining) // 2 kJ clear
        assertFalse(race.ride(sec = 60, watts = 250).gaining) // 8 kJ clear
    }

    @Test
    fun `there is no race before the class plays, or with nobody in it`() {
        assertNull(race().tick(LiveAggregates()))
        assertNull(ClassRace(emptyMap()).tick(LiveAggregates(classSec = 5, classOutputKj = 1.0)))
    }

    @Test
    fun `after a reset there is nobody to race, but a record to set`() {
        val race = ClassRace(emptyMap(), oldBests = mapOf(Racer.THIS_CLASS to 150.0, Racer.LENGTH_BEST to 200.0))
        assertNull("the class isn't playing yet", race.tick(LiveAggregates()))

        val finish = race.ride(sec = 100, watts = 100)
        assertFalse(finish.racing)
        assertFalse(finish.gaining)
        assertEquals(0, finish.passes)
        assertEquals(NewRecord(10.0, overClass = 10.0, overLength = 10.0, bestEver = false), finish.record)
        assertNull("nobody to race and no reset", ClassRace(emptyMap()).tick(LiveAggregates(classSec = 5, classOutputKj = 1.0)))
    }
}
