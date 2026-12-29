package dev.digitalducktape.openride.core.telemetry

import dev.digitalducktape.openride.core.sensor.ConnectionState
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What a ride's tracker saw, ready for `ride_end`. */
data class RideSummary(
    val hr: HrState,
    val hrDrops: HrDropsBucket,
    val sensor: SensorState,
    val music: RideMusic?,
    val musicControlsUsed: Boolean,
    /** The floating card's part in the ride (#100); null for games rides. */
    val overlay: OverlayUse? = null,
    val overlayView: OverlayView? = null,
    val endedFrom: EndedFrom? = null,
    /** The rider's answer to Back's question; null for games rides, which have no such screen. */
    val back: BackUse? = null,
    /** What followed a class that played to its end; null otherwise. */
    val classFinish: ClassFinishChoice? = null,
    /** Whether there was a race against past rides, and if it was left showing; null for games rides. */
    val race: RaceUse? = null,
    /** Whether a guided workout's beeps were on; only sent for one. */
    val cues: CueSound = CueSound.ON,
) {
    companion object {
        val EMPTY = RideSummary(HrState.NONE, HrDropsBucket.ZERO, SensorState.NEVER, null, false)
    }
}

/**
 * Collects the per-ride props of `ride_end` (#85) while a ride runs: HR strap drops, bike sensor
 * drop-outs, and music use. [begin] starts watching, [end] stops and summarises. Nothing here
 * throws: a failure leaves the summary at its defaults rather than reaching the ride.
 *
 * Music is sampled by polling [ownMusic] every [MUSIC_SAMPLE_MS] (and once at [end]), since the
 * signal is a plain read of the now-playing state.
 *
 * @param hrConnection the strap's connection state
 * @param strapWanted false while OpenRide has let the strap go on purpose: a disconnect then is no drop
 * @param strapSaved the active rider has a strap saved
 * @param sensorsOffline the app's one bike-offline rule (`null` until known)
 * @param overlayBlocked why the floating card (#100) can't show right now ([OverlayUse.OFF] or
 *   [OverlayUse.NO_PERMISSION]), or null when it can; read at [end] for a ride it never showed in
 * @param cuesMuted the rider has a guided workout's beeps muted; read at [end]
 * @param now a monotonic clock in milliseconds, for how long each overlay view was on screen
 */
