package dev.digitalducktape.openride.ui.designsystem

import androidx.compose.ui.graphics.Color
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.core.ride.PowerZone

/**
 * Deeper, richer 7-zone power ramp (zones 1 to 7: violet -> azure -> emerald -> yellow ->
 * amber-gold -> fiery orange -> crimson). Every colour meets >= 3.0 : 1 WCAG large-text contrast
 * against [OrColors.Background] and [OrColors.Surface] (verified in [OrColorPairs]), and Z4 sits
 * distinctly warmer than OpenRide's lime accent.
 */
val OrZoneColors: List<Color> = listOf(
    Color(0xFFA050F0), // Z1 Active Recovery — rich violet-purple
    Color(0xFF2DA4F0), // Z2 Endurance — rich azure blue
    Color(0xFF1EC95B), // Z3 Tempo — vibrant emerald green
    Color(0xFFE0D31A), // Z4 Threshold — rich true yellow
    Color(0xFFF5A014), // Z5 VO2 Max — deep warm amber-gold
    Color(0xFFEF601A), // Z6 Anaerobic — deep fiery orange
    Color(0xFFEA2E4D), // Z7 Neuromuscular — deep crimson-pink
)

/** [zone]'s colour, or muted text when there is no zone (no FTP set). */
fun zoneColor(zone: PowerZone?): Color =
    zone?.number?.let { OrZoneColors.getOrNull(it - 1) } ?: OrColors.OnSurfaceMuted

/**
 * Large Output numeral colour: crisp white when FTP is unset; rich zone colour for Z1–Z7.
 */
fun zoneNumeralColor(zone: PowerZone?): Color = when (zone) {
    null -> OrColors.OnBackground
    else -> zoneColor(zone)
}

/**
 * Five-zone heart-rate ramp (zones 1 to 5), reusing Night Road's zone tokens without coupling
 * [HeartRateZone] to 7-zone [PowerZone]. Same contrast rule: large numerals and non-text swatches
 * or bars only (never small body text); every pair is verified in [OrColorPairs].
 */
val OrHeartRateZoneColors: List<Color> = listOf(
    Color(0xFF8290A1), // Z1 Recovery (5.25:1 on Surface for clear legibility on icons & numerals)
    Color(0xFF3D7BD9), // Z2 Easy
    Color(0xFF35C46A), // Z3 Aerobic
    Color(0xFFF2B22B), // Z4 Hard
    Color(0xFFE8442D), // Z5 Peak
)

/** [zone]'s colour, or primary text when no HR zone applies (below Z1 or max HR unset). */
fun hrZoneColor(zone: HeartRateZone?): Color =
    zone?.number?.let { OrHeartRateZoneColors.getOrNull(it - 1) } ?: OrColors.OnBackground
