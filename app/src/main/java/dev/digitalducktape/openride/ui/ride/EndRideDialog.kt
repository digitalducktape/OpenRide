package dev.digitalducktape.openride.ui.ride

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.digitalducktape.openride.ui.designsystem.component.OrConfirmDialog

/** A ride shorter than this was probably a mis-tap, so ending it offers to throw it away. */
internal const val SHORT_RIDE_SEC = 60

/**
 * Asks before a ride ends, for Just Ride and classes alike. A ride under a minute can be discarded
 * instead of saved. That is decided as the dialog opens: the clock may still be running, and the
 * buttons must not move under the rider's finger.
 */
@Composable
internal fun EndRideDialog(
    elapsedSec: Int,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit,
) {
    val short = remember { elapsedSec < SHORT_RIDE_SEC }
    OrConfirmDialog(
        title = "End ride?",
        text = if (short) "This ride is under a minute. Save it or discard it?" else "This will stop and save your ride.",
        confirmText = if (short) "Save ride" else "End ride",
        // The rider's colour, not red (rider's ask, 2026-10-21).
        destructive = false,
        dismissText = "Keep riding",
        alternativeText = if (short) "Discard ride" else null,
        onAlternative = onDiscard,
        onConfirm = onSave,
        onDismiss = onDismiss,
    )
}
