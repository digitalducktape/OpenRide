package dev.digitalducktape.openride.core.sensor

import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the built-in reader takes the board, keeps it and gives it back. */
@OptIn(ExperimentalCoroutinesApi::class)
class DirectBikeDataSourceTest {
    private val riding = BikeMetrics(cadenceRpm = 85, resistancePercent = 42, powerWatts = 153, speedMph = 18.2)

    private val CoroutineScope.virtualTime: TimeSource
        get() = coroutineContext[TestCoroutineScheduler]!!.timeSource

    /** Opens links that read [riding] until [failure] says otherwise, and records what happened. */
    private inner class Bench(scope: CoroutineScope, hasBoard: Boolean = true) {
        val events = mutableListOf<String>()
        val wanted = MutableStateFlow(true)
        var failure: IOException? = null
        var usbQuestions = 0

        val source = DirectBikeDataSource(scope, wanted, EmptyCoroutineContext, scope.virtualTime) { mayAsk ->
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

    @Test
    fun `short-session IO errors accumulate consecutiveIoFailures and back off without resetting`() = runTest {
        val bench = Bench(backgroundScope)
        // Fail after 2 frames on every attempt (simulates another app preempting USB).
        var readsThisOpen = 0
        val source = DirectBikeDataSource(backgroundScope, bench.wanted, EmptyCoroutineContext, testTimeSource) { _ ->
            object : BikeBoardLink {
                override val name = "Bike+ USB"
                override fun open() {
                    readsThisOpen = 0
                    bench.events += "open"
                }
                override fun read(): BikeMetrics {
                    if (++readsThisOpen > 2) throw IOException("Bike+ sent 128 of 256 bytes")
                    return riding
                }
                override fun close() {
                    bench.events += "close"
                }
            }
        }
        source.start()
        // Attempt 1 (~100ms) -> 1s delay -> Attempt 2 (~1.1s) -> 2s delay -> Attempt 3 (~3.2s) -> 4s delay
        advanceTimeBy(4_000)
        assertEquals(3, source.consecutiveIoFailures)
        assertEquals(3, bench.events.count { it == "open" })

        // Backoff is now 4s (not reset to 1s despite 2 frames per attempt), so +3s must not open again.
        advanceTimeBy(3_000)
        assertEquals(3, bench.events.count { it == "open" })
    }

    @Test
    fun `a sustained healthy session resets consecutiveIoFailures and backoff`() = runTest {
        val bench = Bench(backgroundScope)
        bench.failure = IOException("Bike+ sent 128 of 256 bytes")
        bench.source.start()
        advanceTimeBy(4_000)
        assertTrue(bench.source.consecutiveIoFailures >= 2)

        bench.failure = null
        advanceTimeBy(DirectBikeDataSource.RETRY_MAX_MS + DirectBikeDataSource.STABLE_SESSION.inWholeMilliseconds + 500)
        assertEquals(ConnectionState.Connected, bench.source.connectionState.value)
        assertEquals(0, bench.source.consecutiveIoFailures)

        // A single error after a stable session counts as 1 and recovers on RETRY_MIN_MS (not stale max backoff).
        val opensBeforeDrop = bench.events.count { it == "open" }
        bench.failure = IOException("transient post-stable error")
        advanceTimeBy(100)
        assertEquals(1, bench.source.consecutiveIoFailures)
        bench.failure = null
        advanceTimeBy(DirectBikeDataSource.RETRY_MIN_MS + 200)
        assertEquals(opensBeforeDrop + 1, bench.events.count { it == "open" })
        assertEquals(ConnectionState.Connected, bench.source.connectionState.value)
    }

    @Test
    fun `a slow board that reads for several seconds counts as stable`() = runTest {
        // The original Bike: each reading takes about 400 ms, so 20 readings are 8 s.
        val clock = TestTimeSource()
        var reads = 0
        var failing = true
        val source = DirectBikeDataSource(backgroundScope, MutableStateFlow(true), EmptyCoroutineContext, clock) { _ ->
            object : BikeBoardLink {
                override val name = "SensorData"
                override fun open() = Unit
                override fun read(): BikeMetrics {
                    if (failing) throw IOException("sensor reply timed out")
                    clock += 400.milliseconds
                    if (++reads == 20) failing = true
                    return riding
                }
                override fun close() = Unit
            }
        }
        source.start()
        advanceTimeBy(4_000)
        assertEquals(3, source.consecutiveIoFailures)

        failing = false
        advanceTimeBy(4_500)
        assertEquals("20 slow readings", 20, reads)
        assertEquals("the drop after a stable session is the first", 1, source.consecutiveIoFailures)
    }

    @Test
    fun `UsbPermissionNeeded and background release do not count as IO failures`() = runTest {
        val bench = Bench(backgroundScope).apply { failure = UsbPermissionNeeded() }
        bench.source.start()
        advanceTimeBy(10_000)
        assertEquals(0, bench.source.consecutiveIoFailures)

        bench.failure = IOException("transient")
        advanceTimeBy(2_000)
        assertTrue(bench.source.consecutiveIoFailures >= 1)

        bench.wanted.value = false
        advanceTimeBy(200)
        assertEquals(0, bench.source.consecutiveIoFailures)
    }
}
