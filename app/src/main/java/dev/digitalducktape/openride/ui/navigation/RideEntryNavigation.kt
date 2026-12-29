package dev.digitalducktape.openride.ui.navigation

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import dev.digitalducktape.openride.core.ride.ActiveSessionInfo
import dev.digitalducktape.openride.core.ride.RideEntryResult
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.telemetry.DiscardReason
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.telemetry.RideConflict
import dev.digitalducktape.openride.core.telemetry.RideConflictChoice
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.trackSafely
import dev.digitalducktape.openride.ui.classes.ClassChoice
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrAccentButton
import dev.digitalducktape.openride.ui.designsystem.component.OrLabel
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.games.launchGames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val ActiveSessionInfo.rideLabel: String
    get() = when {
        isGameRide -> "Games"
        videoId != null -> "Class"
        else -> "Just Ride"
    }

private data class PendingRideRequest(
    val current: ActiveSessionInfo,
    val request: () -> RideEntryResult,
)

/**
 * What picking a class does: its page opens. The class already being ridden is gone back to
 * instead, and one that can't start goes to its list's own refusal.
 */
internal fun RideSessionManager.chooseClass(
    choice: ClassChoice,
    onOpenPage: (ClassChoice) -> Unit,
    onRideRequest: (() -> RideEntryResult) -> Unit,
) {
    val riding = activeSession.value?.videoId == choice.video.id
    if (choice.video.startable && !riding) onOpenPage(choice) else onRideRequest(choice.start)
}

/**
 * Asks to [open] the Games hub. A visit records its own ride and can't while a class or Just Ride
 * is still going, even paused, so that ride has to be settled first. A live visit just reopens,
 * and a finished ride doesn't count: the visit puts it away.
 */
internal fun RideSessionManager.requestGames(open: () -> Unit): RideEntryResult {
    val riding = state.value == RideSessionState.Active || state.value == RideSessionState.Paused
    val session = activeSession.value
    if (riding && session != null && !session.isGameRide) return RideEntryResult.Conflict(session)
    open()
    return RideEntryResult.Opened
}

/** Shared entry handling for the tabs (including Random ride and Games) and creator pages. */
@Composable
internal fun rememberRideEntryHandler(
    manager: RideSessionManager,
    navController: NavHostController,
    telemetry: Telemetry = NoOpTelemetry,
): (() -> RideEntryResult) -> Unit {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pending by remember { mutableStateOf<PendingRideRequest?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun openCurrent() {
        pending = null
        when (val state = manager.state.value) {
            is RideSessionState.Finished -> navController.navigate(Destinations.rideSummary(state.ride.id)) {
                launchSingleTop = true
            }
            RideSessionState.Active, RideSessionState.Paused -> manager.activeSession.value?.let { session ->
                if (session.isGameRide) launchGames(context)
                else {
                    // Going back to a paused ride is asking to ride: no second tap to resume it.
                    manager.resume()
                    navController.navigate(session.videoId?.let(Destinations::videoRide) ?: Destinations.InRide) {
                        launchSingleTop = true
                    }
                }
            }
            RideSessionState.Idle -> Unit
        }
    }

    val handle: (() -> RideEntryResult) -> Unit = { request ->
        if (!saving) {
            when (val result = request()) {
                is RideEntryResult.Started, is RideEntryResult.Existing, is RideEntryResult.Finished -> openCurrent()
                is RideEntryResult.Conflict -> pending = PendingRideRequest(result.current, request)
                RideEntryResult.Opened, RideEntryResult.Rejected -> Unit
            }
        }
    }

    pending?.let { conflict ->
        val elapsed by manager.elapsedSec.collectAsState()
        val current by manager.activeSession.collectAsState()
        val state by manager.state.collectAsState()
        val canReplace = current === conflict.current && !conflict.current.isGameRide &&
            (state == RideSessionState.Active || state == RideSessionState.Paused)
        val canDiscard = canReplace && elapsed == 0
        fun answer(choice: RideConflictChoice) = telemetry.trackSafely { RideConflict(choice) }
        val dismiss = {
            if (!saving) {
                answer(RideConflictChoice.CANCELLED)
                pending = null
            }
        }
        AlertDialog(
            onDismissRequest = dismiss,
            containerColor = OrColors.Surface,
            shape = OrShapes.Medium,
            title = { OrLabel("You have a ride in progress", style = OrType.Title, color = OrColors.OnBackground) },
            text = {
                Text(
                    text = "${conflict.current.rideLabel} · ${TimeFormat.elapsed(elapsed)} recorded",
                    style = OrType.Body,
                    color = OrColors.OnSurfaceMuted,
                )
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
                    val resumes = state == RideSessionState.Paused && !conflict.current.isGameRide
                    OrAccentButton(
                        if (resumes) "Resume current ride" else "Return to current ride",
                        { answer(RideConflictChoice.RETURNED); openCurrent() }, Modifier.fillMaxWidth(), enabled = !saving,
                    )
                    if (canReplace) {
                        OrSecondaryButton(
                            text = when {
                                saving -> "Saving…"
                                canDiscard -> "Discard empty ride & start new"
                                else -> "End & save current ride, then start new"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !saving,
                            onClick = {
                                if (manager.activeSession.value === conflict.current) {
                                    saving = true
                                    scope.launch {
                                        try {
                                            // A failed save leaves a manually paused ride that can be retried.
                                            manager.pause()
                                            if (canDiscard && manager.elapsedSec.value == 0) {
                                                manager.discard(DiscardReason.TOO_SHORT)
                                            } else {
                                                val saved = manager.stop()
                                                if (saved != null) manager.reset()
                                            }
                                            answer(RideConflictChoice.REPLACED)
                                            pending = null
                                            saving = false
                                            handle(conflict.request)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            Toast.makeText(context, "Couldn't save the current ride. Please try again.", Toast.LENGTH_LONG).show()
                                        } finally {
                                            saving = false
                                        }
                                    }
                                }
                            },
                        )
                    }
                    OrSecondaryButton("Cancel", dismiss, Modifier.fillMaxWidth(), enabled = !saving)
                }
            },
        )
    }
    return handle
}
