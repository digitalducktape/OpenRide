package dev.digitalducktape.openride.ui.ride

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnimationClockTest {
    private class FixedScale(override val scaleFactor: Float) : MotionDurationScale

    @Test
    fun `emits at about 30 fps on 60 Hz vsyncs and stops awaiting frames when done`() = runTest {
        val frames = BroadcastFrameClock()
        val emitted = mutableListOf<Float>()
        val job = launch(frames + FixedScale(1f)) {
            animateAt30Fps(1.0f) { emitted += it }
        }
        // Pump 60 Hz frames (~16.667 ms each) for 1.5 s.
        var nowNs = 0L
        repeat(90) {
            delay(16)
            nowNs += 16_666_667L
            frames.sendFrame(nowNs)
        }
        job.join()

        assertEquals(0f, emitted.first(), 0.0001f)
        assertEquals(1.0f, emitted.last(), 0.0001f)
        // ~30 emitted frames over 1.0 s (60 vsyncs), well below 60 and well above 20.
        assertTrue("expected ~30 frames, got ${emitted.size}", emitted.size in 28..33)
        assertFalse("idle clock must not keep awaiting vsyncs", frames.hasAwaiters)
    }

    @Test
    fun `snaps straight to the end when animations are disabled`() = runTest {
        val frames = BroadcastFrameClock()
        val emitted = mutableListOf<Float>()
        val job = launch(frames + FixedScale(0f)) {
            animateAt30Fps(2.5f) { emitted += it }
        }
        job.join()

        assertEquals(listOf(2.5f), emitted)
        assertFalse(frames.hasAwaiters)
    }

    @Test
    fun `scales elapsed time with MotionDurationScale`() = runTest {
        val frames = BroadcastFrameClock()
        val emitted = mutableListOf<Float>()
        val job = launch(frames + FixedScale(0.5f)) {
            animateAt30Fps(1.0f) { emitted += it }
        }
        var nowNs = 0L
        // 0.5x duration scale -> finishes in 0.5 s wall time (~30 vsyncs, ~15 emitted frames).
        repeat(40) {
            delay(16)
            nowNs += 16_666_667L
            frames.sendFrame(nowNs)
        }
        job.join()

        assertEquals(1.0f, emitted.last(), 0.0001f)
        assertTrue("expected ~15 frames at 0.5x scale, got ${emitted.size}", emitted.size in 14..18)
        assertFalse(frames.hasAwaiters)
    }
}
