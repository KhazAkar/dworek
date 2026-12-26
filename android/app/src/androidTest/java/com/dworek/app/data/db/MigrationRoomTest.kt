package com.dworek.app.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Round-8 REVIEWER_0005: exercise Room's own upgrade path, not a
// standalone helper. MigrationTestHelper creates a real v1 database
// from the exported 1.json schema, runs MIGRATION_1_2 through Room's
// migration machinery, and validates the resulting schema against the
// current entities (identity hash check included).
//
// 1.json is a reconstructed historical schema: v1 was never exported
// (exportSchema was false), so it is derived from 2.json by removing
// the localVersion column from the four synced tables. Its identity
// hash is a dummy; Room overwrites it during the upgrade.
// Instrumented on-device: MigrationTestHelper requires an
// Instrumentation, and the JVM path cannot run Room migrations here
// (see lode/quirks-and-gotchas/android-compose-ui-tests.md).

@RunWith(AndroidJUnit4::class)
class MigrationRoomTest {

    private val TEST_DB = "migration-room-test"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        DworekDatabase::class.java
    )

    @Test
    fun migrate1To2_preservesDataAndAddsLocalVersion() {
        // GIVEN a v1 database with rows in the synced tables.
        helper.createDatabase(TEST_DB, 1).apply {
            execSQL(
                "INSERT INTO targets (entityId, userId, kcal, proteinG, carbsG, fatG, " +
                    "serverSeq, isDirty, isDeleted) " +
                    "VALUES ('t1', 'user-1', 2000, 100, 250, 70, 5, 0, 0)"
            )
            execSQL(
                "INSERT INTO diary_entries (entityId, userId, loggedAt, foodName, grams, " +
                    "nutritionSnapshot, serverSeq, isDirty, isDeleted) " +
                    "VALUES ('d1', 'user-1', 1000, 'Apple', 100.0, '{}', 3, 0, 0)"
            )
            close()
        }

        // WHEN Room runs the 1->2 upgrade through its own machinery.
        val db = helper.runMigrationsAndValidate(TEST_DB, 2, true, MIGRATION_1_2)
        helper.closeWhenFinished(db)

        // THEN existing rows survive and every synced table gained
        // localVersion with value 0.
        db.query("SELECT kcal, localVersion FROM targets WHERE entityId = 't1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(2000, c.getInt(0))
            assertEquals(0, c.getInt(1))
        }
        db.query(
            "SELECT foodName, localVersion FROM diary_entries WHERE entityId = 'd1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Apple", c.getString(0))
            assertEquals(0, c.getInt(1))
        }
        for (table in listOf("targets", "diary_entries", "workout_sessions", "settings")) {
            db.query("PRAGMA table_info($table)").use { c ->
                val columns = mutableListOf<String>()
                while (c.moveToNext()) {
                    columns.add(c.getString(1))
                }
                assertTrue("$table must have localVersion after Room upgrade",
                    columns.contains("localVersion"))
            }
        }
    }
}
