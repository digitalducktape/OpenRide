package dev.digitalducktape.openride.ui.home

import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.ui.classes.ClassTakes
import dev.digitalducktape.openride.ui.classes.classVideo
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** The class Home offers again, and how the rider has done on it. */
data class RideAgain(val video: Video, val takes: ClassTakes) {
    val actionLabel: String get() = if (takes.best != null) "Try to beat your PR" else "Ride again"

    /** "Your PR: 268 kJ on Dec 9", or when they last rode it. */
    val resultLabel: String
        get() = takes.best?.let { "Your PR: ${it.result} on ${it.date}" } ?: "Last ridden ${takes.recent.firstOrNull()?.date.orEmpty()}"
}

/**
 * What Home takes from the rider's history. Pure, plain-JUnit testable.
 *
 * @property recent the classes ridden before [rideAgain], newest first and each once.
 */
data class HomeRides(val weekLabel: String, val rideAgain: RideAgain?, val recent: List<RideAgain> = emptyList()) {
    companion object {
        /** @param rides the rider's history, newest first. */
        fun from(rides: List<Ride>, nowEpochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): HomeRides =
            classes(rides, zoneId).let { HomeRides(weekLabel(rides, nowEpochMs, zoneId), it.firstOrNull(), it.drop(1)) }

        private const val CLASSES_SHOWN = 3

        /** "This week: 3 rides · 92 min · 812 kJ", counting from Monday like History's calendar. */
        private fun weekLabel(rides: List<Ride>, nowEpochMs: Long, zoneId: ZoneId): String {
            val monday = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val mondayEpochMs = monday.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val week = rides.filter { it.startEpochMs >= mondayEpochMs }
            if (week.isEmpty()) return "No rides yet this week"
            val count = if (week.size == 1) "1 ride" else "${week.size} rides"
            return "This week: $count · ${week.sumOf { it.durationSec } / 60} min · %.0f kJ".format(week.sumOf { it.outputKj })
        }

        /**
         * The last class the rider finished, or failing that the last one they started, then the other
         * recent ones. Classes ridden before their names were kept can't be offered.
         */
        private fun classes(rides: List<Ride>, zoneId: ZoneId): List<RideAgain> {
            val named = rides.filter { it.classVideo() != null }
            val first = named.firstOrNull { it.classFinished == true }
            return (listOfNotNull(first) + named).distinctBy { it.videoId }.take(CLASSES_SHOWN)
                .mapNotNull { it.classVideo() }
                .map { RideAgain(it, ClassTakes.of(rides, it.id, zoneId)) }
        }
    }
}
