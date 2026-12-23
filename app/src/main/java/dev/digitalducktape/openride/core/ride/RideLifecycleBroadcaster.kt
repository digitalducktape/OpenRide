package dev.digitalducktape.openride.core.ride

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PermissionInfoCompat

/** Lifecycle transitions published to local companion BLE bridges (such as Grupetto). */
enum class RideLifecycleSignal(val wireValue: String) {
    ACTIVE("ACTIVE"),
    PAUSED("PAUSED"),
    FINISHED("FINISHED"),
    DISCARDED("DISCARDED"),
}

/**
 * Fire-and-forget sink invoked by [RideSessionManager] on explicit ride start, manual pause,
 * resume, finish/save, and discard. Never throws back into ride session logic.
 */
fun interface RideLifecycleSink {
    fun onLifecycle(signal: RideLifecycleSignal, rideId: Int)
}

/**
 * Broadcasts ride lifecycle transitions directly to Grupetto so a paired standalone watch
 * (such as Bike Studio Watch over BLE) can immediately auto-save when a ride ends on the bike.
 */
class AndroidRideLifecycleBroadcaster(
    private val context: Context,
) : RideLifecycleSink {
    override fun onLifecycle(signal: RideLifecycleSignal, rideId: Int) {
        try {
            if (ContextCompat.checkSelfPermission(context, PERMISSION_PUBLISH_RIDE_LIFECYCLE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val intent = Intent(ACTION_RIDE_LIFECYCLE).apply {
                setPackage(GRUPETTO_PACKAGE)
                putExtra(EXTRA_STATE, signal.wireValue)
                putExtra(EXTRA_RIDE_ID, rideId)
                putExtra(EXTRA_SOURCE, SOURCE_OPENRIDE)
            }
            context.sendBroadcast(intent)
        } catch (e: Exception) {
            Log.d(TAG, "Ride lifecycle broadcast skipped: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "RideLifecycleBroadcast"
        const val ACTION_RIDE_LIFECYCLE = "com.spop.poverlay.ACTION_RIDE_LIFECYCLE"
        const val GRUPETTO_PACKAGE = "com.spop.poverlay"
        const val PERMISSION_PUBLISH_RIDE_LIFECYCLE = "com.spop.poverlay.permission.PUBLISH_RIDE_LIFECYCLE"
        const val EXTRA_STATE = "state"
        const val EXTRA_RIDE_ID = "ride_id"
        const val EXTRA_SOURCE = "source"
        const val SOURCE_OPENRIDE = "openride"
    }
}

/**
 * Coordinates the one-time runtime permission request for Grupetto's dangerous
 * [AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE] permission.
 *
 * Checking dynamically on app resume (rather than once at install) handles both install orders:
 * riders without Grupetto v0.0.81+ never see a prompt, riders who install or upgrade Grupetto
 * later are prompted once when idle, and uninstalling/reinstalling Grupetto (which revokes the
 * Android permission grant) re-arms the prompt via Grupetto's `firstInstallTime`.
 */
object RideLifecyclePermissionHelper {
    internal const val PREFS_NAME = "ride_lifecycle"
    internal const val KEY_PROMPTED_GRUPETTO_INSTALL_TIME = "prompted_grupetto_install_time"
    internal const val NO_PROMPTED_INSTALL_TIME = -1L

    internal fun grupettoDangerousPermissionInstallTime(packageManager: PackageManager): Long? {
        val info = try {
            packageManager.getPermissionInfo(
                AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE,
                0,
            )
        } catch (_: Exception) {
            return null
        }
        if (info.packageName != AndroidRideLifecycleBroadcaster.GRUPETTO_PACKAGE) return null
        if (PermissionInfoCompat.getProtection(info) != PermissionInfo.PROTECTION_DANGEROUS) return null
        val pkgInfo = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(AndroidRideLifecycleBroadcaster.GRUPETTO_PACKAGE, 0)
        } catch (_: Exception) {
            return null
        }
        return pkgInfo.firstInstallTime
    }

    internal fun shouldPromptForPermission(
        grupettoInstallTime: Long?,
        isGranted: Boolean,
        promptedInstallTime: Long,
        isIdle: Boolean,
    ): Boolean = grupettoInstallTime != null &&
        !isGranted &&
        promptedInstallTime != grupettoInstallTime &&
        isIdle

    /**
     * Returns Grupetto's `firstInstallTime` when the caller should launch the system runtime
     * permission dialog for [AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE],
     * or `null` if no prompt is needed. Call [recordPrompted] from the permission result callback
     * so a cancelled launch or process death does not silently burn the one-time prompt.
     */
    fun grupettoInstallTimeIfPromptNeeded(context: Context, isIdle: Boolean): Long? {
        if (!isIdle) return null
        val installTime = grupettoDangerousPermissionInstallTime(context.packageManager) ?: return null
        val granted = ContextCompat.checkSelfPermission(
            context,
            AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE,
        ) == PackageManager.PERMISSION_GRANTED
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val promptedInstallTime = prefs.getLong(KEY_PROMPTED_GRUPETTO_INSTALL_TIME, NO_PROMPTED_INSTALL_TIME)
        return if (shouldPromptForPermission(installTime, granted, promptedInstallTime, isIdle)) {
            installTime
        } else {
            null
        }
    }

    /**
     * Whether the rider tapped Allow or Deny. When the dialog goes away without an answer (another
     * app covers it), Android reports no permissions at all, so the prompt may be shown again.
     * Asking for a single permission would report that as a Deny.
     */
    fun wasAnswered(answers: Map<String, Boolean>): Boolean =
        AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE in answers

    /** Records that the rider has seen the permission prompt for the given Grupetto install. */
    fun recordPrompted(context: Context, grupettoInstallTime: Long) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_PROMPTED_GRUPETTO_INSTALL_TIME, grupettoInstallTime)
            .apply()
    }
}
