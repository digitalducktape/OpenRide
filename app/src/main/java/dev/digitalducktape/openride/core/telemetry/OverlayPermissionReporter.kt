package dev.digitalducktape.openride.core.telemetry

/**
 * `overlay_permission` (#100): the rider went to Android's "display over other apps" page from
 * Profile and came back. The first resume after the visit reports whether it is now granted;
 * later resumes say nothing. Same shape as [NotificationAccessReporter].
 */
class OverlayPermissionReporter(private val telemetry: Telemetry) {
    private var pending = false

    /** The settings page was opened. */
    fun onSettingsOpened() {
        pending = true
    }

    /** The app is back in front; [granted] is the permission as just re-read. */
    fun onResume(granted: Boolean) {
        if (!pending) return
        pending = false
        telemetry.trackSafely { OverlayPermission(if (granted) GrantResult.GRANTED else GrantResult.DENIED) }
    }
}
