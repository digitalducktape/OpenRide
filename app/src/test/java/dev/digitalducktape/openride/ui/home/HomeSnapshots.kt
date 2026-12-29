package dev.digitalducktape.openride.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.ride.ActiveSessionInfo
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.ui.classes.ClassPage
import dev.digitalducktape.openride.ui.classes.ClassTake
import dev.digitalducktape.openride.ui.classes.ClassTakes
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.component.OrNavBar
import dev.digitalducktape.openride.ui.designsystem.component.OrNavBarItem
import dev.digitalducktape.openride.ui.designsystem.component.OrTopBar
import dev.digitalducktape.openride.ui.history.HistoryScreen
import dev.digitalducktape.openride.ui.history.HistoryStats
import dev.digitalducktape.openride.ui.history.HistoryUiState
import dev.digitalducktape.openride.ui.history.RideHistoryMapper
import dev.digitalducktape.openride.ui.main.AppNotices
import dev.digitalducktape.openride.ui.main.TopLevelDestination
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Writes Home and the class page at the bike's size when -Popenride.snapshots=<dir> is passed. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class HomeSnapshots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val climb = Video("a", "30 min climb, steady tempo", "", "Hill Club", 30 * 60 + 12, 0)
    private val longTitle = climb.copy(
        title = "45 Minute Cycling Class | Rhythm and Resistance Intervals with Big Climbs, Sprints and a Long Cooldown (All Levels)",
        channelName = "The Very Long Name of a Cycling Studio",
    )
    private val best = ClassTake("Dec 9", "268 kJ", isBest = true)
    private val takes = ClassTakes(listOf(ClassTake("Dec 20", "254 kJ"), ClassTake("Dec 14", "Ended early"), best), best)
    private fun home(video: Video? = climb, takes: ClassTakes = this.takes, goal: RideGoal = RideGoal.Duration(1800), recent: List<RideAgain> = emptyList()) = HomeUiState(
        goal = goal,
        rides = HomeRides("This week: 2 rides · 62 min · 18.4 mi · 541 kJ", video?.let { RideAgain(it, takes) }, recent, "Lifetime: 412.5 mi"),
    )

    private val justRide = Ride(
        id = 1, profileId = 1, startEpochMs = 1_766_000_000_000, durationSec = 1_804, avgCadence = 80, maxCadence = 100, avgPower = 150, maxPower = 300,
        avgResistance = 40, outputKj = 271.4, calories = null, goalSec = 1_800, distanceMiles = 9.4,
    )
    private val classRide = justRide.copy(
        id = 2, durationSec = 2_712, outputKj = 1_047.3, goalSec = null, videoId = "a", classTitle = longTitle.title, classCreator = longTitle.channelName,
        classLengthSec = 2_700, classFinished = true, classOutputKj = 1_047.3, distanceMiles = 14.2,
    )
    private val past = listOf(
        classRide, justRide, justRide.copy(id = 3, goalSec = null, goalKj = 250.0), justRide.copy(id = 4, goalSec = null),
        justRide.copy(id = 5, goalSec = null, gamePlan = "circuit-20"),
    )

    @Composable
    private fun Shell(state: HomeUiState, notices: Boolean) {
        Column(Modifier.fillMaxSize().background(OrColors.Background)) {
            OrTopBar(title = "Home")
            AppNotices(notices, "1.7.0".takeIf { notices }, onOpenUpdate = {}, onDismissUpdate = {})
            Box(Modifier.weight(1f)) { HomeScreen(state, {}, {}, {}, {}, {}, {}) }
            OrNavBar {
                TopLevelDestination.entries.forEach {
                    OrNavBarItem(label = it.label, icon = it.icon, emoji = it.emoji, selected = it == TopLevelDestination.Home, onClick = {})
                }
            }
        }
    }

    @Test
    fun snapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)
        val riding = home().copy(sessionState = RideSessionState.Paused, activeSession = ActiveSessionInfo(1, "a", false))
        val shots = listOf<Pair<String, @Composable () -> Unit>>(
            "home" to { Shell(home(), notices = false) },
            "home-recent" to { Shell(home(recent = listOf(RideAgain(longTitle, takes), RideAgain(climb.copy(title = "20 min intervals"), ClassTakes(takes.recent, null)))), notices = false) },
            "home-recent-long" to { Shell(home(longTitle, recent = listOf(RideAgain(climb, takes))), notices = false) },
            "home-recent-notices" to { Shell(home(recent = listOf(RideAgain(longTitle, takes), RideAgain(climb, takes))), notices = true) },
            "home-long-title" to { Shell(home(longTitle, ClassTakes(takes.recent, null), RideGoal.Output(1250.0)), notices = false) },
            "home-first-day" to { Shell(home(video = null, goal = RideGoal.None).let { it.copy(rides = it.rides?.copy(weekLabel = "No rides yet this week")) }, notices = false) },
            "home-notices" to { Shell(home(longTitle), notices = true) },
            "home-riding" to { Shell(riding, notices = false) },
            "history" to { HistoryScreen(HistoryUiState(RideHistoryMapper.map(past), HistoryStats.from(past), HistoryStats.rideDates(past)), {}, {}) },
            "history-max" to {
                val extreme = HistoryStats(
                    totalRides = 1234,
                    totalDurationSec = 3_599_999L,
                    totalOutputKj = 99_999.0,
                    bestOutputKj = 1_245.0,
                    bestAvgPower = 342,
                    longestRideSec = 7_200,
                    bestClassKj = mapOf(
                        dev.digitalducktape.openride.ui.classes.LengthFilter.About20 to 320.0,
                        dev.digitalducktape.openride.ui.classes.LengthFilter.About30 to 480.0,
                        dev.digitalducktape.openride.ui.classes.LengthFilter.About45 to 710.0,
                        dev.digitalducktape.openride.ui.classes.LengthFilter.About60 to 950.0,
                    ),
                    totalDistanceMiles = 9_999.9,
                    thisWeek = dev.digitalducktape.openride.ui.history.PeriodTotals(rides = 5, durationSec = 9_000, distanceMiles = 48.6),
                    monthlyTotals = mapOf(
                        java.time.YearMonth.of(2026, 8) to dev.digitalducktape.openride.ui.history.PeriodTotals(rides = 22, durationSec = 39_600, distanceMiles = 214.8),
                    ),
                )
                HistoryScreen(
                    HistoryUiState(RideHistoryMapper.map(past), extreme, HistoryStats.rideDates(past)),
                    {},
                    {},
                    today = java.time.LocalDate.of(2026, 8, 20),
                )
            },
            "class-page" to { ClassPage(climb, takes, {}, {}) },
            "class-page-new" to { ClassPage(longTitle, ClassTakes(emptyList(), null), {}, {}) },
            "class-page-long" to { ClassPage(longTitle, takes, {}, {}) },
        )
        var shot by mutableStateOf(shots.first())
        compose.setContent { OpenRideTheme { shot.second() } }
        shots.forEach {
            shot = it
            compose.waitForIdle()
            val root = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(dir!!, "${it.first}.png").apply { parentFile?.mkdirs() }.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
    }
}
