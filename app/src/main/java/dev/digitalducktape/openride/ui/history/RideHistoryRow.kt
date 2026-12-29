package dev.digitalducktape.openride.ui.history

import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.core.data.FtpTestStatus
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.ride.FtpTestScorer
import dev.digitalducktape.openride.core.ride.RecordedWorkout
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.course
import dev.digitalducktape.openride.core.ride.goal
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.games.session.GameLabels
import dev.digitalducktape.openride.ui.classes.bestTake
import dev.digitalducktape.openride.ui.classes.classVideo
import dev.digitalducktape.openride.ui.common.TimeFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What **Ride again** starts from a past ride. */
sealed interface Redo {
    data class OfClass(val video: Video) : Redo
    data class OfJustRide(val goal: RideGoal) : Redo
    data object OfFtpTest : Redo
}

/** Display-ready row for the history list (PRD P0-5: date, duration, output kJ, avg cadence). */
data class RideHistoryRow(
    val rideId: Long,
    val dateLabel: String,
    val durationLabel: String,
    val outputKjLabel: String,
    val avgCadenceLabel: String,
    /** The game badge for a mini-games ride (#35), e.g. "Demo · 20 min"; null otherwise. */
    val gameBadge: String? = null,
    /** The class's name; null for a ride without one. */
    val className: String? = null,
    /** "Ben Alldis · Ended early": what else is known about the class, if anything. */
    val classNote: String? = null,
    /** The best finished take of its class, or Just Ride of its time. */
    val isPr: Boolean = false,
    /** "30 min goal", for a Just Ride that had one. */
    val goalNote: String? = null,
    /** Recorded guided workout (intervals or FTP test), used to draw a mini block silhouette. */
    val workout: RecordedWorkout? = null,
    /** `null` when it can't be ridden again: a game, or a class whose name wasn't kept. */
    val redo: Redo? = null,
    /** Formatted distance ("8.4 mi", "13.5 km"), or `null` when unknown. */
    val distanceLabel: String? = null,
) {
    /** A class is known by its name, any other ride by its date. */
    val title: String get() = className ?: dateLabel
    val detail: String
        get() = listOfNotNull(dateLabel.takeIf { className != null }, durationLabel, distanceLabel, classNote, goalNote).joinToString(" · ")
}

/**
 * Pure mapping from a persisted [Ride] to its history-row display strings — kept separate
 * from [HistoryViewModel] so the formatting logic (date/duration/units) is plain-JUnit
 * testable without a Room/Robolectric dependency.
 */
object RideHistoryMapper {
    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

    fun map(
        rides: List<Ride>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        units: UnitSystem = UnitSystem.Imperial,
    ): List<RideHistoryRow> {
        val prs = rides.groupBy { it.course }.mapNotNull { (course, takes) -> course?.let { takes.bestTake()?.id } }.toSet()
        return rides.map { map(it, zoneId, isPr = it.id in prs, units = units) }
    }

    fun map(
        ride: Ride,
        zoneId: ZoneId = ZoneId.systemDefault(),
        isPr: Boolean = false,
        units: UnitSystem = UnitSystem.Imperial,
    ): RideHistoryRow {
        val date = Instant.ofEpochMilli(ride.startEpochMs).atZone(zoneId).toLocalDate()
        val justRide = ride.videoId == null && ride.gamePlan == null
        val recordedWorkout = RecordedWorkout.decode(ride.workoutJson)
        val rideGoal = ride.goal
        return RideHistoryRow(
            rideId = ride.id,
            dateLabel = dateFormatter.format(date),
            durationLabel = TimeFormat.elapsed(ride.durationSec),
            outputKjLabel = "%.0f kJ".format(ride.outputKj),
            avgCadenceLabel = "${ride.avgCadence} rpm avg",
            gameBadge = GameLabels.planBadge(ride.gamePlan),
            // Classes keep their name; guided workouts show their title ("4 × 4 min intervals", "20-min FTP test").
            className = ride.classTitle
                ?: ride.videoId?.let { "Class" }
                ?: recordedWorkout?.title
                ?: ride.ftpTestStatus?.let { "20-min FTP test" },
            classNote = classNote(ride),
            isPr = isPr,
            goalNote = if (justRide) ftpTestNote(ride) ?: goalNote(rideGoal).takeIf { recordedWorkout == null } else null,
            workout = recordedWorkout,
            redo = when {
                justRide && (ride.ftpTestStatus != null || recordedWorkout?.kind == RecordedWorkout.KIND_FTP_TEST) -> Redo.OfFtpTest
                justRide -> Redo.OfJustRide(rideGoal)
                else -> ride.classVideo()?.let(Redo::OfClass)
            },
            distanceLabel = ride.distanceMiles?.let(units::formatDistance),
        )
    }

    private fun ftpTestNote(ride: Ride): String? = when (ride.ftpTestStatus) {
        FtpTestStatus.VALID -> ride.ftpTestScoredAvgWatts?.let { "FTP ${FtpTestScorer.derivedFtp(it)} W" }
        FtpTestStatus.PAUSED_TOO_LONG -> "Paused >15 s"
        FtpTestStatus.ENDED_EARLY -> "Ended early"
        FtpTestStatus.SENSOR_DROPOUT -> "Sensor dropout"
        null -> null
    }

    private fun goalNote(goal: RideGoal): String? = when (goal) {
        is RideGoal.Duration -> "${goal.targetSec / 60} min goal"
        is RideGoal.Output -> "%.0f kJ goal".format(goal.targetKj)
        is RideGoal.Intervals -> goal.workout.shortGoalLabel
        is RideGoal.FtpTest -> goal.workout.shortGoalLabel
        RideGoal.None -> null
    }

    /** The class's creator and whether it was cut short, or null when neither says anything. */
    fun classNote(ride: Ride): String? =
        listOfNotNull(ride.classCreator, "Ended early".takeIf { ride.classFinished == false && ride.videoId != null })
            .joinToString(" · ").ifEmpty { null }
}