class RideTelemetryTracker(
    private val hrConnection: StateFlow<ConnectionState>,
    private val strapWanted: StateFlow<Boolean>,
    private val strapSaved: StateFlow<Boolean>,
    private val sensorsOffline: StateFlow<Boolean?>,
    private val ownMusic: OwnMusicSignal,
    private val scope: CoroutineScope,
    private val overlayBlocked: () -> OverlayUse? = { null },
    private val cuesMuted: () -> Boolean = { false },
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    // Written by collectors on Dispatchers.Default and the Godot thread, read by end() on main.
    @Volatile private var jobs: List<Job> = emptyList()
    @Volatile private var type: RideType = RideType.JUST_RIDE
    @Volatile private var hrEverConnected = false
    @Volatile private var hrWasConnected = false
    private val hrDrops = AtomicInteger(0)
    @Volatile private var sensorSawData = false
    @Volatile private var sensorDropped = false
    @Volatile private var ownMusicPlayed = false
    @Volatile private var controlsUsed = false
    @Volatile private var back = BackUse.NOT_USED
    @Volatile private var classFinish: ClassFinishChoice? = null
    @Volatile private var race = RaceUse.NONE

    // The floating card (#100). Written from the overlay service on main, read by end() on main.
    private val overlayLock = Any()
    private var overlayUsed = false
    private var endedFromOverlay = false
    private var overlayView: OverlayView? = null
    private var overlayViewSince = 0L
    private val overlayMs = mutableMapOf<OverlayView, Long>()

    fun begin(type: RideType) {
        runCatching {
            jobs.forEach { it.cancel() }
            this.type = type
            hrEverConnected = false
            hrWasConnected = false
            hrDrops.set(0)
            sensorSawData = false
            sensorDropped = false
            ownMusicPlayed = false
            controlsUsed = false
            back = BackUse.NOT_USED
            classFinish = null
            race = RaceUse.NONE
            synchronized(overlayLock) {
                overlayUsed = false
                endedFromOverlay = false
                overlayView = null
                overlayMs.clear()
            }
            jobs = listOf(
                scope.launch(start = CoroutineStart.UNDISPATCHED) { hrConnection.collect(::onHr) },
                scope.launch(start = CoroutineStart.UNDISPATCHED) { sensorsOffline.collect(::onSensor) },
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    while (isActive) {
                        sampleMusic()
                        delay(MUSIC_SAMPLE_MS)
                    }
                },
            )
        }
    }

    /** The rider used the mini player's buttons during this ride. */
    fun markMusicControl() {
        controlsUsed = true
    }

    /** The rider answered Back's "Leave ride screen?"; the last answer is the one sent. */
    fun markBack(use: BackUse) {
        back = use
    }

    /** There is a race on this ride's screen, [hidden] or not; how it was left is the one sent. */
    fun markRace(hidden: Boolean) {
        race = if (hidden) RaceUse.HIDDEN else RaceUse.SHOWN
    }

    /** What followed the class's end; the first answer is the one sent. */
    fun markClassFinish(choice: ClassFinishChoice) {
        if (classFinish == null) classFinish = choice
    }

    /** The floating card is now on screen in [view], or gone ([view] null). Repeats are harmless. */
    fun overlayShowing(view: OverlayView?) {
        runCatching {
            synchronized(overlayLock) {
                if (view == overlayView) return@synchronized
                closeOverlayInterval()
                overlayView = view
                overlayViewSince = now()
            }
        }
    }

    /** The rider tapped the floating card: a button, or the card itself to change its view. */
    fun markOverlayUsed() {
        synchronized(overlayLock) { overlayUsed = true }
    }

    /** The rider is ending this ride from the floating card. */
    fun markEndedFromOverlay() {
        synchronized(overlayLock) {
            overlayUsed = true
            endedFromOverlay = true
        }
    }

    private fun closeOverlayInterval() {
        val view = overlayView ?: return
        overlayMs[view] = (overlayMs[view] ?: 0L) + (now() - overlayViewSince).coerceAtLeast(0L)
    }

    fun end(): RideSummary = runCatching {
        sampleMusic()
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        RideSummary(
            hr = when {
                hrEverConnected && hrDrops.get() > 0 -> HrState.DROPPED
                hrEverConnected -> HrState.CONNECTED
                strapSaved.value -> HrState.NEVER_CONNECTED
                else -> HrState.NONE
            },
            hrDrops = TelemetryBuckets.hrDrops(hrDrops.get()),
            sensor = when {
                !sensorSawData -> SensorState.NEVER
                sensorDropped -> SensorState.DROPPED
                else -> SensorState.OK
            },
            music = when (type) {
                RideType.JUST_RIDE -> if (ownMusicPlayed) RideMusic.OWN_MUSIC else RideMusic.NONE
                RideType.CLASS -> RideMusic.NONE // the class's own audio would read as music
                RideType.GAMES -> null
            },
            musicControlsUsed = controlsUsed,
            back = back.takeIf { type != RideType.GAMES },
            classFinish = classFinish.takeIf { type == RideType.CLASS },
            race = race.takeIf { type != RideType.GAMES },
            cues = if (cuesMuted()) CueSound.MUTED else CueSound.ON,
        ).withOverlay()
    }.getOrDefault(RideSummary.EMPTY)

    private fun RideSummary.withOverlay(): RideSummary {
        if (type == RideType.GAMES) return this
        val (use, view, ended) = synchronized(overlayLock) {
            closeOverlayInterval()
            this@RideTelemetryTracker.overlayView = null
            val shown = overlayMs.isNotEmpty()
            val use = when {
                overlayUsed -> OverlayUse.USED
                shown -> OverlayUse.SHOWN
                else -> runCatching { overlayBlocked() }.getOrNull() ?: OverlayUse.NOT_SHOWN
            }
            val view = overlayMs.maxByOrNull { it.value }?.key ?: OverlayView.NONE
            Triple(use, view, if (endedFromOverlay) EndedFrom.OVERLAY else EndedFrom.APP)
        }
        return copy(overlay = use, overlayView = view, endedFrom = ended)
    }

    private fun onHr(state: ConnectionState) {
        val connected = state is ConnectionState.Connected
        if (connected) hrEverConnected = true
        else if (hrWasConnected && strapWanted.value) hrDrops.incrementAndGet()
        hrWasConnected = connected
    }

    private fun onSensor(offline: Boolean?) {
        when (offline) {
            false -> sensorSawData = true
            true -> if (sensorSawData) sensorDropped = true
            null -> Unit
        }
    }

    private fun sampleMusic() {
        if (!ownMusicPlayed && runCatching { ownMusic.trackPlaying() }.getOrDefault(false)) ownMusicPlayed = true
    }

    companion object {
        const val MUSIC_SAMPLE_MS = 5_000L
    }
}
