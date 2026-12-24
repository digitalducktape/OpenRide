package dev.digitalducktape.openride.core.ride

/**
 * Running aggregates for the in-progress ride, updated once per sample. Mirrors the
 * aggregate fields persisted on [dev.digitalducktape.openride.core.data.Ride] (which has no
 * `maxResistance` field, so neither does this).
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
    val outputKj: Double = 0.0,
    val classSec: Int? = null,
    val classOutputKj: Double = 0.0,
)
