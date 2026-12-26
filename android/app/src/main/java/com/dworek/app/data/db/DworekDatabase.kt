package com.dworek.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TargetEntity::class,
        DiaryEntryEntity::class,
        WorkoutSessionEntity::class,
        SettingEntity::class,
        ProfileEntity::class,
        FoodCacheEntity::class,
        ExerciseLibraryEntity::class,
        SyncStateEntity::class,
        HouseholdCacheEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class DworekDatabase : RoomDatabase() {
    abstract fun diaryDao(): DiaryDao
    abstract fun targetDao(): TargetDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun settingDao(): SettingDao
    abstract fun syncStateDao(): SyncStateDao
    abstract fun profileDao(): ProfileDao
    abstract fun householdCacheDao(): HouseholdCacheDao
    abstract fun foodCacheDao(): FoodCacheDao
}

// Migration 1->2: add localVersion column to all four synced tables.
// localVersion guards markSynced against clearing isDirty on rows that
// were modified locally while a push was in flight (Devin BUG_0003).
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE targets ADD COLUMN localVersion INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN localVersion INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE workout_sessions ADD COLUMN localVersion INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE settings ADD COLUMN localVersion INTEGER NOT NULL DEFAULT 0")
    }
}
