package dev.digitalducktape.openride.core.sensor

import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the built-in reader takes the board, keeps it and gives it back. */
@OptIn(ExperimentalCoroutinesApi::class)
class DirectBikeDataSourceTest {
    private val riding = BikeMetrics(cadenceRpm = 85, resistancePercent = 42, powerWatts = 153, speedMph = 18.2)

    /** Opens links that read [riding] until [failure] says otherwise, and records what happened. */
    private inner class Bench(scope: CoroutineScope, hasBoard: Boolean = true) {
        val events = mutableListOf<String>()
        val wanted = MutableStateFlow(true)
        var failure: IOException? = null
        var usbQuestions = 0

        val source = DirectBikeDataSource(scope, wanted, EmptyCoroutineContext) { mayAsk ->
            if (hasBoard) link(mayAsk) else null
        }

        private fun link(mayAsk: () -> Boolean) = object : BikeBoardLink {
            override val name = "fake"
            override fun open() {
                events += "open"
                (failure as? UsbPermissionNeeded)?.let { if (mayAsk()) usbQuestions++; throw it }
            }
            override fun read(): BikeMetrics = failure?.let { throw it } ?: riding
            override fun close() {
                events += "close"
            }
        }
    }

    @Test
    fun `opens the board and keeps reading`() = runTest {
        val bench = Bench(backgroundScope)
        bench.source.start()
        advanceTimeBy(500)

        assertEquals(listOf("open"), bench.events)
        assertEquals(ConnectionState.Connected, bench.source.connectionState.value)
        assertEquals(riding, bench.source.metrics.value)
        assertTrue("frames must keep coming", bench.source.framesReceived >= 9)
        assertNull(bench.source.bindFailure)
    }

    @Test
    fun `lets the board go in the background with no ride, and takes it back after`() = runTest {
        val bench = Bench(backgroundScope)
        bench.source.start()
        advanceTimeBy(200)
        bench.wanted.value = false
        advanceTimeBy(200)

        assertEquals("close", bench.events.last())
        assertEquals(ConnectionState.Unavailable, bench.source.connectionState.value)
        val frames = bench.source.framesReceived
        advanceTimeBy(60_000)
        assertEquals("nothing may be read while released", frames, bench.source.framesReceived)

        bench.events.clear()
        bench.wanted.value = true
        advanceTimeBy(200)
        assertEquals(listOf("open"), bench.events)
        assertEquals(ConnectionState.Connected, bench.source.connectionState.value)
    }

    @Test
    fun `a lost board is closed and retried`() = runTest {
        val bench = Bench(backgroundScope)
        bench.source.start()
        advanceTimeBy(200)
        bench.failure = IOException("no reply")
        advanceTimeBy(100)

        assertEquals(ConnectionState.Unavailable, bench.source.connectionState.value)
        assertNotNull(bench.source.bindFailure)
        advanceTimeBy(20_000)
        assertEquals("every link opened was closed", bench.events.count { it == "open" }, bench.events.count { it == "close" })

        bench.failure = null
        advanceTimeBy(DirectBikeDataSource.RETRY_MAX_MS + 100)
        assertEquals(ConnectionState.Connected, bench.source.connectionState.value)
    }

    @Test
    fun `the USB question is asked once each time the app comes forward, not on every retry`() = runTest {
        val bench = Bench(backgroundScope).apply { failure = UsbPermissionNeeded() }
        bench.source.start()
        advanceTimeBy(30_000)
        assertEquals(1, bench.usbQuestions)

        bench.wanted.value = false
        advanceTimeBy(1_000)
        bench.wanted.value = true
        advanceTimeBy(30_000)
        assertEquals(2, bench.usbQuestions)

        // Allowed: picked up by the next attempt, within a couple of seconds.
        bench.failure = null
        advanceTimeBy(2_100)
        assertEquals(ConnectionState.Connected, bench.source.connectionState.value)
    }

    @Test
    fun `a tablet with no board stays Unavailable`() = runTest {
        val bench = Bench(backgroundScope, hasBoard = false)
        bench.source.start()
        advanceTimeBy(60_000)
        assertEquals(ConnectionState.Unavailable, bench.source.connectionState.value)
        assertNotNull(bench.source.bindFailure)
        assertEquals(0L, bench.source.framesReceived)
    }

    @Test
    fun `stop closes the board`() = runTest {
        val bench = Bench(backgroundScope)
        bench.source.start()
        advanceTimeBy(200)
        bench.source.stop()
        advanceTimeBy(200)
        assertEquals("close", bench.events.last())
        assertEquals(ConnectionState.Unavailable, bench.source.connectionState.value)
    }
}
