package dev.digitalducktape.openride.ui.profile

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.telemetry.Consent
import dev.digitalducktape.openride.core.telemetry.InMemoryTelemetryConsentStore
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The app always asks who's riding, so a new rider can be added and nobody rides as someone else. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class ProfileSelectRouteTest {
    @get:Rule val database = InMemoryDatabaseRule {
        setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.allowMainThreadQueries()
    }
    @get:Rule val compose = createComposeRule()

    private val riders = ActiveProfileHolder(ApplicationProvider.getApplicationContext()).apply { clear() }
    private var moved = 0

    private fun open(vararg names: String) {
        val profiles = ProfileRepository(database.db.profileDao())
        runBlocking {
            names.forEach { profiles.createProfile(Profile(name = it, avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null)) }
        }
        val viewModel = ProfileSelectViewModel(profiles, riders, NoOpTelemetry, InMemoryTelemetryConsentStore(Consent.Declined))
        compose.setContent {
            OpenRideTheme { ProfileSelectRoute(viewModel, { moved++ }, onAddRider = {}, onShowTelemetryInfo = {}) }
        }
        compose.waitForIdle()
    }

    @Test
    fun theOnlyRiderIsStillAskedAndCanAddAnother() {
        open("Sam")
        compose.onNodeWithText("Who's riding?").assertExists()
        compose.onNodeWithText("Add rider").assertExists()
        assertEquals(0, moved)
        assertNull(riders.activeProfileId.value)
    }

    @Test
    fun pickingARiderMovesOn() {
        open("Sam", "Alex")
        compose.onNodeWithText("Alex").performClick()
        assertEquals(1, moved)
        assertEquals(2L, riders.activeProfileId.value)
    }
}
