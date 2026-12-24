package dev.digitalducktape.openride.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

/** Sizes are the bike's: a 1920 x 1008 screen, the row 742 x 176 and the full card 840 x 614. */
class OverlaySpotTest {
    private fun row(x: Int, y: Int) = OverlaySpot(x, y, 742, 176)
    private fun OverlaySpot.asRow() = place(742, 176, 1920, 1008)
    private fun OverlaySpot.asFull() = place(840, 614, 1920, 1008)

    @Test
    fun `a card in a corner grows away from it`() {
        assertEquals("bottom right", 1070 to 394, row(1168, 832).asFull())
        assertEquals("bottom left", 10 to 394, row(10, 832).asFull())
        assertEquals("top right", 1044 to 36, row(1142, 36).asFull())
        assertEquals("top left", 10 to 36, row(10, 36).asFull())
    }

    @Test
    fun `wherever it was put, the row comes back there after the full card`() {
        for (x in 0..1178 step 19) for (y in 0..832 step 16) {
            val spot = row(x, y)
            val (fullX, fullY) = spot.asFull()
            assertEquals("full card from $x, $y stays on screen", true, fullX in 0..1080 && fullY in 0..394)
            assertEquals(x to y, spot.asRow())
        }
    }

    @Test
    fun `a full card dropped in a corner collapses into that corner`() {
        assertEquals(1178 to 832, OverlaySpot(1080, 394, 840, 614).asRow())
        assertEquals(0 to 832, OverlaySpot(0, 394, 840, 614).asRow())
    }

    @Test
    fun `a saved spot keeps the size it was dropped at, and one never moved starts in its corner`() {
        fun RideOverlayPrefs.now() = spot(unplacedX = 1142, unplacedY = 36, width = 742, height = 176)
        assertEquals(OverlaySpot(1080, 394, 840, 614), RideOverlayPrefs(x = 1080, y = 394, width = 840, height = 614).now())
        assertEquals("never moved", row(1142, 36), RideOverlayPrefs().now())
    }

    @Test
    fun `a spot saved before sizes were brings the row back to it, whichever card shows first`() {
        for (y in listOf(0, 198, 300, 394, 600, 832)) {
            val spot = RideOverlayPrefs(x = 1168, y = y).spot(unplacedX = 0, unplacedY = 0, width = 840, height = 614)
            assertEquals(1080 to minOf(y, 394), spot.asFull())
            assertEquals(1168 to y, spot.asRow())
        }
    }

    @Test
    fun `a card bigger than the screen starts at its top left`() {
        assertEquals(0 to 0, row(1168, 832).place(2000, 1100, 1920, 1008))
    }
}
