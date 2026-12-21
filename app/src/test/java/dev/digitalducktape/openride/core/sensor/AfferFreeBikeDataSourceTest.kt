package dev.digitalducktape.openride.core.sensor

import android.content.ComponentName
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.afferfree.client.IAfferFree
import org.afferfree.client.IMetricsListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AfferFreeBikeDataSourceTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private class FakeAfferFreeService(
        var latestBundle: Bundle? = null,
        var subscribeThrows: RuntimeException? = null,
    ) : IAfferFree.Stub() {
        val listeners = mutableListOf<IMetricsListener>()
        var unsubscribedCount = 0

        override fun getLatest(): Bundle? = latestBundle

        override fun subscribe(listener: IMetricsListener) {
            subscribeThrows?.let { throw it }
            listeners += listener
        }

        override fun unsubscribe(listener: IMetricsListener) {
            unsubscribedCount++
            listeners.remove(listener)
        }

        override fun setResistance(percent: Int) = Unit
        override fun setTargetPower(watts: Int) = Unit
        override fun stopTargetPower() = Unit
        override fun setMotorPosition(position: Int) = Unit
        override fun homeMotor() = Unit
        override fun calibrateBike() = Unit
        override fun setSpeed(tenthsMph: Int) = Unit
        override fun setIncline(tenthsPercent: Int) = Unit
        override fun stopBelt() = Unit
        override fun getConnectionError(): String? = null
    }

    private fun bikeSample(
        machine: String = AfferFreeBikeDataSource.MACHINE_BIKE_PLUS,
        source: String = "usb",
        receivedMs: Long = 10_000L,
        rpm: Int = 88,
        resistance: Int = 44,
        watts: Double = 186.4,
    ): Bundle = Bundle().apply {
        putString(AfferFreeBikeDataSource.KEY_MACHINE, machine)
        putString(AfferFreeBikeDataSource.KEY_SOURCE, source)
        putLong(AfferFreeBikeDataSource.KEY_RECEIVED_MS, receivedMs)
        putInt(AfferFreeBikeDataSource.KEY_RPM, rpm)
        putInt(AfferFreeBikeDataSource.KEY_RESISTANCE, resistance)
        putDouble(AfferFreeBikeDataSource.KEY_WATTS, watts)
    }

    @Test
    fun `decodes fresh bike_plus USB sample and marks Connected`() {
        var now = 10_100L
        val bindCtx = RecordingBindContext(context)
        val source = AfferFreeBikeDataSource(bindCtx) { now }
        source.start()

        val svc = FakeAfferFreeService()
        bindCtx.connection.onServiceConnected(ComponentName("org.afferfree", "Service"), svc)
        assertTrue(source.isServiceBound)
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)

        svc.listeners.single().onMetrics(bikeSample(receivedMs = 10_000L, rpm = 88, resistance = 44, watts = 186.4))

        assertEquals(ConnectionState.Connected, source.connectionState.value)
        assertEquals(1L, source.framesReceived)
        assertEquals(88, source.metrics.value.cadenceRpm)
        assertEquals(44, source.metrics.value.resistancePercent)
        assertEquals(186, source.metrics.value.powerWatts)
        assertEquals(pelotonSpeedMphFromPower(186.4), source.metrics.value.speedMph, 0.001)
    }

    @Test
    fun `accepts original bike SensorData sample within 1000ms freshness window`() {
        val sample = bikeSample(
            machine = AfferFreeBikeDataSource.MACHINE_BIKE,
            source = AfferFreeBikeDataSource.SOURCE_SENSOR_DATA,
            receivedMs = 10_000L,
            rpm = 75,
            resistance = 38,
            watts = 140.0,
        )
        val decoded = AfferFreeBikeDataSource.decodeAfferFreeSample(sample, nowElapsedRealtimeMs = 10_800L)
        assertEquals(75, decoded?.cadenceRpm)
        assertEquals(38, decoded?.resistancePercent)
        assertEquals(140, decoded?.powerWatts)

        assertNull(
            "SensorData sample older than 1000ms must be rejected",
            AfferFreeBikeDataSource.decodeAfferFreeSample(sample, nowElapsedRealtimeMs = 11_100L),
        )
    }

    @Test
    fun `ignores stale USB samples and Tread samples`() {
        val staleUsb = bikeSample(source = "usb", receivedMs = 10_000L)
        assertNull(AfferFreeBikeDataSource.decodeAfferFreeSample(staleUsb, nowElapsedRealtimeMs = 10_600L))

        val tread = Bundle().apply {
            putString(AfferFreeBikeDataSource.KEY_MACHINE, "tread")
            putString(AfferFreeBikeDataSource.KEY_SOURCE, "usb")
            putLong(AfferFreeBikeDataSource.KEY_RECEIVED_MS, 10_000L)
            putDouble("speedMph", 6.5)
        }
        assertNull(AfferFreeBikeDataSource.decodeAfferFreeSample(tread, nowElapsedRealtimeMs = 10_100L))
    }

    @Test
    fun `subscribe SecurityException records failure without throwing`() {
        val bindCtx = RecordingBindContext(context)
        val source = AfferFreeBikeDataSource(bindCtx) { 10_000L }
        source.start()

        val svc = FakeAfferFreeService(subscribeThrows = SecurityException("missing BIKE permission"))
        bindCtx.connection.onServiceConnected(ComponentName("org.afferfree", "Service"), svc)

        assertTrue(source.bindFailure.orEmpty().contains("SecurityException"))
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)
    }

    @Test
    fun `onDisconnected updates state and stop unsubscribes`() {
        val bindCtx = RecordingBindContext(context)
        val source = AfferFreeBikeDataSource(bindCtx) { 10_100L }
        source.start()

        val svc = FakeAfferFreeService(latestBundle = bikeSample(receivedMs = 10_000L))
        bindCtx.connection.onServiceConnected(ComponentName("org.afferfree", "Service"), svc)
        assertEquals(ConnectionState.Connected, source.connectionState.value)

        svc.listeners.single().onDisconnected()
        assertEquals(ConnectionState.Disconnected, source.connectionState.value)

        source.stop()
        assertEquals(1, svc.unsubscribedCount)
        assertFalse(source.isServiceBound)
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)
    }

    @Test
    fun `falls back from org_afferfree to Grupetto embedded provider when standalone is absent`() {
        val bindCtx = RecordingBindContext(context).apply {
            bindPredicate = { intent -> intent.`package` == "com.spop.poverlay" }
        }
        val source = AfferFreeBikeDataSource(bindCtx) { 10_100L }
        source.start()

        assertEquals(listOf("org.afferfree", "com.spop.poverlay"), bindCtx.boundPackages)
        assertEquals("com.spop.poverlay", source.boundPackage)

        val svc = FakeAfferFreeService(latestBundle = bikeSample(receivedMs = 10_000L, rpm = 91, resistance = 46, watts = 205.0))
        bindCtx.connection.onServiceConnected(
            ComponentName("com.spop.poverlay", "org.afferfree.AfferFreeService"),
            svc,
        )

        assertTrue(source.isServiceBound)
        assertEquals(ConnectionState.Connected, source.connectionState.value)
        assertEquals(91, source.metrics.value.cadenceRpm)
        assertEquals(205, source.metrics.value.powerWatts)
    }

    @Test
    fun `falls back immediately to next candidate on onNullBinding`() {
        val bindCtx = RecordingBindContext(context).apply {
            bindPredicate = { intent ->
                intent.`package` == "org.afferfree" || intent.`package` == "com.spop.poverlay.beta"
            }
        }
        val source = AfferFreeBikeDataSource(bindCtx) { 10_100L }
        source.start()

        assertEquals("org.afferfree", source.boundPackage)
        bindCtx.connection.onNullBinding(ComponentName("org.afferfree", "Service"))

        assertEquals(
            listOf("org.afferfree", "com.spop.poverlay", "com.spop.poverlay.beta"),
            bindCtx.boundPackages,
        )
        assertEquals("com.spop.poverlay.beta", source.boundPackage)
        assertNull(source.bindFailure)
    }
}
