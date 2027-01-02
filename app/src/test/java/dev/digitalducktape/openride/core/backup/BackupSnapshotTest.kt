package dev.digitalducktape.openride.core.backup

import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideSample
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupSnapshotTest {

    // encodeDefaults = true, matching BackupRepository's own Json config — the plain default
    // Json instance omits properties that equal their declared default (version here), which
    // would make version-field assertions pass or fail based on serializer config rather than
    // on what BackupRepository.exportJson() actually produces.
    private val json = Json { encodeDefaults = true }

    @Test
    fun `Profile toBackup and back to entity is lossless`() {
        val profile = Profile(id = 7L, name = "Ed", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 80.5, ftp = 220)

        assertEquals(profile, profile.toBackup().toEntity())
    }

    @Test
    fun `Profile with a paired HR device address round-trips`() {
        val profile = Profile(
            id = 2L,
            name = "Ed",
            avatarEmoji = "🚴",
            avatarColor = 0xFF00AAFF.toInt(),
            weightKg = null,
            ftp = null,
            pairedHrDeviceAddress = "AA:BB:CC:DD:EE:FF",
        )

        assertEquals(profile, profile.toBackup().toEntity())
    }

    @Test
    fun `RideSample with a heart rate reading round-trips`() {
        val sample = RideSample(rideId = 1L, tSec = 5, cadence = 90, resistance = 50, power = 180, heartRateBpm = 142)

        assertEquals(sample, sample.toBackup().toEntity())
    }

    @Test
    fun `Profile with null optional fields round-trips`() {
        val profile = Profile(id = 1L, name = "Kid", avatarEmoji = "🤖", avatarColor = 0xFFAA0000.toInt(), weightKg = null, ftp = null)

        assertEquals(profile, profile.toBackup().toEntity())
    }

    @Test
    fun `Ride toBackup and back to entity is lossless`() {
        val ride = Ride(
            id = 3L,
            profileId = 7L,
            startEpochMs = 1_700_000_000_000L,
            durationSec = 1800,
            avgCadence = 85,
            maxCadence = 100,
            avgPower = 150,
            maxPower = 300,
            avgResistance = 45,
            outputKj = 270.0,
            calories = 260,
        )

        assertEquals(ride, ride.toBackup().toEntity())
        listOf(ride.copy(goalSec = 1800), ride.copy(goalKj = 250.0), ride.copy(distanceMiles = 12.34)).forEach {
            assertEquals(it, it.toBackup().toEntity())
        }
    }

    @Test
    fun `RideSample toBackup and back to entity is lossless`() {
        val sample = RideSample(rideId = 3L, tSec = 42, cadence = 90, resistance = 50, power = 180)

        assertEquals(sample, sample.toBackup().toEntity())
    }

    @Test
    fun `BackupSnapshot serializes with an explicit version field`() {
        val encoded = json.encodeToString(
            BackupSnapshot.serializer(),
            BackupSnapshot(exportedAtEpochMs = 123L, profiles = emptyList(), rides = emptyList(), samples = emptyList()),
        )

        assertEquals(true, encoded.contains("\"version\":${BackupSnapshot.CURRENT_VERSION}"))
    }

    @Test
    fun `Profile and Ride HR zone fields round-trip and older JSON without them still parses`() {
        val profile = Profile(
            id = 9L,
            name = "Sam",
            avatarEmoji = "🚴",
            avatarColor = 0xFF00AAFF.toInt(),
            weightKg = 75.0,
            ftp = 210,
            birthYear = 1986,
            maxHeartRateBpm = 192,
        )
        assertEquals(profile, profile.toBackup().toEntity())

        val ride = Ride(
            id = 4L,
            profileId = 9L,
            startEpochMs = 1_700_000_000_000L,
            durationSec = 1800,
            avgCadence = 85,
            maxCadence = 100,
            avgPower = 150,
            maxPower = 300,
            avgResistance = 45,
            outputKj = 270.0,
            calories = 260,
            maxHeartRateBpm = 192,
        )
        assertEquals(ride, ride.toBackup().toEntity())

        // Older backup JSON written before v10 has neither birthYear nor maxHeartRateBpm.
        val legacyJson = """
            {
              "version": 1,
              "exportedAtEpochMs": 123,
              "profiles": [{"id":1,"name":"Ed","avatarEmoji":"🚴","avatarColor":0,"weightKg":null,"ftp":200}],
              "rides": [{"id":1,"profileId":1,"startEpochMs":0,"durationSec":60,"avgCadence":80,"maxCadence":90,"avgPower":150,"maxPower":200,"avgResistance":40,"outputKj":9.0,"calories":9}],
              "samples": []
            }
        """.trimIndent()
        val parsed = json.decodeFromString(BackupSnapshot.serializer(), legacyJson)
        assertEquals(null, parsed.profiles.single().toEntity().birthYear)
        assertEquals(null, parsed.profiles.single().toEntity().maxHeartRateBpm)
        assertEquals(null, parsed.rides.single().toEntity().maxHeartRateBpm)
    }

    @Test
    fun `a ride's class details round-trip`() {
        val ride = Ride(
            id = 4, profileId = 9, startEpochMs = 0, durationSec = 1800, avgCadence = 85, maxCadence = 100, avgPower = 150,
            maxPower = 300, avgResistance = 45, outputKj = 270.0, calories = 260, videoId = "classA",
            classTitle = "30 min Climb", classCreator = "Sam Rider", classLengthSec = 1812, classFinished = false,
            classOutputKj = 268.5,
        )
        assertEquals(ride, ride.toBackup().toEntity())
        val sample = RideSample(rideId = 4, tSec = 60, cadence = 85, resistance = 45, power = 150, classSec = 52)
        assertEquals(sample, sample.toBackup().toEntity())
    }

    @Test
    fun `ride ftpWatts round-trips and legacy v16 backup JSON decodes ftpWatts as null`() {
        val ride = Ride(
            id = 7, profileId = 1, startEpochMs = 1_700_000_000_000L, durationSec = 1800,
            avgCadence = 88, maxCadence = 104, avgPower = 185, maxPower = 310, avgResistance = 45,
            outputKj = 333.0, calories = 320, ftpWatts = 215,
        )
        assertEquals(ride, ride.toBackup().toEntity())
        assertEquals(215, ride.toBackup().toEntity().ftpWatts)

        val legacyV16Json = """
            {
              "version": 1,
              "exportedAtEpochMs": 456,
              "profiles": [{"id":1,"name":"Rider","avatarEmoji":"🚴","avatarColor":0,"weightKg":null,"ftp":200}],
              "rides": [{"id":1,"profileId":1,"startEpochMs":0,"durationSec":60,"avgCadence":80,"maxCadence":90,"avgPower":150,"maxPower":200,"avgResistance":40,"outputKj":9.0,"calories":9}],
              "samples": []
            }
        """.trimIndent()
        val parsed = json.decodeFromString(BackupSnapshot.serializer(), legacyV16Json)
        assertEquals(null, parsed.rides.single().toEntity().ftpWatts)
    }
}
