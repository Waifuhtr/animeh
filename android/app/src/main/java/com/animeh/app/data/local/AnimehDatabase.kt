package com.animeh.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.animeh.app.data.local.dao.*
import com.animeh.app.data.local.entity.*

/**
 * The offline database.
 *
 * `fallbackToDestructiveMigration` is set where this is built (DatabaseModule)
 * and is correct here specifically because every table is a cache: the
 * authoritative copy is on the server, and the one row that is not — an unsynced
 * playback position — is worth less than the crash a failed migration causes.
 *
 * The version still has to move on every schema change. Room stores an identity
 * hash of the entities and throws at open time when they disagree with the
 * stored one, and the destructive fallback only runs for a version it was told
 * about — so a changed column with an unchanged version is a crash on the first
 * database access of an upgraded install, not a quiet re-create. Version 2
 * covers `progress.watchedSeconds` and `works.adult`. Version 3 adds
 * [SnapshotEntity], the generic cache behind the profile, wallet and
 * leaderboard screens opening from their last known state.
 */
@Database(
    entities = [
        WorkEntity::class,
        EpisodeEntity::class,
        ProgressEntity::class,
        LibraryEntity::class,
        FontEntity::class,
        SnapshotEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class AnimehDatabase : RoomDatabase() {
    abstract fun workDao(): WorkDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun progressDao(): ProgressDao
    abstract fun libraryDao(): LibraryDao
    abstract fun fontDao(): FontDao
    abstract fun snapshotDao(): SnapshotDao

    companion object {
        const val NAME = "animeh.db"

        /**
         * Version 4: `works.kind`. Written out rather than left to the
         * destructive fallback, because that would also drop the one table
         * that is not a cache — positions not yet sent to the server.
         */
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE works ADD COLUMN kind TEXT NOT NULL DEFAULT ''")
            }
        }
    }
}
