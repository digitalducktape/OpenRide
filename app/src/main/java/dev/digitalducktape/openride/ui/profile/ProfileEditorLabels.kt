package dev.digitalducktape.openride.ui.profile

import dev.digitalducktape.openride.core.ride.HeartRateZoneRange
import dev.digitalducktape.openride.core.units.UnitSystem

/** The profile editor's derived text, kept out of the composable so it can be unit-tested. */
object ProfileEditorLabels {
    /** The photo button: "Take photo", or "Retake photo" once the rider has one. */
    fun photoAction(hasPhoto: Boolean): String = if (hasPhoto) "Retake photo" else "Take photo"

    /** A colour swatch's spoken name: the colours have no names, so their place in the row. */
    fun colorDescription(index: Int, count: Int): String = "Avatar color ${index + 1} of $count"

    /** An icon swatch's spoken name. */
    fun emojiDescription(emoji: String): String = "Avatar icon $emoji"

    /** Placeholder for weight in the active unit system. */
    fun weightPlaceholder(units: UnitSystem): String = when (units) {
        UnitSystem.Imperial -> "e.g. 165"
        UnitSystem.Metric -> "e.g. 75"
    }

    /** Placeholder for Max HR: "Auto" while a birth-year estimate applies, otherwise an example. */
    fun maxHrPlaceholder(estimatedMaxHr: Int?): String = if (estimatedMaxHr != null) "Auto" else "e.g. 180"

    /** Dynamic helper line directly above the HR zone preview tiles. */
    fun hrZoneHelper(estimatedMaxHr: Int?, customMaxHr: Int?): String = when {
        customMaxHr != null -> "Zones based on your max HR of $customMaxHr bpm."
        estimatedMaxHr != null -> "Using an estimated max HR of $estimatedMaxHr bpm. Enter yours if you know it."
        else -> "Add a birth year or max HR to see your heart rate zones."
    }

    /** Compact BPM range label inside one zone preview tile ("<105", "105–121", or "157+"). */
    fun zoneRangeText(range: HeartRateZoneRange): String = when {
        range.maxBpm == null -> "${range.minBpm}+"
        range.minBpm <= 0 -> "<${range.maxBpm + 1}"
        else -> "${range.minBpm}–${range.maxBpm}"
    }

    /** Spoken description for one zone preview tile. */
    fun zoneRangeDescription(range: HeartRateZoneRange): String = when {
        range.maxBpm == null -> "Zone ${range.zone.number}, ${range.minBpm} bpm and up"
        range.minBpm <= 0 -> "Zone ${range.zone.number}, up to ${range.maxBpm} bpm"
        else -> "Zone ${range.zone.number}, ${range.minBpm} to ${range.maxBpm} bpm"
    }
}
