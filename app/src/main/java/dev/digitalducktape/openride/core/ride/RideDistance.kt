package dev.digitalducktape.openride.core.ride

import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.sensor.pelotonSpeedMphFromPower

private const val SECONDS_PER_HOUR = 3600.0

/**
 * Total distance in miles reconstructed from a ride's 1 Hz [samples], using the same
 * power-to-speed curve as the live ride counter and TCX export.
 */
fun distanceMilesFromSamples(samples: List<RideSample>): Double =
    samples.sumOf { pelotonSpeedMphFromPower(it.power.toDouble()) / SECONDS_PER_HOUR }
