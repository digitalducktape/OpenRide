package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.ui.ride.banner
import dev.digitalducktape.openride.ui.ride.detail
import dev.digitalducktape.openride.ui.ride.headline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewRecordTest {
    private fun words(kj: Double, classBest: Double?, lengthBest: Double?) =
        NewRecord.of(kj, classBest, lengthBest)?.let { "${it.headline} ${it.detail("30 min")}" }

    @Test
    fun `says which bests were beaten, and by how much`() {
        assertEquals("New personal record! 4 kJ more than your best on this class", words(160.0, 156.0, 170.0))
        assertEquals("New personal record! 10 kJ more than your best on any 30 min ride", words(160.0, null, 150.0))
        assertEquals("Two new personal records! +10 kJ on this class · +4 kJ on any 30 min ride", words(160.0, 150.0, 156.0))
        assertEquals("New personal record! 0.4 kJ more than your best on this class", words(4.8, 4.4, 9.0))
    }

    @Test
    fun `a Just Ride is called what it is, and only the best of a length gets the plane`() {
        val both = NewRecord(160.0, overClass = 10.0, overLength = 4.0)
        assertEquals("+10 kJ on Just Ride · +4 kJ on any 30 min ride", both.detail("30 min", justRide = true))
        assertEquals("10 kJ more than your best 25 min Just Ride", both.copy(overLength = null).detail("25 min", justRide = true))
        assertEquals("YOUR BEST 30 MIN RIDE EVER!", both.banner("30 min"))
        assertNull(both.copy(overLength = null).banner("30 min"))
    }

    @Test
    fun `level, behind, or with nothing to beat is no record`() {
        assertNull(words(160.0, 160.0, 170.0))
        assertNull(words(160.04, 160.0, null))
        assertNull(words(150.0, 156.0, 170.0))
        assertNull(words(160.0, null, null))
    }

    @Test
    fun `a take that is also the best of its length races once, and beating it is both records`() {
        val finish = RaceStandings(listOf(Racer.YOU, Racer.THIS_CLASS), mapOf(Racer.YOU to 160.0, Racer.THIS_CLASS to 156.0), mapOf(Racer.THIS_CLASS to 156.0))
        assertEquals(NewRecord(160.0, overClass = 4.0, overLength = 4.0), finish.record)
        val both = finish.copy(finalKj = mapOf(Racer.THIS_CLASS to 156.0, Racer.LENGTH_BEST to 163.0))
        assertEquals(NewRecord(160.0, overClass = 4.0, overLength = null), both.record)
    }

    @Test
    fun `the first ride back after a reset is a record, and says what it set`() {
        fun back(old: Double?, oldLength: Double?, lengthBest: Double? = null) = NewRecord.of(150.0, null, lengthBest, old, oldLength)

        val both = back(old = 190.0, oldLength = 270.0)!!
        assertEquals("Two new personal records!", both.headline)
        assertEquals("Your new best on this class and any 30 min ride", both.detail("30 min"))
        assertEquals("Your new best on a 30 min Just Ride and any 30 min ride", both.detail("30 min", justRide = true))
        assertEquals("Your new best on any 30 min ride", back(old = null, oldLength = 270.0)!!.detail("30 min"))
        assertEquals("Your new best on this class", back(old = 190.0, oldLength = 270.0, lengthBest = 200.0)!!.detail("30 min"))
        assertEquals("Your new best on this class · +10 kJ on any 30 min ride", back(old = 190.0, oldLength = 270.0, lengthBest = 140.0)!!.detail("30 min"))
        assertNull("a class and length they never rode", back(old = null, oldLength = null))
    }

    @Test
    fun `the plane only says ever when it is`() {
        assertEquals("YOUR NEW 30 MIN RECORD!", NewRecord.of(150.0, null, null, null, 270.0)!!.banner("30 min"))
        assertEquals("YOUR BEST 30 MIN RIDE EVER!", NewRecord.of(280.0, null, 150.0, null, 270.0)!!.banner("30 min"))
    }
}
