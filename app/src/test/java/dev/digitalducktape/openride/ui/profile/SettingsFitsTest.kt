package dev.digitalducktape.openride.ui.profile

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.backup.BackupRepository
import dev.digitalducktape.openride.core.content.InMemoryClassCaptionsSettings
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.music.MusicApp
import dev.digitalducktape.openride.core.profile.ActiveProfileHolder
import dev.digitalducktape.openride.core.ride.InMemoryAutoPauseSettings
import dev.digitalducktape.openride.core.route.RouteHolder
import dev.digitalducktape.openride.core.telemetry.Consent
import dev.digitalducktape.openride.core.telemetry.InMemoryTelemetryConsentStore
import dev.digitalducktape.openride.core.telemetry.RecordingTelemetry
import dev.digitalducktape.openride.core.units.InMemoryUnitsSettings
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.core.webhook.WebhookState
import dev.digitalducktape.openride.overlay.InMemoryRideOverlaySettings
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings is one page on the bike: whatever the rider has filled in, nothing scrolls or is cut off. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class SettingsFitsTest {
    @get:Rule val database = InMemoryDatabaseRule()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun rider(weightKg: Double? = null, ftp: Int? = null, birthYear: Int? = null, maxHr: Int? = null) = Profile(
        name = "Ed", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = weightKg, ftp = ftp,
        birthYear = birthYear, maxHeartRateBpm = maxHr, pairedHrDeviceAddress = "00:00:00:00:00:00",
    )

    @Test
    fun `everything fits between the top bar and the tabs`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = database.db
        val autoPause = InMemoryAutoPauseSettings()
        val captions = InMemoryClassCaptionsSettings()
        val units = InMemoryUnitsSettings()
        val viewModel = ProfileTabViewModel(
            ActiveProfileHolder(context), ProfileRepository(db.profileDao()),
            BackupRepository(db, db.profileDao(), db.rideDao()), RideRepository(db, db.rideDao()),
            RecordingTelemetry(), InMemoryTelemetryConsentStore(Consent.Declined),
        )
        val riders = mapOf(
            "nothing filled in" to rider(),
            "weight and FTP" to rider(79.4, 120),
            "estimated max HR" to rider(79.4, 120, birthYear = 1980),
            "own max HR" to rider(79.4, 120, maxHr = 185),
            "widest" to rider(136.0, 400, birthYear = 2006),
        )
        var profile by mutableStateOf(riders.values.first())
        compose.setContent {
            OpenRideTheme {
                ProfileTabScreen(
                    viewModel = viewModel,
                    activeProfile = profile,
                    rideOverlaySettings = InMemoryRideOverlaySettings(),
                    unitsSettings = units,
                    autoPauseSettings = autoPause,
                    classCaptionsSettings = captions,
                    onEditProfile = {}, onRestoreComplete = {}, onManageHeartRateStrap = {}, onShowAbout = {},
                    onShowTelemetryInfo = {}, onManageContentSources = {},
                    webhookState = WebhookState(null, null), onManageWebhook = {},
                    routeHolder = RouteHolder(),
                    musicApp = MusicApp("com.apple.android.music", "Apple Music"), onMusicAppChosen = {},
                    musicControlsOn = true, onManageMusicControls = {},
                    modifier = Modifier.size(BikeWindow.Width, BikeWindow.Height - OrSize.TopBar - OrSize.BottomBar),
                )
            }
        }
        val overflow = buildMap {
            for ((on, system) in listOf(true to UnitSystem.Imperial, false to UnitSystem.Metric)) {
                units.set(system)
                autoPause.set(on)
                captions.set(on)
                for ((name, rider) in riders) {
                    profile = rider
                    compose.waitForIdle()
                    val range = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                        .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
                    put("$name, $system", range.maxValue())
                }
            }
        }
        assertEquals("px too tall: $overflow", emptyMap<String, Float>(), overflow.filterValues { it > 0f })
    }
}
