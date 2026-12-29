package dev.digitalducktape.openride.ui.ride

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.content.ContentCategory
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.ride.FakeBikeDataSource
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.telemetry.ChannelName
import dev.digitalducktape.openride.core.telemetry.ChannelSource
import dev.digitalducktape.openride.core.telemetry.ClassEnd
import dev.digitalducktape.openride.core.telemetry.ClassRideTelemetry
import dev.digitalducktape.openride.core.telemetry.ClassSource
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.core.telemetry.Telemetry
import dev.digitalducktape.openride.core.telemetry.TelemetryEvent
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class RideScreenBackTest {
    @get:Rule val database = InMemoryDatabaseRule()
    @get:Rule val compose = createComposeRule()

    private val owner = object : OnBackPressedDispatcherOwner {
        override val onBackPressedDispatcher = OnBackPressedDispatcher()
        private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun justRideBackCanPauseAndMinimize() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val bike = FakeBikeDataSource()
            val profiles = ProfileRepository(database.db.profileDao())
            val manager = RideSessionManager(bike, RideRepository(database.db, database.db.rideDao()), scope)
            manager.start(1, entry = RideEntry.HOME_QUICK_START, route = false)
            val vm = InRideViewModel(manager, bike, profiles, ActiveProfileHolder(ApplicationProvider.getApplicationContext()))
            var minimized = 0
            compose.setContent {
                CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
                    OpenRideTheme { InRideScreen(vm, onRideEnded = {}, onMinimize = { minimized++ }) }
                }
            }
            compose.runOnIdle { owner.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Leave ride screen?").assertIsDisplayed()
            compose.onNodeWithText("Pause ride").performClick()
            compose.runOnIdle {
                assertEquals(1, minimized)
                assertEquals(RideSessionState.Paused, manager.state.value)
            }
        } finally { scope.cancel() }
    }

    @Test
    fun backCanEndAndSaveJustRide() = endFromBack(videoId = null) { vm, ended -> InRideScreen(vm, onRideEnded = ended) }

    @Test
    fun backCanEndAndSaveAClass() =
        endFromBack(videoId = "abcdefghijk") { vm, ended -> VideoRideScreen(vm, "abcdefghijk", onRideEnded = ended) }

    private fun endFromBack(videoId: String?, screen: @Composable (InRideViewModel, (Long) -> Unit) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val bike = FakeBikeDataSource()
            val profiles = ProfileRepository(database.db.profileDao())
            val rides = RideRepository(database.db, database.db.rideDao())
            val profileId = runBlocking {
                profiles.createProfile(Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null))
            }
            val manager = RideSessionManager(bike, rides, scope)
            manager.start(profileId, videoId = videoId, entry = RideEntry.CLASSES, route = false)
            val vm = InRideViewModel(manager, bike, profiles, ActiveProfileHolder(ApplicationProvider.getApplicationContext()))
            var summaryFor: Long? = null
            compose.setContent {
                CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
                    OpenRideTheme { screen(vm) { summaryFor = it } }
                }
            }
            compose.runOnIdle { owner.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("End ride").performClick()
            compose.onNodeWithText("This ride is under a minute. Save it or discard it?").assertIsDisplayed()
            assertEquals(RideSessionState.Active, manager.state.value) // a mis-tap ends nothing
            compose.onNodeWithText("Save ride").performClick()
            compose.waitUntil(5_000) { summaryFor != null }
            assertEquals(videoId, runBlocking { rides.getRide(summaryFor!!) }?.videoId)
        } finally { scope.cancel() }
    }

    @Test
    fun aShortJustRideCanBeDiscarded() =
        discardFromBack(videoId = null) { vm, leave -> InRideScreen(vm, onRideEnded = { error("saved") }, onMinimize = leave) }

    @Test
    fun aShortClassCanBeDiscarded() = discardFromBack(videoId = "abcdefghijk") { vm, leave ->
        VideoRideScreen(vm, "abcdefghijk", onRideEnded = { error("saved") }, onMinimize = leave)
    }

    private fun discardFromBack(videoId: String?, screen: @Composable (InRideViewModel, () -> Unit) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val bike = FakeBikeDataSource()
            val profiles = ProfileRepository(database.db.profileDao())
            val rides = RideRepository(database.db, database.db.rideDao())
            val manager = RideSessionManager(bike, rides, scope)
            manager.start(1, videoId = videoId, entry = RideEntry.CLASSES, route = false)
            val vm = InRideViewModel(manager, bike, profiles, ActiveProfileHolder(ApplicationProvider.getApplicationContext()))
            var left = 0
            compose.setContent {
                CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
                    OpenRideTheme { screen(vm) { left++ } }
                }
            }
            compose.runOnIdle { owner.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("End ride").performClick()
            compose.onNodeWithText("Discard ride").performClick()
            compose.runOnIdle {
                assertEquals(1, left)
                assertEquals(RideSessionState.Idle, manager.state.value)
            }
            assertEquals(0, runBlocking { rides.observeHistory(1).first() }.size)
        } finally { scope.cancel() }
    }

    @Test
    fun classBackPausesAndDoesNotEndTelemetry() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val bike = FakeBikeDataSource()
            val profiles = ProfileRepository(database.db.profileDao())
            val manager = RideSessionManager(bike, RideRepository(database.db, database.db.rideDao()), scope)
            manager.start(1, videoId = "abcdefghijk", entry = RideEntry.CLASSES, route = false)
            val vm = InRideViewModel(manager, bike, profiles, ActiveProfileHolder(ApplicationProvider.getApplicationContext()))
            val events = mutableListOf<TelemetryEvent>()
            val telemetry = ClassRideTelemetry(object : Telemetry { override fun track(event: TelemetryEvent) { events.add(event) } })
            telemetry.start(ChannelName.of("Coach"), ChannelSource.CUSTOM, ContentCategory.Workout, ClassSource.CLASSES)
            val visible = mutableStateOf(true)
            compose.setContent {
                CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
                    OpenRideTheme {
                        if (visible.value) VideoRideScreen(vm, "abcdefghijk", onRideEnded = {}, classTelemetry = telemetry, onMinimize = { visible.value = false })
                    }
                }
            }
            compose.onNodeWithContentDescription("Hide ride HUD").performClick()
            compose.onNodeWithContentDescription("Show ride HUD").assertIsDisplayed()
            compose.runOnIdle { owner.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithContentDescription("Hide ride HUD").assertIsDisplayed()
            compose.runOnIdle { owner.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Pause ride").performClick()
            compose.runOnIdle {
                assertEquals(RideSessionState.Paused, manager.state.value)
                assertFalse(events.any { it is ClassEnd })
            }
        } finally { scope.cancel() }
    }
}
