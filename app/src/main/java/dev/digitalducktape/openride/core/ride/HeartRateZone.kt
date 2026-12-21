package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.RideSample
import java.time.Year
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformLatest

/**
 * Standard 5-zone heart-rate model expressed as integer percentages of max heart rate:
 * - Z1 Recovery: <60% (rest / warm-up up to Z2, so riders are always in a zone once live HR flows)
 * - Z2 Easy: 60% to <70%
 * - Z3 Aerobic: 70% to <80%
 * - Z4 Hard: 80% to <90%
 * - Z5 Peak: >=90% (values above 100% remain in Z5)
 *
 * Kept decoupled from [PowerZone] so heart-rate and power zone scales evolve independently.
 */
enum class HeartRateZone(
    val number: Int,
    val label: String,
    val minPercent: Int,
    val maxPercent: Int?,
) {
    RECOVERY(1, "Recovery", 0, 60),
    EASY(2, "Easy", 60, 70),
    AEROBIC(3, "Aerobic", 70, 80),
    HARD(4, "Hard", 80, 90),
    PEAK(5, "Peak", 90, null),
    ;

    /** Lowest whole BPM that falls inside this zone for [maxHeartRateBpm] (`0` for open-bottom [RECOVERY]). */
    fun minBpm(maxHeartRateBpm: Int): Int = if (minPercent == 0) 0 else ceilPercent(maxHeartRateBpm, minPercent)

    /** Highest whole BPM that falls inside this zone for [maxHeartRateBpm], or `null` for [PEAK]. */
    fun maxBpm(maxHeartRateBpm: Int): Int? = upperBoundaryBpm(maxHeartRateBpm)?.minus(1)

    /** Exclusive upper BPM boundary (equals the next zone's [minBpm]), or `null` for [PEAK]. */
    fun upperBoundaryBpm(maxHeartRateBpm: Int): Int? = maxPercent?.let { ceilPercent(maxHeartRateBpm, it) }

    companion object {
        /**
         * Returns the zone [bpm] falls into for [maxHeartRateBpm], or `null` when either input is
         * absent/non-positive. Uses integer arithmetic (`bpm * 100` vs `maxHeartRateBpm * percent`)
         * to avoid floating-point boundary drift.
         */
        fun forBpm(bpm: Int?, maxHeartRateBpm: Int?): HeartRateZone? {
            if (bpm == null || bpm <= 0 || maxHeartRateBpm == null || maxHeartRateBpm <= 0) return null
            val scaledBpm = bpm.toLong() * 100L
            val max = maxHeartRateBpm.toLong()
            return entries.firstOrNull { zone ->
                zone.maxPercent == null || scaledBpm < max * zone.maxPercent
            } ?: PEAK
        }

        /**
         * Normalised `0f..1f` position across the 5-zone gauge:
         * - Segment 1 (`0.0..0.2`): `35%..60%` of [maxHeartRateBpm] so warm-up HR glides smoothly
         *   from resting (~60 bpm) up to Z2 without sitting pinned at zero.
         * - Segments 2..5 (`0.2..1.0`): `60%..100%` linearly (each 10% band = one fifth of the track).
         * Values below 35% clamp to `0f` and values at or above 100% clamp to `1f`.
         */
        fun positionInGauge(bpm: Int?, maxHeartRateBpm: Int?): Float? {
            if (bpm == null || bpm <= 0 || maxHeartRateBpm == null || maxHeartRateBpm <= 0) return null
            val pct = bpm.toFloat() / maxHeartRateBpm.toFloat()
            return if (pct < 0.60f) {
                (((pct - 0.35f) / 0.25f).coerceIn(0f, 1f)) * 0.2f
            } else {
                0.2f + (((pct - 0.60f) / 0.40f).coerceIn(0f, 1f)) * 0.8f
            }
        }

        /** True when live [bpm] has reached or exceeded 100% of [maxHeartRateBpm] (pegged at max). */
        fun isPeggedAtMax(bpm: Int?, maxHeartRateBpm: Int?): Boolean =
            bpm != null && maxHeartRateBpm != null && maxHeartRateBpm > 0 && bpm >= maxHeartRateBpm

        private fun ceilPercent(maxHeartRateBpm: Int, percent: Int): Int =
            ((maxHeartRateBpm.toLong() * percent + 99L) / 100L).toInt()
    }
}

