@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.sensor

import com.spop.poverlay.sensor.interfaces.EquipmentProvider
import com.spop.poverlay.sensor.interfaces.EquipmentStatus
import com.spop.poverlay.sensor.interfaces.SensorInterface
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.afferfree.Machine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GrupettoBikeDataSourceTest {

    private class FakeSensorInterface : SensorInterface {
        override val power = MutableSharedFlow<Float>(extraBufferCapacity = 16)
        override val cadence = MutableSharedFlow<Float>(extraBufferCapacity = 16)
        override val resistance = MutableSharedFlow<Float>(extraBufferCapacity = 16)
    }

    @Test
    fun `publishes metrics and transitions to Connected only after live frames arrive`() = runTest {
        val sensor = FakeSensorInterface()
        val status = MutableStateFlow(EquipmentStatus("Waiting"))
        val wanted = MutableStateFlow(true)
        var usbRequests = 0

        val source = GrupettoBikeDataSource(
            sensorInterface = sensor,
            equipmentStatus = status,
            scope = backgroundScope,
            boardWanted = wanted,
            requestUsbAccess = { usbRequests++ },
        )
        source.start()
        runCurrent()

        assertEquals(ConnectionState.Unavailable, source.connectionState.value)

        // Status connected without any decoded frame must stay Unavailable (honesty contract)
        status.value = EquipmentStatus("Connected", connected = true, provider = EquipmentProvider.BuiltIn)
        runCurrent()
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)

        // First live samples flip to Connected and populate BikeMetrics
        sensor.power.emit(185.4f)
        sensor.cadence.emit(86.2f)
        sensor.resistance.emit(44.6f)
        runCurrent()

        assertEquals(ConnectionState.Connected, source.connectionState.value)
        assertEquals(185, source.metrics.value.powerWatts)
        assertEquals(86, source.metrics.value.cadenceRpm)
        assertEquals(45, source.metrics.value.resistancePercent)
        assertTrue(source.metrics.value.speedMph > 15.0)

        // Repeated 0W idle frames must keep connection alive (no false silence disconnect)
        repeat(15) {
            sensor.power.emit(0f)
            advanceTimeBy(300)
            runCurrent()
        }
        assertEquals(ConnectionState.Connected, source.connectionState.value)

        // True silence beyond SENSOR_SILENT_AFTER_MS flips to Disconnected
        advanceTimeBy(SENSOR_SILENT_AFTER_MS + 500)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, source.connectionState.value)

        // Bike+ USB prompt triggers once requested status appears
        status.value = EquipmentStatus(
            "USB permission needed",
            usbPermissionFor = Machine.PLUS,
            provider = EquipmentProvider.BuiltIn,
        )
        runCurrent()
        assertEquals(1, usbRequests)

        // Standalone permission denial surfaces providerPermissionBlocked
        status.value = EquipmentStatus("Denied", standalonePermissionDenied = true)
        runCurrent()
        assertTrue(source.providerPermissionBlocked.value)

        // Releasing boardWanted tears down active collectors cleanly
        wanted.value = false
        runCurrent()
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)
        source.stop()
        assertFalse(source.providerPermissionBlocked.value)
    }
}
