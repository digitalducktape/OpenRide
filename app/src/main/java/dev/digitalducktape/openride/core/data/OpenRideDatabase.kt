package dev.digitalducktape.openride.core.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID
import dev.digitalducktape.openride.core.content.ContentSource
import dev.digitalducktape.openride.core.content.ContentSourceDao

@Database(
    entities = [Profile::class, Ride::class, RideSample::class, ContentSource::class, GameResult::class, FtpHistoryEntry::class],
    version = 17,
    exportSchema = true,
)
@TypeConverters(FtpTypeConverters::class)
abstract class OpenRideDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun rideDao(): RideDao
    abstract fun contentSourceDao(): ContentSourceDao
    abstract fun gameResultDao(): GameResultDao
    abstract fun ftpHistoryDao(): FtpHistoryDao

    companion object {
        const val DATABASE_NAME = "openride.db"
    }
}

/**
 * Adds BLE heart-rate support (PRD P1-4, T17): a per-rider paired-strap address on
 * [Profile], and a per-second optional heart rate reading on [RideSample]. Both are nullable
 * columns with no default-value backfill needed — every existing row simply reads back
 * `null` (no strap paired / no HR recorded), which is exactly the "not paired yet" state for
 * data that predates this feature.
 */
val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE profiles ADD COLUMN pairedHrDeviceAddress TEXT")
        db.execSQL("ALTER TABLE ride_samples ADD COLUMN heartRateBpm INTEGER")
    }
}

/**
 * Records which class a ride played ([Ride.videoId], v2 in-app player) so the Classes tab
 * can badge already-taken videos. Nullable with no backfill: every pre-existing ride —
 * including v1 rides that launched the YouTube app, where the app never knew when playback
 * ended — reads back `null`, i.e. "no class attached".
 */
val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE rides ADD COLUMN videoId TEXT")
    }
}

/**
 * Adds camera profile photos ([Profile.avatarPhotoPath]): the absolute path of the rider's
 * cropped avatar photo on disk. Nullable with no backfill — every existing profile reads back
 * `null`, i.e. "still using the emoji avatar".
 */
val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE profiles ADD COLUMN avatarPhotoPath TEXT")
    }
}

/**
 * Adds the rider-manageable Classes catalog (`content_sources`): the channel list moves out
 * of the hard-coded `ChannelConfig` object so channels and playlists can be added and hidden
 * at runtime. The table is created empty and seeded on first access by
 * [dev.digitalducktape.openride.core.content.ContentSourceRepository.seedIfEmpty], so an
 * upgrading install gets the same catalog a fresh one does — including channels added to the
 * seed list in later app versions, for anyone whose table is still empty.
 */
val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `content_sources` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`sourceType` TEXT NOT NULL, `youtubeId` TEXT NOT NULL, " +
                "`displayName` TEXT NOT NULL, `category` TEXT NOT NULL, " +
                "`builtIn` INTEGER NOT NULL, `hidden` INTEGER NOT NULL, " +
                "`position` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_content_sources_youtubeId` " +
                "ON `content_sources` (`youtubeId`)",
        )
    }
}

/**
 * Mini-games recording (#35, with #33's head tracker): a session records as one ride plus one
 * `game_results` row per segment.
 * - [Ride.gamePlan]: which session plan a ride recorded; `null` for every existing ride.
 * - [Profile.headCalibration]: the rider's camera lean extremes as JSON; `null` until the
 *   first calibration, which is exactly "not calibrated yet".
 * - `game_results`, created empty, cascading with its ride.
 */
val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE rides ADD COLUMN gamePlan TEXT")
        db.execSQL("ALTER TABLE profiles ADD COLUMN headCalibration TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `game_results` (" +
                "`rideId` INTEGER NOT NULL, `segmentIndex` INTEGER NOT NULL, " +
                "`gameId` TEXT NOT NULL, `role` TEXT NOT NULL, `difficulty` TEXT NOT NULL, " +
                "`startSec` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, " +
                "`score` REAL NOT NULL, `stars` INTEGER NOT NULL, `won` INTEGER, " +
                "`skipped` INTEGER NOT NULL, `statsJson` TEXT NOT NULL, " +
                "PRIMARY KEY(`rideId`, `segmentIndex`), FOREIGN KEY(`rideId`) REFERENCES " +
                "`rides`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_game_results_gameId` ON `game_results` (`gameId`)")
    }
}

