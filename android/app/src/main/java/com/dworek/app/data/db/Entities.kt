package com.dworek.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

// Synced tables carry sync metadata: serverSeq (0 = never synced),
// isDirty (local change not yet pushed), isDeleted (tombstone),
// localVersion (increments on every local write; guards markSynced
// against clearing dirty on rows modified mid-push).
// Schema per ADR-2026-12-20-003, localVersion added per Devin BUG_0003 fix.

@Entity(tableName = "targets")
data class TargetEntity(
    @PrimaryKey val entityId: String,
    val userId: String,
    val kcal: Int,
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int,
    val serverSeq: Long = 0,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val localVersion: Int = 0
)

@Entity(tableName = "diary_entries")
data class DiaryEntryEntity(
    @PrimaryKey val entityId: String,
    val userId: String,
    val loggedAt: Long,
    val foodName: String,
    val grams: Double,
    val nutritionSnapshot: String,
    val serverSeq: Long = 0,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val localVersion: Int = 0
)

@Entity(tableName = "workout_sessions")
data class WorkoutSessionEntity(
    @PrimaryKey val entityId: String,
    val userId: String,
    val startedAt: Long,
    val name: String,
    val setsJson: String,
    val serverSeq: Long = 0,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val localVersion: Int = 0
)

@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val entityId: String,
    val userId: String,
    val key: String,
    val value: String,
    val serverSeq: Long = 0,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val localVersion: Int = 0
)

// Local-only tables below. Never leave the device.

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val userId: String,
    val displayName: String,
    val birthYear: Int,
    val sex: String,
    val heightCm: Int,
    val weightKg: Double,
    val activityFactor: Double
)

@Entity(tableName = "food_cache")
data class FoodCacheEntity(
    @PrimaryKey val cacheKey: String,
    val source: String,
    val sourceId: String,
    val name: String,
    val per100gJson: String,
    val cachedAt: Long
)

@Entity(tableName = "exercise_library")
data class ExerciseLibraryEntity(
    @PrimaryKey val exerciseId: String,
    val name: String,
    val muscleGroup: String,
    val equipment: String
)

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val entityType: String,
    val highWaterSeq: Long = 0,
    val lastSyncAt: Long = 0
)

@Entity(tableName = "household_cache")
data class HouseholdCacheEntity(
    @PrimaryKey val id: Int = 1,
    val householdId: String,
    val name: String,
    val membersJson: String,
    val settingsJson: String,
    val cachedAt: Long
)
