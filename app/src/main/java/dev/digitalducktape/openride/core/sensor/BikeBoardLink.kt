/*
 * The two connections to a bike's board, ported to Kotlin from AfferFree v0.3.0
 * (https://github.com/doudar/AfferFree: SensorDataLink, UsbPort, Exchange).
 * Copyright (c) 2026 Anthony Doud, MIT License; the full text is in THIRD_PARTY_NOTICES.md.
 */
package dev.digitalducktape.openride.core.sensor

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * One read-only session with the bike's board. All calls block, come from one worker thread at a
 * time, and fail with [IOException]; a failed link is closed and a new one opened.
 */
internal interface BikeBoardLink {
    /** For the log: which way the board is being read. */
    val name: String

    fun open()

    /** Reads the board once. */
    fun read(): BikeMetrics

    /** Safe to call at any time, also when [open] failed or never ran. */
    fun close()
}

/** The board is there, but the rider hasn't allowed OpenRide to use it (yet). */
internal class UsbPermissionNeeded : IOException("waiting for the rider to allow USB access to the Bike+")

/**
 * The original Bike (RB1V), through `com.peloton.service.SensorData`: the small system service
 * that owns the tablet's serial port to the sensor board. It answers one request at a time, and
 * only while nothing else (Affernet) has the port open.
 */
internal class SensorDataLink(private val context: Context) : BikeBoardLink, ServiceConnection {
    override val name = "SensorData"

    private val connected = CompletableFuture<Messenger>()
    private val pending = ConcurrentHashMap<String, CompletableFuture<String?>>()
    private val inbox = Messenger(Handler(Looper.getMainLooper()) { receive(it); true })
    private var remote: Messenger? = null
    private var bound = false
    private var requests = 0L

    /** Set once this board has answered value by value, so a whole round can be sent at once. */
    private var separateReplies = false

    @Volatile
    private var lost: IOException? = null

    override fun open() {
        try {
            bound = true
            if (!context.bindService(intent(), this, Context.BIND_AUTO_CREATE)) throw IOException("SensorData bind refused")
        } catch (e: SecurityException) {
            throw IOException("SensorData bind denied", e)
        }
        remote = connected.await(BIND_TIMEOUT_MS, "SensorData bind")
    }

    /** One lost reply is not a lost board: a few rounds may fail before the link is given up. */
    override fun read(): BikeMetrics {
        var failure: IOException? = null
        repeat(ROUND_ATTEMPTS) {
            lost?.let { throw it }
            try {
                return readRound()
            } catch (e: IOException) {
                failure = e
            }
        }
        throw checkNotNull(failure)
    }

    private fun readRound(): BikeMetrics {
        val deadline = SystemClock.elapsedRealtime() + ROUND_TIMEOUT_MS
        fun reply(sent: CompletableFuture<String?>) =
            OriginalBikeProtocol.parseHex(sent.await(deadline - SystemClock.elapsedRealtime(), "sensor reply"))
        try {
            val rpm = send(OriginalBikeProtocol.Query.RPM)
            // Until the board's reply format is known, don't ask for values it may already send.
            if (!separateReplies) {
                val first = reply(rpm)
                if (OriginalBikeProtocol.isCombined(first)) return OriginalBikeProtocol.decodeCombined(first)
            }
            val power = send(OriginalBikeProtocol.Query.POWER)
            val resistance = send(OriginalBikeProtocol.Query.RESISTANCE)
            val metrics = OriginalBikeProtocol.decodeSeparate(reply(rpm), reply(power), reply(resistance))
            separateReplies = true
            return metrics
        } finally {
            // A reply that comes after its round is over is dropped: its id is no longer known.
            pending.clear()
        }
    }

    private fun send(query: OriginalBikeProtocol.Query): CompletableFuture<String?> {
        val id = "openride-${System.identityHashCode(this)}-${requests++}"
        val reply = CompletableFuture<String?>()
        pending[id] = reply
        lost?.let { throw it }
        val message = Message.obtain(null, MSG_READ_ONCE).apply {
            data.putString("requestId", id)
            data.putString("command", query.command)
            replyTo = inbox
        }
        try {
            (remote ?: throw IOException("SensorData not connected")).send(message)
        } catch (e: RemoteException) {
            throw IOException("SensorData disconnected", e)
        }
        return reply
    }

