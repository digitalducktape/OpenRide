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
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.ui.classes.ClassChoice
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.cancel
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
            compose.setContent {
                OpenRideTheme {
                    val nav = rememberNavController()
                    val request = rememberRideEntryHandler(manager, nav)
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
            } else {
                compose.onNodeWithText("Resume current ride").performClick()
                compose.onNodeWithText("Viewing classA").assertIsDisplayed()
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

    @Test fun returningToCurrentClassKeepsOriginalSession() = exerciseConflict(false)
    @Test fun discardingEmptyClassStartsRequestedClass() = exerciseConflict(true)
    @Test fun savingRecordedClassStartsRequestedClass() = exerciseConflict(true, recorded = true)
}
