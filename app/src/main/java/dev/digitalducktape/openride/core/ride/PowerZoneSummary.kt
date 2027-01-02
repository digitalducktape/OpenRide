package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.RideSample
import kotlin.math.roundToInt

/** Per-zone active-ride duration totals derived from a ride's 1 Hz [RideSample] series. */
data class PowerZoneSummary(
    val ftpWatts: Int,
    val secondsByZone: Map<PowerZone, Int>,
    val totalSec: Int,
) {
    fun secondsIn(zone: PowerZone): Int = secondsByZone[zone] ?: 0

    /** Dominant zone duration (at least 1 s), used to scale horizontal breakdown bars cleanly. */
    val maxZoneSec: Int get() = (secondsByZone.values.maxOrNull() ?: 0).coerceAtLeast(1)

    fun barFraction(zone: PowerZone): Float = (secondsIn(zone).toFloat() / maxZoneSec.toFloat()).coerceIn(0f, 1f)
}

/** Peak rolling-average output over a standard cycling effort window (5 sec, 1 min, 5 min, 20 min). */
data class BestEffort(
    val label: String,
    val windowSec: Int,
    val avgWatts: Int,
)

/** Post-ride power-zone breakdown and peak rolling-average best efforts. */
object PowerZones {
    private val BEST_EFFORT_WINDOWS = listOf(
        "5 sec" to 5,
        "1 min" to 60,
        "5 min" to 5 * 60,
        "20 min" to 20 * 60,
    )

    /**
     * Aggregates active-ride seconds per Coggan power zone from 1 Hz [samples] using [ftpWatts].
     * Returns `null` when [ftpWatts] is absent/non-positive or [samples] has no valid power rows.
     * Duplicate timestamps (if any) are counted once.
     */
    fun summarize(samples: List<RideSample>, ftpWatts: Int?): PowerZoneSummary? {
        if (ftpWatts == null || ftpWatts <= 0) return null
        val counts = PowerZone.entries.associateWith { 0 }.toMutableMap()
        var total = 0
        val seenTimestamps = HashSet<Int>(samples.size)
        for (sample in samples) {
            if (sample.power < 0 || !seenTimestamps.add(sample.tSec)) continue
            val zone = PowerZone.forPower(sample.power, ftpWatts) ?: continue
            total++
            counts[zone] = (counts[zone] ?: 0) + 1
        }
        if (total == 0) return null
        return PowerZoneSummary(
            ftpWatts = ftpWatts,
            secondsByZone = counts,
            totalSec = total,
        )
    }

    /**
     * Computes peak rolling average watts for standard windows (`5 sec`, `1 min`, `5 min`, `20 min`)
     * that fit inside the ride's deduplicated 1 Hz [samples]. Uses O(n) sliding sums matching
     * [FtpEstimator.estimateFtp].
     */
    fun bestEfforts(samples: List<RideSample>): List<BestEffort> {
        if (samples.isEmpty()) return emptyList()
        val deduped = samples
            .sortedBy { it.tSec }
            .distinctBy { it.tSec }
        val powers = IntArray(deduped.size) { deduped[it].power.coerceAtLeast(0) }
        val prefix = LongArray(powers.size + 1)
        for (i in powers.indices) {
            prefix[i + 1] = prefix[i] + powers[i]
        }
        return BEST_EFFORT_WINDOWS.mapNotNull { (label, windowSec) ->
            if (powers.size < windowSec) return@mapNotNull null
            var bestSum = -1L
            for (end in windowSec..powers.size) {
                val sum = prefix[end] - prefix[end - windowSec]
                if (sum > bestSum) bestSum = sum
            }
            if (bestSum <= 0L) return@mapNotNull null
            BestEffort(
                label = label,
                windowSec = windowSec,
                avgWatts = (bestSum.toDouble() / windowSec.toDouble()).roundToInt(),
            )
        }
    }
}
