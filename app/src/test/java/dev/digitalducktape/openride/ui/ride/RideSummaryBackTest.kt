package dev.digitalducktape.openride.ui.ride

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.ride.FakeBikeDataSource
import dev.digitalducktape.openride.core.ride.RideSessionManager
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RideSummaryBackTest {
    @get:Rule val database = InMemoryDatabaseRule {
        setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .allowMainThreadQueries()
    }
    @get:Rule val compose = createComposeRule()

    @Test
    fun backDismissesSummaryAndResetsSession() {
        // Not Main: this test blocks it while the session saves.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val db = database.db
            val rides = RideRepository(db, db.rideDao())
            val profiles = ProfileRepository(db.profileDao())
            val profileId = runBlocking {
                profiles.createProfile(Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null))
            }
            val manager = RideSessionManager(FakeBikeDataSource(), rides, scope) { 0L }
            manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false)
            val ride = requireNotNull(runBlocking { manager.stop() })
            val viewModel = RideSummaryViewModel(rides, profiles, manager, ride.id)
            val owner = object : OnBackPressedDispatcherOwner {
                override val onBackPressedDispatcher = OnBackPressedDispatcher()
                private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
                override val lifecycle: Lifecycle get() = registry
            }
            var dismissed = 0
            val visible = mutableStateOf(true)
            compose.setContent {
                CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
                    OpenRideTheme {
                        if (visible.value) {
                            RideSummaryRoute(viewModel, onDismiss = {
                                dismissed++
                                visible.value = false
                            })
                        }
                    }
                }
            }
            compose.waitUntil(timeoutMillis = 5_000) { viewModel.ride.value != null }
            compose.runOnIdle { owner.onBackPressedDispatcher.onBackPressed() }
            compose.runOnIdle {
                assertEquals(1, dismissed)
                assertEquals(RideSessionState.Idle, manager.state.value)
            }
        } finally {
            scope.cancel()
        }
    }
}
