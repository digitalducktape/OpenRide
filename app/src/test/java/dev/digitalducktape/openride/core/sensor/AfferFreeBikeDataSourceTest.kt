package dev.digitalducktape.openride.core.sensor

import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.afferfree.client.IAfferFree
import org.afferfree.client.IMetricsListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun `accepts a Bike+ with the newer FlatIron board`() {
        val sample = bikeSample(machine = "flatiron", receivedMs = 10_000L, rpm = 82, resistance = 41, watts = 158.6)
        val decoded = AfferFreeBikeDataSource.decodeAfferFreeSample(sample, nowElapsedRealtimeMs = 10_100L)
        assertEquals(82, decoded?.cadenceRpm)
        assertEquals(41, decoded?.resistancePercent)
        assertEquals(159, decoded?.powerWatts)
    }

    @Test
    fun `accepts workout metrics up to 2500ms old, as AfferFree 0_3_3 does`() {
        val sample = bikeSample(
            machine = AfferFreeBikeDataSource.MACHINE_BIKE,
            source = AfferFreeBikeDataSource.SOURCE_METRICS_SERVICE,
            receivedMs = 10_000L,
        )
        assertNotNull(AfferFreeBikeDataSource.decodeAfferFreeSample(sample, nowElapsedRealtimeMs = 12_400L))
        assertNull(AfferFreeBikeDataSource.decodeAfferFreeSample(sample, nowElapsedRealtimeMs = 12_600L))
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
        assertTrue(source.accessDenied)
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
        assertFalse(source.accessDenied)
    }

    @Test
    fun `manifest declares every AfferFree and Grupetto candidate permission`() {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val declared = info.requestedPermissions?.toSet().orEmpty()

        assertEquals(
            AfferFreeBikeDataSource.CANDIDATE_PACKAGES.toSet(),
            AfferFreeBikeDataSource.CANDIDATE_PERMISSIONS.keys,
        )
        for ((pkg, permission) in AfferFreeBikeDataSource.CANDIDATE_PERMISSIONS) {
            assertTrue("AndroidManifest.xml missing $permission for $pkg", permission in declared)
        }
    }

    @Test
    fun `SecurityException on one candidate continues cleanly to the next working candidate`() {
        val bindCtx = RecordingBindContext(context).apply {
            bindPredicate = { intent ->
                when (intent.`package`) {
                    "org.afferfree" -> throw SecurityException(
                        "Permission Denial: Accessing service requires org.afferfree.permission.BIKE",
                    )
                    "com.spop.poverlay" -> true
                    else -> false
                }
            }
        }
        val source = AfferFreeBikeDataSource(bindCtx) { 10_100L }
        source.start()

        assertEquals(listOf("org.afferfree", "com.spop.poverlay"), bindCtx.boundPackages)
        assertEquals("com.spop.poverlay", source.boundPackage)
        assertNull(source.bindFailure)
        assertFalse(source.accessDenied)

        val svc = FakeAfferFreeService(latestBundle = bikeSample(receivedMs = 10_000L, rpm = 82, resistance = 40, watts = 165.0))
        bindCtx.connection.onServiceConnected(
            ComponentName("com.spop.poverlay", "com.spop.poverlay.sensor.afferfree.AfferFreeProviderService"),
            svc,
        )
        assertEquals(ConnectionState.Connected, source.connectionState.value)
        assertEquals(82, source.metrics.value.cadenceRpm)
        assertFalse(source.accessDenied)
    }

    @Test
    fun `SecurityException on all installed candidates sets accessDenied with install-order remediation`() {
        val bindCtx = RecordingBindContext(context).apply {
            bindPredicate = { intent ->
                when (intent.`package`) {
                    "org.afferfree" -> throw SecurityException(
                        "Permission Denial: requires org.afferfree.permission.BIKE",
                    )
                    "com.spop.poverlay" -> throw SecurityException(
                        "Permission Denial: requires com.spop.poverlay.permission.AFFERFREE",
                    )
                    else -> false
                }
            }
        }
        val source = AfferFreeBikeDataSource(bindCtx) { 10_100L }
        source.start()

        assertTrue(source.accessDenied)
        val failure = source.bindFailure.orEmpty()
        assertTrue(failure, "org.afferfree" in failure && "org.afferfree.permission.BIKE" in failure)
        assertTrue(failure, "com.spop.poverlay" in failure && "com.spop.poverlay.permission.AFFERFREE" in failure)
        assertTrue(failure, "SecurityException" in failure)
        assertTrue(failure, "install the OpenRide APK again over the existing app" in failure)
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)
    }

    @Test
    fun `SecurityException on org_afferfree is preserved when Grupetto defers with onNullBinding`() {
        val bindCtx = RecordingBindContext(context).apply {
            bindPredicate = { intent ->
                when (intent.`package`) {
                    "org.afferfree" -> throw SecurityException(
                        "Permission Denial: requires org.afferfree.permission.BIKE",
                    )
                    "com.spop.poverlay" -> true
                    else -> false
                }
            }
        }
        val source = AfferFreeBikeDataSource(bindCtx) { 10_100L }
        source.start()
        assertEquals("com.spop.poverlay", source.boundPackage)

        // Grupetto sees standalone org.afferfree running and returns null from onBind().
        bindCtx.connection.onNullBinding(
            ComponentName("com.spop.poverlay", "com.spop.poverlay.sensor.afferfree.AfferFreeProviderService"),
        )

        assertTrue("earlier SecurityException must not be clobbered by onNullBinding", source.accessDenied)
        val failure = source.bindFailure.orEmpty()
        assertTrue(failure, "org.afferfree" in failure && "org.afferfree.permission.BIKE" in failure)
        assertTrue(failure, "com.spop.poverlay returned null binding" in failure)
        assertTrue(failure, "install the OpenRide APK again over the existing app" in failure)
    }

    @Test
    fun `onNullBinding without any SecurityException keeps accessDenied false`() {
        val bindCtx = RecordingBindContext(context).apply {
            bindPredicate = { intent -> intent.`package` == "com.spop.poverlay" }
        }
        val source = AfferFreeBikeDataSource(bindCtx) { 10_100L }
        source.start()
        bindCtx.connection.onNullBinding(ComponentName("com.spop.poverlay", "Service"))

        assertFalse(source.accessDenied)
        assertTrue(source.bindFailure.orEmpty().contains("null binding"))
    }

    @Test
    fun `stale async callback from a superseded or stopped connection is ignored`() {
        val bindCtx = RecordingBindContext(context).apply {
            bindPredicate = { intent ->
                intent.`package` == "org.afferfree" || intent.`package` == "com.spop.poverlay"
            }
        }
        val source = AfferFreeBikeDataSource(bindCtx) { 10_100L }
        source.start()
        val firstConn = bindCtx.connection
        assertEquals("org.afferfree", source.boundPackage)

        firstConn.onNullBinding(ComponentName("org.afferfree", "Service"))
        assertEquals("com.spop.poverlay", source.boundPackage)

        val secondConn = bindCtx.connection
        val svc = FakeAfferFreeService(latestBundle = bikeSample(receivedMs = 10_000L))
        secondConn.onServiceConnected(ComponentName("com.spop.poverlay", "Service"), svc)
        assertEquals(ConnectionState.Connected, source.connectionState.value)

        // A late callback from the superseded org.afferfree connection must not disrupt Grupetto.
        firstConn.onBindingDied(ComponentName("org.afferfree", "Service"))
        assertEquals("com.spop.poverlay", source.boundPackage)
        assertEquals(ConnectionState.Connected, source.connectionState.value)

        // A late callback after stop() must not reconnect.
        source.stop()
        secondConn.onServiceConnected(ComponentName("com.spop.poverlay", "Service"), svc)
        assertFalse(source.isServiceBound)
        assertEquals(ConnectionState.Unavailable, source.connectionState.value)
    }

    @Test
    fun `stop during candidate bind loop leaves no bound connection and does not record a failure`() {
        lateinit var source: AfferFreeBikeDataSource
        val bindCtx = RecordingBindContext(context).apply {
            bindPredicate = { intent ->
                if (intent.`package` == "org.afferfree") {
                    source.stop()
                    true
                } else {
                    false
                }
            }
        }
        source = AfferFreeBikeDataSource(bindCtx) { 10_100L }
        source.start()

        assertEquals(listOf("org.afferfree"), bindCtx.boundPackages)
        assertEquals("connection bound after stop() must be unbound immediately", 1, bindCtx.unbindCount)
        assertNull(source.boundPackage)
        assertNull(source.bindFailure)
        assertFalse(source.accessDenied)
    }
}