    private fun receive(message: Message) {
        if (message.what != MSG_RESPONSE) return
        val id = message.data.getString("requestId") ?: return
        pending[id]?.complete(message.data.getString("responseHexString"))
    }

    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
        if (binder == null) fail("SensorData returned no binder") else connected.complete(Messenger(binder))
    }

    override fun onServiceDisconnected(name: ComponentName?) = fail("SensorData disconnected")
    override fun onBindingDied(name: ComponentName?) = fail("SensorData binding died")
    override fun onNullBinding(name: ComponentName?) = fail("SensorData refused the binding")

    private fun fail(reason: String) {
        val error = IOException(reason)
        lost = error
        connected.completeExceptionally(error)
        pending.values.forEach { it.completeExceptionally(error) }
    }

    override fun close() {
        if (!bound) return
        bound = false
        try {
            context.unbindService(this)
        } catch (_: IllegalArgumentException) {
            // A refused binding may already be gone.
        }
    }

    /** Waits, interruptibly (so a cancelled reader stops at once), and fails as [IOException]. */
    private fun <T> CompletableFuture<T>.await(timeoutMs: Long, what: String): T = try {
        get(timeoutMs.coerceAtLeast(0), TimeUnit.MILLISECONDS)
    } catch (e: TimeoutException) {
        throw IOException("$what timed out (serial port busy?)", e)
    } catch (e: ExecutionException) {
        throw IOException(e.cause?.message, e.cause)
    }

    companion object {
        private const val SERVICE_PACKAGE = "com.peloton.service.SensorData"
        private const val MSG_READ_ONCE = 12
        private const val MSG_RESPONSE = 14
        private const val BIND_TIMEOUT_MS = 3_000L
        private const val ROUND_TIMEOUT_MS = 1_000L
        private const val ROUND_ATTEMPTS = 3

        /** The service also ships on equipment with other boards, so the model has to match too. */
        private val ORIGINAL_BIKE = Regex("(?:PLTN-)?RB1V[OQ](?:-[0-9]+)?", RegexOption.IGNORE_CASE)

        fun isOriginalBike(model: String?): Boolean = model != null && ORIGINAL_BIKE.matches(model)

        /**
         * Whether this is one of the newer tablets (G700, PLTN-ATR) on a regular Bike. Peloton puts
         * the same tablets on the Bike+ and other machines, so [platform], Peloton's own setting,
         * has to say "v1", or say nothing while the tablet's `SensorData` offers to read a bike.
         */
        fun isOriginalBikeOnNewTablet(
            model: String?,
            device: String?,
            platform: () -> String?,
            readsBikes: () -> Boolean,
        ): Boolean {
            val newTablet = listOfNotNull(model, device).any {
                it.contains("G700", ignoreCase = true) || it.startsWith("PLTN-ATR", ignoreCase = true)
            }
            if (!newTablet) return false
            val name = platform()?.trim().orEmpty()
            return if (name.isEmpty()) readsBikes() else name.equals("v1", ignoreCase = true)
        }

        /**
         * What Peloton's settings call this machine. Newer Affernets also write a second, more exact
         * setting; it only speaks when the first is blank, so it can't turn a known machine into
         * another. Android may withhold either one from [read], which then counts as blank.
         */
        fun platform(read: (key: String) -> String?): String? {
            fun setting(key: String) = try {
                read(key)?.takeIf(String::isNotBlank)
            } catch (_: SecurityException) {
                null
            }
            return setting("peloton_platform") ?: setting("peloton_platform_variant")
        }

        /** Whether the stock service on this tablet says it reads a bike's board. */
        fun readsBikes(context: Context): Boolean =
            context.packageManager.resolveService(intent().setComponent(null).setPackage(SERVICE_PACKAGE), 0) != null

        fun intent(): Intent = Intent("android.intent.action.peloton.SensorData")
            .addCategory("com.peloton.sensor.category.BIKE")
            .setComponent(ComponentName(SERVICE_PACKAGE, "com.peloton.sensor.SensorService"))
    }
}

