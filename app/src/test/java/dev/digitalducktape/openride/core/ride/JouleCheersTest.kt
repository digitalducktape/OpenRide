package dev.digitalducktape.openride.core.ride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JouleCheersTest {
    /** The minute of each visit and what it is about, over a ride at a steady [watts]. */
    private fun visits(goal: RideGoal, minutes: Int, watts: Int, from: Int = 0, bests: List<Best> = emptyList()): List<Pair<Int, String>> {
        val joule = JouleCheers(goal, bests)
        return (from..minutes * 60).mapNotNull { sec -> joule.tick(sec, sec * watts / 1000.0).cheer?.let { sec / 60 to it.title } }
    }

    @Test
    fun `a time goal has a few visits, never close together`() {
        assertEquals(listOf(10 to "Halfway!", 15 to "5 minutes left!", 20 to "You did it!"), visits(RideGoal.Duration(20 * 60), 25, 150))
        assertEquals(
            listOf(8 to "100 kJ!", 15 to "Halfway!", 25 to "5 minutes left!", 30 to "You did it!"),
            visits(RideGoal.Duration(30 * 60), 30, 200),
        )
        assertEquals("100 kJ comes 4 minutes before halfway", listOf(15, 25, 30), visits(RideGoal.Duration(30 * 60), 30, 150).map { it.first })
        assertEquals(listOf(11, 30, 55, 60), visits(RideGoal.Duration(60 * 60), 60, 150).map { it.first })
        assertEquals("a short one", listOf(5 to "You did it!"), visits(RideGoal.Duration(5 * 60), 5, 150))
    }

    @Test
    fun `without a goal it's every 100 kJ, four times at most`() {
        assertEquals(listOf(11 to "100 kJ!", 22 to "200 kJ!", 33 to "300 kJ!", 44 to "400 kJ!"), visits(RideGoal.None, 90, 150))
        assertEquals("a strong rider's come less than 5 minutes apart", listOf("100 kJ!", "300 kJ!"), visits(RideGoal.None, 15, 400).map { it.second })
    }

    @Test
    fun `an output goal counts its own kilojoules`() {
        assertEquals(listOf(16 to "Halfway!", 33 to "You did it!"), visits(RideGoal.Output(300.0), 60, 150))
    }

    @Test
    fun `what was passed before the screen opened is not made up for`() {
        assertEquals(listOf(25, 30), visits(RideGoal.Duration(30 * 60), 30, 200, from = 16 * 60).map { it.first })
        assertNull(JouleCheers(RideGoal.None).tick(900, 250.0).cheer)
    }

    @Test
    fun `the bowl fills up with the ride, and in the end runs over`() {
        fun full(goal: RideGoal, sec: Int, kj: Double) = JouleCheers(goal).tick(sec, kj).bowl.full
        assertEquals(0.25f, full(RideGoal.None, 600, 100.0), 0.01f)
        assertEquals(1.2f, full(RideGoal.None, 9_000, 900.0), 0.01f)
        assertEquals(0.5f, full(RideGoal.Duration(1_200), 600, 10.0), 0.01f)
        assertEquals(0.75f, full(RideGoal.Output(200.0), 600, 150.0), 0.01f)
    }

    @Test
    fun `a best within reach brings him to watch, and passing it to celebrate`() {
        val ride = RideGoal.Duration(30 * 60)
        fun against(kj: Double, minutes: Int = 30) = visits(ride, minutes, 150, bests = listOf(Best(kj, "30 min")))
        assertEquals(listOf(15 to "Halfway!", 26 to "10 kJ to go!", 28 to "30 min record!", 30 to "You did it!"), against(252.0))
        assertEquals("falling short is never mentioned", listOf(15, 30), against(290.0).map { it.first })
        assertEquals("too late to make it", listOf(15, 30), against(274.0).map { it.first })
        assertEquals("riding on after the time is up", listOf(15, 30), against(290.0, minutes = 40).map { it.first })
        assertEquals("passed as the ride ends, which has its own celebration", listOf(15, 28, 30), against(269.4).map { it.first })
    }

    @Test
    fun `two bests are passed one after the other, and nearly level ones together`() {
        fun against(vararg kj: Double) = visits(RideGoal.Duration(30 * 60), 30, 150, bests = listOf(Best(kj[0], "Just Ride"), Best(kj[1], "30 min"))).map { it.second }
        assertEquals(listOf("Halfway!", "10 kJ to go!", "Just Ride record!", "10 kJ to go!", "30 min record!", "You did it!"), against(220.0, 250.0))
        assertEquals("no time to catch his breath", listOf("Halfway!", "10 kJ to go!", "Just Ride record!", "30 min record!", "You did it!"), against(238.0, 250.0))
        assertEquals(listOf("Halfway!", "10 kJ to go!", "30 min record!", "You did it!"), against(245.0, 250.0))
    }

    @Test
    fun `during a class he only comes for the records`() {
        val joule = JouleCheers(RideGoal.Duration(30 * 60), listOf(Best(250.0, "Class")), routine = false)
        assertEquals(listOf("10 kJ to go!", "Class record!"), (0..30 * 60).mapNotNull { joule.tick(it, it * 0.15).cheer?.title })
    }

    @Test
    fun `a full bowl is the next best to beat, and beating it runs over`() {
        val joule = JouleCheers(RideGoal.Duration(30 * 60), listOf(Best(200.0, "Just Ride"), Best(252.0, "30 min")))
        val news = (0..30 * 60).map { joule.tick(it, it * 0.15) }
        fun at(kj: Int) = news.first { it.bowl.kj == kj }.bowl
        assertEquals(0.5f, at(100).full, 0.01f)
        assertEquals(0.995f, at(199).full, 0.01f)
        assertEquals("a bigger bowl, for the next one", Bowl(210 / 252f, 210, bigger = true), at(210).run { copy(full = 210 / 252f) })
        assertEquals(210 / 252f, at(210).full, 0.01f)
        assertEquals(1.2f, at(260).full, 0.01f)
        val records = news.filter { it.cheer?.mood == Cheer.Mood.WILD }
        assertEquals("the one that was being filled is the one that runs over", listOf(false, true), records.map { it.bowl.bigger })
        assertTrue(records.all { it.bowl.full > 1 })
    }

    @Test
    fun `a single best leaves its bowl running over`() {
        val joule = JouleCheers(RideGoal.Duration(30 * 60), listOf(Best(200.0, "Just Ride")))
        assertEquals(Bowl(1.2f, 270), (0..30 * 60).map { joule.tick(it, it * 0.15) }.last().bowl)
    }
}
