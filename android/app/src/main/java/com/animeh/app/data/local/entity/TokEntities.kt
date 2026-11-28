package com.animeh.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * AnimehTok'un cihazda kalan iki tablosu (veritabanı sürümü 5).
 * İkisi de önbellek DEĞİL: sunucuya henüz gitmemiş veri. Bu yüzden
 * AnimehDatabase.MIGRATION_4_5 elle yazıldı; tablo yapısı değişirse oradaki
 * CREATE ifadeleri de birebir güncellenmeli (TokDatabaseMigrationTest denetler).
 */

/** Gönderilmeyi bekleyen bir izleme olayı (`POST /shorts/events`). */
@Entity(tableName = "tok_watch_events", indices = [Index("createdAt")])
data class TokWatchEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val shortId: Long,
    val watchedMs: Long,
    val durationMs: Long,
    val loops: Int,
    val createdAt: Long,
)

/** Yalnız bu cihazda tutulan taslak video. Düzenlemeler JSON olarak. */
@Entity(tableName = "tok_drafts", indices = [Index("updatedAt")])
data class TokDraftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Kalıcı izin alınmış (`takePersistableUriPermission`) içerik adresi. */
    val sourceUri: String,
    val description: String,
    val trimStartMs: Long,
    /** < 0: sona kadar. */
    val trimEndMs: Long,
    val privacy: String,
    val allowComments: Boolean,
    val allowStitch: Boolean,
    val allowDownload: Boolean,
    val editsJson: String,
    /** Zamanlanmış paylaşım (epoch ms); null = hemen. */
    val publishAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)
