@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.ble

import dev.digitalducktape.openride.core.sensor.ConnectionState
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeHeartRateSourceTest {

    @Test
    fun `bridges watch HR into OpenRide, prefers paired chest strap outbound, and clears stale watch samples`() = runTest {
        var fakeNanos = 1_000_000_000L
        val source = BridgeHeartRateSource(
            scope = backgroundScope,
            nowNanos = { fakeNanos },
            staleAfterMs = 5_000L,
        )
        source.start()
        runCurrent()

        assertNull(source.bpm.value)
        assertNull(source.heartRate.value)
        assertFalse(source.hasConnectedDevice.value)

        // Watch pushes BPM on 7A4C0002 -> feeds both OpenRide fallback & outbound BLE HR
        source.onExternalHeartRate("AA:BB:CC:DD:EE:FF", "Apple Watch", 138)
        runCurrent()
        assertEquals(138, source.bpm.value)
        assertEquals(ConnectionState.Connected, source.connectionState.value)
        assertEquals(138, source.heartRate.value)
        assertTrue(source.hasConnectedDevice.value)

        // Paired chest strap overrides outbound HR without corrupting watch fallback stream
        source.updatePairedStrapBpm(145)
        runCurrent()
        assertEquals(145, source.heartRate.value)
        assertEquals(138, source.bpm.value)

        // Strap disconnects -> clears immediately back to watch HR (no stale strap BPM)
        source.updatePairedStrapBpm(null)
        runCurrent()
        assertEquals(138, source.heartRate.value)

        // Watch goes silent beyond staleAfterMs -> clears to Disconnected & null
        fakeNanos += 6_000_000_000L
        advanceTimeBy(2_000)
        runCurrent()
        assertNull(source.bpm.value)
        assertNull(source.heartRate.value)
        assertEquals(ConnectionState.Disconnected, source.connectionState.value)
        assertFalse(source.hasConnectedDevice.value)

        source.stop()
    }

    @Test
    fun `disconnect matches address and stop-restart resets watchdog cleanly`() = runTest {
        var fakeNanos = 1_000_000_000L
        val source = BridgeHeartRateSource(
            scope = backgroundScope,
            nowNanos = { fakeNanos },
            staleAfterMs = 5_000L,
        )
        source.start()
        source.onExternalHeartRate("AA:BB:CC:DD:EE:FF", "Apple Watch", 142)
        runCurrent()

        // Unrelated address disconnect does not drop the active watch.
        source.onExternalHeartRateDisconnected("11:22:33:44:55:66")
        assertEquals(142, source.bpm.value)

        // Matching address disconnects immediately.
        source.onExternalHeartRateDisconnected("AA:BB:CC:DD:EE:FF")
        assertNull(source.bpm.value)
        assertEquals(ConnectionState.Disconnected, source.connectionState.value)

        // Stop followed by restart accepts fresh samples and expires them on silence.
        source.stop()
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)
        source.start()
        source.onExternalHeartRate("AA:BB:CC:DD:EE:FF", "Apple Watch", 150)
        runCurrent()
        assertEquals(150, source.bpm.value)

        fakeNanos += 6_000_000_000L
        advanceTimeBy(2_000)
        runCurrent()
        assertNull(source.bpm.value)
        assertEquals(ConnectionState.Disconnected, source.connectionState.value)
        source.stop()
    }
}
