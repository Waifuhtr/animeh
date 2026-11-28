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
 * Version 5 adds the two AnimehTok tables that are not caches (see
 * [MIGRATION_4_5]).
 */
@Database(
    entities = [
        WorkEntity::class,
        EpisodeEntity::class,
        ProgressEntity::class,
        LibraryEntity::class,
        FontEntity::class,
        SnapshotEntity::class,
        TokWatchEventEntity::class,
        TokDraftEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class AnimehDatabase : RoomDatabase() {
    abstract fun workDao(): WorkDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun progressDao(): ProgressDao
    abstract fun libraryDao(): LibraryDao
    abstract fun fontDao(): FontDao
    abstract fun snapshotDao(): SnapshotDao
    abstract fun tokWatchEventDao(): TokWatchEventDao
    abstract fun tokDraftDao(): TokDraftDao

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

        /**
         * Sürüm 5: AnimehTok'un iki yerel tablosu — gönderilmemiş izleme
         * olayları (`tok_watch_events`) ve taslaklar (`tok_drafts`). İkisi de
         * önbellek değil, yıkıcı geri dönüşe bırakılamaz. İfadeler Room'un
         * ürettiğiyle birebir aynı olmalı (TokDatabaseMigrationTest).
         */
        val MIGRATION_4_5_STATEMENTS = listOf(
            "CREATE TABLE IF NOT EXISTS `tok_watch_events` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `shortId` INTEGER NOT NULL, " +
                "`watchedMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, " +
                "`loops` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_tok_watch_events_createdAt` " +
                "ON `tok_watch_events` (`createdAt`)",
            "CREATE TABLE IF NOT EXISTS `tok_drafts` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sourceUri` TEXT NOT NULL, " +
                "`description` TEXT NOT NULL, `trimStartMs` INTEGER NOT NULL, " +
                "`trimEndMs` INTEGER NOT NULL, `privacy` TEXT NOT NULL, " +
                "`allowComments` INTEGER NOT NULL, `allowStitch` INTEGER NOT NULL, " +
                "`allowDownload` INTEGER NOT NULL, `editsJson` TEXT NOT NULL, " +
                "`publishAt` INTEGER, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_tok_drafts_updatedAt` ON `tok_drafts` (`updatedAt`)",
        )

        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                MIGRATION_4_5_STATEMENTS.forEach { db.execSQL(it) }
            }
        }

        /** DatabaseModule'ün eklediği bütün elle yazılmış geçişler. */
        val ALL_MIGRATIONS: Array<androidx.room.migration.Migration>
            get() = arrayOf(MIGRATION_3_4, MIGRATION_4_5)
    }
}
