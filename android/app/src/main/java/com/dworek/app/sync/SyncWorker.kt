package com.dworek.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dworek.app.data.api.PushEntityDto
import com.dworek.app.data.api.SyncClient
import com.dworek.app.data.db.DiaryDao
import com.dworek.app.data.db.SyncStateDao
import com.dworek.app.data.db.SyncStateEntity
import com.dworek.app.data.db.TargetDao
import com.dworek.app.data.db.WorkoutDao
import com.dworek.app.data.db.SettingDao
import com.dworek.app.data.db.HouseholdCacheDao
import com.dworek.app.data.db.HouseholdCacheEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.encodeToString

// Thrown when pulled payloads fail to parse. Prevents cursor advancement
// past unparseable data (fixes Devin REVIEW_0005).
class SyncParseException(message: String) : Exception(message)

// SyncWorker: pulls and pushes all four entity types on a 15-min
// periodic schedule. Protocol per ADR-2026-12-20-001.
//
// Flow per run:
//   1. Push dirty rows for each entity type (batch up to 100)
//   2. Pull each entity type with ?since=high_water_seq
//   3. Upsert pulled rows (last-seq-wins per entity_id)
//   4. Update sync_state cursors
//   5. Fetch home state and update household_cache

class SyncWorker(
    context: Context,
    params: WorkerParameters,
    private val syncApi: SyncClient,
    private val diaryDao: DiaryDao,
    private val targetDao: TargetDao,
    private val workoutDao: WorkoutDao,
    private val settingDao: SettingDao,
    private val syncStateDao: SyncStateDao,
    private val householdCacheDao: HouseholdCacheDao
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Bounded retry per code standards: max 3 attempts per work run.
        // Fixes Devin REVIEW_0004.
        if (runAttemptCount >= 3) {
            return Result.failure()
        }
        return try {
            syncEntityType("diary")
            syncEntityType("targets")
            syncEntityType("workouts")
            syncEntityType("settings")
            syncHome()
            Result.success()
        } catch (e: Exception) {
            // Fixes REVIEW_0005: log the cause before retrying.
            android.util.Log.e("SyncWorker", "Sync failed (attempt $runAttemptCount): ${e.message}", e)
            Result.retry()
        }
    }

    private suspend fun syncEntityType(entityType: String) {
        // Step 1: Push dirty rows.
        pushDirty(entityType)

        // Step 2: Pull changes since cursor.
        val state = syncStateDao.get(entityType)
        val since = state?.highWaterSeq ?: 0
        val pullResult = syncApi.pull(entityType, since).getOrThrow()

        // Fixes BUG_0003 (round 5): detect server restore (gap). When the
        // server's high_water_seq is LOWER than our cursor, the server was
        // reset and sequence numbers were reused. Reset local serverSeq
        // metadata AND rewind the cursor to 0 so the next pull fetches the
        // full restored history from the beginning.
        var effectiveHighWater = pullResult.highWaterSeq
        if (pullResult.entities.isEmpty() && pullResult.highWaterSeq < since) {
            android.util.Log.w("SyncWorker",
                "Server restore detected for $entityType: cursor=$since, server=${pullResult.highWaterSeq}. Resetting local seq metadata and rewinding cursor to 0.")
            resetLocalSeqMetadata(entityType)
            effectiveHighWater = 0 // Rewind: next pull fetches from the beginning
        }

        // Step 3: Upsert pulled rows.
        applyPulledEntities(entityType, pullResult.entities)

        // Step 4: Update cursor.
        syncStateDao.upsert(
            SyncStateEntity(
                entityType = entityType,
                highWaterSeq = effectiveHighWater,
                lastSyncAt = System.currentTimeMillis()
            )
        )
    }

    // Reset serverSeq to 0 for all clean rows of the given entity type.
    // Dirty rows keep their metadata (they haven't been pushed yet).
    private suspend fun resetLocalSeqMetadata(entityType: String) {
        when (entityType) {
            "diary" -> diaryDao.resetServerSeq()
            "targets" -> targetDao.resetServerSeq()
            "workouts" -> workoutDao.resetServerSeq()
            "settings" -> settingDao.resetServerSeq()
        }
    }

    private suspend fun pushDirty(entityType: String) {
        val dirty = when (entityType) {
            "diary" -> diaryDao.getDirty(100).map { entry ->
                // Tombstoned rows push {"_deleted": true} (fixes BUG_0007).
                val payload = if (entry.isDeleted) {
                    """{"_deleted":true}"""
                } else {
                    entry.nutritionSnapshot
                }
                PushEntityDto(entry.entityId, payload)
            }
            "targets" -> targetDao.getDirty(100).map { target ->
                val payload = if (target.isDeleted) {
                    """{"_deleted":true}"""
                } else {
                    // Full macro payload (fixes BUG_0008: carbs/fat were dropped).
                    """{"kcal":${target.kcal},"protein_g":${target.proteinG},"carbs_g":${target.carbsG},"fat_g":${target.fatG}}"""
                }
                PushEntityDto(target.entityId, payload)
            }
            "workouts" -> workoutDao.getDirty(100).map { session ->
                val payload = if (session.isDeleted) {
                    """{"_deleted":true}"""
                } else {
                    session.setsJson
                }
                PushEntityDto(session.entityId, payload)
            }
            "settings" -> settingDao.getDirty(100).map { setting ->
                val payload = if (setting.isDeleted) {
                    """{"_deleted":true}"""
                } else {
                    setting.value
                }
                PushEntityDto(setting.entityId, payload)
            }
            else -> emptyList()
        }

        if (dirty.isEmpty()) return

        val pushResult = syncApi.push(entityType, dirty).getOrThrow()

        // Mark pushed rows as synced.
        for (assigned in pushResult.assigned) {
            when (entityType) {
                "diary" -> diaryDao.markSynced(assigned.entityId, assigned.seq)
                "targets" -> targetDao.markSynced(assigned.entityId, assigned.seq)
                "workouts" -> workoutDao.markSynced(assigned.entityId, assigned.seq)
                "settings" -> settingDao.markSynced(assigned.entityId, assigned.seq)
            }
        }
    }

    private suspend fun applyPulledEntities(
        entityType: String,
        entities: List<com.dworek.app.data.api.SyncEntityDto>
    ) {
        var parseFailures = 0
        for (dto in entities) {
            // Fixes BUG_0002: workout payloads are JSON arrays, not objects.
            // Check for tombstone only in JSON objects; arrays are valid data.
            val isDeleted = try {
                val element = Json.parseToJsonElement(dto.data)
                if (element is kotlinx.serialization.json.JsonObject) {
                    element["_deleted"]?.jsonPrimitive?.content == "true"
                } else {
                    false // JSON arrays (workout sets) are not tombstones
                }
            } catch (e: Exception) {
                parseFailures++
                android.util.Log.w("SyncWorker", "Parse failure for ${dto.entityId}: ${e.message}")
                continue
            }

            when (entityType) {
                "diary" -> {
                    // Proper last-seq-wins (fixes BUG_0001 round 2):
                    // - New row: create from pull data
                    // - Existing + dirty: skip (local unpushed changes win)
                    // - Existing + clean + newer seq: update ALL fields from server
                    // - Existing + clean + same/older seq: skip (already current)
                    val existing = diaryDao.getById(dto.entityId)
                    if (existing == null) {
                        diaryDao.upsert(
                            com.dworek.app.data.db.DiaryEntryEntity(
                                entityId = dto.entityId,
                                userId = dto.userId,
                                loggedAt = System.currentTimeMillis(),
                                foodName = "Synced entry",
                                grams = 0.0,
                                nutritionSnapshot = dto.data,
                                serverSeq = dto.seq,
                                isDirty = false,
                                isDeleted = isDeleted
                            )
                        )
                    } else if (!existing.isDirty && dto.seq > existing.serverSeq) {
                        // Server has a newer version; take it fully.
                        diaryDao.upsert(
                            existing.copy(
                                nutritionSnapshot = dto.data,
                                serverSeq = dto.seq,
                                isDeleted = isDeleted
                            )
                        )
                    }
                    // else: dirty (skip) or already current (skip)
                }
                // Targets, workouts, settings: similar upsert pattern.
                // Full implementation lands with their respective phases.
            }
        }
        // Fixes REVIEW_0005: if any payload failed to parse, throw so the
        // cursor does NOT advance past unparseable data.
        if (parseFailures > 0) {
            throw SyncParseException("$parseFailures payload(s) failed to parse")
        }
    }

    private suspend fun syncHome() {
        val home = syncApi.getHome().getOrThrow()
        val json = Json { ignoreUnknownKeys = true }
        householdCacheDao.upsert(
            HouseholdCacheEntity(
                householdId = home.householdId,
                name = home.name,
                membersJson = json.encodeToString(home.members),
                settingsJson = json.encodeToString(home.settings),
                cachedAt = System.currentTimeMillis()
            )
        )
    }
}
