package dev.digitalducktape.openride.core.ride

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Plays synthesized audio cues for a [GuidedWorkout] on the media/navigation-guidance path while
 * gently ducking background music without pausing it. Collects [RideSessionManager.guidedCueEvents]
 * (a buffered SharedFlow emitted on ticks, skips, and pacing nudges) so cues never conflate or
 * miss skips, and stays silent while muted or during mini-game rides.
 */
class IntervalBeeper(
    private val rides: RideSessionManager,
    private val audioSettings: IntervalSettings = InMemoryIntervalSettings(),
    private val play: suspend (IntervalBeep) -> Unit = GuidedTonePlayer::play,
) {
    fun start(scope: CoroutineScope) = scope.launch {
        rides.guidedCueEvents.collect { beep ->
            if (rides.isGameRide) return@collect
            if (audioSettings.audioPrefs.value.muted) return@collect
            play(beep)
        }
    }
}

/**
 * Pure-Kotlin PCM synthesis + strictly serialized [AudioTrack] playback for guided workout cues.
 *
 * Key Android 10 (Peloton Bike+ API 29) behaviors handled explicitly:
 * - Uses [AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE] so cues route on `STREAM_MUSIC`
 *   (not `STREAM_SYSTEM`) and duck background music cleanly via `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`.
 * - Holds ducking smoothly across a `3 -> 2 -> 1 -> GO` countdown window instead of ducking and
 *   unducking on every individual pip (zero audio "pumping").
 * - In [AudioTrack.MODE_STATIC], a freshly built track starts in [AudioTrack.STATE_NO_STATIC_DATA]
 *   and transitions to [AudioTrack.STATE_INITIALIZED] only *after* [AudioTrack.write] succeeds.
 * - Pre-computes PCM buffers keyed by `(id, rate)` and serializes playback with a
 *   [Mutex] on a dedicated audio thread so tracks never stack or leak.
 */
object GuidedTonePlayer {
    private const val FALLBACK_SAMPLE_RATE = 44_100
    private const val MIN_VALID_SAMPLE_RATE = 10_000
    private const val MAX_VALID_SAMPLE_RATE = 192_000
    private const val TAIL_PAD_MS = 260L
    private const val DUCK_SETTLE_MS = 80L
    private const val COUNTDOWN_FOCUS_HOLD_MS = 1_450L
    private const val SINGLE_FOCUS_HOLD_MS = 350L
    private const val FADE_MS = 5

