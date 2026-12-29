package dev.digitalducktape.openride.core.ride

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Beeps an interval workout's changes, on the media volume and without taking audio focus, so the
 * rider's music or class plays on. Follows the ride clock, not a screen: it works with another app
 * in front.
 */
class IntervalBeeper(private val rides: RideSessionManager, private val play: suspend (IntervalBeep) -> Unit = ::playTone) {
    fun start(scope: CoroutineScope) = scope.launch {
        rides.elapsedSec.collect { elapsed ->
            val workout = (rides.goal.value as? RideGoal.Intervals)?.workout ?: return@collect
            val beep = workout.beepAt(elapsed + rides.intervalOffsetSec.value) ?: return@collect
            launch { play(beep) }
        }
    }
}

private const val SAMPLE_RATE = 44_100

private suspend fun playTone(beep: IntervalBeep) = withContext(Dispatchers.Default) {
    val (hz, ms) = when (beep) {
        IntervalBeep.Countdown -> 660 to 120
        IntervalBeep.Change -> 1_100 to 500
    }
    val count = SAMPLE_RATE * ms / 1000
    val fade = SAMPLE_RATE / 200 // 5 ms in and out, so the tone doesn't click
    val samples = ShortArray(count) { i ->
        val level = min(1.0, min(i, count - i) / fade.toDouble()) * 0.5
        (sin(2 * PI * hz * i / SAMPLE_RATE) * level * Short.MAX_VALUE).toInt().toShort()
    }
    try {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(count * 2)
            .build()
        try {
            track.write(samples, 0, count)
            track.play()
            delay(ms + 200L)
        } finally {
            track.release()
        }
    } catch (e: RuntimeException) {
        // A missing beep must never disturb the ride.
        Log.w("IntervalBeeper", "Couldn't play a beep: ${e.javaClass.simpleName}")
    }
}
