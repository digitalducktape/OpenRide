package dev.digitalducktape.openride.ui.ride

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.ride.LiveAggregates
import dev.digitalducktape.openride.core.ride.RideSessionState
import dev.digitalducktape.openride.core.route.RoutePosition
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.core.units.UnitSystem
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h672dp-land-hdpi")
class InRideScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun `Just Ride renders OutputHero, PowerZoneGauge, and unified RideMetricsDock with effort graph`() {
        var pauses = 0
        var ends = 0
        val samples = List(20) { i ->
            RideSample(rideId = 0L, tSec = i, cadence = 82, resistance = 45, power = 160 + i, heartRateBpm = 144)
        }
        val state = InRideUiState(
            elapsedSec = 615,
            sessionState = RideSessionState.Active,
            metrics = BikeMetrics(cadenceRpm = 84, resistancePercent = 47, powerWatts = 179, speedMph = 19.2),
            aggregates = LiveAggregates(avgCadence = 81, maxCadence = 90, avgPower = 168, maxPower = 195, avgResistance = 44, outputKj = 103.32),
            distanceMiles = 3.25,
            ftp = 200,
            heartRateBpm = 144,
            heartRateConnectionState = ConnectionState.Connected,
            recentSamples = samples,
            units = UnitSystem.Imperial,
        )

        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    uiState = state,
                    onPauseResume = { pauses++ },
                    onEndRide = { ends++ },
                )
            }
        }

        compose.onNodeWithText("10:15").assertIsDisplayed()
        compose.onNodeWithText("Zone 3 · Tempo").assertIsDisplayed()
        compose.onNodeWithText("OUTPUT · Z3").assertIsDisplayed()
        compose.onNodeWithText("CADENCE · RPM").assertIsDisplayed()
        compose.onNodeWithText("84").assertIsDisplayed()
        compose.onNodeWithText("47").assertIsDisplayed()
        compose.onNodeWithText("144").assertIsDisplayed()

        // Tapping CADENCE switches the unified dock's effort graph metric cleanly.
        compose.onNodeWithText("CADENCE · RPM").performClick()
        compose.onNodeWithText("CADENCE").assertIsDisplayed()

        compose.onNodeWithText("Pause").performClick()
        compose.onNodeWithText("End").performClick()
        assertEquals(1, pauses)
        assertEquals(1, ends)
    }

    @Test
    fun `Just Ride displays single inline auto-pause notice in dock without duplicate top banner`() {
        val state = InRideUiState(
            elapsedSec = 120,
            sessionState = RideSessionState.Paused,
            autoPaused = true,
            metrics = BikeMetrics(cadenceRpm = 0, resistancePercent = 35, powerWatts = 0, speedMph = 0.0),
            aggregates = LiveAggregates(avgCadence = 75, maxCadence = 88, avgPower = 140, maxPower = 180, avgResistance = 38, outputKj = 16.8),
        )

        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    uiState = state,
                    onPauseResume = {},
                    onEndRide = {},
                )
            }
        }

        compose.onNodeWithText("Resume").assertIsDisplayed()
        compose.onNodeWithText("End").assertIsDisplayed()
        compose.onNodeWithText("AUTO-PAUSED").assertIsDisplayed()
        compose.onNodeWithText("Pedal to resume").assertIsDisplayed()
        compose.onAllNodesWithText("Auto-paused. Pedal to resume").assertCountEquals(0)
    }

    @Test
    fun `Just Ride displays sensors-offline notice in dock and route progress above dock`() {
        val state = InRideUiState(
            elapsedSec = 300,
            sessionState = RideSessionState.Active,
            sensorsOffline = true,
            routePosition = RoutePosition(
                distanceAlongMeters = 1_609.34,
                totalDistanceMeters = 4_828.02,
                elevationMeters = 120.0,
                gradePercent = 3.5,
            ),
            units = UnitSystem.Imperial,
        )

        compose.setContent {
            OpenRideTheme {
                InRideContent(
                    uiState = state,
                    onPauseResume = {},
                    onEndRide = {},
                )
            }
        }

        compose.onNodeWithText("BIKE SENSORS OFFLINE").assertIsDisplayed()
        compose.onNodeWithText("Check bike connection").assertIsDisplayed()
        compose.onNodeWithText("+3.5% grade  •  2.00 mi to go").assertIsDisplayed()
    }
}
