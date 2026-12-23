package dev.digitalducktape.openride.core.ride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassPlaybackTrackerTest {
    private val tracker = ClassPlaybackTracker()

    @Test
    fun `an unopened class starts from the beginning with no mute choice`() {
        assertEquals(ClassPlayback("classAAAAAA", 0.0, null, null, ClassStage.PLAYING), tracker.bookmark("classAAAAAA"))
    }

    @Test
    fun `a second class opened during the ride leaves the first one's bookmark alone`() {
        tracker.setPosition("classAAAAAA", 886.0)
        tracker.setMuted("classAAAAAA", true)
        tracker.setPosition("classBBBBBB", 4.0)
        tracker.setStage("classBBBBBB", ClassStage.COMPLETE)

        assertEquals(ClassPlayback("classAAAAAA", 886.0, null, true), tracker.bookmark("classAAAAAA"))
        assertEquals(4.0, tracker.bookmark("classBBBBBB").positionSec, 0.0)
    }

    @Test
    fun `nonsense from the player never replaces a good value`() {
        tracker.setPosition("classAAAAAA", 886.0)
        tracker.setDuration("classAAAAAA", 1_800.0)

        listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0).forEach {
            tracker.setPosition("classAAAAAA", it)
            tracker.setDuration("classAAAAAA", it)
        }
        tracker.setDuration("classAAAAAA", 0.0)

        assertEquals(886.0, tracker.bookmark("classAAAAAA").positionSec, 0.0)
        assertEquals(1_800.0, tracker.bookmark("classAAAAAA").durationSec!!, 0.0)
    }

    @Test
    fun `only the newest player is heard, even when the old one is torn down after it arrives`() {
        val old = tracker.attachPlayer()
        assertTrue(tracker.owns(old))

        val new = tracker.attachPlayer()
        assertFalse(tracker.owns(old))
        tracker.detachPlayer(old)
        assertTrue(tracker.owns(new))

        tracker.detachPlayer(new)
        assertFalse(tracker.owns(new))
    }
}
