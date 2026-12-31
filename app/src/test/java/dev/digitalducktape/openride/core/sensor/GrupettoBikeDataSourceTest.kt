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
    fun `ignores placeholder zeros while unattached and connects only after live frames while connected`() = runTest {
        val sensor = FakeSensorInterface()
        val status = MutableStateFlow(EquipmentStatus("Waiting"))
        val source = GrupettoBikeDataSource(
            sensorInterface = sensor,
            equipmentStatus = status,
            scope = backgroundScope,
        )
        source.start()
        runCurrent()

        // EquipmentSensorInterface emits placeholder 0f before any reader attaches; must not spoof frames.
        sensor.power.emit(0f)
        sensor.cadence.emit(0f)
        sensor.resistance.emit(0f)
        runCurrent()
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)

        // Status connected without any post-connect decoded frame must stay Unavailable.
        status.value = EquipmentStatus("Connected", connected = true, provider = EquipmentProvider.BuiltIn)
        runCurrent()
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)

        // First live samples while connected flip to Connected and populate BikeMetrics.
        sensor.power.emit(185.4f)
        sensor.cadence.emit(86.2f)
        sensor.resistance.emit(44.6f)
        runCurrent()

        assertEquals(ConnectionState.Connected, source.connectionState.value)
        assertEquals(185, source.metrics.value.powerWatts)
        assertEquals(86, source.metrics.value.cadenceRpm)
        assertEquals(45, source.metrics.value.resistancePercent)
        assertTrue(source.metrics.value.speedMph > 15.0)
        source.stop()
    }

    @Test
    fun `silent board stays Disconnected even when equipmentStatus changes during silence`() = runTest {
        val sensor = FakeSensorInterface()
        val status = MutableStateFlow(EquipmentStatus("Connected", connected = true, provider = EquipmentProvider.BuiltIn))
        val source = GrupettoBikeDataSource(
            sensorInterface = sensor,
            equipmentStatus = status,
            scope = backgroundScope,
        )
        source.start()
        runCurrent()

        sensor.power.emit(120f)
        runCurrent()
        assertEquals(ConnectionState.Connected, source.connectionState.value)

        // Repeated 0W idle frames keep the link alive.
        repeat(15) {
            sensor.power.emit(0f)
            advanceTimeBy(300)
            runCurrent()
        }
        assertEquals(ConnectionState.Connected, source.connectionState.value)

        // True silence beyond SENSOR_SILENT_AFTER_MS flips to Disconnected.
        advanceTimeBy(SENSOR_SILENT_AFTER_MS + 500)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, source.connectionState.value)

        // A status-only emission during silence must NOT reset Disconnected back to Connected.
        status.value = EquipmentStatus("Still connected", connected = true, provider = EquipmentProvider.BuiltIn)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, source.connectionState.value)
        source.stop()
    }

    @Test
    fun `backgrounding resets metrics and permission flags cleanly`() = runTest {
        val sensor = FakeSensorInterface()
        val status = MutableStateFlow(EquipmentStatus("Connected", connected = true, provider = EquipmentProvider.BuiltIn))
        val wanted = MutableStateFlow(true)
        val source = GrupettoBikeDataSource(
            sensorInterface = sensor,
            equipmentStatus = status,
            scope = backgroundScope,
            boardWanted = wanted,
        )
        source.start()
        runCurrent()

        sensor.power.emit(210f)
        sensor.cadence.emit(92f)
        sensor.resistance.emit(50f)
        runCurrent()
        assertEquals(210, source.metrics.value.powerWatts)

        wanted.value = false
        runCurrent()
        assertEquals(BikeMetrics.ZERO, source.metrics.value)
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)
        assertFalse(source.needsUsbPermission.value)
        assertFalse(source.providerPermissionBlocked.value)
        source.stop()
    }

    @Test
    fun `usb prompt gates on foreground, allows immediate manual tap, and debounces rapid double taps`() = runTest {
        val sensor = FakeSensorInterface()
        val status = MutableStateFlow(EquipmentStatus("Waiting"))
        val wanted = MutableStateFlow(true)
        val foreground = MutableStateFlow(false)
        val usbRequests = mutableListOf<Boolean>()
        var nowNanos = 10_000_000_000L

        val source = GrupettoBikeDataSource(
            sensorInterface = sensor,
            equipmentStatus = status,
            scope = backgroundScope,
            boardWanted = wanted,
            appInForeground = foreground,
            requestUsbAccess = { automatic -> usbRequests += automatic },
            nanoClock = { nowNanos },
        )
        source.start()
        runCurrent()

        // While backgrounded during a ride, needsUsbPermission is flagged but no system dialog pops.
        status.value = EquipmentStatus(
            "USB permission needed",
            usbPermissionFor = Machine.PLUS,
            provider = EquipmentProvider.BuiltIn,
        )
        runCurrent()
        assertTrue(source.needsUsbPermission.value)
        assertEquals(0, usbRequests.size)

        // When foregrounded and USB needed, auto-prompt fires once for this cycle.
        wanted.value = false
        runCurrent()
        foreground.value = true
        wanted.value = true
        runCurrent()
        assertEquals(listOf(false), usbRequests)

        // Repeated status emissions in the same cycle do not spam prompts.
        status.value = EquipmentStatus(
            "USB permission still needed",
            usbPermissionFor = Machine.PLUS,
            provider = EquipmentProvider.BuiltIn,
        )
        runCurrent()
        assertEquals(1, usbRequests.size)

        // Manual rider tap immediately after auto-prompt is NOT swallowed by manual debounce.
        source.requestUsbPermission()
        runCurrent()
        assertEquals(2, usbRequests.size)

        // Immediate rapid second manual tap within debounce window is ignored.
        source.requestUsbPermission()
        runCurrent()
        assertEquals(2, usbRequests.size)

        // After debounce window, manual tap works again.
        nowNanos += GrupettoBikeDataSource.USB_PROMPT_DEBOUNCE_NS + 1L
        source.requestUsbPermission()
        runCurrent()
        assertEquals(3, usbRequests.size)

        // Standalone permission denial clears USB flag and surfaces providerPermissionBlocked.
        status.value = EquipmentStatus("Denied", standalonePermissionDenied = true)
        runCurrent()
        assertFalse(source.needsUsbPermission.value)
        assertTrue(source.providerPermissionBlocked.value)

        // Backgrounding suppresses manual prompts and clears flags.
        wanted.value = false
        runCurrent()
        assertFalse(source.providerPermissionBlocked.value)
        nowNanos += GrupettoBikeDataSource.USB_PROMPT_DEBOUNCE_NS + 1L
        source.requestUsbPermission()
        runCurrent()
        assertEquals(3, usbRequests.size)
        source.stop()
    }
}
