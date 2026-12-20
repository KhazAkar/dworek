package com.dworek.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {
    @Query("SELECT * FROM diary_entries WHERE isDeleted = 0 ORDER BY loggedAt DESC")
    fun observeAll(): Flow<List<DiaryEntryEntity>>

    // Includes tombstoned rows (isDeleted=1) so deletes sync to server.
    // Fixes Devin finding BUG_0007.
    @Query("SELECT * FROM diary_entries WHERE isDirty = 1 LIMIT :limit")
    suspend fun getDirty(limit: Int): List<DiaryEntryEntity>

    @Query("SELECT * FROM diary_entries WHERE entityId = :entityId")
    suspend fun getById(entityId: String): DiaryEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: DiaryEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<DiaryEntryEntity>)

    @Query("UPDATE diary_entries SET isDirty = 0, serverSeq = :seq WHERE entityId = :entityId")
    suspend fun markSynced(entityId: String, seq: Long)

    // Reset serverSeq for clean rows after server restore (gap detection).
    // Dirty rows keep their metadata — they haven't been pushed yet.
    @Query("UPDATE diary_entries SET serverSeq = 0 WHERE isDirty = 0")
    suspend fun resetServerSeq()
}

@Dao
interface TargetDao {
    @Query("SELECT * FROM targets WHERE isDeleted = 0 AND userId = :userId LIMIT 1")
    fun observeForUser(userId: String): Flow<TargetEntity?>

    // Includes tombstoned rows so deletes sync. Fixes Devin BUG_0007.
    @Query("SELECT * FROM targets WHERE isDirty = 1 LIMIT :limit")
    suspend fun getDirty(limit: Int): List<TargetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(target: TargetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(targets: List<TargetEntity>)

    @Query("UPDATE targets SET isDirty = 0, serverSeq = :seq WHERE entityId = :entityId")
    suspend fun markSynced(entityId: String, seq: Long)

    @Query("UPDATE targets SET serverSeq = 0 WHERE isDirty = 0")
    suspend fun resetServerSeq()
}

@Dao
interface WorkoutDao {
    @Query("SELECT * FROM workout_sessions WHERE isDeleted = 0 ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<WorkoutSessionEntity>>

    // Includes tombstoned rows so deletes sync. Fixes Devin BUG_0007.
    @Query("SELECT * FROM workout_sessions WHERE isDirty = 1 LIMIT :limit")
    suspend fun getDirty(limit: Int): List<WorkoutSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: WorkoutSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(sessions: List<WorkoutSessionEntity>)

    @Query("UPDATE workout_sessions SET isDirty = 0, serverSeq = :seq WHERE entityId = :entityId")
    suspend fun markSynced(entityId: String, seq: Long)

    @Query("UPDATE workout_sessions SET serverSeq = 0 WHERE isDirty = 0")
    suspend fun resetServerSeq()
}

@Dao
interface SettingDao {
    @Query("SELECT * FROM settings WHERE isDeleted = 0 AND userId = :userId")
    fun observeForUser(userId: String): Flow<List<SettingEntity>>

    // Includes tombstoned rows so deletes sync. Fixes Devin BUG_0007.
    @Query("SELECT * FROM settings WHERE isDirty = 1 LIMIT :limit")
    suspend fun getDirty(limit: Int): List<SettingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(setting: SettingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(settings: List<SettingEntity>)

    @Query("UPDATE settings SET isDirty = 0, serverSeq = :seq WHERE entityId = :entityId")
    suspend fun markSynced(entityId: String, seq: Long)

    @Query("UPDATE settings SET serverSeq = 0 WHERE isDirty = 0")
    suspend fun resetServerSeq()
}

@Dao
interface SyncStateDao {
    @Query("SELECT * FROM sync_state WHERE entityType = :entityType")
    suspend fun get(entityType: String): SyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: SyncStateEntity)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles WHERE userId = :userId")
    fun observe(userId: String): Flow<ProfileEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProfileEntity)
}

@Dao
interface HouseholdCacheDao {
    @Query("SELECT * FROM household_cache WHERE id = 1")
    fun observe(): Flow<HouseholdCacheEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(cache: HouseholdCacheEntity)
}
