package com.dworek.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {
    @Query("SELECT * FROM diary_entries WHERE isDeleted = 0 ORDER BY loggedAt DESC")
    fun observeAll(): Flow<List<DiaryEntryEntity>>

    // Bounded at 200 rows per day (REV_0005). A day with more than 200
    // entries is a data entry error, not a real usage pattern.
    @Query("SELECT * FROM diary_entries WHERE isDeleted = 0 AND userId = :userId AND loggedAt >= :startMillis AND loggedAt < :endMillis ORDER BY loggedAt DESC LIMIT 200")
    fun observeForDay(userId: String, startMillis: Long, endMillis: Long): Flow<List<DiaryEntryEntity>>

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

    // Only clears dirty when localVersion matches the pushed version.
    // If the row was edited mid-push, the version changed and dirty stays
    // set for the next sync cycle (fixes Devin BUG_0003).
    @Query("UPDATE diary_entries SET isDirty = 0, serverSeq = :seq WHERE entityId = :entityId AND localVersion = :expectedVersion")
    suspend fun markSynced(entityId: String, seq: Long, expectedVersion: Int)

    // Reset serverSeq for clean rows after server restore (gap detection).
    // Dirty rows keep their metadata - they haven't been pushed yet.
    @Query("UPDATE diary_entries SET serverSeq = 0 WHERE isDirty = 0")
    suspend fun resetServerSeq()
}

@Dao
interface TargetDao {
    // ORDER BY serverSeq DESC ensures deterministic selection if duplicate
    // rows exist (e.g. from a race during first-time save). The highest
    // serverSeq row is the most recently synced version.
    // Fixes Devin BUG_0001 (round 2): unordered LIMIT 1 could pick either
    // duplicate row, showing stale targets.
    @Query("SELECT * FROM targets WHERE isDeleted = 0 AND userId = :userId ORDER BY serverSeq DESC, localVersion DESC LIMIT 1")
    fun observeForUser(userId: String): Flow<TargetEntity?>

    @Query("SELECT * FROM targets WHERE isDeleted = 0 AND userId = :userId ORDER BY serverSeq DESC, localVersion DESC LIMIT 1")
    suspend fun getForUser(userId: String): TargetEntity?

    // Hard delete for legacy rows with invalid (non-UUID) entity IDs.
    // These were never synced (server rejects non-UUID on push), so a
    // tombstone is pointless - the row exists only locally.
    // Fixes Devin BUG_0003 (round 3): legacy duplicates block sync.
    @Query("DELETE FROM targets WHERE entityId = :entityId")
    suspend fun deleteById(entityId: String)

    // Atomic replace: delete legacy row and insert new one in a single
    // transaction. Prevents data loss if the app crashes between the
    // two operations (fixes Devin BUG_0003 round 4: interrupted save
    // erases legacy targets).
    @Transaction
    suspend fun replaceLegacyTarget(legacyEntityId: String, newTarget: TargetEntity) {
        deleteById(legacyEntityId)
        upsert(newTarget)
    }

    // Includes tombstoned rows so deletes sync. Fixes Devin BUG_0007.
    @Query("SELECT * FROM targets WHERE isDirty = 1 LIMIT :limit")
    suspend fun getDirty(limit: Int): List<TargetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(target: TargetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(targets: List<TargetEntity>)

    @Query("UPDATE targets SET isDirty = 0, serverSeq = :seq WHERE entityId = :entityId AND localVersion = :expectedVersion")
    suspend fun markSynced(entityId: String, seq: Long, expectedVersion: Int)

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

    @Query("UPDATE workout_sessions SET isDirty = 0, serverSeq = :seq WHERE entityId = :entityId AND localVersion = :expectedVersion")
    suspend fun markSynced(entityId: String, seq: Long, expectedVersion: Int)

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

    @Query("UPDATE settings SET isDirty = 0, serverSeq = :seq WHERE entityId = :entityId AND localVersion = :expectedVersion")
    suspend fun markSynced(entityId: String, seq: Long, expectedVersion: Int)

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

@Dao
interface FoodCacheDao {
    @Query("SELECT * FROM food_cache WHERE cacheKey = :cacheKey")
    suspend fun getByKey(cacheKey: String): FoodCacheEntity?

    @Query("SELECT * FROM food_cache WHERE name LIKE '%' || :query || '%' ORDER BY cachedAt DESC LIMIT 20")
    suspend fun searchByName(query: String): List<FoodCacheEntity>

    @Query("SELECT * FROM food_cache ORDER BY cachedAt DESC LIMIT :limit")
    suspend fun observeRecent(limit: Int): List<FoodCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: FoodCacheEntity)
}
