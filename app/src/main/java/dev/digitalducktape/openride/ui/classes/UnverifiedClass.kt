package dev.digitalducktape.openride.ui.classes

import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState

/** Shown when [refusesUnverified] says no. Both pages that list classes have a Refresh button. */
internal const val UNVERIFIED_CLASS_MESSAGE = "Can't verify this class right now. Tap Refresh to try again"

/**
 * Whether starting [video] must be refused because it isn't [Video.startable] (feed-fallback,
 * unverifiable as public): it would strand the rider on YouTube's members-only wall against a black
 * player. Going back to the class already being ridden, or to a finished ride's summary, is fine.
 */
internal fun RideSessionManager.refusesUnverified(video: Video, profileId: Long): Boolean {
    val session = activeSession.value
    val sameClass = session?.profileId == profileId && session.videoId == video.id && !session.isGameRide
    return !video.startable && !sameClass && state.value !is RideSessionState.Finished
}
