@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.ride

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.data.RideSample
import dev.digitalducktape.openride.core.export.TcxExporter
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import dev.digitalducktape.openride.core.sensor.pelotonSpeedMphFromPower
import dev.digitalducktape.openride.core.telemetry.RideEntry
import dev.digitalducktape.openride.core.units.UnitSystem
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RideDistanceTest {

    @get:Rule val database = InMemoryDatabaseRule()

    @Test
    fun `distanceMilesFromSamples sums peloton speed one second at a time`() {
        assertEquals(0.0, distanceMilesFromSamples(emptyList()), 0.0)
        val samples = listOf(
            RideSample(1, 0, 0, 0, 0),
            RideSample(1, 1, 80, 40, 150),
            RideSample(1, 2, 90, 45, 220),
        )
        val expected = (pelotonSpeedMphFromPower(150.0) + pelotonSpeedMphFromPower(220.0)) / 3600.0
        assertEquals(expected, distanceMilesFromSamples(samples), 1e-12)
    }

    @Test
    fun `live saved distance matches sample reconstruction and TCX lap distance`() = runTest {
        val rideRepository = RideRepository(database.db, database.db.rideDao())
        val profileId = ProfileRepository(database.db.profileDao()).createProfile(
            Profile(name = "Sam", avatarEmoji = "🚴", avatarColor = 0, weightKg = null, ftp = 200),
        )
        val source = FakeBikeDataSource()
        val manager = RideSessionManager(source, rideRepository, backgroundScope)
        manager.start(profileId = profileId, entry = RideEntry.HOME_QUICK_START, route = false)

        for (watts in listOf(120, 160, 210, 0, 180, 250)) {
            source.setMetrics(
                cadenceRpm = if (watts == 0) 0 else 85,
                resistancePercent = 45,
                powerWatts = watts,
                speedMph = pelotonSpeedMphFromPower(watts.toDouble()),
            )
            advanceTimeBy(1_000)
            runCurrent()
        }

        val finished = manager.stop()
        assertNotNull(finished)
        val persistedMiles = finished!!.distanceMiles
        assertNotNull(persistedMiles)
        val savedSamples = rideRepository.getSamples(finished.id)
        val fromSamples = distanceMilesFromSamples(savedSamples)
        assertEquals(fromSamples, persistedMiles!!, 1e-9)

        val tcx = TcxExporter.export(finished, savedSamples)
        val lapMeters = Regex("""<Lap[^>]*>.*?<DistanceMeters>([0-9.]+)</DistanceMeters>""", RegexOption.DOT_MATCHES_ALL)
            .find(tcx)!!.groupValues[1].toDouble()
        assertEquals(UnitSystem.milesToMeters(persistedMiles), lapMeters, 0.02)
    }
}
