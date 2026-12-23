package dev.digitalducktape.openride.overlay

/**
 * Where the rider put the floating card, and its size then, in pixels. The card changes size
 * (row, full card, settings, a pinch) without changing its spot, so it always comes back to it.
 * A size of 0 is not known (saved by an earlier version): [x] and [y] then hold for any size.
 */
data class OverlaySpot(val x: Int, val y: Int, val width: Int, val height: Int) {

    /**
     * The top-left corner for a card of [newWidth] x [newHeight]: it grows and shrinks from the
     * screen edges the spot is nearest, so a card in a corner stays there, and is kept on screen.
     */
    fun place(newWidth: Int, newHeight: Int, screenWidth: Int, screenHeight: Int): Pair<Int, Int> =
        along(x, width, newWidth, screenWidth) to along(y, height, newHeight, screenHeight)

    private fun along(start: Int, size: Int, newSize: Int, screen: Int): Int {
        val nearFarEdge = size > 0 && start + size / 2 > screen / 2
        val anchored = if (nearFarEdge) start + size - newSize else start
        return anchored.coerceIn(0, (screen - newSize).coerceAtLeast(0))
    }
}
