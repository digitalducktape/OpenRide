package dev.digitalducktape.openride.ui.profile

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.units.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileTabLabelsTest {

    private fun rider(weightKg: Double? = null, ftp: Int? = null) =
        Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0, weightKg = weightKg, ftp = ftp)

    @Test
    fun `rider details show weight in pounds and FTP, as before the refresh`() {
        assertEquals("185 lb  •  FTP 210W", ProfileTabLabels.riderDetails(rider(weightKg = 83.91452, ftp = 210)))
    }

    @Test
    fun `rider details show whichever part is set, or nothing`() {
        assertEquals("FTP 180W", ProfileTabLabels.riderDetails(rider(ftp = 180)))
        assertEquals("185 lb", ProfileTabLabels.riderDetails(rider(weightKg = 83.91452)))
        assertNull(ProfileTabLabels.riderDetails(rider()))
    }

    @Test
    fun `a route reads its name and distance in miles`() {
        assertEquals("Hill loop  •  1.00 mi", ProfileTabLabels.routeSummary("Hill loop", 1609.344))
        assertEquals("Loaded route  •  12.40 mi", ProfileTabLabels.routeSummary(null, 12.4 * 1609.344))
    }

    @Test
    fun `in metric, weight reads in kilograms and routes in kilometres`() {
        assertEquals("83.9 kg  •  FTP 210W", ProfileTabLabels.riderDetails(rider(weightKg = 83.91452, ftp = 210), UnitSystem.Metric))
        assertEquals("Hill loop  •  12.40 km", ProfileTabLabels.routeSummary("Hill loop", 12_400.0, UnitSystem.Metric))
    }

    @Test
    fun `the units row names what the rider reads in`() {
        assertEquals("mi  •  mph  •  lb", ProfileTabLabels.units(UnitSystem.Imperial))
        assertEquals("km  •  km/h  •  kg", ProfileTabLabels.units(UnitSystem.Metric))
    }

    @Test
    fun `the strap row says whether one is paired`() {
        assertEquals("Live HR · 142 bpm  •  Managed in Grupetto", ProfileTabLabels.sensorsAndHeartRate(142, grupettoInstalled = true))
        assertEquals("Managed in Grupetto", ProfileTabLabels.sensorsAndHeartRate(null, grupettoInstalled = true))
        assertEquals("Install Grupetto for bike & HR data", ProfileTabLabels.sensorsAndHeartRate(null, grupettoInstalled = false))
    }

    @Test
    fun `the music app row names the app, or says none is chosen`() {
        assertEquals("Spotify", ProfileTabLabels.musicApp("Spotify"))
        assertEquals("Not chosen yet", ProfileTabLabels.musicApp(null))
    }

    @Test
    fun `the auto-pause row says what stopping does`() {
        assertEquals("On. Stop pedaling and the ride pauses", ProfileTabLabels.autoPause(true))
        assertEquals("Off. The ride and class keep going", ProfileTabLabels.autoPause(false))
    }

    @Test
    fun `the advanced row names what's inside, or the loaded route`() {
        assertEquals("Routes, backup, privacy", ProfileTabLabels.advancedSummary(null))
        assertEquals("Route loaded · 1.0 mi", ProfileTabLabels.advancedSummary(1609.344))
        assertEquals("Route loaded · 1.0 km", ProfileTabLabels.advancedSummary(1000.0, UnitSystem.Metric))
    }

    @Test
    fun `the import summary names only what happened`() {
        assertEquals("Imported 336 rides", ProfileTabLabels.importSummary(WorkoutImportSummary(336, 0, 0, 0)))
        assertEquals(
            "Imported 1 ride  •  2 other workouts skipped",
            ProfileTabLabels.importSummary(WorkoutImportSummary(1, 0, 2, 0)),
        )
        assertEquals(
            "No new rides  •  336 already here  •  1 other workout skipped  •  3 unreadable",
            ProfileTabLabels.importSummary(WorkoutImportSummary(0, 336, 1, 3)),
        )
        assertEquals("No new rides", ProfileTabLabels.importSummary(WorkoutImportSummary(0, 0, 0, 0)))
    }

    @Test
    fun `rider details append estimated or custom max HR when configured`() {
        val est = rider(weightKg = 83.91452, ftp = 210).copy(birthYear = 1986)
        assertEquals("185 lb  •  FTP 210W  •  Max HR 180 (est.)", ProfileTabLabels.riderDetails(est, currentYear = 2026))

        val custom = est.copy(maxHeartRateBpm = 192)
        assertEquals("185 lb  •  FTP 210W  •  Max HR 192", ProfileTabLabels.riderDetails(custom, currentYear = 2026))

        val hrOnly = rider().copy(birthYear = 1978)
        assertEquals("Max HR 174 (est.)", ProfileTabLabels.riderDetails(hrOnly, currentYear = 2026))
    }
}
