package dev.digitalducktape.openride.ui.telemetry

/**
 * The words of the usage-metrics prompt, its Settings switch and the "What's collected" screen,
 * kept apart so tests can pin them. Riders see "usage metrics", never the internal name.
 */
object TelemetryLabels {
    const val PROMPT_TITLE = "Share usage metrics?"
    const val PROMPT_BODY =
        "Anonymous usage metrics help us improve OpenRide. We collect basic app telemetry to inform what " +
            "parts of the app we need to iterate on and expand. No personal information (e.g. name, heart rate, " +
            "power, songs played) is collected. Metric collection is OFF by default. You can always change " +
            "your preference in Settings."
    const val SHARE = "Share usage metrics"
    const val DECLINE = "No thanks"
    const val WHATS_COLLECTED = "What's collected"
    const val WHATS_COLLECTED_HINT = "What's sent, and what never is"

    const val SETTINGS_TITLE = "Share app usage metrics"

    /** The line at the top of "What's collected": why OpenRide asks at all (the rider's words, 2026-12-05). */
    const val WHY = "We use anonymous app data to understand how OpenRide is being used so we can make the " +
        "most impactful enhancements."
    const val SETTINGS_GROUP = "Usage metrics"

    fun settingsValue(on: Boolean): String =
        if (on) "On. Sent for every rider on this tablet" else "Off. Nothing is sent"

    /** The "What's collected" screen: short sections of bullets, in reading order. */
    val notice: List<Pair<String, List<String>>> = listOf(
        "What's sent" to listOf(
            "Which screens and features you use, and when",
            "App version, Android version, tablet model and language",
            "Ride, class and game lengths, rounded (for example 15–30 min)",
            "Ride type, the kind of goal you set, whether it was saved, and whether the sensors and heart-rate strap stayed connected",
            "Class channels you watch. A channel you added is sent by its YouTube name; playlists only as \"playlist\"",
            "Games played, difficulty, 0–3 stars and whether you won",
            "Whether music played, and which music app you chose",
            "Whether the OpenRide overlay on other apps is on, shown or used during a ride",
            "What you choose when you leave a ride, or a class or goal ends, and whether class captions, your race or workout beeps are off",
            "Whether you set an FTP (from a test, an estimate or by hand) and whether an FTP test counted, never the number",
            "Whether backups, restores, imports, routes and updates worked, with rough counts",
        ),
        "Never sent" to listOf(
            "Your name or photo",
            "Heart rate, power, cadence, speed, resistance, your FTP or weight",
            "Song, artist, video or playlist names",
            "Bluetooth device names, file names or route coordinates",
            "Exact lengths, clock times or error messages",
        ),
        "Good to know" to listOf(
            "Stored in the United States by Aptabase. A visit's events share a session ID that isn't tied to you",
            "One setting per tablet: it covers every rider",
            "Turn it off in Settings → Advanced → Bike & privacy: Share app usage metrics. Sending stops right away; " +
                "events already queued are held in memory only and may still go out until the app closes",
            "Full list: docs/TELEMETRY.md at github.com/digitalducktape/openride",
        ),
    )
}
