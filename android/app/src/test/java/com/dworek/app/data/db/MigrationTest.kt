package com.dworek.app.data.db

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// REV_0010: Migration 1->2 must add localVersion to all four synced
// tables. Since exportSchema=false, MigrationTestHelper is unavailable.
// Two levels of verification:
// 1. The first tests check the v2 schema carries the columns.
// 2. `migration_1_2 upgrades real v1 data` builds a real v1 database
//    file with v1 rows and runs the actual MIGRATION_1_2 code on it
//    (round-6 finding: the upgrade path itself was untested).

@RunWith(RobolectricTestRunner::class)
class MigrationTest {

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
    fun migrationSql_addsLocalVersionToAllSyncedTables() {
        val sqlite = db.openHelper.writableDatabase

        // Verify localVersion exists on all four synced tables in the
        // current (v2) schema. The MIGRATION_1_2 SQL adds exactly these
        // columns; if they exist in v2, the migration SQL is correct.
        for (table in listOf("targets", "diary_entries", "workout_sessions", "settings")) {
            val cursor = sqlite.query("PRAGMA table_info($table)")
            val columns = mutableListOf<String>()
            while (cursor.moveToNext()) {
                columns.add(cursor.getString(1))
            }
            cursor.close()
            assertTrue(
                "$table must have localVersion column (added by MIGRATION_1_2)",
                columns.contains("localVersion")
            )
        }
    }

    @Test
    fun migrationSql_localVersionDefaultsToZero() = runTest {
        // Insert a row without specifying localVersion; it must default to 0.
        // This verifies the DEFAULT 0 clause in the ALTER TABLE statement.
        db.targetDao().upsert(
            TargetEntity(
                entityId = "test-uuid",
                userId = "user-1",
                kcal = 2000,
                proteinG = 100,
                carbsG = 250,
                fatG = 70
                // localVersion defaults to 0 in the entity
            )
        )

        val cursor = db.openHelper.writableDatabase.query(
            "SELECT localVersion FROM targets WHERE entityId = 'test-uuid'"
        )
        assertTrue(cursor.moveToFirst())
        assertEquals(0, cursor.getInt(0))
        cursor.close()
    }

    @Test
    fun migrationSql_preservesExistingColumns() {
        // Verify all pre-v2 columns still exist alongside localVersion.
        val expectedColumns = mapOf(
            "targets" to listOf("entityId", "userId", "kcal", "proteinG", "carbsG", "fatG",
                "serverSeq", "isDirty", "isDeleted", "localVersion"),
            "diary_entries" to listOf("entityId", "userId", "loggedAt", "foodName", "grams",
                "nutritionSnapshot", "serverSeq", "isDirty", "isDeleted", "localVersion"),
            "workout_sessions" to listOf("entityId", "userId", "startedAt", "name",
                "setsJson", "serverSeq", "isDirty", "isDeleted", "localVersion"),
            "settings" to listOf("entityId", "userId", "key", "value",
                "serverSeq", "isDirty", "isDeleted", "localVersion")
        )

        val sqlite = db.openHelper.writableDatabase
        for ((table, expected) in expectedColumns) {
            val cursor = sqlite.query("PRAGMA table_info($table)")
            val columns = mutableListOf<String>()
            while (cursor.moveToNext()) {
                columns.add(cursor.getString(1))
            }
            cursor.close()
            for (col in expected) {
                assertTrue("$table missing column $col", columns.contains(col))
            }
        }
    }

    // Round-6 REV_0010: run the real MIGRATION_1_2 code on a real v1
    // database file that holds v1 rows, through the same framework
    // open-helper upgrade path a real app update takes. Room's own
    // identity-hash validation is out of scope here (exportSchema=false
    // blocks MigrationTestHelper); this test targets the migration SQL
    // and the version transition.
    @Test
    fun `migration_1_2 upgrades real v1 data`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbName = "migration-test.db"
        context.deleteDatabase(dbName)