    private val playMutex = Mutex()
    private val focusLock = Any()
    private val previewLock = Any()
    private val audioDispatcher by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "openride-guided-audio").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
    private val focusScope by lazy { CoroutineScope(SupervisorJob() + audioDispatcher) }

    @Volatile
    private var audioManager: AudioManager? = null
    private var focusHeld: Boolean = false
    private var focusToken: Long = 0L
    private var focusReleaseJob: Job? = null
    private var previewJob: Job? = null

    private val cueAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }

    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(cueAttributes)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS) {
                    synchronized(focusLock) {
                        focusHeld = false
                        focusReleaseJob?.cancel()
                        focusReleaseJob = null
                    }
                }
            }
            .build()
    }

    private data class CacheKey(val id: String, val rate: Int)
    private val pcmCache = ConcurrentHashMap<CacheKey, ShortArray>()

    /** Binds [AudioManager] once at app startup so cues can smoothly duck background music. */
    fun init(context: Context) {
        audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    }

    /** True when the device's media volume is at 0 so setup dialogs can warn the rider. */
    fun isMediaMuted(): Boolean = runCatching {
        val mgr = audioManager ?: return false
        mgr.getStreamVolume(AudioManager.STREAM_MUSIC) <= 0
    }.getOrDefault(false)

    private fun currentOutputSampleRate(): Int =
        runCatching { AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) }
            .getOrDefault(FALLBACK_SAMPLE_RATE)
            .takeIf { it in MIN_VALID_SAMPLE_RATE..MAX_VALID_SAMPLE_RATE } ?: FALLBACK_SAMPLE_RATE

    /** Plays [beep], gently ducking music across countdown sequences. */
    suspend fun play(beep: IntervalBeep) = playMutex.withLock {
        val rate = currentOutputSampleRate()
        val samples = pcmCache.computeIfAbsent(CacheKey(beep.name, rate)) {
            synthesizePcm(beep, rate)
        }
        val holdMs = if (beep == IntervalBeep.Countdown) COUNTDOWN_FOCUS_HOLD_MS else SINGLE_FOCUS_HOLD_MS
        playPcmInternal(samples, rate, label = beep.name, focusHoldMs = holdMs)
    }

    /**
     * Plays a short `2 · 1 · GO` beep example through the exact same [AudioTrack] + ducking
     * pipeline used in-ride so riders know how the cues sound. Cancels any in-flight preview first.
     */
    suspend fun playPreview() {
        val job = synchronized(previewLock) {
            previewJob?.cancel()
            focusScope.launch {
                playMutex.withLock {
                    val rate = currentOutputSampleRate()
                    val samples = pcmCache.computeIfAbsent(CacheKey("PREVIEW", rate)) {
                        synthesizePreviewPcm(rate)
                    }
                    playPcmInternal(samples, rate, label = "Preview", focusHoldMs = SINGLE_FOCUS_HOLD_MS)
                }
            }.also { previewJob = it }
        }
        job.join()
    }

    /** Immediately stops any running preview sound (e.g. when tapping Muted or dismissing a dialog). */
    fun cancelPreview() {
        synchronized(previewLock) {
            previewJob?.cancel()
            previewJob = null
        }
    }

    private suspend fun playPcmInternal(
        samples: ShortArray,
        rate: Int,
        label: String,
        focusHoldMs: Long,
    ) = withContext(audioDispatcher) {
        if (samples.isEmpty()) return@withContext
        val durationMs = (samples.size * 1000L) / rate
        var track: AudioTrack? = null
        var focusAcquired = false
        try {
            val freshlyDucked = acquireDuckFocus()
            focusAcquired = true
            if (freshlyDucked) {
                delay(DUCK_SETTLE_MS)
            }
            val built = AudioTrack.Builder()
                .setAudioAttributes(cueAttributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
            track = built
            // In MODE_STATIC, state is STATE_NO_STATIC_DATA until write() loads the buffer.
            if (built.state == AudioTrack.STATE_UNINITIALIZED) {
                Log.w("IntervalBeeper", "AudioTrack uninitialized for $label")
                return@withContext
            }
            val written = built.write(samples, 0, samples.size)
            if (written <= 0 || built.state != AudioTrack.STATE_INITIALIZED) {
                Log.w("IntervalBeeper", "AudioTrack write failed (written=$written, state=${built.state}) for $label")
                return@withContext
            }
            built.play()
            delay(durationMs + TAIL_PAD_MS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            // A missing cue must never disturb the ride.
            Log.w("IntervalBeeper", "Couldn't play cue $label: ${e.javaClass.simpleName}")
        } finally {
            runCatching { track?.stop() }
            runCatching { track?.release() }
            if (focusAcquired) {
                scheduleFocusRelease(focusHoldMs)
            }
        }
    }

    private fun acquireDuckFocus(): Boolean = synchronized(focusLock) {
        focusToken++
        focusReleaseJob?.cancel()
        focusReleaseJob = null
        if (focusHeld) return false
        val mgr = audioManager ?: return false
        val granted = runCatching {
            mgr.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }.getOrDefault(false)
        if (granted) focusHeld = true
        granted
    }

    private fun scheduleFocusRelease(delayMs: Long) = synchronized(focusLock) {
        if (!focusHeld) return
        val expectedToken = focusToken
        focusReleaseJob?.cancel()
        focusReleaseJob = focusScope.launch {
            delay(delayMs)
            synchronized(focusLock) {
                if (!focusHeld || focusToken != expectedToken) return@synchronized
                runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) }
                focusHeld = false
                focusReleaseJob = null
            }
        }
    }

    /** Generates 16-bit mono PCM for a short `2 · 1 · GO` beep preview. Pure/JVM-testable. */
    internal fun synthesizePreviewPcm(rate: Int = FALLBACK_SAMPLE_RATE): ShortArray {
        val safeRate = rate.coerceIn(MIN_VALID_SAMPLE_RATE, MAX_VALID_SAMPLE_RATE)
        val pip = synthesizePcm(IntervalBeep.Countdown, safeRate)
        val gap = silence(ms = 480, rate = safeRate)
        val go = synthesizePcm(IntervalBeep.Go, safeRate)
        return concat(pip, gap, pip, gap, go)
    }

    /** Generates 16-bit mono PCM for [beep] at [rate] Hz. Pure/JVM-testable. */
    internal fun synthesizePcm(beep: IntervalBeep, rate: Int = FALLBACK_SAMPLE_RATE): ShortArray {
        val safeRate = rate.coerceIn(MIN_VALID_SAMPLE_RATE, MAX_VALID_SAMPLE_RATE)
        return when (beep) {
            IntervalBeep.Countdown -> sineTone(hz = 660.0, ms = 115, gain = 0.62, rate = safeRate)
            IntervalBeep.Go -> sineTone(hz = 1_100.0, ms = 360, gain = 0.74, rate = safeRate)
            IntervalBeep.EaseOff -> concat(
                sineTone(hz = 784.0, ms = 130, gain = 0.58, rate = safeRate),
                silence(ms = 25, rate = safeRate),
                sineTone(hz = 523.25, ms = 240, gain = 0.60, rate = safeRate, releaseMs = 45),
            )
            IntervalBeep.PhaseTick -> concat(
                sineTone(hz = 740.0, ms = 100, gain = 0.48, rate = safeRate),
                silence(ms = 40, rate = safeRate),
                sineTone(hz = 880.0, ms = 140, gain = 0.52, rate = safeRate, releaseMs = 30),
            )
            IntervalBeep.HalfwayTick -> sineTone(hz = 880.0, ms = 140, gain = 0.52, rate = safeRate)
            IntervalBeep.FinalMinuteTick -> concat(
                sineTone(hz = 987.77, ms = 90, gain = 0.60, rate = safeRate),
                silence(ms = 70, rate = safeRate),
                sineTone(hz = 987.77, ms = 125, gain = 0.64, rate = safeRate),
            )
            IntervalBeep.TooHotNudge -> concat(
                sineTone(hz = 520.0, ms = 100, gain = 0.50, rate = safeRate),
                silence(ms = 55, rate = safeRate),
                sineTone(hz = 440.0, ms = 120, gain = 0.50, rate = safeRate),
            )
            IntervalBeep.CooldownStep -> sineTone(
                hz = 660.0,
                ms = 140,
                gain = 0.28,
                rate = safeRate,
                attackMs = 10,
                releaseMs = 90,
                expRelease = true,
            )
        }
    }

    private fun sineTone(
        hz: Double,
        ms: Int,
        gain: Double,
        rate: Int,
        attackMs: Int = FADE_MS,
        releaseMs: Int = FADE_MS,
        expRelease: Boolean = false,
    ): ShortArray {
        val count = (rate * ms) / 1000
        val attackSamples = ((rate * attackMs) / 1000).coerceAtLeast(1)
        val releaseSamples = ((rate * releaseMs) / 1000).coerceAtLeast(1)
        val releaseStart = (count - releaseSamples).coerceAtLeast(0)
        return ShortArray(count) { i ->
            val envIn = min(1.0, i.toDouble() / attackSamples)
            val envOut = if (i < releaseStart) {
                1.0
            } else if (expRelease) {
                val frac = (i - releaseStart).toDouble() / releaseSamples
                if (i == count - 1) 0.0 else exp(-4.5 * frac)
            } else {
                min(1.0, (count - 1 - i).toDouble() / releaseSamples)
            }
            val level = min(envIn, envOut) * gain
            (sin(2.0 * PI * hz * i / rate) * level * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private fun silence(ms: Int, rate: Int): ShortArray = ShortArray((rate * ms) / 1000)

    private fun concat(vararg chunks: ShortArray): ShortArray {
        val out = ShortArray(chunks.sumOf { it.size })
        var offset = 0
        for (chunk in chunks) {
            chunk.copyInto(out, offset)
            offset += chunk.size
        }
        return out
    }
}
