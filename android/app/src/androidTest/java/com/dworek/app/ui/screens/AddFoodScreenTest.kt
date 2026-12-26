package com.dworek.app.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dworek.app.data.db.DiaryDao
import com.dworek.app.data.db.DiaryEntryEntity
import com.dworek.app.data.db.FoodCacheDao
import com.dworek.app.data.db.FoodCacheEntity
import com.dworek.app.data.repository.DiaryRepository
import com.dworek.app.data.repository.FoodCacheRepository
import com.dworek.app.di.AuthStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Round-7: on-device UI rendering tests for AddFoodScreen, derived from
// the ADR-2026-12-20-006 Verification block (custom entry form cases).
// Instrumented because JVM Compose tests are blocked in this project
// (see lode/quirks-and-gotchas/android-compose-ui-tests.md).

@RunWith(AndroidJUnit4::class)
class AddFoodScreenTest {

    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var authStore: AuthStore
    private lateinit var diaryDao: FakeDiaryDao
    private lateinit var foodCacheDao: FakeFoodCacheDao
    private lateinit var viewModel: AddFoodViewModel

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
        diaryDao = FakeDiaryDao()
        foodCacheDao = FakeFoodCacheDao()
        viewModel = AddFoodViewModel(
            DiaryRepository(diaryDao, foodCacheDao),
            FoodCacheRepository(foodCacheDao),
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

    // ADR-006 Verification: the custom entry form validates input and
    // shows the error. Blank name is the first validation rule.
    @Test
    fun addFoodScreen_showsError_forBlankName() {
        composeRule.setContent { AddFoodScreen(viewModel = viewModel) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Add food").assertIsDisplayed()
        composeRule.onNodeWithText("Log food").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Food name is required").assertExists()
    }

    // ADR-006 Verification: GIVEN a custom food entry saved via
    // AddFoodScreen, WHEN the save completes, THEN a food_cache row and
    // a diary entry exist. Driven through the UI: type, click, assert.
    @Test
    fun addFoodScreen_savesEntry_throughTheUi() {
        authStore.authToken = "tok"
        authStore.userId = "user-1"
        var navigatedBack = false

        composeRule.setContent {
            AddFoodScreen(
                onNavigateBack = { navigatedBack = true },
                viewModel = viewModel
            )
        }
        composeRule.waitForIdle()

        // Field order: name, grams, kcal, protein, carbs, fat, fiber.
        // Grams keeps its default "100"; macros stay blank (valid).
        composeRule.onAllNodes(hasSetTextAction())[0].performScrollTo().performTextInput("Apple")
        composeRule.onAllNodes(hasSetTextAction())[2].performScrollTo().performTextInput("52")
        composeRule.onNodeWithText("Log food").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue("save should navigate back", navigatedBack)
        assertEquals(1, diaryDao.store.size)
        assertEquals("Apple", diaryDao.store.values.first().foodName)
        assertEquals(1, foodCacheDao.store.size)
    }
}
