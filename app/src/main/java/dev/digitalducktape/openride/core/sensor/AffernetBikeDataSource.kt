package dev.digitalducktape.openride.core.sensor

import android.content.Context
import android.util.Log
import dev.digitalducktape.openride.core.telemetry.BikeSensor
import dev.digitalducktape.openride.core.telemetry.BikeSensorState
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.SensorPath
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.trackSafely
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The real [BikeDataSource] for Peloton hardware: binds *both* affernet sensor interfaces and
 * keeps whichever one the board actually feeds.
 *
 * ## Why arbitration is needed
 *
 * The affernet service exposes two binders that carry the identical `BikeData` frame, and which
 * one streams depends on the board:
 *
 * | Board | Android | Streams over |
 * |---|---|---|
 * | Bike Gen 2 (`RB1VQ`) | 11 | `IV1Interface` ([PelotonBikeDataSource]) |
 * | Bike+ (`topaz`) | 10 | `IBikeInterface` ([PelotonBikeInterfaceDataSource]) |
 * | `g700` (`PLTN-RTR01`, TITAN sensor board) | 13 | `IBikeInterface`; the V1 bind returns null (#63) |
 *
 * There is no reliable way to tell them apart up front. A build-property check would be a guess,
 * and the failure mode is silent: on the Bike+ the `IV1Interface` bind *succeeds* and
 * `registerCallback` is *accepted*, and then no frame ever arrives — confirmed on-device with a
 * rider pedaling. So instead of predicting, this source starts both and lets the hardware
 * answer: **the first path to deliver a real frame wins**, and the other is unbound.
 *
 * ## One interface refused is a normal outcome (#63)
 *
 * Losing one interface is expected, not an error: the g700 answers every `IV1Interface` bind
 * with a null binding ("requested binder for V1 while attached to TITAN") and streams on
 * `IBikeInterface`. Whatever stops a path — a null binding, `bindService` refused, a bind that
 * throws `SecurityException`, a dead binding, a failed `registerCallback` — shows up as that
 * path's [BoundBikeDataSource.bindFailure]. The race logs it once, keeps waiting on the other
 * interface, and never settles on a failed path. Only when *both* have failed does it log one
 * line naming both reasons; the state stays [ConnectionState.Unavailable] (what an ordinary
 * phone reads, and what the app's offline rule turns into "sensors offline"), and both paths
 * keep their own capped rebind going, so a service that recovers is still picked up.
 *
 * ## Both affernet interfaces denied: AfferFree
 *
 * Newer affernet firmware (seen on 3.6.2) accepts both binds but throws `SecurityException:
 * Untrusted Affernet caller` from `registerCallback`. A third, optional candidate covers that:
 * [AfferFreeBikeDataSource], served by the open-source AfferFree app when the rider has installed
 * it. It races like the other two and comes last in the fixed order below, so a bike whose
 * affernet still answers normally keeps using it.
 *
 * ## Both affernet interfaces denied: the built-in reader
 *
 * Most riders won't have that app, so OpenRide can also read the board itself:
 * [DirectBikeDataSource]. It is not in the race from the start, because the board should have one
 * reader at a time. Once Affernet is done with both binds and at least one was a refusal
 * ([BoundBikeDataSource.accessDenied]; a service that is only missing or restarting doesn't
 * count), [takeOver] takes both affernet paths out of the race and starts the reader.
 * If AfferFree is installed and answering its bind, it gets [AFFERFREE_HEAD_START_MS] first.
 *
 * **The refused binding stays open on purpose.** Peloton's home app reconnects to Affernet every
 * 30 s. With nobody else bound, each reconnect creates and destroys the service, and each creation
 * opens the board's serial port and probes it. On an RB1VQ (2026-12-19, Affernet 3.4.1) one of
 * those probes ran into the reader, and the sensors stayed silent for every app until the tablet
 * was restarted. While our binding keeps the one service alive it doesn't probe again, and an
 * Affernet with no callback registered leaves the port alone, so the reader works next to it.
 * Only if the reader gets nothing that way within [READER_TRIAL_MS] is the binding closed and
 * Affernet asked to stop, in case that firmware does hold the port. By then the reader has also
 * tried Peloton's workout service ([WorkoutMetricsLink]), which gets its numbers from Affernet:
 * stopping Affernet freezes them, in Peloton's own ride too (https://github.com/doudar/grupetto/issues/164).
 * Never on a regular Bike with the newer tablet, where they may be the only numbers there are.
 *
 * ## Both answering
 *
 * The race looks at both paths every [RACE_POLL_MS]; if both have a frame by the same look,
 * `IV1Interface` wins (a fixed order, so the outcome never depends on scheduling). The loser is
 * stopped — callback unregistered, `unbindService`, pending rebind cancelled — and nothing it
 * publishes afterwards reaches [metrics], which only ever follows the adopted path.
 *
 * ## The adopted path dies
 *
 * The adopted source rebinds itself first ([ServiceRebinder]); an affernet restart normally
 * comes back within a few seconds. If its own state stays off [ConnectionState.Connected] for
 * [SensorOfflineAfter] — the same window after which the app calls the sensors offline (#56) —
 * the race reopens: the released interface is bound again, the poll fallback is re-armed, and
 * the first path to deliver a frame is adopted, exactly as at start. A board that goes *quiet*
 * behind a live binding is not a dead path (both interfaces carry the same board, so rebinding
 * fixes nothing): [watchFrames] reports it [ConnectionState.Disconnected] and the path is kept.
 *
 * That also means adding a board costs nothing here. A future variant that feeds some third
 * binder needs a new [BoundBikeDataSource] and one more entry in the race, not a device
 * allowlist.
 *
 * ## Poll fallback
 *
 * If neither path pushes within [PUSH_GRACE_MS], this polls `IBikeInterface.getBikeData`
 * (transaction 14) at [POLL_INTERVAL_MS]. A board that accepts a callback registration but never
 * fires it still answers a synchronous read, so polling turns "bound but silent" from a dead end
 * into working metrics. Polling only ever starts if pushing has already failed, and a successful
 * poll marks that path Connected through the same first-frame-wins race.
 *
 * ## Honesty contract
 *
 * [ConnectionState.Connected] is reported only once a real frame has been decoded, from either
 * path. A bind that never produces data leaves this [ConnectionState.Unavailable] rather than
 * showing zeros as if they were live readings (PRD P0-9). Once adopted, a path that stops
 * delivering frames for [SENSOR_SILENT_AFTER_MS] reads [ConnectionState.Disconnected] until they
 * return ([watchFrames], issue #56).
 */
class AffernetBikeDataSource(
    private val scope: CoroutineScope,
    private val v1: BoundBikeDataSource,
    private val bikeInterface: PollableBikeDataSource,
    private val telemetry: Telemetry = NoOpTelemetry,
    private val afferFree: BoundBikeDataSource? = null,
    private val direct: BoundBikeDataSource? = null,
    /** Null where Affernet must be left running: it feeds the reader's own fallback. */
    private val stopAffernet: (() -> Unit)? = {},
) : BikeDataSource {

    /**
     * Production wiring: the two stock affernet binder paths, AfferFree if it's installed, and the
     * built-in reader, which holds the board only while [boardWanted].
     */
    constructor(
        context: Context,
        scope: CoroutineScope,
        boardWanted: Flow<Boolean>,
        telemetry: Telemetry = NoOpTelemetry,
    ) : this(
        scope = scope,
        v1 = PelotonBikeDataSource(context),
        bikeInterface = PelotonBikeInterfaceDataSource(context),
        telemetry = telemetry,
        afferFree = AfferFreeBikeDataSource(context),
        direct = DirectBikeDataSource(context, scope, boardWanted),
        stopAffernet = if (DirectBikeDataSource.isOriginalBikeOnNewTablet(context)) {
            null
        } else {
            { DirectBikeDataSource.stopAffernet(context) }
        },
    )

    private val affernetPaths = listOf(PATH_V1 to v1, PATH_BIKE to bikeInterface)
    private val afferFreePath = listOfNotNull(afferFree?.let { PATH_AFFERFREE to it })
    private val directPath = listOfNotNull(direct?.let { PATH_DIRECT to it })

    /** Affernet turned this app away and [takeOver] ran: its two paths are out until a restart. */
    @Volatile
    private var tookOver = false

    /** Direct reader yielded to avoid USB contention with a permission-denied AfferFree provider. */
    private val directYielded = AtomicBoolean(false)

    /** True once the initial [READER_TRIAL_MS] window next to Affernet has completed. */
    @Volatile
    private var affernetTrialFinished = false

    /** [BoundBikeDataSource.consecutiveIoFailures] already seen before Affernet was stopped. */
    @Volatile
    private var baselineIoFailures = 0

    /** The paths in the race right now, in the fixed order that settles a tie. */
    private val candidates: List<Pair<String, BoundBikeDataSource>>
        get() = if (tookOver) afferFreePath + directPath else affernetPaths + afferFreePath

    private val _metrics = MutableStateFlow(BikeMetrics.ZERO)
    override val metrics: StateFlow<BikeMetrics> = _metrics.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _providerPermissionBlocked = MutableStateFlow(false)

    /**
     * `true` when [direct] yielded after repeated I/O errors while an installed AfferFree/Grupetto
     * provider denied bind permission (Android's install-order normal-permission gap). Used to show
     * an actionable offline banner instead of generic cable-check advice.
     */
    val providerPermissionBlocked: StateFlow<Boolean> = _providerPermissionBlocked.asStateFlow()

    /**
     * Which binder ended up feeding metrics, or `null` while the race is open (at start, or
     * reopened after the adopted path died). Exposed for on-device verification and diagnostics.
     */
    @Volatile
    var activePath: String? = null
        private set

    /** Everything [start] launches, so [stop] can take it all down. */
    private val jobs = mutableListOf<Job>()

    /** What [adopt] launches for the current winner; cancelled when the race reopens. */
    private val adoptJobs = mutableListOf<Job>()
    private var pollJob: Job? = null
    private var silenceJob: Job? = null
    private var directStartJob: Job? = null

    /** Paths whose failure this race round has logged already, and whether all-failed has been. */
    private val failuresLogged = mutableSetOf<String>()
    private var allFailedLogged = false

    /** `bike_sensor` goes out once for this source (once per process: the container owns one). */
    private val connectedReported = AtomicBoolean(false)
    private val unavailableReported = AtomicBoolean(false)

    /** Binds all candidate interfaces and starts the race. Safe on any device; never throws. */
    fun start() {
        candidates.forEach { (_, source) -> source.start() }

        // No frame at all in the first SENSOR_UNAVAILABLE_AFTER_MS: report it. Cancelled the moment a path wins.
        silenceJob = scope.launch {
            delay(SENSOR_UNAVAILABLE_AFTER_MS)
            if (activePath == null && !connectedReported.get() && unavailableReported.compareAndSet(false, true)) {
                telemetry.trackSafely { BikeSensor(BikeSensorState.UNAVAILABLE, null) }
            }
        }.also { jobs += it }
        openRace()
    }

    /** Starts (or restarts) the race and arms the poll fallback. All paths must be started. */
    private fun openRace() {
        failuresLogged.clear()
        allFailedLogged = false
        jobs += scope.launch { race() }
        jobs += scope.launch {
            // Give the push paths a fair chance before falling back to polling, so a board that
            // does push is never polled needlessly.
            delay(PUSH_GRACE_MS)
            if (activePath == null && !tookOver) startPolling()
        }
    }

    /** Affernet has answered both binds with a no, and at least one was "not this app". */
    private fun affernetRefused(): Boolean =
        affernetPaths.all { (_, source) -> source.bindFailure != null } &&
            affernetPaths.any { (_, source) -> source.accessDenied }

    /** Takes Affernet out of the race for the rest of this run and starts the built-in reader (see above). */
    private fun takeOver() {
        Log.w(TAG, "Affernet turns this app away; reading the board directly")
        tookOver = true
        failuresLogged.clear()
        allFailedLogged = false
        pollJob?.cancel()
        pollJob = null
        // A path the board has no use for would only go on retrying; the refused one stays bound.
        affernetPaths.forEach { (_, source) -> if (!source.accessDenied) source.stop() }
        scheduleDirectStart(waitForAffernetProbe = true)
    }

    /**
     * Gives any installed AfferFree provider (standalone `org.afferfree` or Grupetto's exported
     * `AfferFreeProviderService`) a clean [AFFERFREE_HEAD_START_MS] window before starting
     * [DirectBikeDataSource], so OpenRide never collides with an active AfferFree USB owner.
     */
    private fun scheduleDirectStart(waitForAffernetProbe: Boolean) {
        directStartJob?.cancel()
        directStartJob = scope.launch {
            if (waitForAffernetProbe) {
                // Binding has just made Affernet probe the board; let it finish.
                delay(AFFERNET_PROBE_MS)
            }
            // An installed AfferFree provider reads the same USB board, so let it answer before competing.
            if (afferFree != null && afferFree.bindFailure == null) delay(AFFERFREE_HEAD_START_MS)
            if (activePath != null || direct == null || directYielded.get()) return@launch
            if (afferFree?.accessDenied == true) {
                Log.w(
                    TAG,
                    "AfferFree provider denied bind permission (${afferFree.bindFailure}); " +
                        "trying direct reader (will yield if another app holds the board)",
                )
            }
            direct.start()
            if (waitForAffernetProbe) {
                delay(READER_TRIAL_MS)
                if (directYielded.get()) return@launch
                if (stopAffernet != null && direct.framesReceived == 0L && activePath == null) {
                    Log.w(TAG, "no reading next to Affernet; closing the bindings and asking it to stop")
                    affernetPaths.forEach { (_, source) -> source.stop() }
                    stopAffernet()
                    baselineIoFailures = direct.consecutiveIoFailures
                }
                affernetTrialFinished = true
            } else {
                affernetTrialFinished = true
            }
        }
    }

    /**
     * True once [direct] has hit [USB_CONTENTION_THRESHOLD] consecutive I/O errors while an
     * installed AfferFree/Grupetto provider denied bind permission. If [direct] has not read any
     * frame yet, waits until [affernetTrialFinished] so an original Bike serial lock from Affernet
     * during [READER_TRIAL_MS] is not mistaken for contention with a stopped provider.
     */
    private fun shouldYieldDirect(): Boolean {
        if (!tookOver || directYielded.get() || afferFree?.accessDenied != true) return false
        val d = direct ?: return false
        // Read affernetTrialFinished before baselineIoFailures (opposite of scheduleDirectStart's
        // write order) so any baseline snapshotted when stopping Affernet is visible here.
        val trialFinished = affernetTrialFinished
        if (d.framesReceived == 0L && !trialFinished) return false
        val failures = d.consecutiveIoFailures
        if (failures < baselineIoFailures) baselineIoFailures = failures
        return (failures - baselineIoFailures) >= USB_CONTENTION_THRESHOLD
    }

    /**
     * Stands down [direct] for the rest of this session so it stops fighting an active
     * AfferFree/Grupetto USB owner that OpenRide lacks permission to bind.
     */
    private fun yieldDirect() {
        if (!directYielded.compareAndSet(false, true)) return
        activePath = null
        _providerPermissionBlocked.value = true
        _connectionState.value = ConnectionState.Unavailable
        directStartJob?.cancel()
        directStartJob = null
        adoptJobs.forEach { it.cancel() }
        adoptJobs.clear()
        direct?.stop()
        Log.w(
            TAG,
            "yielding direct board reader after repeated I/O errors while an AfferFree provider " +
                "denied bind permission (${afferFree?.bindFailure}); install the OpenRide APK " +
                "again over the existing app so Android grants the permission",
        )
    }

    /** Unbinds all interfaces and stops all polling and observation. Safe before [start]. */
    fun stop() {
        directStartJob?.cancel()
        directStartJob = null
        jobs.forEach { it.cancel() }
        jobs.clear()
        adoptJobs.forEach { it.cancel() }
        adoptJobs.clear()
        pollJob = null
        silenceJob = null
        (affernetPaths + afferFreePath + directPath).forEach { (_, source) -> source.stop() }
        tookOver = false
        directYielded.set(false)
        affernetTrialFinished = false
        baselineIoFailures = 0
        activePath = null
        _connectionState.value = ConnectionState.Unavailable
        _providerPermissionBlocked.value = false
    }

    /**
     * Waits for the first path to report [ConnectionState.Connected] — which each source does
     * only on a decoded frame — then latches onto it and releases the others. A path with a
     * [BoundBikeDataSource.bindFailure] is never Connected, so it can't win; it is only logged.
     */
    private suspend fun race() {
        while (activePath == null && !directYielded.get()) {
            noteFailures()
            if (!tookOver && direct != null && affernetRefused()) takeOver()
            if (shouldYieldDirect()) {
                yieldDirect()
                return
            }
            val winner = candidates.firstOrNull { (_, source) ->
                source.connectionState.value == ConnectionState.Connected
            }
            if (winner != null) {
                val (path, source) = winner
                val losers = candidates.filter { it.first != path }
                adopt(source, path, losers)
            } else {
                delay(RACE_POLL_MS)
            }
        }
    }

    private fun adopt(
        winner: BoundBikeDataSource,
        path: String,
        losers: List<Pair<String, BoundBikeDataSource>>,
    ) {
        activePath = path
        directStartJob?.cancel()
        directStartJob = null
        silenceJob?.cancel()
        silenceJob = null
        // A board that only answers polls wins the race on the bike interface too: say which fed it.
        val reported = when {
            path == PATH_V1 -> SensorPath.IV1_INTERFACE
            path == PATH_AFFERFREE -> SensorPath.AFFERFREE
            path == PATH_DIRECT -> SensorPath.DIRECT
            pollJob != null -> SensorPath.POLLING
            else -> SensorPath.BIKE_INTERFACE
        }
        if (connectedReported.compareAndSet(false, true)) {
            telemetry.trackSafely { BikeSensor(BikeSensorState.CONNECTED, reported) }
        }
        // The single most useful line in a field bug report: which binder this board feeds.
        val how = when (reported) {
            SensorPath.POLLING -> "polling getBikeData"
            SensorPath.DIRECT -> "reading the board"
            else -> "push"
        }
        val loserSummary = losers.joinToString(", ") { (name, source) ->
            source.bindFailure?.let { "$name (unavailable: $it)" } ?: name
        }
        Log.i(TAG, "sensor path adopted: $path ($how); releasing $loserSummary")
        losers.forEach { (_, source) -> source.stop() }
        // Polling only feeds the IBikeInterface path; if another path won, stand it down.
        if (path != PATH_BIKE) {
            pollJob?.cancel()
            pollJob = null
        }
        adoptJobs += scope.launch { winner.metrics.collect { _metrics.value = it } }
        // The winner's own state, but a board gone quiet behind a live binding reads Disconnected.
        adoptJobs += scope.watchFrames(winner.connectionState, { winner.framesReceived }, _connectionState)
        // Poll consecutiveIoFailures after direct is adopted (a USB fight often sneaks in one frame
        // first, exits race(), and then fails repeatedly while connectionState stays Unavailable).
        if (path == PATH_DIRECT && afferFree?.accessDenied == true) {
            adoptJobs += scope.launch {
                while (isActive) {
                    if (shouldYieldDirect()) {
                        yieldDirect()
                        return@launch
                    }
                    delay(RACE_POLL_MS)
                }
            }
        }
        // A winner whose binding stays down for the offline window: reopen the race (#63).
        adoptJobs += scope.launch {
            winner.connectionState.collectLatest { state ->
                if (state != ConnectionState.Connected) {
                    delay(SensorOfflineAfter)
                    reopen(winner, path, losers)
                }
            }
        }
    }

    /**
     * The adopted [winner] has been off [ConnectionState.Connected] for [SensorOfflineAfter]:
     * bind the released interfaces again and race all candidates, as at start. The winner keeps
     * its own rebind running, so whichever path delivers a frame first is adopted and the others
     * released. [connectionState] keeps its last value (not Connected) until then.
     */
    private fun reopen(
        winner: BoundBikeDataSource,
        path: String,
        losers: List<Pair<String, BoundBikeDataSource>>,
    ) {
        if (directYielded.get()) return
        // First: stops the old winner's collectors (this call runs inside one of them; it is not
        // suspending, so it finishes), and a new adoption can't be cancelled by mistake.
        adoptJobs.forEach { it.cancel() }
        adoptJobs.clear()
        Log.w(
            TAG,
            "sensor path $path lost (${winner.bindFailure ?: winner.connectionState.value}) for " +
                "${SensorOfflineAfter.inWholeSeconds} s; reopening the race on all interfaces",
        )
        activePath = null
        if (tookOver) {
            // Avoid 2-way/3-way USB contention: release the direct USB reader first, re-probe
            // installed AfferFree providers (standalone or Grupetto) cleanly from highest priority
            // during AFFERFREE_HEAD_START_MS, and only fall back to direct USB if none answers.
            baselineIoFailures = 0
            direct?.stop()
            afferFree?.stop()
            afferFree?.start()
            scheduleDirectStart(waitForAffernetProbe = false)
        } else {
            losers.forEach { (_, source) -> source.start() }
        }
        openRace()
    }

    /**
     * Logs each path's bind failure once per race round, and — when every candidate has failed —
     * one line naming all reasons: the line a bug report from new hardware needs (#63).
     */
    private fun noteFailures() {
        val failed = candidates.mapNotNull { (path, source) ->
            source.bindFailure?.let { path to it }
        }
        val alive = candidates.filter { (_, source) -> source.bindFailure == null }

        if (alive.isNotEmpty()) {
            val remaining = alive.joinToString(", ") { it.first }
            for ((path, reason) in failed) {
                if (failuresLogged.add(path)) {
                    Log.w(TAG, "$path unavailable: $reason; continuing on $remaining")
                }
            }
        } else if (!allFailedLogged) {
            allFailedLogged = true
            val reasons = failed.joinToString("; ") { (path, reason) -> "$path: $reason" }
            Log.w(
                TAG,
                "no sensor interface available: $reasons. " +
                    "Sensors stay unavailable; bindings keep retrying",
            )
        }
    }

    /**
     * Reads `getBikeData` on a fixed interval. Started only when neither path has pushed. Keeps
     * running once started, because a board that does not push will not start doing so — the
     * poll *is* the feed from then on.
     */
    private fun startPolling() {
        if (pollJob != null) return
        val job = scope.launch {
            while (isActive) {
                bikeInterface.pollBikeData()
                delay(POLL_INTERVAL_MS)
            }
        }
        pollJob = job
        jobs += job
    }

    private companion object {
        const val TAG = "AffernetBikeSource"

        const val PATH_V1 = "IV1Interface"
        const val PATH_BIKE = "IBikeInterface"
        const val PATH_AFFERFREE = "AfferFree"
        const val PATH_DIRECT = "direct"

        /** How long an installed AfferFree has to deliver a frame before the built-in reader starts. */
        const val AFFERFREE_HEAD_START_MS = 5_000L

        /** How long Affernet is left to probe the board after a bind, before the reader starts. */
        const val AFFERNET_PROBE_MS = 2_000L

        /**
         * How long the reader tries next to a bound Affernet before that is closed and stopped. Long
         * enough for a silent board and then the workout service, with every step at its time limit
         * (15.5 s).
         */
        const val READER_TRIAL_MS = 16_000L

        /** How long to wait for a pushed frame before polling instead. */
        const val PUSH_GRACE_MS = 5_000L

        /** Poll cadence once pushing has been ruled out; ~1 Hz suits the in-ride metrics UI. */
        const val POLL_INTERVAL_MS = 1_000L

        /** How often the race checks for a winner. Short enough to feel instant at ride start. */
        const val RACE_POLL_MS = 100L

        /** No frame this long after start reads as `bike_sensor` unavailable. */
        const val SENSOR_UNAVAILABLE_AFTER_MS = 30_000L

        /**
         * Consecutive direct-reader I/O failures (without a sustained healthy session) before
         * yielding when an installed AfferFree/Grupetto provider denied bind permission.
         */
        const val USB_CONTENTION_THRESHOLD = 3
    }
}
