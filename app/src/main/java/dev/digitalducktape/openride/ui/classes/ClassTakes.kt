package dev.digitalducktape.openride.ui.classes

import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.core.content.youTubeThumbnailUrl
import dev.digitalducktape.openride.core.data.Ride
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The class this ride was on, to take it again. `null` without one, and for classes ridden before their names were kept. */
fun Ride.classVideo(): Video? {
    return Video(
        id = videoId ?: return null,
        title = classTitle ?: return null,
        thumbnailUrl = youTubeThumbnailUrl(videoId),
        channelName = classCreator.orEmpty(),
        durationSec = classLengthSec,
        publishedEpochMs = 0,
    )
}

private val Ride.countedKj: Double? get() = classOutputKj?.takeIf { it > 0 }

/** The PR among these takes of one class: the finished one with the most output that still counts. */
fun List<Ride>.bestTake(): Ride? = filter { it.countsForPr && it.classFinished == true && it.countedKj != null }.maxByOrNull { it.countedKj ?: 0.0 }

/** One of the rider's rides on a class: "Dec 9", "268 kJ". */
data class ClassTake(val date: String, val result: String, val isBest: Boolean = false)

/**
 * The rider's rides on one class, for its page and for Home. Pure, plain-JUnit testable.
 *
 * @property best the finished take with the most output, which is the one a retake races.
 * @property recent the newest few, newest first, always with [best] among them.
 */
data class ClassTakes(val recent: List<ClassTake>, val best: ClassTake?) {
    companion object {
        private const val SHOWN = 3
        private val formatter = DateTimeFormatter.ofPattern("MMM d")

        /** @param rides the rider's history, newest first. */
        fun of(rides: List<Ride>, videoId: String, zoneId: ZoneId = ZoneId.systemDefault()): ClassTakes {
            val takes = rides.filter { it.videoId == videoId }
            val best = takes.bestTake()
            val shown = takes.take(SHOWN).let { if (best == null || best in it) it else it.dropLast(1) + best }

            fun label(ride: Ride) = ClassTake(
                date = formatter.format(Instant.ofEpochMilli(ride.startEpochMs).atZone(zoneId)),
                result = when {
                    ride.classFinished == false -> "Ended early"
                    // Ridden before the class's own output was kept: only that it was taken is known.
                    else -> ride.countedKj?.let { "%.0f kJ".format(it) } ?: "Taken"
                },
                isBest = ride == best,
            )
            return ClassTakes(recent = shown.map(::label), best = best?.let(::label))
        }
    }
}
