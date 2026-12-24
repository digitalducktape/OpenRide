package dev.digitalducktape.openride.ui.ride

import androidx.compose.runtime.BroadcastFrameClock
import dev.digitalducktape.openride.core.ride.Bowl
import dev.digitalducktape.openride.core.ride.Cheer
import dev.digitalducktape.openride.core.ride.JouleNews
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JouleStageTest {
    private val news = Channel<JouleNews>(Channel.UNLIMITED)

    private fun ride(kj: Int, cheer: Cheer? = null) = news.trySend(JouleNews(Bowl(kj / 100f, kj), cheer))

    /** Runs [stage] on frames of virtual time and lists what he does. */
    private fun TestScope.acts(stage: JouleStage, hello: Cheer? = null): List<Act> {
        val frames = BroadcastFrameClock()
        val acts = mutableListOf<Act>()
        backgroundScope.launch(frames) { stage.follow(news.receiveAsFlow()) { hello } }
        backgroundScope.launch {
            while (true) {
                delay(16)
                frames.sendFrame(currentTime * 1_000_000)
                stage.act?.let { if (acts.lastOrNull() !== it) acts += it }
            }
        }
        return acts
    }

    @Test
    fun `every kilojoule drops in as it is earned, and what was there already stays`() = runTest {
        val acts = acts(JouleStage(), hello = Cheer("Hi, I'm Joule!", ""))
        ride(40)
        delay(5_000)
        ride(41)
        delay(3_000)
        ride(44)
        delay(3_000)
        assertEquals(listOf(Act.Kind.ARRIVE, Act.Kind.SNACK, Act.Kind.SNACK), acts.map { it.kind })
        assertEquals("Hi, I'm Joule!", acts[0].cheer?.title)
        assertEquals(listOf(0, 1, 3), acts.map { it.snack })
    }

    @Test
    fun `a cheer comes first, with what was earned until then, and he goes on eating after it`() = runTest {
        val acts = acts(JouleStage())
        ride(98)
        delay(2_000)
        ride(99)
        delay(200)
        ride(100, Cheer("100 kJ!", ""))
        delay(1_000)
        ride(101)
        delay(12_000)
        assertEquals(listOf(Act.Kind.ARRIVE, Act.Kind.SNACK, Act.Kind.CHEER, Act.Kind.SNACK), acts.map { it.kind }.take(4))
        assertEquals("nothing is lost or counted twice", 1, acts[3].snack)
    }

    @Test
    fun `he blinks when nothing happens`() = runTest {
        val acts = acts(JouleStage())
        ride(10)
        delay(9_000)
        assertEquals(listOf(Act.Kind.ARRIVE, Act.Kind.BLINK), acts.map { it.kind })
    }

    @Test
    fun `during a class he only shows up to cheer`() = runTest {
        val stage = JouleStage(stays = false)
        val acts = acts(stage)
        ride(10)
        ride(11)
        delay(9_000)
        assertEquals(emptyList<Act>(), acts)
        ride(12, Cheer("Class record!", "", Cheer.Mood.WILD))
        delay(3_000)
        assertEquals("Class record!", stage.act?.cheer?.title)
        delay(6_000)
        assertNull(stage.act)
    }
}