/** Exact non-overlapping whole-BPM bounds for one [HeartRateZone] at a given max HR. */
data class HeartRateZoneRange(
    val zone: HeartRateZone,
    val minBpm: Int,
    val maxBpm: Int?,
)

/** Per-zone active-ride duration totals derived from a ride's 1 Hz [RideSample] series. */
data class HeartRateZoneSummary(
    val maxHeartRateBpm: Int,
    val secondsByZone: Map<HeartRateZone, Int>,
    val belowZone1Sec: Int,
    val totalHrSec: Int,
) {
    fun secondsIn(zone: HeartRateZone): Int = secondsByZone[zone] ?: 0
}

/**
 * Max heart-rate estimation, validation, zone ranges and post-ride time-in-zone aggregation.
 *
 * Uses the sex-independent Tanaka formula (`208 - 0.7 * age`, Tanaka et al. 2001) when a rider
 * provides only a birth year, so OpenRide never needs to ask for gender or full date of birth.
 */
object HeartRateZones {
    const val MIN_AGE = 13
    const val MAX_AGE = 100
    const val MIN_MAX_HR_BPM = 100
    const val MAX_MAX_HR_BPM = 230

    /** Valid birth-year range for [currentYear] (ages [MIN_AGE]..[MAX_AGE]). */
    fun validBirthYearRange(currentYear: Int): IntRange = (currentYear - MAX_AGE)..(currentYear - MIN_AGE)

    /** True if [bpm] is a valid manual max heart rate override. */
    fun isValidMaxHeartRate(bpm: Int): Boolean = bpm in MIN_MAX_HR_BPM..MAX_MAX_HR_BPM

    /**
     * Estimates max HR from [birthYear] using Tanaka (`round(208 - 0.7 * age)`), or returns `null`
     * if [birthYear] falls outside the supported adult/teen age range for [currentYear].
     */
    fun estimateMaxHeartRateBpm(birthYear: Int, currentYear: Int): Int? {
        val age = currentYear - birthYear
        if (age !in MIN_AGE..MAX_AGE) return null
        return (208.0 - 0.7 * age).roundToInt()
    }

    /**
     * Resolves a rider's effective max HR: an explicit [customMaxHeartRateBpm] always wins over
     * the [birthYear] estimate; clearing it reverts cleanly to the estimate.
     */
    fun effectiveMaxHeartRateBpm(
        birthYear: Int?,
        customMaxHeartRateBpm: Int?,
        currentYear: Int,
    ): Int? {
        if (customMaxHeartRateBpm != null && isValidMaxHeartRate(customMaxHeartRateBpm)) {
            return customMaxHeartRateBpm
        }
        return birthYear?.let { estimateMaxHeartRateBpm(it, currentYear) }
    }

    /** Non-overlapping display ranges for Z1..Z5 at [maxHeartRateBpm]. */
    fun rangesFor(maxHeartRateBpm: Int): List<HeartRateZoneRange> {
        if (maxHeartRateBpm <= 0) return emptyList()
        return HeartRateZone.entries.map { zone ->
            HeartRateZoneRange(
                zone = zone,
                minBpm = zone.minBpm(maxHeartRateBpm),
                maxBpm = zone.maxBpm(maxHeartRateBpm),
            )
        }
    }

