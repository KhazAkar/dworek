package com.dworek.app.ui.screens

import androidx.test.core.app.ApplicationProvider
import com.dworek.app.data.db.DiaryDao
import com.dworek.app.data.db.DiaryEntryEntity
import com.dworek.app.data.db.FoodCacheDao
import com.dworek.app.data.db.FoodCacheEntity
import com.dworek.app.data.repository.DiaryRepository
import com.dworek.app.data.repository.FoodCacheRepository
import com.dworek.app.di.AuthStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Round-6 REV_0007: numeric boundary tests for AddFoodViewModel.save.
// Pattern follows SetupViewModelTest: real AuthStore and real
// repositories over fake DAOs, test-controlled main dispatcher.

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AddFoodViewModelTest {

    private lateinit var authStore: AuthStore
    private lateinit var diaryDao: FakeDiaryDao
    private lateinit var foodCacheDao: FakeFoodCacheDao
    private lateinit var viewModel: AddFoodViewModel
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        authStore = AuthStore(context)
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
        Dispatchers.resetMain()
        authStore.clear()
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

    // Fills the form with valid input. Tests then break one field.
    private fun fillValidForm() {
        viewModel.onNameChange("Apple")
        viewModel.onGramsChange("100")
        viewModel.onKcalChange("52")
        viewModel.onProteinChange("0.3")
        viewModel.onCarbsChange("14")
        viewModel.onFatChange("0.2")
        viewModel.onFiberChange("2.4")
    }

    private fun authenticate() {
        authStore.authToken = "tok"
        authStore.userId = "user-1"
    }

    @Test
    fun `save with blank name shows error`() = runTest(testDispatcher) {
        fillValidForm()
        viewModel.onNameChange(" ")

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Food name is required", viewModel.uiState.value.error)
        assertTrue(diaryDao.store.isEmpty())
    }

    @Test
    fun `save with zero grams shows error`() = runTest(testDispatcher) {
        fillValidForm()
        viewModel.onGramsChange("0")

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Grams must be a positive number", viewModel.uiState.value.error)
        assertTrue(diaryDao.store.isEmpty())
    }

    @Test
    fun `save with negative grams shows error`() = runTest(testDispatcher) {
        fillValidForm()
        viewModel.onGramsChange("-5")

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Grams must be a positive number", viewModel.uiState.value.error)
        assertTrue(diaryDao.store.isEmpty())
    }

    @Test
    fun `save with non-numeric grams shows error`() = runTest(testDispatcher) {
        fillValidForm()
        viewModel.onGramsChange("abc")

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Grams must be a positive number", viewModel.uiState.value.error)
        assertTrue(diaryDao.store.isEmpty())
    }

    @Test
    fun `save with empty kcal shows error`() = runTest(testDispatcher) {
        fillValidForm()
        viewModel.onKcalChange("")

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            "kcal per 100g must be a non-negative number",
            viewModel.uiState.value.error
        )
        assertTrue(diaryDao.store.isEmpty())
    }

    @Test
    fun `save with negative kcal shows error`() = runTest(testDispatcher) {
        fillValidForm()
        viewModel.onKcalChange("-1")

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            "kcal per 100g must be a non-negative number",
            viewModel.uiState.value.error
        )
        assertTrue(diaryDao.store.isEmpty())
    }

    @Test
    fun `save with negative protein shows error`() = runTest(testDispatcher) {
        fillValidForm()
        viewModel.onProteinChange("-1")

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Protein must be a non-negative number", viewModel.uiState.value.error)
        assertTrue(diaryDao.store.isEmpty())
    }

    @Test
    fun `save with non-numeric carbs shows error`() = runTest(testDispatcher) {
        fillValidForm()
        viewModel.onCarbsChange("abc")

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Carbs must be a non-negative number", viewModel.uiState.value.error)
        assertTrue(diaryDao.store.isEmpty())
    }

    @Test
    fun `save with zero kcal and blank macros is valid`() = runTest(testDispatcher) {
        authenticate()
        viewModel.onNameChange("Water")
        viewModel.onGramsChange("250")
        viewModel.onKcalChange("0")
        // Macro fields stay blank: blank is valid input.

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(1, diaryDao.store.size)
    }

    @Test
    fun `save with comma decimal separator is valid`() = runTest(testDispatcher) {
        authenticate()
        fillValidForm()
        viewModel.onGramsChange("12,5")

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isSaved)
        val entry = diaryDao.store.values.first()
        assertEquals(12.5, entry.grams, 0.001)
    }

    @Test
    fun `save without auth shows not authenticated`() = runTest(testDispatcher) {
        fillValidForm()
        // authStore is cleared in setUp: no user ID.

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Not authenticated", viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isSaving)
        assertTrue(diaryDao.store.isEmpty())
    }

    @Test
    fun `save with valid input logs entry and caches food`() = runTest(testDispatcher) {
        authenticate()
        fillValidForm()

        viewModel.save()
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isSaved)
        val entry = diaryDao.store.values.first()
        assertEquals("Apple", entry.foodName)
        assertEquals(100.0, entry.grams, 0.001)
        assertEquals("user-1", entry.userId)
        assertTrue(entry.isDirty)
        assertEquals(1, entry.localVersion)
        assertEquals(1, foodCacheDao.store.size)
    }
}
