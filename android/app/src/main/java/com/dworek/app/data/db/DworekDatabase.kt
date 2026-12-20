package com.dworek.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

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
    version = 1,
    exportSchema = false
)
abstract class DworekDatabase : RoomDatabase() {
    abstract fun diaryDao(): DiaryDao
    abstract fun targetDao(): TargetDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun settingDao(): SettingDao
    abstract fun syncStateDao(): SyncStateDao
    abstract fun profileDao(): ProfileDao
    abstract fun householdCacheDao(): HouseholdCacheDao
}
