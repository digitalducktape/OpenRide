package dev.digitalducktape.openride.core.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.sensor.pelotonSpeedMphFromPower
import org.junit.After
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies the migrations, starting with [MIGRATION_1_2] (T17/#17 — BLE heart rate: adds `profiles.pairedHrDeviceAddress`
 * and `ride_samples.heartRateBpm`).
 *
 * Drives the migration directly against a real SQLite database built at the version-1 schema,
 * rather than Room's [androidx.room.testing.MigrationTestHelper]. MigrationTestHelper loads the
 * exported schema JSON from *assets*, which Robolectric unit tests (src/test, no device) do not
 * reliably serve; building the v1 tables here and calling `MIGRATION_1_2.migrate` exercises the
 * exact same migration SQL without that packaging dependency.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var helper: SupportSQLiteOpenHelper? = null

    /**
     * Opens a fresh database created at the version-1 schema (verbatim from 1.json): in memory,
     * or in the file [name].
     */
    private fun openV1Database(name: String? = null): SupportSQLiteDatabase {
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT " +
                        "NOT NULL, `name` TEXT NOT NULL, `avatarEmoji` TEXT NOT NULL, " +
                        "`avatarColor` INTEGER NOT NULL, `weightKg` REAL, `ftp` INTEGER)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `rides` (`id` INTEGER PRIMARY KEY AUTOINCREMENT " +
                        "NOT NULL, `profileId` INTEGER NOT NULL, `startEpochMs` INTEGER NOT NULL, " +
                        "`durationSec` INTEGER NOT NULL, `avgCadence` INTEGER NOT NULL, " +
                        "`maxCadence` INTEGER NOT NULL, `avgPower` INTEGER NOT NULL, " +
                        "`maxPower` INTEGER NOT NULL, `avgResistance` INTEGER NOT NULL, " +
                        "`outputKj` REAL NOT NULL, `calories` INTEGER, " +
                        "FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_rides_profileId` ON `rides` (`profileId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ride_samples` (`rideId` INTEGER NOT NULL, " +
                        "`tSec` INTEGER NOT NULL, `cadence` INTEGER NOT NULL, " +
                        "`resistance` INTEGER NOT NULL, `power` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`rideId`, `tSec`), FOREIGN KEY(`rideId`) REFERENCES " +
                        "`rides`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                // no-op: the test applies MIGRATION_1_2 explicitly
            }
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name) // null: in-memory
            .callback(callback)
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config)
            .also { helper = it }
            .writableDatabase
    }

    @After
    fun tearDown() {
        helper?.close()
    }

    @Test
    fun `migrate 1 to 2 preserves existing rows and adds the new nullable columns`() {
        val db = openV1Database()
        db.execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) " +
                "VALUES (1, 'Ed', '🚴', -16711936, 80.0, 220)",
        )
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, " +
                "avgPower, maxPower, avgResistance, outputKj, calories) " +
                "VALUES (1, 1, 1700000000000, 1800, 85, 100, 150, 300, 45, 270.0, 260)",
        )
        db.execSQL(
            "INSERT INTO ride_samples (rideId, tSec, cadence, resistance, power) " +
                "VALUES (1, 0, 85, 45, 150)",
        )

        MIGRATION_1_2.migrate(db)

        db.query("SELECT name, pairedHrDeviceAddress FROM profiles WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals("Ed", it.getString(it.getColumnIndexOrThrow("name")))
            assertEquals(true, it.isNull(it.getColumnIndexOrThrow("pairedHrDeviceAddress")))
        }
        db.query("SELECT power, heartRateBpm FROM ride_samples WHERE rideId = 1 AND tSec = 0").use {
            assertEquals(true, it.moveToFirst())
            assertEquals(150, it.getInt(it.getColumnIndexOrThrow("power")))
            assertEquals(true, it.isNull(it.getColumnIndexOrThrow("heartRateBpm")))
        }
    }

    @Test
    fun `migrate 2 to 3 preserves rides and adds a null videoId`() {
        val db = openV1Database()
        MIGRATION_1_2.migrate(db)
        db.execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) " +
                "VALUES (1, 'Ed', '🚴', -16711936, NULL, NULL)",
        )
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, " +
                "avgPower, maxPower, avgResistance, outputKj, calories) " +
                "VALUES (1, 1, 1700000000000, 1800, 85, 100, 150, 300, 45, 270.0, 260)",
        )

        MIGRATION_2_3.migrate(db)

        db.query("SELECT outputKj, videoId FROM rides WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals(270.0, it.getDouble(it.getColumnIndexOrThrow("outputKj")), 0.001)
            assertEquals(true, it.isNull(it.getColumnIndexOrThrow("videoId")))
        }

        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, " +
                "avgPower, maxPower, avgResistance, outputKj, calories, videoId) " +
                "VALUES (2, 1, 1700000100000, 600, 70, 80, 100, 120, 30, 60.0, 58, 'dQw4w9WgXcQ')",
        )
        db.query("SELECT videoId FROM rides WHERE id = 2").use {
            assertEquals(true, it.moveToFirst())
            assertEquals("dQw4w9WgXcQ", it.getString(it.getColumnIndexOrThrow("videoId")))
        }
    }

    @Test
    fun `migrate 3 to 4 preserves profiles and adds a null avatarPhotoPath`() {
        val db = openV1Database()
        MIGRATION_1_2.migrate(db)
        MIGRATION_2_3.migrate(db)
        db.execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) " +
                "VALUES (1, 'Ed', '🚴', -16711936, 80.0, 220)",
        )

        MIGRATION_3_4.migrate(db)

        db.query("SELECT name, weightKg, avatarPhotoPath FROM profiles WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals("Ed", it.getString(it.getColumnIndexOrThrow("name")))
            assertEquals(80.0, it.getDouble(it.getColumnIndexOrThrow("weightKg")), 0.001)
            assertEquals(true, it.isNull(it.getColumnIndexOrThrow("avatarPhotoPath")))
        }

        db.execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp, avatarPhotoPath) " +
                "VALUES (2, 'Kid', '🤖', -65536, NULL, NULL, '/data/avatars/kid.jpg')",
        )
        db.query("SELECT avatarPhotoPath FROM profiles WHERE id = 2").use {
            assertEquals(true, it.moveToFirst())
            assertEquals("/data/avatars/kid.jpg", it.getString(it.getColumnIndexOrThrow("avatarPhotoPath")))
        }
    }

    @Test
    fun `migrate 1 to 2 lets new rows populate both new columns`() {
        val db = openV1Database()

        MIGRATION_1_2.migrate(db)

        db.execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp, " +
                "pairedHrDeviceAddress) VALUES (1, 'Ed', '🚴', -16711936, NULL, NULL, " +
                "'AA:BB:CC:DD:EE:FF')",
        )
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, " +
                "avgPower, maxPower, avgResistance, outputKj, calories) " +
                "VALUES (1, 1, 0, 60, 90, 90, 150, 150, 50, 9.0, 9)",
        )
        db.execSQL(
            "INSERT INTO ride_samples (rideId, tSec, cadence, resistance, power, heartRateBpm) " +
                "VALUES (1, 0, 90, 50, 150, 142)",
        )

        db.query("SELECT pairedHrDeviceAddress FROM profiles WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals("AA:BB:CC:DD:EE:FF", it.getString(it.getColumnIndexOrThrow("pairedHrDeviceAddress")))
        }
        db.query("SELECT heartRateBpm FROM ride_samples WHERE rideId = 1 AND tSec = 0").use {
            assertEquals(true, it.moveToFirst())
            assertEquals(142, it.getInt(it.getColumnIndexOrThrow("heartRateBpm")))
        }
    }

    @Test
    fun `migration 4 to 5 creates an empty content_sources table`() {
        val db = openV1Database()
        MIGRATION_1_2.migrate(db)
        MIGRATION_2_3.migrate(db)
        MIGRATION_3_4.migrate(db)

        MIGRATION_4_5.migrate(db)

        db.query("SELECT COUNT(*) FROM content_sources").use { cursor ->
            cursor.moveToFirst()
            assertEquals(0, cursor.getInt(0))
        }
        db.query("PRAGMA table_info(content_sources)").use { cursor ->
            val columns = buildList {
                while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
            }
            assertEquals(
                listOf("id", "sourceType", "youtubeId", "displayName", "category", "builtIn", "hidden", "position"),
                columns,
            )
        }
    }

    @Test
    fun `migrate 5 to 6 adds the game columns and an empty game_results table`() {
        val db = openV1Database()
        MIGRATION_1_2.migrate(db)
        MIGRATION_2_3.migrate(db)
        MIGRATION_3_4.migrate(db)
        MIGRATION_4_5.migrate(db)
        db.execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) " +
                "VALUES (1, 'Ed', '🚴', -16711936, 80.0, 220)",
        )
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, " +
                "avgPower, maxPower, avgResistance, outputKj, calories, videoId) " +
                "VALUES (1, 1, 1700000000000, 1800, 85, 100, 150, 300, 45, 270.0, 260, 'abc')",
        )

        MIGRATION_5_6.migrate(db)

        db.query("SELECT ftp, headCalibration FROM profiles WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals(220, it.getInt(it.getColumnIndexOrThrow("ftp")))
            assertEquals(true, it.isNull(it.getColumnIndexOrThrow("headCalibration")))
        }
        db.query("SELECT videoId, gamePlan FROM rides WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals("abc", it.getString(it.getColumnIndexOrThrow("videoId")))
            assertEquals(true, it.isNull(it.getColumnIndexOrThrow("gamePlan")))
        }
        db.query("PRAGMA table_info(game_results)").use { cursor ->
            val columns = buildList {
                while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
            }
            assertEquals(
                listOf(
                    "rideId", "segmentIndex", "gameId", "role", "difficulty", "startSec", "durationSec",
                    "score", "stars", "won", "skipped", "statsJson",
                ),
                columns,
            )
        }

        // A result cascades away with its ride.
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL(
            "INSERT INTO game_results (rideId, segmentIndex, gameId, role, difficulty, startSec, " +
                "durationSec, score, stars, won, skipped, statsJson) " +
                "VALUES (1, 0, 'demo', 'free', 'standard', 0, 1200, 900.0, 2, NULL, 0, '{}')",
        )
        db.execSQL("DELETE FROM rides WHERE id = 1")
        db.query("SELECT COUNT(*) FROM game_results").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun `migrate 6 to 7 adds the variant column, empty for existing results`() {
        val db = openV1Database()
        MIGRATION_1_2.migrate(db)
        MIGRATION_2_3.migrate(db)
        MIGRATION_3_4.migrate(db)
        MIGRATION_4_5.migrate(db)
        MIGRATION_5_6.migrate(db)
        db.execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) " +
                "VALUES (1, 'Ed', '🚴', -16711936, 80.0, 220)",
        )
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, " +
                "avgPower, maxPower, avgResistance, outputKj, calories, videoId) " +
                "VALUES (1, 1, 1700000000000, 1800, 85, 100, 150, 300, 45, 270.0, 260, 'abc')",
        )
        db.execSQL(
            "INSERT INTO game_results (rideId, segmentIndex, gameId, role, difficulty, startSec, " +
                "durationSec, score, stars, won, skipped, statsJson) " +
                "VALUES (1, 0, 'demo', 'free', 'standard', 0, 1200, 900.0, 2, NULL, 0, '{}')",
        )

        MIGRATION_6_7.migrate(db)

        db.query("SELECT score, variant FROM game_results").use {
            assertEquals(true, it.moveToFirst())
            assertEquals(900.0, it.getDouble(0), 0.0)
            assertEquals("", it.getString(1))
        }
    }

    @Test
    fun `migrate 7 to 8 gives existing results no plan and run 0, keeping their data`() {
        val db = openV1Database()
        MIGRATION_1_2.migrate(db)
        MIGRATION_2_3.migrate(db)
        MIGRATION_3_4.migrate(db)
        MIGRATION_4_5.migrate(db)
        MIGRATION_5_6.migrate(db)
        MIGRATION_6_7.migrate(db)
        db.execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) " +
                "VALUES (1, 'Ed', '🚴', -16711936, 80.0, 220)",
        )
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, " +
                "avgPower, maxPower, avgResistance, outputKj, calories, videoId, gamePlan) " +
                "VALUES (1, 1, 1700000000000, 1800, 85, 100, 150, 300, 45, 270.0, 260, NULL, 'circuit-20')",
        )
        db.execSQL(
            "INSERT INTO game_results (rideId, segmentIndex, gameId, role, difficulty, startSec, " +
                "durationSec, score, stars, won, skipped, statsJson, variant) " +
                "VALUES (1, 0, 'dodge_ball', 'work', 'standard', 0, 90, 900.0, 2, NULL, 0, '{}', 'catch')",
        )

        MIGRATION_7_8.migrate(db)

        db.query("SELECT score, variant, planId, planRun FROM game_results").use {
            assertEquals(true, it.moveToFirst())
            assertEquals(900.0, it.getDouble(0), 0.0)
            assertEquals("catch", it.getString(1))
            assertEquals(true, it.isNull(2))
            assertEquals(0, it.getInt(3))
        }
        // New rows can carry their plan.
        db.execSQL(
            "INSERT INTO game_results (rideId, segmentIndex, gameId, role, difficulty, startSec, " +
                "durationSec, score, stars, won, skipped, statsJson, variant, planId, planRun) " +
                "VALUES (1, 1, 'kart_race', 'free', 'standard', 100, 600, 812.0, 2, NULL, 0, '{}', '', 'just-ride:kart_race:minutes:10', 1)",
        )
        db.query("SELECT planId, planRun FROM game_results WHERE segmentIndex = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals("just-ride:kart_race:minutes:10", it.getString(0))
            assertEquals(1, it.getInt(1))
        }
    }

    @Test
    fun `migrate 8 to 9 gives every ride and profile its own uuid, keeping their data`() {
        val db = openV1Database()
        listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
            .forEach { it.migrate(db) }
        db.execSQL("INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) VALUES (1, 'Ed', '🚴', 0, NULL, 200)")
        db.execSQL("INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) VALUES (2, 'Jo', '🚴', 0, NULL, 180)")
        for (id in 1..3) {
            db.execSQL(
                "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, " +
                    "avgResistance, outputKj, calories) VALUES ($id, 1, $id, 1200, 80, 90, 150, 200, 40, 180.0, 173)",
            )
        }

        MIGRATION_8_9.migrate(db)

        for ((table, count) in listOf("rides" to 3, "profiles" to 2)) {
            val uuids = db.query("SELECT uuid FROM $table").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            assertEquals(table, count, uuids.toSet().size)
            uuids.forEach { assertEquals(it, it, java.util.UUID.fromString(it).toString()) }
        }
        db.query("SELECT durationSec FROM rides WHERE id = 2").use {
            it.moveToFirst()
            assertEquals(1200, it.getInt(0))
        }
        // The unique index is there: a duplicate is refused.
        val first = db.query("SELECT uuid FROM rides WHERE id = 1").use { it.moveToFirst(); it.getString(0) }
        val duplicate = runCatching { db.execSQL("UPDATE rides SET uuid = ? WHERE id = 2", arrayOf<Any>(first)) }
        assertTrue(duplicate.isFailure)
    }

    @Test
    fun `migrate 9 to 10 adds nullable birthYear and maxHeartRateBpm columns without losing rows`() {
        val db = openV1Database()
        listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .forEach { it.migrate(db) }
        db.execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp, uuid) " +
                "VALUES (1, 'Ed', '🚴', 0, 80.0, 220, 'p-uuid-1')",
        )
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, " +
                "avgResistance, outputKj, calories, uuid) VALUES (1, 1, 1700000000000, 1200, 80, 90, 150, 200, 40, 180.0, 173, 'r-uuid-1')",
        )

        MIGRATION_9_10.migrate(db)

        db.query("SELECT name, birthYear, maxHeartRateBpm FROM profiles WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals("Ed", it.getString(0))
            assertTrue(it.isNull(1))
            assertTrue(it.isNull(2))
        }
        db.query("SELECT durationSec, maxHeartRateBpm FROM rides WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals(1200, it.getInt(0))
            assertTrue(it.isNull(1))
        }

        db.execSQL("UPDATE profiles SET birthYear = 1986, maxHeartRateBpm = 190 WHERE id = 1")
        db.execSQL("UPDATE rides SET maxHeartRateBpm = 190 WHERE id = 1")
        db.query("SELECT birthYear, maxHeartRateBpm FROM profiles WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals(1986, it.getInt(0))
            assertEquals(190, it.getInt(1))
        }
        db.query("SELECT maxHeartRateBpm FROM rides WHERE id = 1").use {
            assertEquals(true, it.moveToFirst())
            assertEquals(190, it.getInt(0))
        }
    }

    @Test
    fun `a version-1 database migrates to the schema Room expects at version 16`() = runTest {
        val name = "migration-chain-test.db"
        context.deleteDatabase(name)
        openV1Database(name).execSQL(
            "INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) " +
                "VALUES (1, 'Ed', '🚴', -16711936, 80.0, 220)",
        )
        helper?.close()
        helper = null

        // Room validates every table against its entities on open, so a migration that misses
        // a column, an index or a foreign key fails here.
        val room = Room.databaseBuilder(context, OpenRideDatabase::class.java, name)
            .addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12,
                MIGRATION_12_13,
                MIGRATION_13_14,
                MIGRATION_14_15,
                MIGRATION_15_16,
                MIGRATION_16_17,
            )
            .allowMainThreadQueries()
            .build()
        try {
            val profile = room.profileDao().getById(1)
            assertEquals("Ed", profile?.name)
            assertNull(profile?.headCalibration)
            assertNull(profile?.birthYear)
            assertNull(profile?.maxHeartRateBpm)
            assertTrue(profile!!.uuid.isNotEmpty())
            assertEquals(emptyList<GameResult>(), room.gameResultDao().getAllOnce())
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `a version-7 game ride keeps its bests after migrating to 8`() = runTest {
        val name = "migration-7-8-bests.db"
        context.deleteDatabase(name)
        val v7 = openV1Database(name)
        listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7).forEach { it.migrate(v7) }
        v7.version = 7
        v7.execSQL("INSERT INTO profiles (id, name, avatarEmoji, avatarColor, weightKg, ftp) VALUES (1, 'Ed', '🚴', 0, NULL, 200)")
        v7.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, " +
                "avgResistance, outputKj, calories, videoId, gamePlan) VALUES (1, 1, 0, 1200, 80, 90, 150, 200, 40, 180.0, 173, NULL, 'circuit-20')",
        )
        for ((i, score) in listOf(10.0, 20.0).withIndex()) {
            v7.execSQL(
                "INSERT INTO game_results (rideId, segmentIndex, gameId, role, difficulty, startSec, durationSec, score, stars, " +
                    "won, skipped, statsJson, variant) VALUES (1, $i, 'demo', 'work', 'standard', 0, 60, $score, 1, NULL, 0, '{}', '')",
            )
        }
        helper?.close()
        helper = null

        val room = Room.databaseBuilder(context, OpenRideDatabase::class.java, name)
            .addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12,
                MIGRATION_12_13,
                MIGRATION_13_14,
                MIGRATION_14_15,
                MIGRATION_15_16,
                MIGRATION_16_17,
            )
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(PlanBest(30.0, 2), room.gameResultDao().planBest(1, "circuit-20", "standard", excludeRideId = -1))
            assertEquals(listOf(null to 0), room.gameResultDao().getForRide(1).map { it.planId to it.planRun }.distinct())
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `a class ridden before version 11 keeps everything it had, and nothing is made up`() = runTest {
        val name = "migration-10-11.db"
        context.deleteDatabase(name)
        val v10 = openV1Database(name)
        listOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
            MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10,
        ).forEach { it.migrate(v10) }
        v10.version = 10
        v10.execSQL("INSERT INTO profiles (id, name, avatarEmoji, avatarColor, uuid) VALUES (1, 'Sam', '🚴', 0, 'p1')")
        v10.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, " +
                "avgResistance, outputKj, calories, videoId, uuid, maxHeartRateBpm) " +
                "VALUES (7, 1, 5000, 1812, 80, 90, 150, 200, 40, 271.8, 261, 'classA', 'r7', 185)",
        )
        v10.execSQL("INSERT INTO ride_samples (rideId, tSec, cadence, resistance, power) VALUES (7, 0, 80, 40, 150)")
        helper?.close()
        helper = null

        val room = Room.databaseBuilder(context, OpenRideDatabase::class.java, name)
            .addMigrations(MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17)
            .allowMainThreadQueries()
            .build()
        try {
            val expected = Ride(
                id = 7, profileId = 1, startEpochMs = 5000, durationSec = 1812, avgCadence = 80, maxCadence = 90,
                avgPower = 150, maxPower = 200, avgResistance = 40, outputKj = 271.8, calories = 261,
                videoId = "classA", uuid = "r7", maxHeartRateBpm = 185,
                distanceMiles = pelotonSpeedMphFromPower(150.0) / 3600.0,
            )
            assertEquals(expected, room.rideDao().getById(7))
            assertTrue("counts for PRs until a reset", expected.countsForPr)
            // Its seconds are all there, without a place in the class: nothing to race.
            assertEquals(listOf(RideSample(7, 0, 80, 40, 150)), room.rideDao().getSamples(7))
            // Still badged as taken, but never compared against: nobody knows if it was finished.
            assertEquals(listOf(TakenVideo("classA", 5000)), room.rideDao().observeTakenVideos(1).first())
            assertEquals(emptyList<Ride>(), room.rideDao().getFinishedTakes(1, "classA", 9000))
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `migrate 14 to 15 backfills distance from samples and leaves sampleless imports null`() {
        val db = openV1Database()
        listOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
            MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
            MIGRATION_13_14,
        ).forEach { it.migrate(db) }
        db.execSQL("INSERT INTO profiles (id, name, avatarEmoji, avatarColor, uuid) VALUES (1, 'Sam', '🚴', 0, 'p1')")
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, " +
                "avgResistance, outputKj, calories, uuid) VALUES (1, 1, 1000, 2, 80, 90, 175, 200, 40, 0.35, 0, 'r1')",
        )
        db.execSQL("INSERT INTO ride_samples (rideId, tSec, cadence, resistance, power) VALUES (1, 0, 80, 40, 150)")
        db.execSQL("INSERT INTO ride_samples (rideId, tSec, cadence, resistance, power) VALUES (1, 1, 90, 45, 200)")
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, " +
                "avgResistance, outputKj, calories, uuid) VALUES (2, 1, 2000, 1200, 80, 0, 150, 0, 40, 180.0, 173, 'r2')",
        )
        db.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, " +
                "avgResistance, outputKj, calories, uuid) VALUES (3, 1, 3000, 1, 0, 0, 0, 0, 0, 0.0, 0, 'r3')",
        )
        db.execSQL("INSERT INTO ride_samples (rideId, tSec, cadence, resistance, power) VALUES (3, 0, 0, 0, 0)")

        MIGRATION_14_15.migrate(db)

        val expectedRide1 = (pelotonSpeedMphFromPower(150.0) + pelotonSpeedMphFromPower(200.0)) / 3600.0
        db.query("SELECT id, distanceMiles FROM rides ORDER BY id").use { c ->
            assertTrue(c.moveToNext())
            assertEquals(1L, c.getLong(0))
            assertEquals(expectedRide1, c.getDouble(1), 1e-9)

            assertTrue(c.moveToNext())
            assertEquals(2L, c.getLong(0))
            assertTrue("sampleless import stays NULL", c.isNull(1))

            assertTrue(c.moveToNext())
            assertEquals(3L, c.getLong(0))
            assertEquals(0.0, c.getDouble(1), 0.0)
        }
    }

    @Test
    fun `migration 15 to 16 creates ftp_history, seeds baseline only for positive FTP, and validates schema`() = runTest {
        val name = "migration-15-16.db"
        context.deleteDatabase(name)
        val v15 = openV1Database(name)
        listOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
            MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
            MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15,
        ).forEach { it.migrate(v15) }
        v15.version = 15
        v15.execSQL("INSERT INTO profiles (id, name, avatarEmoji, avatarColor, ftp, uuid) VALUES (1, 'Sam', '🚴', 0, 210, 'p1')")
        v15.execSQL("INSERT INTO profiles (id, name, avatarEmoji, avatarColor, ftp, uuid) VALUES (2, 'Alex', '⚡', 0, NULL, 'p2')")
        v15.execSQL("INSERT INTO profiles (id, name, avatarEmoji, avatarColor, ftp, uuid) VALUES (3, 'Zero', '🔥', 0, 0, 'p3')")
        helper?.close()
        helper = null

        val room = Room.databaseBuilder(context, OpenRideDatabase::class.java, name)
            .addMigrations(MIGRATION_15_16, MIGRATION_16_17)
            .allowMainThreadQueries()
            .build()
        try {
            val samHistory = room.ftpHistoryDao().getForProfile(1)
            assertEquals(1, samHistory.size)
            assertEquals(210, samHistory.single().ftpWatts)
            assertEquals(FtpSource.BASELINE, samHistory.single().source)
            assertTrue("Seeded baseline timestamp should be positive", samHistory.single().recordedAtMs > 0L)
            assertEquals(emptyList<FtpHistoryEntry>(), room.ftpHistoryDao().getForProfile(2))
            assertEquals(emptyList<FtpHistoryEntry>(), room.ftpHistoryDao().getForProfile(3))
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `migration 16 to 17 adds nullable ftpWatts snapshot column on rides`() = runTest {
        val name = "migration-16-17.db"
        context.deleteDatabase(name)
        val v16 = openV1Database(name)
        listOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
            MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
            MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
        ).forEach { it.migrate(v16) }
        v16.version = 16
        v16.execSQL("INSERT INTO profiles (id, name, avatarEmoji, avatarColor, ftp, uuid) VALUES (1, 'Sam', '🚴', 0, 210, 'p1')")
        v16.execSQL(
            "INSERT INTO rides (id, profileId, startEpochMs, durationSec, avgCadence, maxCadence, avgPower, maxPower, " +
                "avgResistance, outputKj, calories, uuid) VALUES (1, 1, 1000, 1800, 84, 98, 180, 320, 44, 324.0, 311, 'r1')",
        )
        helper?.close()
        helper = null

        val room = Room.databaseBuilder(context, OpenRideDatabase::class.java, name)
            .addMigrations(MIGRATION_16_17)
            .allowMainThreadQueries()
            .build()
        try {
            val migrated = room.rideDao().getById(1)
            assertEquals(180, migrated?.avgPower)
            assertNull("pre-v17 rides stay null and fall back to profile FTP", migrated?.ftpWatts)

            val savedId = room.rideDao().insertRide(
                Ride(
                    profileId = 1,
                    startEpochMs = 2000,
                    durationSec = 1800,
                    avgCadence = 86,
                    maxCadence = 102,
                    avgPower = 195,
                    maxPower = 350,
                    avgResistance = 46,
                    outputKj = 351.0,
                    calories = 337,
                    ftpWatts = 215,
                ),
            )
            assertEquals(215, room.rideDao().getById(savedId)?.ftpWatts)
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }
}
