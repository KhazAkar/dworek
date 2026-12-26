package com.dworek.app.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.dworek.app.data.api.SyncApi
import com.dworek.app.data.db.*
import com.dworek.app.data.model.NutritionSnapshot
import com.dworek.app.data.repository.DiaryRepository
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Tests derived from ADR-2026-12-20-003 Verification block (sync items)
// and ADR-2026-12-20-001 (sync protocol).

@RunWith(RobolectricTestRunner::class)
class SyncWorkerTest {

    private lateinit var db: DworekDatabase
    private lateinit var mockServer: MockWebServer
    private lateinit var syncApi: SyncApi
    private lateinit var context: android.content.Context

    // Valid full NutritionSnapshot JSON (all required macro fields present).
    private fun snapshotJson(kcal: Double): String = NutritionSnapshot.toJson(
        NutritionSnapshot(
            kcal = kcal, proteinG = 10.0, carbsG = 20.0, fatG = 5.0, fiberG = 3.0
        )
    )

    // Valid DiarySyncPayload JSON for mock pull responses (BUG_0002 format).
    private fun diaryPayloadJson(foodName: String, grams: Double, kcal: Double): String {
        val snapshot = NutritionSnapshot(
            kcal = kcal, proteinG = 10.0, carbsG = 20.0, fatG = 5.0, fiberG = 3.0
        )
        // Build the JSON manually to match DiarySyncPayload field names.
        val nutritionJson = NutritionSnapshot.toJson(snapshot)
        return """{"food_name":"$foodName","grams":$grams,"logged_at":1000,"nutrition":$nutritionJson}"""
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, DworekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        mockServer = MockWebServer()
        mockServer.start()
        syncApi = SyncApi(
            baseUrl = mockServer.url("/").toString().removeSuffix("/"),
            tokenProvider = { "test-token" }
        )
    }

    @After
    fun tearDown() {
        db.close()
        mockServer.shutdown()
    }

    private fun createWorker(runAttemptCount: Int = 0): SyncWorker {
        return TestListenableWorkerBuilder<SyncWorker>(context)
            .setRunAttemptCount(runAttemptCount)
            .setWorkerFactory(object : androidx.work.WorkerFactory() {
                override fun createWorker(
                    appContext: android.content.Context,
                    workerClassName: String,
                    workerParameters: androidx.work.WorkerParameters
                ): ListenableWorker {
                    return SyncWorker(
                        appContext, workerParameters, syncApi,
                        db.diaryDao(), db.targetDao(), db.workoutDao(),
                        db.settingDao(), db.syncStateDao(), db.householdCacheDao(),
                        DiaryRepository(db.diaryDao(), db.foodCacheDao())
                    )
                }
            })
            .build() as SyncWorker
    }

