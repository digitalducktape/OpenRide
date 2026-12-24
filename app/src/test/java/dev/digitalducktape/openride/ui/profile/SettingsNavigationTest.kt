package dev.digitalducktape.openride.ui.profile

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
import dev.digitalducktape.openride.core.ride.InMemoryJouleSettings
import dev.digitalducktape.openride.core.route.RouteHolder
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.telemetry.Consent
import dev.digitalducktape.openride.core.telemetry.InMemoryTelemetryConsentStore
import dev.digitalducktape.openride.core.telemetry.NoOpTelemetry
import dev.digitalducktape.openride.core.units.InMemoryUnitsSettings
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.core.webhook.WebhookState
import dev.digitalducktape.openride.overlay.InMemoryRideOverlaySettings
import dev.digitalducktape.openride.ui.designsystem.BikeWindow
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.component.OrNavBar
import dev.digitalducktape.openride.ui.designsystem.component.OrNavBarItem
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrTopBar
import dev.digitalducktape.openride.ui.main.HeartRateStatus
import dev.digitalducktape.openride.ui.main.RiderChip
import dev.digitalducktape.openride.ui.main.SensorStatus
import dev.digitalducktape.openride.ui.main.TopLevelDestination
import dev.digitalducktape.openride.ui.music.MusicSetupLabels
import dev.digitalducktape.openride.ui.telemetry.TelemetryLabels
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class SettingsNavigationTest {
    @get:Rule val database = InMemoryDatabaseRule()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val callbacks = mutableListOf<String>()
    private val units = InMemoryUnitsSettings()
    private val pause = InMemoryAutoPauseSettings()
    private val captions = InMemoryClassCaptionsSettings()
    private val consent = InMemoryTelemetryConsentStore(Consent.Declined)
    private val overlay = InMemoryRideOverlaySettings()
    private val route = RouteHolder()
    private var musicControlsOn by mutableStateOf(true)
    private val contentHeight = BikeWindow.Height - OrSize.TopBar - OrSize.BottomBar

    private var profile by mutableStateOf(
        Profile(
            name = "Ed",
            avatarEmoji = "🚴",
            avatarColor = 0xFF00AAFF.toInt(),
            weightKg = 79.4,
            ftp = 210,
            pairedHrDeviceAddress = "AA:BB:CC:DD:EE:FF",
            maxHeartRateBpm = 184,
        ),
    )

    private fun show(withShell: Boolean = false, height: Dp = contentHeight) {
        val db = database.db
        val vm = ProfileTabViewModel(
            ActiveProfileHolder(compose.activity.applicationContext),
            ProfileRepository(db.profileDao()),
            BackupRepository(db, db.profileDao(), db.rideDao()),
            RideRepository(db, db.rideDao()),
            NoOpTelemetry,
            consent,
        )
        val settings: @Composable () -> Unit = {
            ProfileTabScreen(
                viewModel = vm,
                activeProfile = profile,
                rideOverlaySettings = overlay,
                unitsSettings = units,
                autoPauseSettings = pause,
                jouleSettings = InMemoryJouleSettings(),
                classCaptionsSettings = captions,
                onEditProfile = { callbacks += "profile" },
                onRestoreComplete = {},
                onManageHeartRateStrap = { callbacks += "heart" },
                onResetPrs = { callbacks += "reset" },
                onShowAbout = { callbacks += "about" },
                onShowTelemetryInfo = { callbacks += "telemetry" },
                onManageContentSources = { callbacks += "sources" },
                webhookState = WebhookState(null, null),
                onManageWebhook = { callbacks += "webhook" },
                routeHolder = route,
                musicApp = MusicApp("com.apple.android.music", "Apple Music"),
                onMusicAppChosen = {},
                musicControlsOn = musicControlsOn,
                onManageMusicControls = { callbacks += "music" },
                modifier = Modifier.size(BikeWindow.Width, height).background(OrColors.Background),
            )
        }
        compose.setContent {
            OpenRideTheme {
                if (withShell) {
                    Column(Modifier.size(BikeWindow.Width, BikeWindow.Height).background(OrColors.Background)) {
                        OrTopBar(
                            title = "Settings",
                            trailing = {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OrSecondaryButton("Open music", onClick = {})
                                    SensorStatus(offline = false)
                                    HeartRateStatus(paired = true, state = ConnectionState.Disconnected, bpm = null)
                                    RiderChip(profile, onClick = {})
                                }
                            },
                        )
                        settings()
                        OrNavBar {
                            TopLevelDestination.entries.forEach { destination ->
                                OrNavBarItem(
                                    label = destination.label,
                                    icon = destination.icon,
                                    selected = destination == TopLevelDestination.Profile,
                                    onClick = {},
                                    emoji = destination.emoji,
                                )
                            }
                        }
                    }
                } else {
                    settings()
                }
            }
        }
    }

    private fun scrollNode() =
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))

    private fun assertNoScrollOverflow() {
        scrollNode()
            .assertWidthIsEqualTo(BikeWindow.Width)
            .assertHeightIsEqualTo(contentHeight)
        val range = scrollNode().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertEquals(0f, range.maxValue(), 0f)
    }

    @Test
    fun `restoring on a tablet with no file browser says so instead of closing the app`() {
        shadowOf(compose.activity.application).checkActivities(true)
        show()
        compose.onNodeWithText("Advanced").performClick()
        compose.onNodeWithText("Restore from file").performClick()
        compose.onNodeWithText(ProfileTabLabels.NO_FILE_BROWSER).assertIsDisplayed()
    }

    @Test
    fun pagesFitAndBackReturns() {
        show()
        listOf(
            "Edit profile", "Heart-rate strap", "Units", "Auto-pause", "Content sources",
            "Hide captions at start", "Music app", "Show music controls", "Android settings", "About & support", "Advanced",
        ).forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        listOf(
            "Edit profile", "Heart-rate strap", "Content sources", "Music app",
            "Android settings", "About & support", "Advanced", "Imperial", "Metric",
        ).forEach { compose.onNodeWithText(it).assertHasClickAction() }
        compose.onNodeWithContentDescription("Show music controls").assertHasClickAction()
        assertNoScrollOverflow()

        compose.onNodeWithText("Advanced").performClick()
        listOf(
            "Route (GPX)", "Display OpenRide in other apps", "Import Peloton history", "Ride webhook",
            "Back up", "Restore from file", "Use OpenRide as home", "Share app usage metrics",
        ).forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        listOf("Load", "Import Peloton history", "Ride webhook", "Back up", "Restore from file", "‹ Settings")
            .forEach { compose.onNodeWithText(it).assertHasClickAction() }
        listOf("Display OpenRide in other apps", "Use OpenRide as home", TelemetryLabels.SETTINGS_TITLE)
            .forEach { compose.onNodeWithContentDescription(it).assertHasClickAction() }
        assertNoScrollOverflow()

        compose.onNodeWithText("‹ Settings").performClick()
        compose.onNodeWithText("Edit profile").assertIsDisplayed()
        compose.onNodeWithText("Advanced").performClick()
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Edit profile").assertIsDisplayed()
    }

    @Test
    fun loadedRouteAndRiderDetailsFitInBothUnitSystems() {
        val loaded = checkNotNull(route.load(
            """<gpx><trk><name>Sample route</name><trkseg><trkpt lat="40.0" lon="-73.0"/><trkpt lat="40.01" lon="-73.0"/></trkseg></trk></gpx>"""
                .byteInputStream(),
        ))
        show()
        val riders = listOf(
            profile.copy(weightKg = null, ftp = null, maxHeartRateBpm = null),
            profile,
            profile.copy(weightKg = 136.0, ftp = 400, birthYear = 2006, maxHeartRateBpm = null),
        )
        for (system in UnitSystem.entries) {
            compose.onNodeWithText(system.name).performClick()
            for (rider in riders) {
                compose.runOnIdle { profile = rider }
                assertNoScrollOverflow()
                compose.onNodeWithText(
                    ProfileTabLabels.advancedSummary(loaded.totalDistanceMeters, system),
                ).assertIsDisplayed()
                compose.onNodeWithText("Advanced").performClick()
                compose.onNodeWithText("Clear").assertIsDisplayed()
                compose.onNodeWithText("Change").assertIsDisplayed()
                assertNoScrollOverflow()
                compose.onNodeWithText("‹ Settings").performClick()
            }
        }
        compose.onNodeWithText("Advanced").performClick()
        compose.onNodeWithText("Clear").performClick()
        compose.onNodeWithText("No route loaded").assertIsDisplayed()
        assertNull(route.activeRoute.value)
        compose.onNodeWithText("‹ Settings").performClick()
        compose.onNodeWithText("Routes, backup, privacy").assertIsDisplayed()
    }

    @Test
    fun callbacksAndStateSurviveNavigation() {
        show()
        listOf("Edit profile", "Heart-rate strap", "Reset PRs", "Content sources")
            .forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithContentDescription("Show music controls").performClick()
        compose.onNodeWithText("About & support").performClick()
        compose.onNodeWithText("Metric").performClick()
        compose.onNodeWithContentDescription("Start classes with captions hidden").performClick()
        compose.onNodeWithContentDescription("Auto-pause when you stop pedaling").performClick()
        compose.onNodeWithText("Music app").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Advanced").performClick()
        compose.onNodeWithText("Ride webhook").performClick()
        compose.onNodeWithContentDescription(TelemetryLabels.WHATS_COLLECTED).performClick()
        compose.onNodeWithContentDescription(TelemetryLabels.SETTINGS_TITLE).performClick()
        compose.onNodeWithContentDescription(OverlayInfoLabels.TITLE).performClick()
        compose.onNodeWithText("Got it").performClick()

        compose.onNodeWithText("‹ Settings").performClick()
        compose.onNodeWithContentDescription("Start classes with captions hidden").assertIsOff()
        compose.onNodeWithContentDescription("Auto-pause when you stop pedaling").assertIsOff()
        assertEquals(UnitSystem.Metric, units.system.value)
        compose.onNodeWithText("Advanced").performClick()
        compose.onNodeWithContentDescription(TelemetryLabels.SETTINGS_TITLE).assertIsOn()
        assertEquals(
            listOf("profile", "heart", "reset", "sources", "music", "about", "webhook", "telemetry"),
            callbacks,
        )
    }

    @Test
    fun turningMusicControlsOnExplainsBeforeOpeningAndroid() {
        musicControlsOn = false
        show()
        compose.onNodeWithContentDescription("Show music controls").assertIsOff().performClick()
        compose.onNodeWithText(MusicSetupLabels.ACCESS_TITLE).assertIsDisplayed()
        assertEquals(emptyList<String>(), callbacks)
        compose.onNodeWithText(MusicSetupLabels.CONTINUE).performClick()
        assertEquals(listOf("music"), callbacks)
    }

    @Test
    fun bothPagesScrollWhenNoticesReduceAvailableHeight() {
        show(height = 300.dp)
        assertTrue(scrollNode().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0)
        compose.onNodeWithText("Advanced").performScrollTo().performClick()
        assertTrue(scrollNode().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0)
        compose.onNodeWithContentDescription(TelemetryLabels.SETTINGS_TITLE).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("‹ Settings").performScrollTo().performClick()
        compose.onNodeWithText("Advanced").assertIsDisplayed()
    }

    /** Writes both design-review images only when -Popenride.snapshots=<dir> is passed. */
    @Test
    fun snapshots() {
        val dir = System.getProperty("openride.snapshots")
        assumeTrue(dir != null)
        show(withShell = true)

        fun capture(name: String) {
            compose.waitForIdle()
            val root = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(dir!!, name).apply { parentFile?.mkdirs() }.outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }

        capture("settings-main.png")
        compose.onNodeWithText("Advanced").performClick()
        capture("settings-advanced.png")
    }
}
