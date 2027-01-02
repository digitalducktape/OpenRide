package dev.digitalducktape.openride.core.sensor

import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/**
 * Reads the bike's board without Affernet, for bikes whose Affernet turns other apps away
 * (3.6.2, November 2026). [AffernetBikeDataSource] starts it only after that has happened and
 * explains there how the two share a tablet: the board should have one reader at a time.
 *
 * The original Bike is read through Peloton's `SensorData` service ([SensorDataLink]), the Bike+
 * over USB ([BikePlusUsbLink]). Both only ever ask for readings. When `SensorData` stops answering,
 * the numbers Peloton's workout service publishes are next ([WorkoutMetricsLink]). It has some only
 * while a ride is open in Peloton's own app, so after a few silent seconds `SensorData` is tried again.
 *
 * While this holds the board, Peloton's own app can't read it. So it lets go whenever [wanted]
 * is false (OpenRide in the background with no ride recording) and takes it up again after.
 *
 * [ConnectionState.Connected] means a reading was decoded, as on every other path. A lost link is
 * closed and reopened with a delay that doubles from [RETRY_MIN_MS] to [RETRY_MAX_MS].
 */
class DirectBikeDataSource internal constructor(
    private val scope: CoroutineScope,
    private val wanted: Flow<Boolean>,
    private val io: CoroutineContext,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    /** The link for this bike, or null when it has no board OpenRide can read. */
    private val newLink: (mayAskForUsb: () -> Boolean) -> BikeBoardLink?,
) : BoundBikeDataSource {

    constructor(context: Context, scope: CoroutineScope, wanted: Flow<Boolean>) : this(
        scope = scope,
        wanted = wanted,
        io = Dispatchers.IO,
        newLink = { mayAsk -> linkFor(context, mayAsk) },
    )

    private val _metrics = MutableStateFlow(BikeMetrics.ZERO)
    override val metrics: StateFlow<BikeMetrics> = _metrics.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    @Volatile
    override var framesReceived: Long = 0L
        private set

    private val ioFailures = AtomicInteger(0)
    override val consecutiveIoFailures: Int get() = ioFailures.get()

    private val failure = BindFailure(TAG)
    override val bindFailure: String? get() = failure.reason

    private var job: Job? = null

    override fun start() {
        if (job?.isActive == true) return
        ioFailures.set(0)
        failure.pending()
        job = scope.launch {
            wanted.distinctUntilChanged().collectLatest { wanted ->
                if (wanted) {
                    keepReading()
                } else {
                    ioFailures.set(0)
                    Log.i(TAG, "in the background with no ride: board released")
                }
            }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
        ioFailures.set(0)
        _connectionState.value = ConnectionState.Unavailable
    }

    /** Runs until cancelled. Android's USB question is asked at most once per run. */
    private suspend fun keepReading() {
        var asked = false
        var retryMs = RETRY_MIN_MS
        while (true) {
            val link = newLink { !asked.also { asked = true } }
            if (link == null) {
                failure.record("no board this app can read directly")
                ioFailures.set(0)
            } else {
                var stable = false
                try {
                    readFrom(link) { reading ->
                        if (!stable && reading >= STABLE_SESSION) {
                            stable = true
                            ioFailures.set(0)
                            retryMs = RETRY_MIN_MS
                        }
                    }
                } catch (e: UsbPermissionNeeded) {
                    failure.record("${e.message}")
                    ioFailures.set(0)
                    retryMs = RETRY_MIN_MS
                } catch (e: IOException) {
                    failure.record("${link.name}: ${e.message}")
                    if (stable) ioFailures.set(1) else ioFailures.incrementAndGet()
                }
            }
            delay(retryMs)
            retryMs = (retryMs * 2).coerceAtMost(RETRY_MAX_MS)
        }
    }

    /** Opens [link] and publishes its readings until it fails or the reader is cancelled. */
    private suspend fun readFrom(link: BikeBoardLink, onReading: (sinceFirst: Duration) -> Unit) {
        var first: TimeMark? = null
        try {
            runInterruptible(io) { link.open() }
            while (true) {
                val reading = runInterruptible(io) { link.read() }
                framesReceived++
                _metrics.value = reading
                if (_connectionState.value != ConnectionState.Connected) {
                    Log.i(TAG, "reading the board through ${link.name}")
                    failure.clear()
                    _connectionState.value = ConnectionState.Connected
                }
                onReading((first ?: timeSource.markNow().also { first = it }).elapsedNow())
                delay(READ_INTERVAL_MS)
            }
        } finally {
            link.close()
            _connectionState.value = ConnectionState.Unavailable
        }
    }

    internal companion object {
        private const val TAG = "DirectBikeSource"
        private const val AFFERNET = "com.onepeloton.affernetservice"
        const val READ_INTERVAL_MS = 50L
        const val RETRY_MIN_MS = 1_000L
        const val RETRY_MAX_MS = 8_000L

        /**
         * How long a link must keep reading before it counts as a stable session that resets retry
         * backoff and [consecutiveIoFailures]. Prevents a USB fight from sneaking one frame through
         * and hammering the port every [RETRY_MIN_MS]. Time, not frames: the original Bike gives
         * about 2.5 readings a second, the Bike+ many more.
         */
        val STABLE_SESSION = 5.seconds

        internal fun linkFor(context: Context, mayAsk: () -> Boolean): BikeBoardLink? {
            val usb = context.getSystemService(UsbManager::class.java)
            val bikePlus = usb?.let(BikePlusUsbLink::find)
            return when {
                usb != null && bikePlus != null -> BikePlusUsbLink(context, usb, bikePlus, mayAsk)
                SensorDataLink.isOriginalBike(Build.MODEL) || isOriginalBikeOnNewTablet(context) ->
                    FallbackLink(SensorDataLink(context), WorkoutMetricsLink(context))
                else -> null
            }
        }

        /** Only when USB could be checked and has no Bike+ board on it. */
        fun isOriginalBikeOnNewTablet(context: Context): Boolean {
            val usb = context.getSystemService(UsbManager::class.java) ?: return false
            return BikePlusUsbLink.find(usb) == null && SensorDataLink.isOriginalBikeOnNewTablet(
                model = Build.MODEL,
                device = Build.DEVICE,
                platform = { SensorDataLink.platform { Settings.Global.getString(context.contentResolver, it) } },
                readsBikes = { SensorDataLink.readsBikes(context) },
            )
        }

        /**
         * Asks Android to stop Affernet. Best effort: it keeps running while another app is bound,
         * and Android starts it again when Peloton's own app next needs it.
         */
        fun stopAffernet(context: Context) {
            try {
                context.stopService(Intent().setClassName(AFFERNET, "$AFFERNET.AffernetService"))
            } catch (e: SecurityException) {
                Log.w(TAG, "Android wouldn't stop Affernet: ${e.message}")
            }
        }
    }
}
