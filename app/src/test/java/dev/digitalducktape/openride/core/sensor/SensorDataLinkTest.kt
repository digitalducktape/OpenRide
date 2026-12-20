package dev.digitalducktape.openride.core.sensor

import android.content.ComponentName
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** [SensorDataLink] against a stand-in for Peloton's `SensorData` service. */
@RunWith(AndroidJUnit4::class)
class SensorDataLinkTest {
    private val context = RecordingBindContext(ApplicationProvider.getApplicationContext())
    private val link = SensorDataLink(context)
    private val commands = CopyOnWriteArrayList<String>()
    private val serviceThread = HandlerThread("fake SensorData").apply { start() }

    /** Command to reply; a command that isn't here is never answered. */
    private var replies = mapOf(
        "F5,41,36,F6" to "F1 41 03 30 30 30 C5 F6 ",
        "F5,44,39,F6" to "F1 44 05 30 30 30 30 30 2A F6 ",
        "F5,49,3E,F6" to "F1 49 03 32 31 30 D0 F6 ",
    )

    private val service = Messenger(
        Handler(serviceThread.looper) { request ->
            val command = request.data.getString("command")!!
            commands += command
            replies[command]?.let { hex ->
                request.replyTo.send(
                    Message.obtain(null, 14).apply {
                        data.putString("requestId", request.data.getString("requestId"))
                        data.putString("responseHexString", hex)
                    },
                )
            }
            true
        },
    )

    @After
    fun tearDown() {
        link.close()
        serviceThread.quit()
    }

    /** Runs [block] on a worker, as the reader does, while this (main) thread delivers messages. */
    private fun <T> onWorker(block: () -> T): T {
        val result = CompletableFuture<T>()
        Thread { runCatching(block).fold(result::complete, result::completeExceptionally) }.start()
        val giveUp = System.nanoTime() + 20_000_000_000
        while (!result.isDone && System.nanoTime() < giveUp) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
        check(result.isDone) { "worker still blocked" }
        return runCatching { result.get() }.getOrElse { throw it.cause ?: it }
    }

    private fun connect() {
        val opened = CompletableFuture.runAsync { link.open() }
        while (context.bindCount == 0) Thread.sleep(2)
        context.connection.onServiceConnected(ComponentName("com.peloton.service.SensorData", "x"), service.binder)
        opened.get()
    }

    @Test
    fun `reads a board that answers value by value`() {
        connect()
        assertEquals(12, onWorker { link.read() }.resistancePercent)
        assertEquals(12, onWorker { link.read() }.resistancePercent)
        assertEquals(List(2) { listOf("F5,41,36,F6", "F5,44,39,F6", "F5,49,3E,F6") }.flatten(), commands)
    }

    @Test
    fun `a board that answers everything at once is asked one question`() {
        replies = mapOf("F5,41,36,F6" to "E1 41 06 5A 2D 01 2C 00 00 FC F6")
        connect()
        val metrics = onWorker { link.read() }
        assertEquals(Triple(90, 45, 300), Triple(metrics.cadenceRpm, metrics.resistancePercent, metrics.powerWatts))
        assertEquals(listOf("F5,41,36,F6"), commands)
    }

    @Test
    fun `a busy serial port fails the read after a few tries`() {
        replies = replies.mapValues { "TIME_OUT" }
        connect()
        assertThrows(IOException::class.java) { onWorker { link.read() } }
        assertEquals(3, commands.size)
    }

    @Test
    fun `a dead binding ends the read, and close unbinds once`() {
        connect()
        context.connection.onBindingDied(null)
        assertThrows(IOException::class.java) { onWorker { link.read() } }
        link.close()
        link.close()
        assertEquals(1, context.unbindCount)
    }

    @Test
    fun `a tablet without the service fails to open`() {
        context.bindResult = false
        assertThrows(IOException::class.java) { onWorker { link.open() } }
    }
}
