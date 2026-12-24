package dev.digitalducktape.openride.ui.ride

import androidx.compose.ui.geometry.Offset
import kotlin.math.IEEErem
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrownPoseTest {
    private fun frames(seed: Int) = CrownFlight(Random(seed)).let { flight -> (0..750).map { crownPose(it / 100f, flight) } }
    private val frames = frames(seed = 1)
    private val happy = frames.drop(216)

    @Test
    fun `it pops once, and ends upright at its own size`() {
        assertEquals(CrownPose(), frames.last())
        assertEquals("the pop", 1.6f, frames.maxOf { it.size }, 0.05f)
        assertTrue("only the pop makes it bigger", happy.all { it.size == 1f })
    }

    @Test
    fun `it flies in spinning, from another place every time and never from above`() {
        val flights = (1..50).map(::frames)
        assertTrue("starts out of sight", flights.all { abs(it.first().away.getDistance() - 1f) < 0.001f })
        assertTrue("from both sides", flights.any { it.first().away.x < -0.8f } && flights.any { it.first().away.x > 0.8f })
        assertTrue("and from below", flights.any { it.first().away.y > 0.9f } && flights.all { it.first().away.y > -0.3f })
        assertTrue("a full turn at least", flights.all { abs(it.first().tilt) >= 360f })
        assertTrue("and is in its place, upright, to shake", flights.all { it[95].away == Offset.Zero && abs(it[95].tilt) < 1f })
    }

    @Test
    fun `it hops to both sides, squished on the ground and stretched on its way`() {
        assertTrue(happy.minOf { it.side } < -0.15f && happy.maxOf { it.side } > 0.15f)
        assertTrue("squished", happy.minOf { it.tall } < 0.7f)
        assertTrue("stretched", happy.maxOf { it.tall } > 1.2f)
        assertTrue("never flat in the air", happy.filter { it.hop > 0.05f }.all { it.tall > 0.9f })
        assertTrue("wider when shorter", happy.all { (it.scaleX > 1f) == (it.scaleY < 1f) || abs(it.tall - 1f) < 0.001f })
        assertTrue("calmer at the end", happy.takeLast(300).maxOf { it.hop } < happy.maxOf { it.hop })
    }

    /** Once around is no change. */
    private fun turn(degrees: Float) = degrees.IEEErem(360f)

    @Test
    fun `it twirls once as it pops, the way it came spinning in`() = (1..20).forEach { seed ->
        val poses = frames(seed)
        fun turned(from: Int, to: Int) = (from until to).sumOf { turn(poses[it + 1].tilt - poses[it].tilt).toDouble() }
        assertEquals("once around", 360.0, abs(turned(155, 215)), 1.0)
        assertTrue("the same way", turned(155, 215) * turned(0, 60) > 0)
    }

    @Test
    fun `it never jumps from one place or shape to another`() = (1..20).flatMap { frames(it).zipWithNext() }.forEachIndexed { i, (a, b) ->
        assertTrue("size at $i", abs(a.size - b.size) < 0.12f)
        assertTrue("shape at $i: ${a.tall} ${b.tall}", abs(a.tall - b.tall) < 0.16f)
        assertTrue("tilt at $i", abs(turn(a.tilt - b.tilt)) < 25f)
        assertTrue("points at $i: ${a.flop} ${b.flop}", abs(a.flop - b.flop) < 0.08f)
        assertTrue("place at $i", (a.away - b.away).getDistance() < 0.05f && abs(a.side - b.side) < 0.02f && abs(a.hop - b.hop) < 0.08f)
    }
}