/** The Bike+, over the tablet's USB connection to its controller. Reads only. */
internal class BikePlusUsbLink(
    private val context: Context,
    private val usb: UsbManager,
    private val device: UsbDevice,
    /** Whether Android's USB question may be shown now, or was already this time around. */
    private val mayAsk: () -> Boolean,
) : BikeBoardLink {
    override val name = "Bike+ USB"

    private var connection: UsbDeviceConnection? = null
    private val claimed = mutableListOf<UsbInterface>()
    private lateinit var input: UsbEndpoint
    private lateinit var output: UsbEndpoint

    override fun open() {
        if (!usb.hasPermission(device)) {
            if (mayAsk()) {
                // The answer isn't listened for: the next attempt simply finds the permission.
                val answered = Intent("${context.packageName}.USB_ANSWERED").setPackage(context.packageName)
                usb.requestPermission(device, PendingIntent.getBroadcast(context, 0, answered, PendingIntent.FLAG_IMMUTABLE))
            }
            throw UsbPermissionNeeded()
        }
        val control = device.findInterface(UsbConstants.USB_CLASS_COMM)
        val data = device.findInterface(UsbConstants.USB_CLASS_CDC_DATA)
        input = data.bulkEndpoint(UsbConstants.USB_DIR_IN)
        output = data.bulkEndpoint(UsbConstants.USB_DIR_OUT)
        val opened = usb.openDevice(device) ?: throw IOException("could not open the Bike+ controller")
        connection = opened
        for (port in listOf(control, data)) {
            if (!opened.claimInterface(port, true)) throw IOException("Bike+ USB interface busy")
            claimed += port
        }
        // Standard USB serial setup: 115200 baud, 8 data bits, no parity, 1 stop bit; DTR and RTS on.
        val coding = ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(BikePlusProtocol.BAUD).put(0).put(0).put(8).array()
        opened.configure(SET_LINE_CODING, 0, control.id, coding)
        opened.configure(SET_CONTROL_LINE_STATE, 3, control.id, null)
        BikePlusProtocol.checkIdentity(exchange(BikePlusProtocol.IDENTIFY, IDENTIFY_TIMEOUT_MS))
    }

    override fun read(): BikeMetrics = BikePlusProtocol.decodeStatus(exchange(BikePlusProtocol.READ_STATUS, TIMEOUT_MS))

    /** One request and its whole 256-byte reply, however many pieces that arrives in. */
    private fun exchange(request: ByteArray, timeoutMs: Int): ByteArray {
        val port = connection ?: throw IOException("Bike+ USB not open")
        if (port.bulkTransfer(output, request, request.size, TIMEOUT_MS) != request.size) throw IOException("Bike+ USB write failed")
        val reply = ByteArray(BikePlusProtocol.FRAME_SIZE)
        val part = ByteArray(input.maxPacketSize.coerceIn(1, reply.size))
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var done = 0
        while (done < reply.size) {
            // Android reads a timeout of 0 as "wait for ever", so it must never get there.
            val left = (deadline - SystemClock.elapsedRealtime()).toInt()
            val count = if (left <= 0) -1 else port.bulkTransfer(input, part, part.size, left)
            if (count < 0) throw IOException("Bike+ sent $done of ${reply.size} bytes")
            if (count > reply.size - done) throw IOException("oversized Bike+ reply")
            part.copyInto(reply, done, 0, count)
            done += count
        }
        return reply
    }

    override fun close() {
        val port = connection ?: return
        connection = null
        claimed.forEach { port.releaseInterface(it) }
        claimed.clear()
        port.close()
    }

    private fun UsbDeviceConnection.configure(request: Int, value: Int, index: Int, bytes: ByteArray?) {
        val size = bytes?.size ?: 0
        if (controlTransfer(HOST_TO_INTERFACE, request, value, index, bytes, size, TIMEOUT_MS) != size) {
            throw IOException("Bike+ USB setup 0x${request.toString(16)} failed")
        }
    }

    private fun UsbDevice.findInterface(kind: Int): UsbInterface =
        (0 until interfaceCount).map(::getInterface).firstOrNull { it.interfaceClass == kind }
            ?: throw IOException("Bike+ USB interface $kind missing")

    private fun UsbInterface.bulkEndpoint(direction: Int): UsbEndpoint =
        (0 until endpointCount).map(::getEndpoint)
            .firstOrNull { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == direction }
            ?: throw IOException("Bike+ USB endpoint missing")

    companion object {
        private const val TIMEOUT_MS = 100
        private const val IDENTIFY_TIMEOUT_MS = 500
        private const val HOST_TO_INTERFACE = 0x21
        private const val SET_LINE_CODING = 0x20
        private const val SET_CONTROL_LINE_STATE = 0x22

        fun find(usb: UsbManager): UsbDevice? = usb.deviceList.values.firstOrNull {
            it.vendorId == BikePlusProtocol.VENDOR_ID && it.productId == BikePlusProtocol.PRODUCT_ID
        }
    }
}
