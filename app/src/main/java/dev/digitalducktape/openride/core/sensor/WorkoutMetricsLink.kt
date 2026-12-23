/*
 * Ported to Kotlin from AfferFree v0.3.3 (https://github.com/doudar/AfferFree: MetricsLink).
 * Copyright (c) 2026 Anthony Doud, MIT License; the full text is in THIRD_PARTY_NOTICES.md.
 */
package dev.digitalducktape.openride.core.sensor

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.roundToInt

/**
 * The numbers Peloton's own workout service publishes about once a second, for a regular Bike whose
 * board can't be read directly. It only listens: it starts no workout and sends the bike nothing.
 */
internal class WorkoutMetricsLink(private val context: Context) : BikeBoardLink, ServiceConnection {
    override val name = "Peloton workout metrics"

    private val connected = CompletableFuture<IBinder>()
    private val registered = CompletableFuture<Unit>()
    private val listener = Listener(this)

    /** The newest reading nobody has taken yet, or the reason there will be no more. */
    private val updates = LinkedBlockingQueue<Result<BikeMetrics>>()
    private var bound = false
    private var hadReading = false

    @Volatile
    private var lost: IOException? = null

    override fun open() {
        try {
            bound = true
            if (!context.bindService(intent(), this, Context.BIND_AUTO_CREATE)) throw IOException("workout service bind refused")
        } catch (e: SecurityException) {
            throw IOException("workout service bind denied", e)
        }
        val service = connected.await(BIND_TIMEOUT_MS, "workout service bind")
        try {
            register(service, listener, registered)
        } catch (e: RejectedExecutionException) {
            throw IOException("workout service busy", e)
        }
        registered.await(CALL_TIMEOUT_MS, "workout service subscription")
    }

    /** Waits for the next reading. */
    override fun read(): BikeMetrics {
        lost?.let { throw it }
        val timeoutMs = if (hadReading) NEXT_READING_MS else FIRST_READING_MS
        val update = updates.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: throw IOException("no workout metrics")
        return update.getOrThrow().also { hadReading = true }
    }

