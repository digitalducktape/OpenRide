package dev.digitalducktape.openride.core.ride

/**
 * Standard 7-zone FTP-based power zone model (PRD P1-3), per the power-zone gist the PRD
 * references (Coggan's classic %FTP boundaries — a widely-published formula, not anything
 * proprietary to a single project). FTP itself is derived elsewhere (see [FtpEstimator]) as
 * 95% of a rider's best 20-minute average power.
 *
 * Boundaries are the upper edge of each zone as a fraction of FTP; [NEUROMUSCULAR] has no
 * upper bound.
 */
enum class PowerZone(val number: Int, val label: String, val maxFraction: Double?) {
    ACTIVE_RECOVERY(1, "Active Recovery", 0.55),
    ENDURANCE(2, "Endurance", 0.75),
    TEMPO(3, "Tempo", 0.90),
    THRESHOLD(4, "Threshold", 1.05),
    VO2_MAX(5, "VO2 Max", 1.20),
    ANAEROBIC(6, "Anaerobic", 1.50),
    NEUROMUSCULAR(7, "Neuromuscular", null),
    ;

    companion object {
        /**
         * Returns the zone [powerWatts] falls into for the given [ftpWatts], or `null` if
         * [ftpWatts] isn't a usable positive value (e.g. profile has no FTP set — PRD P1-3
         * only shows a live zone when FTP is known).
         */
        fun forPower(powerWatts: Int, ftpWatts: Int?): PowerZone? {
            if (powerWatts < 0 || ftpWatts == null || ftpWatts <= 0) return null
            val fraction = powerWatts.toDouble() / ftpWatts
            return entries.firstOrNull { zone -> zone.maxFraction == null || fraction < zone.maxFraction }
        }

        /** Upper %FTP ceiling for mapping the open-ended Z7 segment on the 7-zone gauge. */
        const val Z7_GAUGE_CEILING_FRACTION = 2.0

        /**
         * Normalised `0f..1f` position across 7 equal-width power-zone segments using Coggan's
         * exact %FTP boundaries (`Z1` `0..55%`, `Z2` `55..75%`, `Z3` `75..90%`, `Z4` `90..105%`,
         * `Z5` `105..120%`, `Z6` `120..150%`, `Z7` `150..200%`). Clamps at `1f` above 200% FTP.
         * Returns `null` when [powerWatts] is missing/negative or [ftpWatts] is unset.
         */
        fun positionInGauge(powerWatts: Int?, ftpWatts: Int?): Float? {
            if (powerWatts == null || powerWatts < 0 || ftpWatts == null || ftpWatts <= 0) return null
            val frac = powerWatts.toDouble() / ftpWatts.toDouble()
            val count = entries.size
            var lower = 0.0
            for (i in entries.indices) {
                val upper = entries[i].maxFraction ?: Z7_GAUGE_CEILING_FRACTION
                if (frac < upper || i == count - 1) {
                    val local = ((frac - lower) / (upper - lower)).coerceIn(0.0, 1.0)
                    return ((i + local) / count).toFloat().coerceIn(0f, 1f)
                }
                lower = upper
            }
            return 1f
        }

        /** True when live power has reached or exceeded 200% of FTP (pegged at the top of Z7). */
        fun isPeggedInZ7(powerWatts: Int?, ftpWatts: Int?): Boolean =
            powerWatts != null && ftpWatts != null && ftpWatts > 0 &&
                powerWatts.toDouble() >= ftpWatts.toDouble() * Z7_GAUGE_CEILING_FRACTION

        /**
         * Non-overlapping whole-watt ranges for Z1..Z7 matching [forPower]'s exact `< maxFraction`
         * boundaries, for display on the FTP & zones screen. Empty when [ftpWatts] < 10 (below
         * which Coggan's 15%-wide zones collapse to < 1 W).
         */
        fun rangesFor(ftpWatts: Int): List<PowerZoneRange> {
            if (ftpWatts < 10) return emptyList()
            var nextMin = 0
            return entries.map { zone ->
                val maxW = zone.maxFraction?.let { frac ->
                    var upper = (ftpWatts * frac).toInt()
                    while (upper >= nextMin && upper.toDouble() / ftpWatts >= frac) upper--
                    while ((upper + 1).toDouble() / ftpWatts < frac) upper++
                    upper.coerceAtLeast(nextMin)
                }
                val range = PowerZoneRange(zone = zone, minWatts = nextMin, maxWatts = maxW)
                if (maxW != null) nextMin = maxW + 1
                range
            }
        }
    }
}

/** Whole-watt range for one Coggan [PowerZone]. [maxWatts] is null for open-ended Z7. */
data class PowerZoneRange(
    val zone: PowerZone,
    val minWatts: Int,
    val maxWatts: Int?,
) {
    fun formatRange(): String = when {
        zone == PowerZone.ACTIVE_RECOVERY && maxWatts != null -> "≤$maxWatts"
        maxWatts != null -> "$minWatts–$maxWatts"
        else -> "$minWatts+"
    }
}
