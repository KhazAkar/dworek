package com.dworek.app.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dworek.app.data.db.DiaryDao
import com.dworek.app.data.db.DiaryEntryEntity
import com.dworek.app.data.db.FoodCacheDao
import com.dworek.app.data.db.FoodCacheEntity
import com.dworek.app.data.db.TargetDao
import com.dworek.app.data.db.TargetEntity
import com.dworek.app.data.model.NutritionSnapshot
import com.dworek.app.data.repository.DiaryRepository
import com.dworek.app.data.repository.TargetRepository
import com.dworek.app.di.AuthStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Round-7: on-device UI rendering tests for TodayScreen, derived from
// the ADR-2026-12-20-006 Verification block. Instrumented because JVM
// Compose tests are blocked in this project (see
// lode/quirks-and-gotchas/android-compose-ui-tests.md).
// Test-basis gap: the macros ring arcs are Canvas drawArc with no
// semantics, so ring fill percentages are not assertable; the
// observable center text is asserted instead.

@RunWith(AndroidJUnit4::class)
class TodayScreenTest {

    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var authStore: AuthStore
    private lateinit var diaryDao: FakeDiaryDao
    private lateinit var targetDao: FakeTargetDao
    private lateinit var foodCacheDao: FakeFoodCacheDao
    private lateinit var viewModel: TodayViewModel

    // Round-8 BUG_0001: on-device tests must never erase real credentials.
    // Save the existing values in setUp and restore them in tearDown.
    private var savedToken: String? = null
    private var savedUserId: String? = null
    private var savedHouseholdId: String? = null

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        authStore = AuthStore(context)
        savedToken = authStore.authToken
        savedUserId = authStore.userId
        savedHouseholdId = authStore.householdId
        authStore.clear()
        authStore.authToken = "tok"
        authStore.userId = "user-1"
        diaryDao = FakeDiaryDao()
        targetDao = FakeTargetDao()
        foodCacheDao = FakeFoodCacheDao()
        viewModel = TodayViewModel(
            DiaryRepository(diaryDao, foodCacheDao),
            TargetRepository(targetDao),
            authStore
        )
    }

    @After
    fun tearDown() {
        // putString(key, null) removes the key, so these three calls
        // restore the exact prior state whether or not the user was
        // signed in before the test ran.
        authStore.authToken = savedToken
        authStore.userId = savedUserId
        authStore.householdId = savedHouseholdId
    }

    private class FakeDiaryDao : DiaryDao {
        val store = mutableMapOf<String, DiaryEntryEntity>()

        override fun observeAll(): Flow<List<DiaryEntryEntity>> = flowOf(store.values.toList())

        override fun observeForDay(
            userId: String,
            startMillis: Long,
            endMillis: Long
        ): Flow<List<DiaryEntryEntity>> = flowOf(
            store.values.filter {
                it.userId == userId && it.loggedAt >= startMillis && it.loggedAt < endMillis
            }
        )

        override suspend fun getDirty(limit: Int): List<DiaryEntryEntity> =
            store.values.filter { it.isDirty }.take(limit)

        override suspend fun getById(entityId: String): DiaryEntryEntity? = store[entityId]

        override suspend fun upsert(entry: DiaryEntryEntity) {
            store[entry.entityId] = entry
        }

        override suspend fun upsertAll(entries: List<DiaryEntryEntity>) {
            entries.forEach { store[it.entityId] = it }
        }

        override suspend fun markSynced(entityId: String, seq: Long, expectedVersion: Int) {}

        override suspend fun resetServerSeq() {}
    }

    private class FakeTargetDao : TargetDao {
        var stored: TargetEntity? = null

        override fun observeForUser(userId: String): Flow<TargetEntity?> = flowOf(stored)
        override suspend fun getForUser(userId: String): TargetEntity? = stored
        override suspend fun deleteById(entityId: String) {
            if (stored?.entityId == entityId) stored = null
        }
        override suspend fun replaceLegacyTarget(legacyEntityId: String, newTarget: TargetEntity) {
            if (stored?.entityId == legacyEntityId) stored = null
            stored = newTarget
        }
        override suspend fun getDirty(limit: Int): List<TargetEntity> = emptyList()
        override suspend fun upsert(target: TargetEntity) { stored = target }
        override suspend fun upsertAll(targets: List<TargetEntity>) {}
        override suspend fun markSynced(entityId: String, seq: Long, expectedVersion: Int) {}
        override suspend fun resetServerSeq() {}
    }

    private class FakeFoodCacheDao : FoodCacheDao {
        val store = mutableMapOf<String, FoodCacheEntity>()

        override suspend fun getByKey(cacheKey: String): FoodCacheEntity? = store[cacheKey]
        override suspend fun searchByName(query: String): List<FoodCacheEntity> =
            store.values.filter { it.name.contains(query) }
        override suspend fun observeRecent(limit: Int): List<FoodCacheEntity> =
            store.values.take(limit)
        override suspend fun upsert(entry: FoodCacheEntity) {
            store[entry.cacheKey] = entry
        }
    }

    // ADR-006 Verification: GIVEN no targets set, WHEN Today screen opens,
    // THEN a "Set targets in Setup" prompt is shown instead of the ring.
    @Test
    fun todayScreen_showsSetTargetsPrompt_whenNoTargets() {
        composeRule.setContent { TodayScreen(viewModel = viewModel) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Set targets in Setup").assertIsDisplayed()
        composeRule.onNodeWithText("kcal left").assertDoesNotExist()
    }

    // ADR-006 Verification: GIVEN targets set and a diary entry logged
    // today, WHEN Today screen renders, THEN the ring center text and the
    // entry row are shown. Ring arc fill is not semantics-exposed
    // (test-basis gap, see file header).
    @Test
    fun todayScreen_showsRingCenterAndEntryRows_whenDataExists() {
        targetDao.stored = TargetEntity(
            entityId = "t1",
            userId = "user-1",
            kcal = 2000,
            proteinG = 100,
            carbsG = 250,
            fatG = 70
        )
        diaryDao.store["e1"] = DiaryEntryEntity(
            entityId = "e1",
            userId = "user-1",
            loggedAt = System.currentTimeMillis(),
            foodName = "Apple",
            grams = 100.0,
            nutritionSnapshot = NutritionSnapshot.toJson(
                NutritionSnapshot(
                    kcal = 52.0, proteinG = 0.3, carbsG = 14.0, fatG = 0.2, fiberG = 2.4
                )
            ),
            isDirty = false
        )

        composeRule.setContent { TodayScreen(viewModel = viewModel) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("kcal left").assertIsDisplayed()
        composeRule.onNodeWithText("1948").assertIsDisplayed()
        composeRule.onNodeWithText("Apple").assertIsDisplayed()
        composeRule.onNodeWithText("100g").assertIsDisplayed()
        composeRule.onNodeWithText("52 kcal").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add food").assertIsDisplayed()
        composeRule.onNodeWithText("Set targets in Setup").assertDoesNotExist()
    }
}