    // Helper: enqueue standard empty responses for targets/workouts/settings/home
    private fun enqueueEmptyRemaining() {
        repeat(3) {
            mockServer.enqueue(MockResponse().setResponseCode(200)
                .setBody("""{"entities":[],"high_water_seq":0}""")
                .addHeader("Content-Type", "application/json"))
        }
        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"household_id":"h1","name":"Home","members":[],"settings":[]}""")
            .addHeader("Content-Type", "application/json"))
    }

    // V6: GIVEN a diary entry created locally, WHEN saved, THEN is_dirty=true, server_seq=0.
    @Test
    fun `locally created diary entry is dirty with seq zero`() = runBlocking {
        val entry = DiaryEntryEntity(
            entityId = "test-uuid-1",
            userId = "user-1",
            loggedAt = System.currentTimeMillis(),
            foodName = "Chicken",
            grams = 150.0,
            nutritionSnapshot = snapshotJson(250.0),
            isDirty = true
        )
        db.diaryDao().upsert(entry)

        val saved = db.diaryDao().getById("test-uuid-1")
        assertNotNull(saved)
        assertTrue(saved!!.isDirty)
        assertEquals(0L, saved.serverSeq)
    }

    // V7: GIVEN dirty rows, WHEN SyncWorker runs, THEN pushed and marked clean.
    @Test
    fun `dirty rows are pushed and marked synced`() = runBlocking {
        db.diaryDao().upsert(DiaryEntryEntity(
            entityId = "dirty-1", userId = "user-1",
            loggedAt = 1000L, foodName = "Rice", grams = 200.0,
            nutritionSnapshot = snapshotJson(300.0), isDirty = true, localVersion = 1
        ))

        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"assigned":[{"entity_id":"dirty-1","seq":1}],"high_water_seq":1}""")
            .addHeader("Content-Type", "application/json"))
        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"entities":[],"high_water_seq":1}""")
            .addHeader("Content-Type", "application/json"))
        enqueueEmptyRemaining()

        val worker = createWorker()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        val entry = db.diaryDao().getById("dirty-1")
        assertFalse(entry!!.isDirty)
        assertEquals(1L, entry.serverSeq)
    }

    // BUG_0003 regression (REV_0008 round 3): genuine concurrent mid-push
    // edit. A wrapping SyncClient edits the row during the push() call,
    // simulating a user edit while sync is in flight. The version guard
    // must prevent markSynced from clearing the new dirty flag.
    @Test
    fun `row edited during push stays dirty`() = runBlocking {
        db.diaryDao().upsert(DiaryEntryEntity(
            entityId = "race-1", userId = "user-1",
            loggedAt = 1000L, foodName = "Rice", grams = 200.0,
            nutritionSnapshot = snapshotJson(300.0), isDirty = true, localVersion = 1
        ))

        // Wrap the real SyncApi: when push() is called for diary, edit the
        // row BEFORE returning the response. This simulates the user saving
        // an edit while the network request is in flight.
        val editingSyncApi = object : com.dworek.app.data.api.SyncClient {
            override suspend fun claimInvite(inviteCode: String) =
                syncApi.claimInvite(inviteCode)
            override suspend fun pull(entityType: String, since: Long) =
                syncApi.pull(entityType, since)
            override suspend fun push(
                entityType: String,
                entities: List<com.dworek.app.data.api.PushEntityDto>
            ): Result<com.dworek.app.data.api.PushResponse> {
                // Simulate concurrent edit: increment localVersion and
                // change data while the push is "in flight".
                if (entityType == "diary") {
                    val existing = db.diaryDao().getById("race-1")
                    if (existing != null) {
                        db.diaryDao().upsert(existing.copy(
                            foodName = "Rice edited mid-push",
                            grams = 300.0,
                            nutritionSnapshot = snapshotJson(450.0),
                            isDirty = true,
                            localVersion = existing.localVersion + 1
                        ))
                    }
                }
                return syncApi.push(entityType, entities)
            }
            override suspend fun getHome() = syncApi.getHome()
            override suspend fun applyHomeSetting(key: String, value: String) =
                syncApi.applyHomeSetting(key, value)
        }

        // Enqueue mock responses: push succeeds, pull returns empty.
        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"assigned":[{"entity_id":"race-1","seq":1}],"high_water_seq":1}""")
            .addHeader("Content-Type", "application/json"))
        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"entities":[],"high_water_seq":1}""")
            .addHeader("Content-Type", "application/json"))
        enqueueEmptyRemaining()

        // Build worker with the editing SyncClient.
        val worker = TestListenableWorkerBuilder<SyncWorker>(context)
            .setWorkerFactory(object : androidx.work.WorkerFactory() {
                override fun createWorker(
                    appContext: android.content.Context,
                    workerClassName: String,
                    workerParameters: androidx.work.WorkerParameters
                ): ListenableWorker {
                    return SyncWorker(
                        appContext, workerParameters, editingSyncApi,
                        db.diaryDao(), db.targetDao(), db.workoutDao(),
                        db.settingDao(), db.syncStateDao(), db.householdCacheDao(),
                        DiaryRepository(db.diaryDao(), db.foodCacheDao())
                    )
                }
            })
            .build() as SyncWorker

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)

        // The row was edited during push (localVersion 1 -> 2). The version
        // guard must have prevented markSynced from clearing dirty.
        val entry = db.diaryDao().getById("race-1")!!
        assertTrue("dirty must survive concurrent edit during push", entry.isDirty)
        assertEquals("Rice edited mid-push", entry.foodName)
        assertEquals(2, entry.localVersion)
        // serverSeq must NOT have been updated (version mismatch).
        assertEquals(0L, entry.serverSeq)
    }

    // V8: GIVEN server has newer entries, WHEN pull, THEN new rows appear.
    @Test
    fun `pulled new entries appear in local db`() = runBlocking {
        val payload = diaryPayloadJson("Partner meal", 150.0, 400.0)
        val escapedPayload = payload.replace("\\", "\\\\").replace("\"", "\\\"")
        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"entities":[{"seq":1,"entity_id":"new-1","user_id":"partner-1","data":"$escapedPayload","updated_at":"2026-12-20T00:00:00Z"}],"high_water_seq":1}""")
            .addHeader("Content-Type", "application/json"))
        enqueueEmptyRemaining()

        val worker = createWorker()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        val entry = db.diaryDao().getById("new-1")
        assertNotNull(entry)
        assertEquals(1L, entry!!.serverSeq)
        assertFalse(entry.isDirty)
        // BUG_0002: full display fields preserved from payload.
        assertEquals("Partner meal", entry.foodName)
        assertEquals(150.0, entry.grams, 0.01)
    }

    // V9: GIVEN a pulled tombstone, WHEN processed, THEN local row marked deleted.
    @Test
    fun `pulled tombstone marks local row deleted`() = runBlocking {
        db.diaryDao().upsert(DiaryEntryEntity(
            entityId = "tomb-1", userId = "user-1",
            loggedAt = 1000L, foodName = "Bread", grams = 50.0,
            nutritionSnapshot = snapshotJson(120.0),
            serverSeq = 1, isDirty = false, isDeleted = false
        ))

        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"entities":[{"seq":2,"entity_id":"tomb-1","user_id":"user-1","data":"{\"_deleted\":true}","updated_at":"2026-12-20T00:00:00Z"}],"high_water_seq":2}""")
            .addHeader("Content-Type", "application/json"))
        enqueueEmptyRemaining()

        val worker = createWorker()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        val entry = db.diaryDao().getById("tomb-1")
        assertTrue(entry!!.isDeleted)
        assertEquals(2L, entry.serverSeq)
    }

    // V12: GIVEN server error, WHEN SyncWorker runs, THEN retry/failure not crash.
    @Test
    fun `server error causes retry not crash`() = runBlocking {
        mockServer.enqueue(MockResponse().setResponseCode(500)
            .setBody("""{"error":"internal"}"""))

        val worker = createWorker()
        val result = worker.doWork()

        assertTrue(
            result is ListenableWorker.Result.Retry ||
            result is ListenableWorker.Result.Failure
        )
    }

    // Round-2 BUG_0001: server-newer version updates ALL fields.
    @Test
    fun `server newer version updates all fields`() = runBlocking {
        db.diaryDao().upsert(DiaryEntryEntity(
            entityId = "edit-1", userId = "user-1",
            loggedAt = 1000L, foodName = "Old Food", grams = 100.0,
            nutritionSnapshot = snapshotJson(100.0),
            serverSeq = 1, isDirty = false
        ))

        val payload = diaryPayloadJson("New Food", 250.0, 500.0)
        val escapedPayload = payload.replace("\\", "\\\\").replace("\"", "\\\"")
        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"entities":[{"seq":2,"entity_id":"edit-1","user_id":"user-1","data":"$escapedPayload","updated_at":"2026-12-20T00:00:00Z"}],"high_water_seq":2}""")
            .addHeader("Content-Type", "application/json"))
        enqueueEmptyRemaining()

        val worker = createWorker()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        val entry = db.diaryDao().getById("edit-1")!!
        assertEquals("New Food", entry.foodName)
        assertEquals(250.0, entry.grams, 0.01)
        assertEquals(2L, entry.serverSeq)
    }

    // Round-2 REVIEW_0004: retry is bounded by runAttemptCount.
    // Round-6 REV_0009: test the bound itself, not only attempt 0.
    @Test
    fun `retry is bounded to three attempts`() = runBlocking {
        repeat(10) {
            mockServer.enqueue(MockResponse().setResponseCode(500)
                .setBody("""{"error":"internal"}"""))
        }

        // Attempt 2: the guard has not fired yet, the run retries.
        val workerAttempt2 = createWorker(runAttemptCount = 2)
        val resultRetry = workerAttempt2.doWork()
        assertTrue("attempt 2 should retry", resultRetry is ListenableWorker.Result.Retry)

        // Attempt 3: the bound is reached. The worker fails before any
        // network call, so the request count does not grow.
        val requestsBefore = mockServer.requestCount
        val workerAttempt3 = createWorker(runAttemptCount = 3)
        val resultFailure = workerAttempt3.doWork()
        assertTrue("attempt 3 should fail", resultFailure is ListenableWorker.Result.Failure)
        assertEquals("bound must fail before network", requestsBefore, mockServer.requestCount)
    }

    // Round-4 BUG_0003: server restore resets local seq metadata.
    @Test
    fun `server restore gap resets local seq metadata`() = runBlocking {
        db.diaryDao().upsert(DiaryEntryEntity(
            entityId = "old-1", userId = "user-1",
            loggedAt = 1000L, foodName = "Old", grams = 100.0,
            nutritionSnapshot = snapshotJson(100.0),
            serverSeq = 500, isDirty = false, isDeleted = false
        ))
        db.syncStateDao().upsert(SyncStateEntity("diary", highWaterSeq = 500))

        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"entities":[],"high_water_seq":5}""")
            .addHeader("Content-Type", "application/json"))
        enqueueEmptyRemaining()

        val worker = createWorker()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)

        val entry = db.diaryDao().getById("old-1")
        assertEquals(0L, entry!!.serverSeq)

        val state = db.syncStateDao().get("diary")
        assertEquals(0L, state!!.highWaterSeq)
    }

    // REV_0001 (round 3): valid JSON with wrong shape for DiarySyncPayload
    // must count as a parse failure. The cursor must NOT advance past it,
    // so the bad data can be re-fetched after a fix.
    @Test
    fun `payload decode failure prevents cursor advancement`() = runBlocking {
        // Pull returns a diary entry with valid JSON but missing required
        // DiarySyncPayload fields (no food_name, grams, logged_at, nutrition).
        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"entities":[{"seq":1,"entity_id":"bad-1","user_id":"partner-1","data":"{\"kcal\":400}","updated_at":"2026-12-20T00:00:00Z"}],"high_water_seq":1}""")
            .addHeader("Content-Type", "application/json"))

        val worker = createWorker()
        val result = worker.doWork()

        // SyncParseException is thrown, causing Result.retry().
        assertTrue("decode failure should cause retry",
            result is ListenableWorker.Result.Retry ||
            result is ListenableWorker.Result.Failure)

        // Cursor must NOT have advanced past the bad payload.
        val state = db.syncStateDao().get("diary")
        assertTrue("cursor must not advance past decode failure",
            state == null || state.highWaterSeq == 0L)

        // The bad entry must NOT have been stored.
        assertNull(db.diaryDao().getById("bad-1"))
    }

    // BUG_0002 (round 4): a food named "_deleted" must NOT be treated as
    // a tombstone. The old string-match detection false-positived on food
    // names containing that text. Tombstone detection is now done by the
    // caller's JSON parsing, not by string matching in fromSyncPayload.
    @Test
    fun `food named _deleted is not treated as tombstone`() = runBlocking {
        val payload = diaryPayloadJson("_deleted", 100.0, 200.0)
        val escapedPayload = payload.replace("\\", "\\\\").replace("\"", "\\\"")
        mockServer.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"entities":[{"seq":1,"entity_id":"food-1","user_id":"partner-1","data":"$escapedPayload","updated_at":"2026-12-20T00:00:00Z"}],"high_water_seq":1}""")
            .addHeader("Content-Type", "application/json"))
        enqueueEmptyRemaining()

        val worker = createWorker()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        val entry = db.diaryDao().getById("food-1")
        assertNotNull("entry with food name _deleted must be stored", entry)
        assertEquals("_deleted", entry!!.foodName)
        assertFalse("must not be marked as deleted", entry.isDeleted)
    }
}
