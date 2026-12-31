package dev.digitalducktape.openride.ui.main

import com.spop.poverlay.ble.BleTransportState
import com.spop.poverlay.dircon.DirConStatus
import dev.digitalducktape.openride.core.ble.BikeBridgeUiStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class BridgeStatusTest {

    private fun status(
        bleState: BleTransportState = BleTransportState.Advertising,
        bleClients: Int = 0,
        dirConStatus: DirConStatus = DirConStatus.Listening,
        dirConClients: Int = 0,
        serialSuffix: String = "1909",
    ) = BikeBridgeUiStatus(
        advertisedName = "Peloton Bike+",
        serialSuffix = serialSuffix,
        bleState = bleState,
        bleClientCount = bleClients,
        dirConStatus = dirConStatus,
        dirConClientCount = dirConClients,
    )

    @Test
    fun `advertising or listening with zero clients is Ready with plain Bike label`() {
        val ready = status()
        assertEquals(BridgeIndicatorTone.Ready, bridgeIndicatorTone(ready))
        assertEquals("Bridge", bridgeIndicatorLabel(ready))
        assertEquals("Bike", bikeStatusChipLabel(sensorsOffline = false, bridgeStatus = ready))
        assertEquals("Peloton Bike+ · 1909", ready.displayLabel)
        assertEquals("Bike bridge broadcasting as Peloton Bike+ · 1909", bridgeIndicatorDescription(ready))
    }

    @Test
    fun `connected BLE and DirCon clients aggregate into Connected tone and count label`() {
        val connected = status(bleClients = 1, dirConClients = 1)
        assertEquals(2, connected.totalClients)
        assertEquals(BridgeIndicatorTone.Connected, bridgeIndicatorTone(connected))
        assertEquals("Bridge · 2", bridgeIndicatorLabel(connected))
        assertEquals("Bike · 2", bikeStatusChipLabel(sensorsOffline = false, bridgeStatus = connected))
        assertEquals(
            "Bike bridge active, 2 apps connected (Peloton Bike+ · 1909)",
            bridgeIndicatorDescription(connected),
        )
    }

    @Test
    fun `sensors offline overrides unified chip label to Sensors`() {
        val connected = status(bleClients = 1)
        assertEquals("Sensors", bikeStatusChipLabel(sensorsOffline = true, bridgeStatus = connected))
    }

    @Test
    fun `dircon listening alone stays Ready even when BLE is unavailable`() {
        val wifiOnly = status(bleState = BleTransportState.Unavailable, dirConStatus = DirConStatus.Listening)
        assertEquals(BridgeIndicatorTone.Ready, bridgeIndicatorTone(wifiOnly))
        assertEquals("Bike bridge listening on Wi-Fi (Peloton Bike+ · 1909)", bridgeIndicatorDescription(wifiOnly))
    }

    @Test
    fun `unavailable or failed transports report Unavailable while cleanly stopped reports Stopped`() {
        val down = status(bleState = BleTransportState.Unavailable, dirConStatus = DirConStatus.Failed)
        assertEquals(BridgeIndicatorTone.Unavailable, bridgeIndicatorTone(down))
        assertEquals("Bike bridge unavailable", bridgeIndicatorDescription(down))

        val stoppedAndFailed = status(bleState = BleTransportState.Stopped, dirConStatus = DirConStatus.Failed)
        assertEquals(BridgeIndicatorTone.Unavailable, bridgeIndicatorTone(stoppedAndFailed))
        assertEquals("Bike bridge unavailable", bridgeIndicatorDescription(stoppedAndFailed))

        val bothStopped = status(bleState = BleTransportState.Stopped, dirConStatus = DirConStatus.Stopped)
        assertEquals(BridgeIndicatorTone.Stopped, bridgeIndicatorTone(bothStopped))
        assertEquals("Bike bridge stopped", bridgeIndicatorDescription(bothStopped))
    }

    @Test
    fun `starting state reports Starting tone`() {
        val starting = status(bleState = BleTransportState.Starting, dirConStatus = DirConStatus.Starting)
        assertEquals(BridgeIndicatorTone.Starting, bridgeIndicatorTone(starting))
        assertEquals("Bike bridge starting", bridgeIndicatorDescription(starting))

        val bleStartingDirConFailed = status(bleState = BleTransportState.Starting, dirConStatus = DirConStatus.Failed)
        assertEquals(BridgeIndicatorTone.Starting, bridgeIndicatorTone(bleStartingDirConFailed))
        assertEquals("Bike bridge starting", bridgeIndicatorDescription(bleStartingDirConFailed))
    }

    @Test
    fun `displayLabel omits separator when serial suffix is empty`() {
        assertEquals("Peloton Bike+", status(serialSuffix = "").displayLabel)
    }
}