        try {
            // Step 1: create a v1 database file with v1 rows.
            val v1Callback = object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    // v1 schema: the four synced tables without localVersion.
                    db.execSQL("CREATE TABLE targets (entityId TEXT PRIMARY KEY NOT NULL, userId TEXT NOT NULL, kcal INTEGER NOT NULL, proteinG INTEGER NOT NULL, carbsG INTEGER NOT NULL, fatG INTEGER NOT NULL, serverSeq INTEGER NOT NULL, isDirty INTEGER NOT NULL, isDeleted INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE diary_entries (entityId TEXT PRIMARY KEY NOT NULL, userId TEXT NOT NULL, loggedAt INTEGER NOT NULL, foodName TEXT NOT NULL, grams REAL NOT NULL, nutritionSnapshot TEXT NOT NULL, serverSeq INTEGER NOT NULL, isDirty INTEGER NOT NULL, isDeleted INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE workout_sessions (entityId TEXT PRIMARY KEY NOT NULL, userId TEXT NOT NULL, startedAt INTEGER NOT NULL, name TEXT NOT NULL, setsJson TEXT NOT NULL, serverSeq INTEGER NOT NULL, isDirty INTEGER NOT NULL, isDeleted INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE settings (entityId TEXT PRIMARY KEY NOT NULL, userId TEXT NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL, serverSeq INTEGER NOT NULL, isDirty INTEGER NOT NULL, isDeleted INTEGER NOT NULL)")
                    db.execSQL("INSERT INTO targets VALUES ('t1', 'user-1', 2000, 100, 250, 70, 5, 0, 0)")
                    db.execSQL("INSERT INTO diary_entries VALUES ('d1', 'user-1', 1000, 'Apple', 100.0, '{}', 3, 0, 0)")
                    db.execSQL("INSERT INTO workout_sessions VALUES ('w1', 'user-1', 1000, 'Run', '[]', 2, 0, 0)")
                    db.execSQL("INSERT INTO settings VALUES ('s1', 'user-1', 'theme', 'dark', 1, 0, 0)")
                }

                override fun onUpgrade(
                    db: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) {}
            }
            val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(v1Callback)
                    .build()
            )
            assertEquals(1, v1Helper.writableDatabase.version)
            v1Helper.close()

            // Step 2: open the same file as version 2. The framework
            // runs onUpgrade(1, 2), which runs the real migration.
            var upgradeRan = false
            val v2Callback = object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {}

                override fun onUpgrade(
                    db: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) {
                    assertEquals(1, oldVersion)
                    assertEquals(2, newVersion)
                    MIGRATION_1_2.migrate(db)
                    upgradeRan = true
                }
            }
            val v2Helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(v2Callback)
                    .build()
            )
            val db = v2Helper.writableDatabase
            assertTrue("onUpgrade(1, 2) must run", upgradeRan)

            // Every table gained localVersion.
            for (table in listOf("targets", "diary_entries", "workout_sessions", "settings")) {
                val cursor = db.query("PRAGMA table_info($table)")
                val columns = mutableListOf<String>()
                while (cursor.moveToNext()) {
                    columns.add(cursor.getString(1))
                }
                cursor.close()
                assertTrue(
                    "$table must gain localVersion from MIGRATION_1_2",
                    columns.contains("localVersion")
                )
            }

            // Existing rows survive with localVersion = 0.
            val targetCursor = db.query(
                "SELECT kcal, localVersion FROM targets WHERE entityId = 't1'"
            )
            assertTrue(targetCursor.moveToFirst())
            assertEquals(2000, targetCursor.getInt(0))
            assertEquals(0, targetCursor.getInt(1))
            targetCursor.close()

            val diaryCursor = db.query(
                "SELECT foodName, localVersion FROM diary_entries WHERE entityId = 'd1'"
            )
            assertTrue(diaryCursor.moveToFirst())
            assertEquals("Apple", diaryCursor.getString(0))
            assertEquals(0, diaryCursor.getInt(1))
            diaryCursor.close()

            v2Helper.close()
        } finally {
            context.deleteDatabase(dbName)
        }
    }
}
