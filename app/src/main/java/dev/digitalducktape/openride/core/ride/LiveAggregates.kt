package dev.digitalducktape.openride.core.ride

/**
 * Common indoor-cycling approximation (`kcal ~= kJ x 0.96`), shared between live HUD calorie
 * readouts and saved ride totals.
 */
internal const val KCAL_PER_KJ = 0.96

/**
 * Running aggregates for the in-progress ride, updated once per sample. Tracks live averages,
 * session peaks (including [maxResistance] for the in-ride HUD), and total mechanical output.
 *
 * @param classSec how far into its class the ride has got, or `null` before the class has played.
 * @param classOutputKj the part of [outputKj] that counts toward the class ([ClassEffort]).
 */
data class LiveAggregates(
    val avgCadence: Int = 0,
    val maxCadence: Int = 0,
    val avgPower: Int = 0,
    val maxPower: Int = 0,
    val avgResistance: Int = 0,
    val maxResistance: Int = 0,
    val outputKj: Double = 0.0,
    val classSec: Int? = null,
    val classOutputKj: Double = 0.0,
)
