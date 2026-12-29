package dev.digitalducktape.openride.core.backup

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.webhook.WebhookSettingsStore
import dev.digitalducktape.openride.core.data.GameResult
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.Ride
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.data.RideSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {

    @get:Rule val database = InMemoryDatabaseRule()
    private val db get() = database.db
    private lateinit var profileRepository: ProfileRepository
    private lateinit var rideRepository: RideRepository
    private lateinit var backupRepository: BackupRepository

    @Before
    fun setUp() {
        profileRepository = ProfileRepository(db.profileDao())
        rideRepository = RideRepository(db, db.rideDao())
        backupRepository = BackupRepository(db, db.profileDao(), db.rideDao()) { 1_700_000_000_000L }
    }

    private suspend fun seedData(): Triple<Long, Long, List<RideSample>> {
        val profileId = profileRepository.createProfile(
            Profile(name = "Ed", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 80.0, ftp = 220),
        )
        val samples = listOf(
            RideSample(rideId = 0L, tSec = 0, cadence = 85, resistance = 45, power = 120),
            RideSample(rideId = 0L, tSec = 1, cadence = 90, resistance = 50, power = 150),
        )
        val rideId = rideRepository.saveRide(
            Ride(
                profileId = profileId,
                startEpochMs = 1_600_000_000_000L,
                durationSec = 2,
                avgCadence = 87,
                maxCadence = 90,
                avgPower = 135,
                maxPower = 150,
                avgResistance = 47,
                outputKj = 0.27,
                calories = 26,
                distanceMiles = dev.digitalducktape.openride.core.ride.distanceMilesFromSamples(samples),
            ),
            samples,
        )
        return Triple(profileId, rideId, samples)
    }

    // --- createSnapshot / exportJson ----------------------------------------------------------

    @Test
    fun `createSnapshot captures every profile, ride, and sample`() = runTest {
        val (profileId, rideId, samples) = seedData()

        val snapshot = backupRepository.createSnapshot()

        assertEquals(BackupSnapshot.CURRENT_VERSION, snapshot.version)
        assertEquals(1_700_000_000_000L, snapshot.exportedAtEpochMs)
        assertEquals(listOf(profileId), snapshot.profiles.map { it.id })
        assertEquals(listOf(rideId), snapshot.rides.map { it.id })
        assertEquals(samples.size, snapshot.samples.size)
    }

    @Test
    fun `exportJson round-trips through parse back to an identical snapshot`() = runTest {
        seedData()
        val snapshot = backupRepository.createSnapshot()

        val json = backupRepository.exportJson()
        val reparsed = backupRepository.parse(json)

        assertEquals(snapshot, reparsed)
    }

    @Test
    fun `game rides and their results survive a backup and restore`() = runTest {
        val gameBackups = BackupRepository(db, db.profileDao(), db.rideDao(), gameResultDao = db.gameResultDao()) { 0L }
        val (profileId, _, _) = seedData()
        val rideId = rideRepository.saveRide(
            Ride(
                profileId = profileId, startEpochMs = 0, durationSec = 1200, avgCadence = 80, maxCadence = 90,
                avgPower = 150, maxPower = 200, avgResistance = 40, outputKj = 180.0, calories = 173,
                gamePlan = "just-ride:demo:minutes:20",
            ),
            emptyList(),
        )
        val result = GameResult(rideId, 0, "demo", "free", "standard", 0, 1200, 900.0, 2, null, false, """{"effort_avg":1.2}""")
        db.gameResultDao().insertAll(listOf(result))

        val json = gameBackups.exportJson()
        db.gameResultDao().deleteAll()
        gameBackups.restore(gameBackups.parse(json))

        assertEquals("just-ride:demo:minutes:20", rideRepository.getRide(rideId)?.gamePlan)
        assertEquals(listOf(result), db.gameResultDao().getForRide(rideId))
    }

    @Test
    fun `restoring an older backup without distance backfills from samples and leaves sampleless rides null`() = runTest {
        val legacyJson = """
            {
              "version": 1,
              "exportedAtEpochMs": 123,
              "profiles": [{"id":1,"name":"Sam","avatarEmoji":"🚴","avatarColor":0,"weightKg":null,"ftp":200}],
              "rides": [
                {"id":10,"profileId":1,"startEpochMs":1000,"durationSec":2,"avgCadence":85,"maxCadence":90,"avgPower":150,"maxPower":150,"avgResistance":45,"outputKj":0.3,"calories":0},
                {"id":11,"profileId":1,"startEpochMs":2000,"durationSec":1200,"avgCadence":80,"maxCadence":0,"avgPower":150,"maxPower":0,"avgResistance":40,"outputKj":180.0,"calories":173}
              ],
              "samples": [
                {"rideId":10,"tSec":0,"cadence":85,"resistance":45,"power":150},
                {"rideId":10,"tSec":1,"cadence":85,"resistance":45,"power":150}
              ]
            }
        """.trimIndent()

        backupRepository.restore(backupRepository.parse(legacyJson))

        val withSamples = rideRepository.getRide(10)!!
        val withoutSamples = rideRepository.getRide(11)!!
        val expected = dev.digitalducktape.openride.core.ride.distanceMilesFromSamples(rideRepository.getSamples(10))
        assertEquals(expected, withSamples.distanceMiles!!, 1e-9)
        assertEquals(null, withoutSamples.distanceMiles)
    }

    @Test
    fun `a visit's results keep their plan and run through a backup and restore`() = runTest {
        val gameBackups = BackupRepository(db, db.profileDao(), db.rideDao(), gameResultDao = db.gameResultDao()) { 0L }
        val (profileId, _, _) = seedData()
        val rideId = rideRepository.saveRide(
            Ride(
                profileId = profileId, startEpochMs = 0, durationSec = 900, avgCadence = 80, maxCadence = 90,
                avgPower = 150, maxPower = 200, avgResistance = 40, outputKj = 135.0, calories = 130, gamePlan = "visit",
            ),
            emptyList(),
        )
        val results = listOf(
            GameResult(rideId, 0, "kart_race", "free", "standard", 0, 600, 812.0, 2, null, false, "{}", planId = "just-ride:kart_race:minutes:10", planRun = 0),
            GameResult(rideId, 1, "tug_of_war", "work", "hard", 610, 60, 40.0, 1, true, false, "{}", planId = "custom:tug_of_war.60", planRun = 1),
        )
        db.gameResultDao().insertAll(results)

        val json = gameBackups.exportJson()
        db.gameResultDao().deleteAll()
        gameBackups.restore(gameBackups.parse(json))

        assertEquals(results, db.gameResultDao().getForRide(rideId))
    }

    @Test
    fun `an older backup's game results read with no plan and run 0`() {
        val snapshot = backupRepository.parse(
            """{"version":1,"exportedAtEpochMs":0,"profiles":[],"rides":[],"samples":[],"gameResults":[""" +
                """{"rideId":1,"segmentIndex":0,"gameId":"demo","role":"free","difficulty":"standard","startSec":0,""" +
                """"durationSec":60,"score":5.0,"stars":1,"won":null,"skipped":false,"statsJson":"{}","variant":""}]}""",
        )

        val result = snapshot.gameResults.single().toEntity()
        assertEquals(null, result.planId)
        assertEquals(0, result.planRun)
    }

    @Test
    fun `a backup keeps ride and rider uuids, and never the webhook settings`() = runTest {
        val (_, rideId, _) = seedData()
        val ride = rideRepository.getRide(rideId)!!
        val rider = profileRepository.getProfile(ride.profileId)!!
        val webhook = WebhookSettingsStore(ApplicationProvider.getApplicationContext())
        webhook.save(rider.uuid, "https://hooks.example.com/openride/TOKEN123", "s3cret-value")

        val json = backupRepository.exportJson()

        assertTrue(json.contains(ride.uuid))
        assertTrue(json.contains(rider.uuid))
        assertFalse(json.contains("TOKEN123"))
        assertFalse(json.contains("hooks.example.com"))
        assertFalse(json.contains("s3cret-value"))
    }

    @Test
    fun `an older backup without uuids restores with a fresh one for each row`() = runTest {
        val snapshot = backupRepository.parse(
            """{"version":1,"exportedAtEpochMs":0,"profiles":[{"id":1,"name":"Ed","avatarEmoji":"x","avatarColor":0,""" +
                """"weightKg":null,"ftp":null}],"rides":[""" +
                listOf(1, 2).joinToString(",") {
                    """{"id":$it,"profileId":1,"startEpochMs":$it,"durationSec":60,"avgCadence":80,"maxCadence":90,""" +
                        """"avgPower":100,"maxPower":150,"avgResistance":40,"outputKj":6.0,"calories":6}"""
                } + """],"samples":[]}""",
        )

        backupRepository.restore(snapshot)

        val rides = db.rideDao().getAllRidesOnce()
        assertEquals(2, rides.map { it.uuid }.filter { it.isNotEmpty() }.toSet().size)
        assertTrue(db.profileDao().getById(1)!!.uuid.isNotEmpty())
    }

    @Test
    fun `a restore reports the restored riders' uuids, so settings for riders that are gone can be forgotten`() = runTest {
        seedData()
        val json = backupRepository.exportJson()
        val kept = db.profileDao().getAllOnce().map { it.uuid }.toSet()
        var reported: Set<String>? = null
        val restoring = BackupRepository(db, db.profileDao(), db.rideDao(), onProfilesReplaced = { reported = it }) { 0L }

        restoring.restore(restoring.parse(json))

        assertEquals(kept, reported)
    }

    @Test
    fun `a backup file without game results still parses`() {
        val snapshot = backupRepository.parse(
            """{"version":1,"exportedAtEpochMs":0,"profiles":[],"rides":[],"samples":[]}""",
        )

        assertEquals(emptyList<GameResultBackup>(), snapshot.gameResults)
    }

    @Test
    fun `parse rejects malformed JSON`() {
        assertThrows(SerializationException::class.java) {
            backupRepository.parse("not valid json")
        }
    }

    // --- restore: the explicit backup -> wipe -> restore -> identical round trip -------------

    @Test
    fun `backup, wipe, and restore reproduces the exact original data`() = runTest {
        val (profileId, rideId, _) = seedData()
        val beforeProfiles = profileRepository.observeProfiles().first()
        val beforeRide = rideRepository.getRide(rideId)
        val beforeSamples = rideRepository.getSamples(rideId)

        val backup = backupRepository.createSnapshot()

        // Wipe: simulate a factory-reset tablet / fresh install losing everything.
        // clearAllTables() is a blocking Room call (not a suspend fun), so — like any direct
        // synchronous Room API — it must run off whatever thread this test body is on.
        withContext(Dispatchers.IO) { db.clearAllTables() }
        assertTrue(profileRepository.observeProfiles().first().isEmpty())

        backupRepository.restore(backup)

        val afterProfiles = profileRepository.observeProfiles().first()
        val afterRide = rideRepository.getRide(rideId)
        val afterSamples = rideRepository.getSamples(rideId)

        assertEquals(beforeProfiles, afterProfiles)
        assertEquals(beforeRide, afterRide)
        assertEquals(beforeSamples, afterSamples)
        // Foreign keys still resolve to the same restored ids, not just equal-looking values.
        assertEquals(profileId, afterRide?.profileId)
        assertTrue(afterSamples.all { it.rideId == rideId })
    }

    @Test
    fun `restore replaces existing data rather than appending to it`() = runTest {
        seedData()
        val backup = backupRepository.createSnapshot() // 1 profile, 1 ride

        // Simulate rides logged on this device after the backup was taken.
        val extraProfileId = profileRepository.createProfile(
            Profile(name = "Extra", avatarEmoji = "🔥", avatarColor = 0xFFAA0000.toInt(), weightKg = null, ftp = null),
        )
        rideRepository.saveRide(
            Ride(
                profileId = extraProfileId,
                startEpochMs = 0L,
                durationSec = 10,
                avgCadence = 0,
                maxCadence = 0,
                avgPower = 0,
                maxPower = 0,
                avgResistance = 0,
                outputKj = 0.0,
                calories = 0,
            ),
            emptyList(),
        )

        backupRepository.restore(backup)

        val profiles = profileRepository.observeProfiles().first()
        assertEquals(1, profiles.size)
        assertEquals("Ed", profiles.single().name)
    }

    @Test
    fun `restore rejects a backup version newer than this app supports`() = runTest {
        val futureSnapshot = BackupSnapshot(
            version = BackupSnapshot.CURRENT_VERSION + 1,
            exportedAtEpochMs = 0L,
            profiles = emptyList(),
            rides = emptyList(),
            samples = emptyList(),
        )

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { backupRepository.restore(futureSnapshot) }
        }
    }

    @Test
    fun `restore of an empty snapshot leaves an empty database`() = runTest {
        seedData()

        backupRepository.restore(
            BackupSnapshot(exportedAtEpochMs = 0L, profiles = emptyList(), rides = emptyList(), samples = emptyList()),
        )

        assertTrue(profileRepository.observeProfiles().first().isEmpty())
    }
}
