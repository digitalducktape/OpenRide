package dev.digitalducktape.openride.core.sensor

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackLinkTest {
    private val log = mutableListOf<String>()

    /** Opens unless [opens] is false; reads [good] times, then fails. */
    private inner class Fake(override val name: String, val opens: Boolean = true, var good: Int = 1) : BikeBoardLink {
        override fun open() {
            log += "$name open"
            if (!opens) throw IOException("$name won't open")
        }

        override fun read(): BikeMetrics {
            if (good-- <= 0) throw IOException("$name is silent")
            return BikeMetrics.ZERO.copy(cadenceRpm = if (name == "board") 80 else 70)
        }

        override fun close() {
            log += "$name close"
        }
    }

    @Test
    fun `a board that answers is the only thing used`() {
        val link = FallbackLink(Fake("board", good = 3), Fake("workout"))
        link.open()
        repeat(3) { assertEquals(80, link.read().cadenceRpm) }
        assertEquals("board", link.name)
        assertEquals(listOf("board open"), log)
    }

    @Test
    fun `a silent board is closed before the workout numbers are used`() {
        val link = FallbackLink(Fake("board", good = 0), Fake("workout"))
        link.open()
        assertEquals(70, link.read().cadenceRpm)
        assertEquals("workout", link.name)
        assertEquals(listOf("board open", "board close", "workout open"), log)
    }

    @Test
    fun `a board that can't be opened falls back too`() {
        val link = FallbackLink(Fake("board", opens = false), Fake("workout"))
        link.open()
        assertEquals(70, link.read().cadenceRpm)
    }

    @Test
    fun `when both fail the reader hears both reasons`() {
        val link = FallbackLink(Fake("board", good = 0), Fake("workout", opens = false))
        link.open()
        val e = assertThrows(IOException::class.java) { link.read() }
        assertTrue(e.message, "workout won't open" in e.message!! && "board is silent" in e.message!!)
        link.close()
        assertTrue(log.containsAll(listOf("board close", "workout close")))
    }
}
