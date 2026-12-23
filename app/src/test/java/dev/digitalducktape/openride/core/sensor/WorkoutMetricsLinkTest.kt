package dev.digitalducktape.openride.core.sensor

import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** [WorkoutMetricsLink] against a stand-in for Peloton's workout service. */
@RunWith(AndroidJUnit4::class)
class WorkoutMetricsLinkTest {
    private val context = RecordingBindContext(ApplicationProvider.getApplicationContext())
    private val link = WorkoutMetricsLink(context)
    private val calls = CopyOnWriteArrayList<Int>()

    @Volatile
    private var listener: IBinder? = null

    private inner class Service(descriptor: String = WorkoutMetricsLink.SERVICE, private val denied: Boolean = false) : Binder() {
        init {
            attachInterface(null, descriptor)
        }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code >= LAST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(WorkoutMetricsLink.SERVICE)
            calls += code
            if (denied) {
                reply!!.writeException(SecurityException("no"))
                return true
            }
            listener = data.readStrongBinder()
            reply!!.writeNoException()
            return true
        }
    }

    @After
    fun tearDown() = link.close()

    private fun connect(service: IBinder = Service()) {
        val opened = CompletableFuture.runAsync { link.open() }
        while (context.bindCount == 0) Thread.sleep(2)
        context.connection.onServiceConnected(ComponentName(WorkoutMetricsLink.SERVICE_PACKAGE, "x"), service)
        runCatching { opened.get(10, TimeUnit.SECONDS) }.onFailure { throw it.cause ?: it }
    }

    private fun bike(watts: Any?, rpm: Any?, resistance: Any?) = Bundle().apply {
        fun metric(value: Any?) = Bundle().apply {
            when (value) {
                is Double -> putDouble("current", value)
                is Int -> putInt("current", value)
                is String -> putString("current", value)
            }
        }
        putBundle("power", metric(watts))
        putBundle("cadence", metric(rpm))
        putBundle("resistance", metric(resistance))
    }

    private fun event(bike: Bundle, kind: String? = "METRICS") = Bundle().apply {
        kind?.let { putString("metrics_callback_type_name", it) }
        putBundle("metrics_bike_map", bike)
    }

    /** Sends [event] the way the service does. */
    private fun publish(event: Bundle?) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        data.writeInterfaceToken(WorkoutMetricsLink.CALLBACK)
        data.writeInt(if (event == null) 0 else 1)
        event?.writeToParcel(data, 0)
        listener!!.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)
        data.recycle()
        reply.recycle()
    }

    @Test
    fun `reads what the workout service publishes, and only listens`() {
        connect()
        publish(event(bike(watts = 140.4, rpm = 82.0, resistance = 41)))
        val reading = link.read()
        assertEquals(82, reading.cadenceRpm)
        assertEquals(140, reading.powerWatts)
        assertEquals(41, reading.resistancePercent)
        assertTrue(reading.speedMph > 0)

        link.close()
        waitFor { calls.size == 2 }
        assertEquals(listOf(WorkoutMetricsLink.REGISTER, WorkoutMetricsLink.UNREGISTER), calls.toList())
        assertEquals(1, context.unbindCount)
    }

    @Test
    fun `the newest reading wins, and a real zero counts`() {
        connect()
        publish(event(bike(100.0, 80.0, 40.0)))
        publish(event(bike(0.0, 0.0, 40.0)))
        assertEquals(0, link.read().cadenceRpm)
    }

    @Test
    fun `anything that is not a whole reading is ignored`() {
        val good = bike(100.0, 80.0, 40.0)
        assertEquals(80, WorkoutMetricsLink.decode(event(good, kind = null))?.cadenceRpm)
        listOf(
            event(good, kind = "WORKOUT_STATE"),
            Bundle(),
            event(bike(null, 80.0, 40.0)),
            event(bike(100.0, null, 40.0)),
            event(bike(100.0, 80.0, null)),
            event(bike("100", 80.0, 40.0)),
            event(bike(Double.NaN, 80.0, 40.0)),
            event(bike(-1.0, 80.0, 40.0)),
            event(bike(100.0, 200.0, 40.0)),
            event(bike(100.0, 80.0, 101.0)),
        ).forEach { assertNull("$it", WorkoutMetricsLink.decode(it)) }

        connect()
        publish(null)
        publish(event(good, kind = "WORKOUT_STATE"))
        publish(event(good))
        assertEquals(80, link.read().cadenceRpm)
    }

    @Test
    fun `losing the service ends a waiting read`() {
        connect()
        val read = CompletableFuture.supplyAsync { runCatching { link.read() } }
        context.connection.onServiceDisconnected(null)
        assertTrue(read.get(2, TimeUnit.SECONDS).exceptionOrNull() is IOException)
        assertThrows(IOException::class.java) { link.read() }
    }

    @Test
    fun `a refusal, a wrong service or no service fails to open`() {
        assertThrows(IOException::class.java) { connect(Service(denied = true)) }
        assertThrows(IOException::class.java) { connectAnother(Service(descriptor = "something.else")) }
        context.bindResult = false
        assertThrows(IOException::class.java) { WorkoutMetricsLink(context).open() }
        context.bindThrows = SecurityException("no")
        assertThrows(IOException::class.java) { WorkoutMetricsLink(context).open() }
    }

    private fun connectAnother(service: IBinder) {
        val before = context.bindCount
        val other = WorkoutMetricsLink(context)
        val opened = CompletableFuture.runAsync { other.open() }
        while (context.bindCount == before) Thread.sleep(2)
        context.connection.onServiceConnected(ComponentName(WorkoutMetricsLink.SERVICE_PACKAGE, "x"), service)
        try {
            runCatching { opened.get(10, TimeUnit.SECONDS) }.onFailure { throw it.cause ?: it }
        } finally {
            other.close()
        }
    }

    @Test
    fun `the manifest asks for the service's permission`() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        @Suppress("DEPRECATION")
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        assertTrue("com.onepeloton.permission.METRICS_SERVICE" in asked)
    }

    private fun waitFor(done: () -> Boolean) {
        val giveUp = System.nanoTime() + 5_000_000_000
        while (!done() && System.nanoTime() < giveUp) Thread.sleep(2)
        assertTrue(done())
    }
}