    /**
     * Aggregates active-ride seconds per HR zone from 1 Hz [samples] using the ride's snapshotted
     * [maxHeartRateBpm]. Returns `null` when [maxHeartRateBpm] is unset or the ride has no valid
     * HR readings. Duplicate timestamps (if any) are counted once.
     */
    fun summarize(samples: List<RideSample>, maxHeartRateBpm: Int?): HeartRateZoneSummary? {
        if (maxHeartRateBpm == null || maxHeartRateBpm <= 0) return null
        val counts = HeartRateZone.entries.associateWith { 0 }.toMutableMap()
        var belowZone1 = 0
        var total = 0
        val seenTimestamps = HashSet<Int>(samples.size)
        for (sample in samples) {
            val bpm = sample.heartRateBpm ?: continue
            if (bpm <= 0 || !seenTimestamps.add(sample.tSec)) continue
            total++
            val zone = HeartRateZone.forBpm(bpm, maxHeartRateBpm)
            if (zone != null) {
                counts[zone] = (counts[zone] ?: 0) + 1
            } else {
                belowZone1++
            }
        }
        if (total == 0) return null
        return HeartRateZoneSummary(
            maxHeartRateBpm = maxHeartRateBpm,
            secondsByZone = counts,
            belowZone1Sec = belowZone1,
            totalHrSec = total,
        )
    }
}

/** This profile's effective max HR for [currentYear] (custom override, else birth-year estimate). */
fun Profile.effectiveMaxHeartRateBpm(currentYear: Int = Year.now().value): Int? =
    HeartRateZones.effectiveMaxHeartRateBpm(birthYear, maxHeartRateBpm, currentYear)

/** Default hold time before committing a live HR zone change so boundary readings do not flicker. */
const val HR_ZONE_DEBOUNCE_MS = 2_000L

/** Input snapshot for [debounceHrZone]. */
data class HrZoneInput(
    val bpm: Int?,
    val connected: Boolean,
    val maxHeartRateBpm: Int?,
)

/**
 * Coroutine-time flow debouncer for live HR zone display:
 * - Clears immediately when HR disconnects, BPM is missing/non-positive, or max HR is unset.
 * - Shows the very first active reading immediately (whether in Z1..Z5 or below Z1).
 * - Holds every subsequent zone change (including below-Z1 <-> Z1 transitions while connected)
 *   for [debounceMs] before committing so boundary readings do not flicker.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<HrZoneInput>.debounceHrZone(
    debounceMs: Long = HR_ZONE_DEBOUNCE_MS,
): Flow<HeartRateZone?> = flow {
    var initialized = false
    var displayed: HeartRateZone? = null
    this@debounceHrZone
        .distinctUntilChanged { a, b ->
            val aActive = a.connected && a.bpm != null && a.bpm > 0 && a.maxHeartRateBpm != null && a.maxHeartRateBpm > 0
            val bActive = b.connected && b.bpm != null && b.bpm > 0 && b.maxHeartRateBpm != null && b.maxHeartRateBpm > 0
            aActive == bActive &&
                HeartRateZone.forBpm(a.bpm, a.maxHeartRateBpm) == HeartRateZone.forBpm(b.bpm, b.maxHeartRateBpm)
        }
        .transformLatest { input ->
            val active = input.connected &&
                input.bpm != null && input.bpm > 0 &&
                input.maxHeartRateBpm != null && input.maxHeartRateBpm > 0
            if (!active) {
                initialized = false
                displayed = null
                emit(null)
                return@transformLatest
            }
            val rawZone = HeartRateZone.forBpm(input.bpm, input.maxHeartRateBpm)
            when {
                !initialized -> {
                    initialized = true
                    displayed = rawZone
                    emit(rawZone)
                }
                rawZone == displayed -> {
                    emit(displayed)
                }
                else -> {
                    emit(displayed)
                    delay(debounceMs)
                    displayed = rawZone
                    emit(rawZone)
                }
            }
        }
        .distinctUntilChanged()
        .collect { emit(it) }
}
