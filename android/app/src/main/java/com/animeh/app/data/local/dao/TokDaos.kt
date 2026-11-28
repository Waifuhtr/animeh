package com.animeh.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import com.animeh.app.data.local.entity.TokDraftEntity
import com.animeh.app.data.local.entity.TokWatchEventEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TokWatchEventDao {

    @Insert
    suspend fun insert(event: TokWatchEventEntity): Long

    @Query("SELECT * FROM tok_watch_events ORDER BY id ASC LIMIT :limit")
    suspend fun oldest(limit: Int): List<TokWatchEventEntity>

    @Query("DELETE FROM tok_watch_events WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM tok_watch_events")
    suspend fun count(): Int

    /** Çevrimdışı uzun süre kalınırsa en eskiler atılır; [keep] en yeni satır kalır. */
    @Query(
        "DELETE FROM tok_watch_events WHERE id NOT IN " +
            "(SELECT id FROM tok_watch_events ORDER BY id DESC LIMIT :keep)",
    )
    suspend fun trimTo(keep: Int)

    @Query("DELETE FROM tok_watch_events")
    suspend fun clear()
}

@Dao
interface TokDraftDao {

    @Query("SELECT * FROM tok_drafts ORDER BY updatedAt DESC")
    fun all(): Flow<List<TokDraftEntity>>

    @Query("SELECT * FROM tok_drafts WHERE id = :id")
    suspend fun byId(id: Long): TokDraftEntity?

    @Insert
    suspend fun insert(draft: TokDraftEntity): Long

    @Upsert
    suspend fun upsert(draft: TokDraftEntity): Long

    @Query("DELETE FROM tok_drafts WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM tok_drafts")
    fun count(): Flow<Int>
}
