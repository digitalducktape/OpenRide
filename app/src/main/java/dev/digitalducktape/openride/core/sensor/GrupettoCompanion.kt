package dev.digitalducktape.openride.core.sensor

import android.content.Context
import android.content.Intent

/** Why the local DirCon sensor bridge isn't delivering live bike readings. */
enum class DirConOfflineReason {
    /** Live bike readings are flowing (or initial check has not settled yet). */
    NONE,

    /** Neither Grupetto release nor beta is installed on this tablet. */
    GRUPETTO_NOT_INSTALLED,

    /** Grupetto is installed, but `127.0.0.1:8081` refused/timed out (not running or DirCon off). */
    GRUPETTO_UNREACHABLE,

    /** Connected to Grupetto over DirCon, but Grupetto has not delivered a fresh bike frame. */
    BIKE_NO_DATA,
}

/** Package detection and launch helper for Grupetto (the tablet's central metrics hub). */
object GrupettoCompanion {
    const val PACKAGE_RELEASE = "com.spop.poverlay"
    const val PACKAGE_BETA = "com.spop.poverlay.beta"

    val PACKAGES: List<String> = listOf(PACKAGE_RELEASE, PACKAGE_BETA)

    /** Returns the installed Grupetto package name (preferring release over beta), or `null`. */
    fun installedPackage(context: Context): String? {
        val pm = context.packageManager
        return PACKAGES.firstOrNull { pkg ->
            runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
        }
    }

    fun isInstalled(context: Context): Boolean = installedPackage(context) != null

    /** Returns a launcher [Intent] to bring Grupetto to the front, or `null` if unavailable. */
    fun launchIntent(context: Context): Intent? {
        val pkg = installedPackage(context) ?: return null
        return context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
