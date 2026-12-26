package com.dworek.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dworek.app.data.db.DiaryEntryEntity
import com.dworek.app.data.db.DworekDatabase
import com.dworek.app.data.model.NutritionSnapshot
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Tests derived from ADR-2026-12-20-006 Verification block.
// Uses in-memory Room database via Robolectric.

@RunWith(RobolectricTestRunner::class)
class DiaryRepositoryTest {

    private lateinit var db: DworekDatabase
    private lateinit var repository: DiaryRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, DworekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = DiaryRepository(db.diaryDao(), db.foodCacheDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private val samplePer100g = NutritionSnapshot(
        kcal = 200.0,
        proteinG = 10.0,
        carbsG = 20.0,
        fatG = 5.0,
        fiberG = 3.0,
        sodiumMg = 100.0
    )

    // V11: GIVEN a diary entry created locally, WHEN the repository saves it,
    // THEN is_dirty=true, server_seq=0.
    @Test
    fun `logFood sets isDirty true and serverSeq 0`() = runTest {
        val entry = repository.logFood(
            userId = "user-1",
            foodName = "Chicken breast",
            grams = 150.0,
            per100g = samplePer100g
        )

        assertTrue(entry.isDirty)
        assertEquals(0L, entry.serverSeq)
        assertFalse(entry.isDeleted)
    }

    // V4: GIVEN per-100g (200 kcal, 10P), WHEN logFood(grams=150),
    // THEN snapshot has kcal=300, protein_g=15.
    @Test
    fun `logFood computes correct snapshot from per100g`() = runTest {
        val entry = repository.logFood(
            userId = "user-1",
            foodName = "Chicken breast",
            grams = 150.0,
            per100g = samplePer100g
        )

        val snapshot = NutritionSnapshot.fromJson(entry.nutritionSnapshot)
        assertEquals(300.0, snapshot.kcal, 0.01)
        assertEquals(15.0, snapshot.proteinG, 0.01)
        assertEquals(30.0, snapshot.carbsG, 0.01)
        assertEquals(7.5, snapshot.fatG, 0.01)
    }

    // V5: GIVEN a diary entry logged, WHEN the food cache entry is edited,
    // THEN the diary entry snapshot is unchanged (D7 immutability).
    @Test
    fun `diary snapshot is immutable after food cache edit`() = runTest {
        val entry = repository.logFood(
            userId = "user-1",
            foodName = "Chicken breast",
            grams = 150.0,
            per100g = samplePer100g,
            cacheKey = "custom:test-1"
        )
        val originalSnapshot = entry.nutritionSnapshot

        // Edit the food cache entry with different macros.
        val editedPer100g = NutritionSnapshot(
            kcal = 999.0, proteinG = 99.0, carbsG = 99.0, fatG = 99.0, fiberG = 99.0
        )
        db.foodCacheDao().upsert(
            com.dworek.app.data.db.FoodCacheEntity(
                cacheKey = "custom:test-1",
                source = "custom",
                sourceId = "test-1",
                name = "Chicken breast",
                per100gJson = NutritionSnapshot.toJson(editedPer100g),
                cachedAt = System.currentTimeMillis()
            )
        )

        // The diary entry snapshot must be unchanged.
        val retrieved = repository.getById(entry.entityId)!!
        assertEquals(originalSnapshot, retrieved.nutritionSnapshot)
    }

    // V6: GIVEN a diary entry, WHEN updateEntry changes grams,
    // THEN a new snapshot is computed and is_dirty=true.
    @Test
    fun `updateEntry recomputes snapshot and marks dirty`() = runTest {
        val entry = repository.logFood(
            userId = "user-1",
            foodName = "Rice",
            grams = 100.0,
            per100g = samplePer100g
        )

        val updated = repository.updateEntry(entry.entityId, "Rice", 200.0, samplePer100g)!!

        assertTrue(updated.isDirty)
        val snapshot = NutritionSnapshot.fromJson(updated.nutritionSnapshot)
        assertEquals(400.0, snapshot.kcal, 0.01) // 200g * 200kcal/100g
        assertEquals(200.0, updated.grams, 0.01)
    }

    // V7: GIVEN a diary entry, WHEN deleteEntry is called,
    // THEN is_deleted=true, is_dirty=true (tombstone for sync).
    @Test
    fun `deleteEntry sets tombstone flags`() = runTest {
        val entry = repository.logFood(
            userId = "user-1",
            foodName = "Apple",
            grams = 100.0,
            per100g = samplePer100g
        )

        repository.deleteEntry(entry.entityId)

        val deleted = repository.getById(entry.entityId)!!
        assertTrue(deleted.isDeleted)
        assertTrue(deleted.isDirty)
    }

    // V8: GIVEN entries logged yesterday and today,
    // WHEN observeToday is called, THEN only today's entries are returned.
    @Test
    fun `observeToday filters by day boundary`() = runTest {
        // Use the repository's own day boundary calculation (local midnight,
        // DST-safe) instead of UTC modulo (fixes Devin REV_0009).
        val startOfToday = repository.startOfTodayMillis()
        val yesterday = startOfToday - 1000

        // Log an entry "yesterday" by directly inserting with old timestamp.
        db.diaryDao().upsert(
            DiaryEntryEntity(
                entityId = "old-entry",
                userId = "user-1",
                loggedAt = yesterday,
                foodName = "Yesterday food",
                grams = 100.0,
                nutritionSnapshot = NutritionSnapshot.toJson(samplePer100g),
                isDirty = false
            )
        )

        // Log an entry today via repository.
        repository.logFood(
            userId = "user-1",
            foodName = "Today food",
            grams = 100.0,
            per100g = samplePer100g
        )

        val todayEntries = repository.observeToday("user-1", startOfToday).first()

        assertEquals(1, todayEntries.size)
        assertEquals("Today food", todayEntries[0].foodName)
    }

    // Round-6 REV_0008: exact day-boundary values (BVA). The DAO query
    // is loggedAt >= startMillis AND loggedAt < endMillis.
    @Test
    fun `observeToday lower day boundary is inclusive`() = runTest {
        val startOfToday = repository.startOfTodayMillis()
        insertEntryAt("before-start", startOfToday - 1)
        insertEntryAt("at-start", startOfToday)

        val entries = repository.observeToday("user-1", startOfToday).first()

        assertEquals(listOf("at-start"), entries.map { it.foodName })
    }

    @Test
    fun `observeToday upper day boundary is exclusive`() = runTest {
        val startOfToday = repository.startOfTodayMillis()
        val endOfToday = repository.endOfDayMillis(startOfToday)
        insertEntryAt("at-end-minus-1", endOfToday - 1)
        insertEntryAt("at-end", endOfToday)

        val entries = repository.observeToday("user-1", startOfToday).first()

        assertEquals(listOf("at-end-minus-1"), entries.map { it.foodName })
    }

    // Direct DAO insert at an exact timestamp (logFood uses now).
    private suspend fun insertEntryAt(foodName: String, loggedAt: Long) {
        db.diaryDao().upsert(
            DiaryEntryEntity(
                entityId = "boundary-$foodName",
                userId = "user-1",
                loggedAt = loggedAt,
                foodName = foodName,
                grams = 100.0,
                nutritionSnapshot = NutritionSnapshot.toJson(samplePer100g),
                isDirty = false
            )
        )
    }

    // V9: GIVEN two entries where one has sodium=null,
    // WHEN day totals computed, THEN total sodium is null (no partial sum).
    @Test
    fun `day totals null micro when any entry has null`() = runTest {
        val startOfToday = repository.startOfTodayMillis()

        // Entry 1: has sodium.
        repository.logFood(
            userId = "user-1",
            foodName = "Food A",
            grams = 100.0,
            per100g = NutritionSnapshot(
                kcal = 100.0, proteinG = 5.0, carbsG = 10.0, fatG = 2.0, fiberG = 1.0,
                sodiumMg = 150.0
            )
        )

        // Entry 2: no sodium (null).
        repository.logFood(
            userId = "user-1",
            foodName = "Food B",
            grams = 100.0,
            per100g = NutritionSnapshot(
                kcal = 200.0, proteinG = 10.0, carbsG = 20.0, fatG = 4.0, fiberG = 2.0
                // sodiumMg = null (default)
            )
        )

        val totals = repository.observeDayTotals("user-1", startOfToday).first()

        assertEquals(300.0, totals.kcal, 0.01)
        assertNull("sodium should be null when any entry lacks it", totals.sodiumMg)
    }

    // V9 positive: all entries have sodium, total is summed.
    @Test
    fun `day totals sums micros when all entries have them`() = runTest {
        val startOfToday = repository.startOfTodayMillis()

        repository.logFood(
            userId = "user-1",
            foodName = "Food A",
            grams = 100.0,
            per100g = NutritionSnapshot(
                kcal = 100.0, proteinG = 5.0, carbsG = 10.0, fatG = 2.0, fiberG = 1.0,
                sodiumMg = 150.0
            )
        )
        repository.logFood(
            userId = "user-1",
            foodName = "Food B",
            grams = 100.0,
            per100g = NutritionSnapshot(
                kcal = 200.0, proteinG = 10.0, carbsG = 20.0, fatG = 4.0, fiberG = 2.0,
                sodiumMg = 250.0
            )
        )

        val totals = repository.observeDayTotals("user-1", startOfToday).first()

        assertEquals(300.0, totals.kcal, 0.01)
        assertEquals(400.0, totals.sodiumMg!!, 0.01)
    }

    // V10: GIVEN a custom food entry saved, WHEN save completes,
    // THEN food_cache row exists with source="custom" and diary entry exists.
    @Test
    fun `logFood with cacheKey upserts food cache`() = runTest {
        repository.logFood(
            userId = "user-1",
            foodName = "Custom food",
            grams = 100.0,
            per100g = samplePer100g,
            cacheKey = "custom:abc-123"
        )

        val cached = db.foodCacheDao().getByKey("custom:abc-123")
        assertNotNull(cached)
        assertEquals("custom", cached!!.source)
        assertEquals("abc-123", cached.sourceId)
        assertEquals("Custom food", cached.name)
    }

    // deleteEntry on non-existent ID is a no-op (no crash).
    @Test
    fun `deleteEntry on missing ID does not crash`() = runTest {
        repository.deleteEntry("non-existent-id")
        // No exception = pass.
    }

    // updateEntry on non-existent ID returns null.
    @Test
    fun `updateEntry on missing ID returns null`() = runTest {
        val result = repository.updateEntry("non-existent-id", "Food", 100.0, samplePer100g)
        assertNull(result)
    }

    // REV_0008 (round 2): genuine partial failure - the food cache upsert
    // throws, but the diary entry (primary data) must still be stored.
    // Uses a FailingFoodCacheDao that throws on upsert.
    @Test
    fun `logFood survives cache insert failure`() = runTest {
        val failingCacheDao = object : com.dworek.app.data.db.FoodCacheDao {
            override suspend fun getByKey(cacheKey: String) = null
            override suspend fun searchByName(query: String) = emptyList<com.dworek.app.data.db.FoodCacheEntity>()
            override suspend fun observeRecent(limit: Int) = emptyList<com.dworek.app.data.db.FoodCacheEntity>()
            override suspend fun upsert(entry: com.dworek.app.data.db.FoodCacheEntity) {
                throw RuntimeException("Simulated cache write failure")
            }
        }
        val repoWithFailingCache = DiaryRepository(db.diaryDao(), failingCacheDao)

        // logFood will throw when the cache upsert fails. The diary entry
        // is already stored at that point (it is upserted first).
        try {
            repoWithFailingCache.logFood(
                userId = "user-1",
                foodName = "Partial failure food",
                grams = 100.0,
                per100g = samplePer100g,
                cacheKey = "custom:failing"
            )
            fail("Expected cache upsert to throw")
        } catch (e: RuntimeException) {
            // Expected: cache write failed.
        }

        // The diary entry must still exist - it was upserted before the
        // cache write was attempted. This is the partial-failure guarantee:
        // primary data survives secondary data failure.
        val entries = db.diaryDao().observeForDay(
            "user-1", 0L, Long.MAX_VALUE
        ).first()
        assertTrue(
            "diary entry must survive cache failure",
            entries.any { it.foodName == "Partial failure food" }
        )
        // Cache entry must NOT exist.
        assertNull(db.foodCacheDao().getByKey("custom:failing"))
    }

    // logFood without cacheKey skips the cache write entirely.
    @Test
    fun `logFood without cacheKey still creates diary entry`() = runTest {
        val entry = repository.logFood(
            userId = "user-1",
            foodName = "No cache food",
            grams = 100.0,
            per100g = samplePer100g,
            cacheKey = null
        )

        val saved = repository.getById(entry.entityId)
        assertNotNull("diary entry must exist without cache", saved)
        assertEquals("No cache food", saved!!.foodName)
    }

    // REV_0005 boundary (round 5 REVIEWER_0006): observeForDay is bounded at
    // 200 rows per day. At the cap, all 200 entries are returned.
    @Test
    fun `observeToday returns all 200 entries at the daily cap`() = runTest {
        val startOfToday = repository.startOfTodayMillis()
        insertDayEntries(startOfToday, 200)

        val entries = repository.observeToday("user-1", startOfToday).first()

        assertEquals(200, entries.size)
    }

    // REV_0005 boundary (round 5 REVIEWER_0006): one past the cap, the query
    // returns exactly 200, newest first - the oldest entry is left out.
    @Test
    fun `observeToday caps at 200 entries when day has 201`() = runTest {
        val startOfToday = repository.startOfTodayMillis()
        insertDayEntries(startOfToday, 201)

        val entries = repository.observeToday("user-1", startOfToday).first()

        assertEquals(200, entries.size)
        assertEquals("Food 200", entries.first().foodName)
        assertEquals("Food 1", entries.last().foodName)
    }

    // Inserts count entries inside the current day via direct DAO upsert,
    // oldest first (logFood would also write the food cache each time).
    private suspend fun insertDayEntries(startOfToday: Long, count: Int) {
        for (i in 0 until count) {
            db.diaryDao().upsert(
                DiaryEntryEntity(
                    entityId = "cap-entry-$i",
                    userId = "user-1",
                    loggedAt = startOfToday + i * 1000L,
                    foodName = "Food $i",
                    grams = 100.0,
                    nutritionSnapshot = NutritionSnapshot.toJson(samplePer100g),
                    isDirty = false
                )
            )
        }
    }

    // Round-7 REV_0008: DST day lengths with a hardcoded oracle. The round-6
    // boundary tests derive expectations from endOfDayMillis itself, so a
    // fixed-86400000 regression would pass them. Transition days verified
    // against the tz database (Europe/Warsaw): 2026-03-29 = 23h (82800s),
    // 2026-10-25 = 25h (90000s), normal day = 86400s.

    @Test
    fun `endOfDayMillis spring DST day is 23 hours`() {
        val original = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Warsaw"))
        try {
            val start = localMidnight(2026, Calendar.MARCH, 29)

            val end = repository.endOfDayMillis(start)

            assertEquals(23 * 3600 * 1000L, end - start)
            assertEquals(30, dayOfMonth(end))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `endOfDayMillis autumn DST day is 25 hours`() {
        val original = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Warsaw"))
        try {
            val start = localMidnight(2026, Calendar.OCTOBER, 25)

            val end = repository.endOfDayMillis(start)

            assertEquals(25 * 3600 * 1000L, end - start)
            assertEquals(26, dayOfMonth(end))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    // Local midnight in the default timezone for the given date.
    private fun localMidnight(year: Int, month: Int, day: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(year, month, day, 0, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun dayOfMonth(millis: Long): Int {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        return cal.get(Calendar.DAY_OF_MONTH)
    }
}
