package dev.digitalducktape.openride.ui.profile

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One rider on the bike isn't asked who's riding when the app opens. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class ProfileSelectSkipTest {
    @get:Rule val database = InMemoryDatabaseRule {
        setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.allowMainThreadQueries()
    }
    @get:Rule val compose = createComposeRule()

    private val riders = ActiveProfileHolder(ApplicationProvider.getApplicationContext()).apply { clear() }
    private var moved = 0

    private fun open(names: List<String>, launching: Boolean, consent: Consent = Consent.Declined): ProfileSelectViewModel {
        val profiles = ProfileRepository(database.db.profileDao())
        runBlocking {
            names.forEach { profiles.createProfile(Profile(name = it, avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = null)) }
        }
        val viewModel = ProfileSelectViewModel(profiles, riders, NoOpTelemetry, InMemoryTelemetryConsentStore(consent))
        compose.setContent {
            OpenRideTheme {
                ProfileSelectRoute(viewModel, { moved++ }, onAddRider = {}, onShowTelemetryInfo = {}, skipOnlyRider = launching)
            }
        }
        compose.waitForIdle()
        return viewModel
    }

    @Test
    fun theOnlyRiderGoesStraightOnWhenTheAppOpens() {
        open(listOf("Sam"), launching = true)
        assertEquals(1, moved)
        assertEquals(1L, riders.activeProfileId.value)
        compose.onNodeWithText("Who's riding?").assertDoesNotExist()
    }

    @Test
    fun switchRiderStillAsks() {
        open(listOf("Sam"), launching = false)
        assertEquals(0, moved)
        compose.onNodeWithText("Who's riding?").assertExists()
    }

    @Test
    fun twoRidersAreAsked() {
        open(listOf("Sam", "Alex"), launching = true)
        assertEquals(0, moved)
        compose.onNodeWithText("Who's riding?").assertExists()
    }

    @Test
    fun theUsageDataQuestionIsAnsweredFirst() {
        val viewModel = open(listOf("Sam"), launching = true, consent = Consent.Unasked)
        assertEquals(0, moved)
        viewModel.onConsentDecline()
        compose.waitForIdle()
        assertEquals(1, moved)
    }
}