    private fun accept(reading: BikeMetrics) {
        updates.clear()
        updates.offer(Result.success(reading))
    }

    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
        if (binder == null) fail("workout service returned no binder") else connected.complete(binder)
    }

    override fun onServiceDisconnected(name: ComponentName?) = fail("workout service disconnected")
    override fun onBindingDied(name: ComponentName?) = fail("workout service binding died")
    override fun onNullBinding(name: ComponentName?) = fail("workout service refused the binding")

    private fun fail(reason: String) {
        val error = IOException(reason)
        lost = error
        connected.completeExceptionally(error)
        registered.completeExceptionally(error)
        updates.offer(Result.failure(error))
    }

    override fun close() {
        if (!bound) return
        bound = false
        listener.link = null
        val service = connected.takeIf { it.isDone && !it.isCompletedExceptionally }?.get()
        // Not done yet means the worker is still registering: this makes it take that back itself.
        val late = registered.completeExceptionally(IOException("workout metrics closed"))
        if (service != null && !late && !registered.isCompletedExceptionally) {
            try {
                calls.execute { unregister(service, listener) }
            } catch (_: RejectedExecutionException) {
                // The service has stopped answering; the listener is already cut off here.
            }
        }
        try {
            context.unbindService(this)
        } catch (_: IllegalArgumentException) {
            // A refused binding may already be gone.
        }
    }

    private class Listener(@Volatile var link: WorkoutMetricsLink?) : Binder() {
        init {
            attachInterface(null, CALLBACK)
        }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(CALLBACK)
            try {
                val event = if (data.readInt() == 0) null else data.readBundle(WorkoutMetricsLink::class.java.classLoader)
                event?.let(::decode)?.let { link?.accept(it) }
            } catch (_: RuntimeException) {
                // Not a reading we understand. Without a good one, read() gives up by itself.
            }
            reply?.writeNoException()
            return true
        }
    }

    companion object {
        const val SERVICE_PACKAGE = "com.onepeloton.workoutservices.app"
        const val SERVICE = "com.onepeloton.workoutservices.metrics.IMetricsServiceInterface"
        const val CALLBACK = "com.onepeloton.workoutservices.metrics.IMetricsServiceCallback"
        const val REGISTER = 3
        const val UNREGISTER = 4
        private const val BIND_TIMEOUT_MS = 3_000L
        private const val CALL_TIMEOUT_MS = 1_500L
        private const val FIRST_READING_MS = 5_000L
        private const val NEXT_READING_MS = 6_000L

        /** A call into a stuck service can't be interrupted, so one thread takes them all. */
        private val calls = ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS, ArrayBlockingQueue(1))

        fun intent(): Intent = Intent(SERVICE).setPackage(SERVICE_PACKAGE)

        /** The reading in [event], or null when it isn't one or any number is missing or impossible. */
        fun decode(event: Bundle): BikeMetrics? {
            val kind = field(event, "metrics_callback_type_name")
            if (kind != null && kind != "METRICS") return null
            val bike = field(event, "metrics_bike_map")
            fun current(metric: String, max: Double): Double? =
                (field(field(bike, metric), "current") as? Number)?.toDouble()?.takeIf { it in 0.0..max }
            val watts = current("power", 2_000.0) ?: return null
            return BikeMetrics(
                cadenceRpm = (current("cadence", 199.0) ?: return null).roundToInt(),
                resistancePercent = (current("resistance", 100.0) ?: return null).roundToInt(),
                powerWatts = watts.roundToInt(),
                speedMph = pelotonSpeedMphFromPower(watts),
            )
        }

        @Suppress("DEPRECATION") // The value's type isn't known, and the typed getter needs API 33.
        private fun field(from: Any?, name: String): Any? = when (from) {
            is Bundle -> from.get(name)
            is Map<*, *> -> from[name]
            else -> null
        }

        /** Holds no [Context], so a stuck call leaks none. Undoes itself if the link closed meanwhile. */
        private fun register(service: IBinder, listener: Listener, result: CompletableFuture<Unit>) = calls.execute {
            try {
                if (result.isDone) return@execute
                if (service.interfaceDescriptor != SERVICE) throw IOException("not the workout service")
                call(service, listener, REGISTER)
                if (!result.complete(Unit)) unregister(service, listener)
            } catch (e: Exception) {
                result.completeExceptionally(e)
            }
        }

        private fun unregister(service: IBinder, listener: Listener) {
            try {
                call(service, listener, UNREGISTER)
            } catch (_: Exception) {
                // The service may be gone already.
            }
        }

        private fun call(service: IBinder, listener: Listener, code: Int) {
            val request = Parcel.obtain()
            val response = Parcel.obtain()
            try {
                request.writeInterfaceToken(SERVICE)
                request.writeStrongBinder(listener)
                if (!service.transact(code, request, response, 0)) throw IOException("workout service rejected the call")
                response.readException()
            } finally {
                response.recycle()
                request.recycle()
            }
        }

        private fun <T> CompletableFuture<T>.await(timeoutMs: Long, what: String): T = try {
            get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            throw IOException("$what timed out", e)
        } catch (e: ExecutionException) {
            throw IOException("$what: ${e.cause?.message}", e.cause)
        }
    }
}

/**
 * Reads through [first] until it fails, then through [second] until that fails too. The reader then
 * opens a new pair, so [first] always gets the next chance.
 */
internal class FallbackLink(private val first: BikeBoardLink, private val second: BikeBoardLink) : BikeBoardLink {
    private var active = first
    private var why: IOException? = null
    override val name get() = active.name

    override fun open() = try {
        first.open()
    } catch (e: IOException) {
        switch(e)
    }

    override fun read(): BikeMetrics {
        if (active === first) {
            try {
                return first.read()
            } catch (e: IOException) {
                switch(e)
            }
        }
        return orBothReasons { second.read() }
    }

    private fun switch(cause: IOException) {
        why = cause
        first.close()
        active = second
        orBothReasons { second.open() }
    }

    private fun <T> orBothReasons(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw IOException("${e.message} (after ${first.name}: ${why?.message})", e)
    }

    override fun close() {
        first.close()
        second.close()
    }
}
