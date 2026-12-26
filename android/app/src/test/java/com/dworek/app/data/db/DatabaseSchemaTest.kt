package com.dworek.app.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// V5: GIVEN the database is created, WHEN inspected, THEN all nine tables
// exist with the specified columns. Derived from ADR-2026-12-20-003.

@RunWith(RobolectricTestRunner::class)
class DatabaseSchemaTest {

    private lateinit var db: DworekDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, DworekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `all nine tables exist`() {
        val tables = db.openHelper.readableDatabase
            .query("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name")
            .let { cursor ->
                val names = mutableListOf<String>()
                while (cursor.moveToNext()) {
                    names.add(cursor.getString(0))
                }
                cursor.close()
                names
            }

        val expected = setOf(
            "targets", "diary_entries", "workout_sessions", "settings",
            "profiles", "food_cache", "exercise_library", "sync_state",
            "household_cache"
        )
        assertTrue("Missing tables: ${expected - tables.toSet()}",
            tables.toSet().containsAll(expected))
    }

    @Test
    fun `synced tables have sync metadata columns`() {
        val syncedTables = listOf("targets", "diary_entries", "workout_sessions", "settings")
        for (table in syncedTables) {
            val columns = db.openHelper.readableDatabase
                .query("PRAGMA table_info($table)")
                .let { cursor ->
                    val names = mutableListOf<String>()
                    while (cursor.moveToNext()) {
                        names.add(cursor.getString(1)) // column name is index 1
                    }
                    cursor.close()
                    names
                }
            assertTrue("$table missing serverSeq", columns.contains("serverSeq"))
            assertTrue("$table missing isDirty", columns.contains("isDirty"))
            assertTrue("$table missing isDeleted", columns.contains("isDeleted"))
            assertTrue("$table missing entityId", columns.contains("entityId"))
            assertTrue("$table missing localVersion", columns.contains("localVersion"))
        }
    }

    @Test
    fun `daos are accessible`() {
        assertNotNull(db.diaryDao())
        assertNotNull(db.targetDao())
        assertNotNull(db.workoutDao())
        assertNotNull(db.settingDao())
        assertNotNull(db.syncStateDao())
        assertNotNull(db.profileDao())
        assertNotNull(db.householdCacheDao())
        assertNotNull(db.foodCacheDao())
    }
}
