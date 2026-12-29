package dev.digitalducktape.openride.core.ride

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What is known about a class when its ride starts, saved with the ride so History can name it. */
data class ClassInfo(val title: String, val creator: String, val lengthSec: Int?)

/** Where a class is in its life within one ride. */
enum class ClassStage {
    /** The video is still the ride's subject (playing, paused or loading). */
    PLAYING,

    /** The video reached its end while the rider was pedaling; they haven't chosen what's next. */
    COMPLETE,

    /** The rider chose to keep riding after the video. */
    COOLDOWN,
}

/**
 * What the ride remembers about a class it plays, so a rebuilt player carries on from it.
 *
 * @param positionSec the last position the player confirmed; 0 for a live stream, which rejoins live.
 * @param durationSec the video's length, once the player has reported one.
 * @param muted the rider's mute choice, or `null` before the class has been opened.
 */
data class ClassPlayback(
    val videoId: String,
    val positionSec: Double = 0.0,
    val durationSec: Double? = null,
    val muted: Boolean? = null,
    val stage: ClassStage = ClassStage.PLAYING,
) {
    /**
     * Whether the class counts as taken: the video ended, or the rider left in its last tenth
     * (the goodbyes, or a stretch they skipped).
     */
    val finished: Boolean
        get() = stage != ClassStage.PLAYING || (durationSec != null && positionSec >= durationSec * FINISHED_FROM)

    companion object {
        private const val FINISHED_FROM = 0.9

        /** The player reports its position every 2 s while it plays; twice that is a video standing still. */
        const val MAX_POSITION_AGE_SEC = 4
    }
}

/** One player (one WebView). Compared by identity: only the newest attached one may be heard. */
class ClassPlayerToken internal constructor()

/**
 * The class side of the current ride. Owned by [RideSessionManager], so it outlives the player
 * screen (Back destroys the WebView while the ride goes on) and is forgotten with the ride. Like
 * the ride itself it is in memory only.
 *
 * Bookmarks are kept per video, so a different class opened during a ride can't overwrite the
 * place of the one the ride started with.
 *
 * It also decides which player is current. Page callbacks are posted to the UI thread, so one can
 * arrive after its WebView is gone, or after a new ride has begun; [owns] tells those apart.
 */
class ClassPlaybackTracker {
    private val _bookmarks = MutableStateFlow<Map<String, ClassPlayback>>(emptyMap())
    val bookmarks: StateFlow<Map<String, ClassPlayback>> = _bookmarks.asStateFlow()

    @Volatile
    private var currentPlayer: ClassPlayerToken? = null

    fun bookmark(videoId: String): ClassPlayback = _bookmarks.value[videoId] ?: ClassPlayback(videoId)

    /** Makes a new player the current one; any earlier player stops being heard. */
    fun attachPlayer(): ClassPlayerToken = ClassPlayerToken().also { currentPlayer = it }

    /** Call before destroying the player. Leaves a newer player, if there is one, in charge. */
    fun detachPlayer(player: ClassPlayerToken) {
        if (owns(player)) currentPlayer = null
    }

    fun owns(player: ClassPlayerToken): Boolean = currentPlayer === player

    fun setPosition(videoId: String, seconds: Double) {
        if (seconds.isFinite() && seconds >= 0.0) edit(videoId) { it.copy(positionSec = seconds) }
    }

    fun setDuration(videoId: String, seconds: Double) {
        if (seconds.isFinite() && seconds > 0.0) edit(videoId) { it.copy(durationSec = seconds) }
    }

    fun setMuted(videoId: String, muted: Boolean) = edit(videoId) { it.copy(muted = muted) }

    fun setStage(videoId: String, stage: ClassStage) = edit(videoId) { it.copy(stage = stage) }

    /** A ride began or was put away: its bookmarks go, and so does any player left over from it. */
    internal fun clear() {
        currentPlayer = null
        _bookmarks.value = emptyMap()
    }

    private fun edit(videoId: String, change: (ClassPlayback) -> ClassPlayback) =
        _bookmarks.update { it + (videoId to change(it[videoId] ?: ClassPlayback(videoId))) }
}