/**
 * Game variants (#39): `game_results.variant` holds a game's own variant, such as Dodge Ball's
 * `catch` mode, so bests and leaderboards are kept per variant. Existing rows are `""`.
 */
val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE game_results ADD COLUMN variant TEXT NOT NULL DEFAULT ''")
    }
}

/**
 * The Games hub (spec 2026-10-19, §5.3): one ride is now a whole visit, which can hold several
 * plans, so each result row names its plan. Additive only:
 * - `game_results.planId`: null in existing rows, which read their plan through
 *   `rides.gamePlan` (the DAO queries use `COALESCE(planId, gamePlan)`);
 * - `game_results.planRun`: the plan's 0-based run within the ride, 0 in existing rows (each
 *   of which is the only run in its ride), so their bests are unchanged.
 */
val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE game_results ADD COLUMN planId TEXT")
        db.execSQL("ALTER TABLE game_results ADD COLUMN planRun INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * Stable identities for the ride webhook (#105): `rides.uuid` and `profiles.uuid`. The numeric
 * ids count up per database and start over after a reinstall, so a receiver can't use them to
 * tell rides or riders apart. Every existing row gets its own random UUID here; new rows get one
 * from the entity's default. Unique indexes keep them distinct.
 */
val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf("rides", "profiles")) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `uuid` TEXT NOT NULL DEFAULT ''")
            val ids = db.query("SELECT id FROM `$table`").use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
            }
            ids.forEach { id ->
                db.execSQL("UPDATE `$table` SET uuid = ? WHERE id = ?", arrayOf<Any>(UUID.randomUUID().toString(), id))
            }
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_${table}_uuid` ON `$table` (`uuid`)")
        }
    }
}

/**
 * Heart-rate zones: adds optional [Profile.birthYear] and [Profile.maxHeartRateBpm] plus a
 * ride-time [Ride.maxHeartRateBpm] snapshot so historical rides keep the max HR they were ridden
 * with. Additive nullable columns only: pre-existing rows read back `null`.
 */
val MIGRATION_9_10 = object : androidx.room.migration.Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE profiles ADD COLUMN birthYear INTEGER")
        db.execSQL("ALTER TABLE profiles ADD COLUMN maxHeartRateBpm INTEGER")
        db.execSQL("ALTER TABLE rides ADD COLUMN maxHeartRateBpm INTEGER")
    }
}

/**
 * Rides remember their class: its title, creator and length, whether it was finished, and the
 * output within it. Nullable with no backfill: a class ridden before this has only its video id,
 * and whether it was finished can't be known now.
 */
val MIGRATION_10_11 = object : androidx.room.migration.Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE rides ADD COLUMN classTitle TEXT")
        db.execSQL("ALTER TABLE rides ADD COLUMN classCreator TEXT")
        db.execSQL("ALTER TABLE rides ADD COLUMN classLengthSec INTEGER")
        db.execSQL("ALTER TABLE rides ADD COLUMN classFinished INTEGER")
        db.execSQL("ALTER TABLE rides ADD COLUMN classOutputKj REAL")
    }
}

/**
 * Each second of a class ride remembers its place in the class, so a later take can be compared at
 * the same point. Nullable with no backfill: a ride from before this can't be raced.
 */
val MIGRATION_11_12 = object : androidx.room.migration.Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE ride_samples ADD COLUMN classSec INTEGER")
    }
}

/** A ride remembers its goal, so it can be ridden again. Nullable with no backfill: older goals are gone. */
val MIGRATION_12_13 = object : androidx.room.migration.Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE rides ADD COLUMN goalSec INTEGER")
        db.execSQL("ALTER TABLE rides ADD COLUMN goalKj REAL")
    }
}

/** A ride can stop counting for personal records, for when the rider resets them. Every ride so far counts. */
val MIGRATION_13_14 = object : androidx.room.migration.Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE rides ADD COLUMN countsForPr INTEGER NOT NULL DEFAULT 1")
    }
}

/**
 * Persists ride distance in miles ([Ride.distanceMiles], #141). Backfills existing rides from their
 * recorded 1 Hz [RideSample] series using a frozen copy of the power-to-speed curve so upgrades stay
 * deterministic even if the live curve ever changes. Rides with no samples (such as earlier history
 * imports) stay `NULL`.
 */
val MIGRATION_14_15 = object : androidx.room.migration.Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE rides ADD COLUMN distanceMiles REAL")
        val update = db.compileStatement("UPDATE rides SET distanceMiles = ? WHERE id = ?")
        try {
            db.query("SELECT rideId, power FROM ride_samples ORDER BY rideId").use { cursor ->
                var currentRideId: Long? = null
                var sumMiles = 0.0
                while (cursor.moveToNext()) {
                    val rideId = cursor.getLong(0)
                    if (rideId != currentRideId) {
                        currentRideId?.let { id ->
                            update.bindDouble(1, sumMiles)
                            update.bindLong(2, id)
                            update.executeUpdateDelete()
                        }
                        currentRideId = rideId
                        sumMiles = 0.0
                    }
                    sumMiles += migration14To15SpeedMph(cursor.getInt(1).toDouble()) / 3600.0
                }
                currentRideId?.let { id ->
                    update.bindDouble(1, sumMiles)
                    update.bindLong(2, id)
                    update.executeUpdateDelete()
                }
            }
        } finally {
            update.close()
        }
    }
}

/** Frozen copy of [dev.digitalducktape.openride.core.sensor.pelotonSpeedMphFromPower] for [MIGRATION_14_15]. Never modify. */
private fun migration14To15SpeedMph(powerWatts: Double): Double {
    if (powerWatts < 0.1) return 0.0
    val s = kotlin.math.sqrt(powerWatts)
    return if (powerWatts < 26.0) {
        0.057 - 0.172 * s + 0.759 * s * s - 0.079 * s * s * s
    } else {
        -1.635 + 2.325 * s - 0.064 * s * s + 0.001 * s * s * s
    }.coerceAtLeast(0.0)
}

/**
 * Adds guided FTP test results and recorded workout snapshots on [Ride] plus the append-only
 * `ftp_history` table so riders can track FTP changes over time. Seeds one `BASELINE` row for each
 * existing profile that already has a positive FTP set.
 */
val MIGRATION_15_16 = object : androidx.room.migration.Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE rides ADD COLUMN ftpTestScoredAvgWatts INTEGER")
        db.execSQL("ALTER TABLE rides ADD COLUMN ftpTestStatus TEXT")
        db.execSQL("ALTER TABLE rides ADD COLUMN workoutJson TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ftp_history` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`profileId` INTEGER NOT NULL, " +
                "`recordedAtMs` INTEGER NOT NULL, " +
                "`ftpWatts` INTEGER NOT NULL, " +
                "`source` TEXT NOT NULL, " +
                "`rideId` INTEGER, " +
                "`scoredAvgWatts` INTEGER, " +
                "FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`rideId`) REFERENCES `rides`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ftp_history_profileId` ON `ftp_history` (`profileId`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_ftp_history_rideId` ON `ftp_history` (`rideId`)")
        db.execSQL(
            "INSERT INTO `ftp_history` (`profileId`, `recordedAtMs`, `ftpWatts`, `source`, `rideId`, `scoredAvgWatts`) " +
                "SELECT `id`, CAST(strftime('%s', 'now') AS INTEGER) * 1000, `ftp`, 'BASELINE', NULL, NULL " +
                "FROM `profiles` WHERE `ftp` IS NOT NULL AND `ftp` > 0",
        )
    }
}

/**
 * Snapshots the rider's FTP in watts on [Ride.ftpWatts] at ride save time so historical power-zone
 * breakdowns don't rewrite when FTP changes later. Nullable with no backfill: older rides fall back
 * to the rider's current FTP when viewing the summary.
 */
val MIGRATION_16_17 = object : androidx.room.migration.Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE rides ADD COLUMN ftpWatts INTEGER")
    }
}
