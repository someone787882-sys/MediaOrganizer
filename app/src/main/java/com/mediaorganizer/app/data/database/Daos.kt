package com.mediaorganizer.app.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ActivityDao {
    @Insert
    suspend fun insert(entry: ActivityEntity): Long

    @Update
    suspend fun update(entry: ActivityEntity)

    @Query("SELECT * FROM activity_log WHERE status != 'IN_PROGRESS' ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ActivityEntity>>

    @Query(
        """SELECT * FROM activity_log
           WHERE status != 'IN_PROGRESS'
             AND (:type IS NULL OR mediaType = :type)
             AND (:status IS NULL OR status = :status)
           ORDER BY timestamp DESC, id DESC LIMIT :limit"""
    )
    fun observeFiltered(type: String?, status: String?, limit: Int): Flow<List<ActivityEntity>>

    @Query("SELECT * FROM activity_log WHERE status = 'IN_PROGRESS'")
    suspend fun inProgress(): List<ActivityEntity>

    @Query("DELETE FROM activity_log WHERE status != 'IN_PROGRESS'")
    suspend fun clearHistory()
}

@Dao
interface KnownFileDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: KnownFileEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<KnownFileEntity>)

    @Query("SELECT EXISTS(SELECT 1 FROM known_files WHERE fingerprint = :fingerprint)")
    suspend fun exists(fingerprint: String): Boolean
}

@Dao
interface StateDao {
    @Query("SELECT * FROM organizer_state WHERE id = 0")
    fun observe(): Flow<StateEntity?>

    @Query("SELECT * FROM organizer_state WHERE id = 0")
    suspend fun get(): StateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(state: StateEntity)
}
