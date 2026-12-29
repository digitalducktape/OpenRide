package dev.digitalducktape.openride.ui.navigation

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.ride.FakeBikeDataSource
import dev.digitalducktape.openride.core.ride.RideEntryResult
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.telemetry.RecordingTelemetry
import dev.digitalducktape.openride.core.telemetry.RideConflict
import dev.digitalducktape.openride.core.telemetry.RideConflictChoice
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.ui.classes.ClassChoice
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
@OptIn(ExperimentalCoroutinesApi::class)
class RideEntryNavigationTest {
    @get:Rule val database = InMemoryDatabaseRule {
        setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.allowMainThreadQueries()
    }
    @get:Rule val compose = createComposeRule()

    private fun exerciseConflict(replace: Boolean, recorded: Boolean = false) {
        val scope = TestScope()
        try {
            val db = database.db
            val profiles = ProfileRepository(db.profileDao())
            val profileId = runBlocking {
                profiles.createProfile(Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null))
            }
            val repository = RideRepository(db, db.rideDao())
            val manager = RideSessionManager(FakeBikeDataSource(), repository, scope.backgroundScope) { 0L }
            manager.start(profileId, videoId = "classA", entry = RideEntry.CLASSES, route = false)
            if (recorded) {
                scope.advanceTimeBy(2_000)
                scope.runCurrent()
            }
            manager.pause()
            val telemetry = RecordingTelemetry()
            compose.setContent {
                OpenRideTheme {
                    val nav = rememberNavController()
                    val request = rememberRideEntryHandler(manager, nav, telemetry)
                    NavHost(navController = nav, startDestination = Destinations.Main) {
                        composable(Destinations.Main) {
                            Button(onClick = {
                                request { manager.requestRide(profileId, "classB", entry = RideEntry.CLASSES, route = false) }
                            }) { Text("Select class B") }
                        }
                        composable(Destinations.VideoRide) { entry ->
                            Text("Viewing ${entry.arguments?.getString(Destinations.VideoIdArg)}")
                        }
                    }
                }
            }
            compose.onNodeWithText("Select class B").performClick()
            compose.onNodeWithText("You have a ride in progress").assertIsDisplayed()
            compose.onNodeWithText("Select class B").assertExists()
            assertEquals("classA", manager.activeSession.value?.videoId)
            if (replace) {
                val replaceLabel = if (recorded) "End & save current ride, then start new" else "Discard empty ride & start new"
                compose.onNodeWithText(replaceLabel).performClick()
                compose.waitForIdle()
                scope.runCurrent() // the save runs on the session's own clock
                compose.waitUntil(5_000) { manager.activeSession.value?.videoId == "classB" }
                compose.onNodeWithText("Viewing classB").assertIsDisplayed()
                val saved = runBlocking { repository.getRide(1L) }
                assertEquals(if (recorded) "classA" else null, saved?.videoId)
                if (recorded) assertEquals(2, saved?.durationSec)
                assertEquals(listOf(RideConflict(RideConflictChoice.REPLACED)), telemetry.events)
            } else {
                compose.onNodeWithText("Cancel").performClick()
                compose.onNodeWithText("Select class B").performClick()
                compose.onNodeWithText("Resume current ride").performClick()
                compose.onNodeWithText("Viewing classA").assertIsDisplayed()
                assertEquals(
                    listOf(RideConflict(RideConflictChoice.CANCELLED), RideConflict(RideConflictChoice.RETURNED)),
                    telemetry.events,
                )
                assertEquals("classA", manager.activeSession.value?.videoId)
                assertEquals(RideSessionState.Active, manager.state.value)
            }
        } finally {
            scope.backgroundScope.cancel()
        }
    }

    /** Picking a class opens its page, unless it's the one being ridden or one its list must refuse. */
    @Test fun pickingAClassOpensItsPageFirst() {
        val scope = TestScope()
        try {
            val db = database.db
            val profileId = runBlocking {
                ProfileRepository(db.profileDao())
                    .createProfile(Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null))
            }
            val manager = RideSessionManager(FakeBikeDataSource(), RideRepository(db, db.rideDao()), scope.backgroundScope) { 0L }
            fun pick(id: String, startable: Boolean = true): String {
                var went = ""
                val video = Video(id, id, "", "Hill Club", null, 0, startable)
                manager.chooseClass(ClassChoice(video) { RideEntryResult.Rejected }, { went += "page" }, { went += "start" })
                return went
            }
            assertEquals("page", pick("classA"))
            assertEquals("start", pick("members", startable = false))
            manager.start(profileId, videoId = "classA", entry = RideEntry.CLASSES, route = false)
            assertEquals("start", pick("classA"))
            assertEquals("page", pick("classB"))
        } finally {
            scope.backgroundScope.cancel()
        }
    }

    /** Opens Games, as the Home card and the Games tab do, over whatever [before] left going. */
    private fun openGames(before: RideSessionManager.(profileId: Long, scope: TestScope) -> Unit, then: Games.() -> Unit) {
        val scope = TestScope()
        try {
            val db = database.db
            val profileId = runBlocking {
                ProfileRepository(db.profileDao())
                    .createProfile(Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null))
            }
            val repository = RideRepository(db, db.rideDao())
            val manager = RideSessionManager(FakeBikeDataSource(), repository, scope.backgroundScope) { 0L }
            manager.before(profileId, scope)
            val games = Games(manager, repository, scope)
            compose.setContent {
                OpenRideTheme {
                    val nav = rememberNavController()
                    val request = rememberRideEntryHandler(manager, nav)
                    NavHost(navController = nav, startDestination = Destinations.Main) {
                        composable(Destinations.Main) {
                            Button(onClick = { request { manager.requestGames { games.opened++ } } }) { Text("Enter Games") }
                        }
                        composable(Destinations.InRide) { Text("Just Ride screen") }
                    }
                }
            }
            compose.onNodeWithText("Enter Games").performClick()
            compose.waitForIdle()
            games.then()
        } finally {
            scope.backgroundScope.cancel()
        }
    }

    private class Games(val manager: RideSessionManager, val repository: RideRepository, val scope: TestScope) {
        var opened = 0
    }

    private val pausedJustRide: RideSessionManager.(Long, TestScope) -> Unit = { profileId, scope ->
        start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        scope.advanceTimeBy(2_000)
        scope.runCurrent()
        pause()
    }

    @Test fun gamesOverAPausedRideAskFirstThenSaveItAndOpen() = openGames(pausedJustRide) {
        compose.onNodeWithText("You have a ride in progress").assertIsDisplayed()
        assertEquals(0, opened)
        compose.onNodeWithText("End & save current ride, then start new").performClick()
        compose.waitForIdle()
        scope.runCurrent() // the save runs on the session's own clock
        compose.waitUntil(5_000) { opened == 1 }
        // Idle, so the visit can start a ride of its own.
        assertEquals(RideSessionState.Idle, manager.state.value)
        assertEquals(2, runBlocking { repository.getRide(1L) }?.durationSec)
        compose.onNodeWithText("You have a ride in progress").assertDoesNotExist()
    }

    @Test fun gamesOverAPausedRideCanGoBackToItInstead() = openGames(pausedJustRide) {
        compose.onNodeWithText("Resume current ride").performClick()
        compose.onNodeWithText("Just Ride screen").assertIsDisplayed()
        assertEquals(0, opened)
        assertEquals(RideSessionState.Active, manager.state.value)
    }

    @Test fun gamesOpenStraightAwayWithNoRideGoing() = openGames({ _, _ -> }) { assertEquals(1, opened) }

    @Test fun aLiveGamesVisitReopensWithoutAsking() = openGames({ profileId, _ ->
        start(profileId, gamePlan = "quick", entry = RideEntry.GAMES, route = false)
        pause()
    }) {
        assertEquals(1, opened)
        assertEquals(RideSessionState.Paused, manager.state.value)
    }

    @Test fun aFinishedRideDoesNotHoldUpGames() = openGames({ profileId, scope ->
        start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
        scope.advanceTimeBy(2_000)
        scope.runCurrent()
        scope.launch { stop() }
        scope.runCurrent()
        check(state.value is RideSessionState.Finished)
    }) { assertEquals(1, opened) }
    @Test fun returningToCurrentClassKeepsOriginalSession() = exerciseConflict(false)
    @Test fun discardingEmptyClassStartsRequestedClass() = exerciseConflict(true)
    @Test fun savingRecordedClassStartsRequestedClass() = exerciseConflict(true, recorded = true)
}
