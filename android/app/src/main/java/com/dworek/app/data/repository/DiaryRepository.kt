package com.dworek.app.data.repository

import com.dworek.app.data.db.DiaryDao
import com.dworek.app.data.db.DiaryEntryEntity
import com.dworek.app.data.db.FoodCacheDao
import com.dworek.app.data.db.FoodCacheEntity
import com.dworek.app.data.model.DayTotals
import com.dworek.app.data.model.NutritionSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Calendar
import java.util.UUID

// Diary repository per ADR-2026-12-20-006.
// All writes set isDirty=true, serverSeq=0 and increment localVersion.
// Snapshot is computed once at log time and never changes (D7).

// Full diary entry payload for sync (fixes Devin BUG_0002: previously
// only the nutrition snapshot was pushed, losing food name, grams, and
// timestamp on the partner's device).
@Serializable
data class DiarySyncPayload(
    @SerialName("food_name") val foodName: String,
    val grams: Double,
    @SerialName("logged_at") val loggedAt: Long,
    val nutrition: NutritionSnapshot
)

class DiaryRepository(
    private val diaryDao: DiaryDao,
    private val foodCacheDao: FoodCacheDao
) {
    // encodeDefaults = true: nested NutritionSnapshot null micros are written
    // as explicit nulls on the wire too, matching the Room storage format
    // (ADR-006 one JSON shape). Found during round-5 fix review.
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun logFood(
        userId: String,
        foodName: String,
        grams: Double,
        per100g: NutritionSnapshot,
        cacheKey: String? = null
    ): DiaryEntryEntity {
        val snapshot = NutritionSnapshot.scalePer100g(per100g, grams)
        val entry = DiaryEntryEntity(
            entityId = UUID.randomUUID().toString(),
            userId = userId,
            loggedAt = System.currentTimeMillis(),
            foodName = foodName,
            grams = grams,
            nutritionSnapshot = NutritionSnapshot.toJson(snapshot),
            serverSeq = 0,
            isDirty = true,
            isDeleted = false,
            localVersion = 1
        )
        diaryDao.upsert(entry)

        // Upsert food cache for future quick-add (if cacheKey provided).
        if (cacheKey != null) {
            val parts = cacheKey.split(":", limit = 2)
            foodCacheDao.upsert(
                FoodCacheEntity(
                    cacheKey = cacheKey,
                    source = parts.getOrElse(0) { "custom" },
                    sourceId = parts.getOrElse(1) { "" },
                    name = foodName,
                    per100gJson = NutritionSnapshot.toJson(per100g),
                    cachedAt = System.currentTimeMillis()
                )
            )
        }

        return entry
    }

    suspend fun updateEntry(
        entityId: String,
        foodName: String,
        grams: Double,
        per100g: NutritionSnapshot
    ): DiaryEntryEntity? {
        val existing = diaryDao.getById(entityId) ?: return null
        val snapshot = NutritionSnapshot.scalePer100g(per100g, grams)
        val updated = existing.copy(
            foodName = foodName,
            grams = grams,
            nutritionSnapshot = NutritionSnapshot.toJson(snapshot),
            isDirty = true,
            localVersion = existing.localVersion + 1
        )
        diaryDao.upsert(updated)
        return updated
    }

    suspend fun deleteEntry(entityId: String) {
        val existing = diaryDao.getById(entityId) ?: return
        diaryDao.upsert(
            existing.copy(
                isDeleted = true,
                isDirty = true,
                localVersion = existing.localVersion + 1
            )
        )
    }

    suspend fun getById(entityId: String): DiaryEntryEntity? =
        diaryDao.getById(entityId)

    // Serialize a diary entry for sync push. Includes all display fields
    // so the partner device can render the entry correctly (BUG_0002).
    fun toSyncPayload(entry: DiaryEntryEntity): String {
        val snapshot = NutritionSnapshot.fromJson(entry.nutritionSnapshot)
        return json.encodeToString(DiarySyncPayload.serializer(), DiarySyncPayload(
            foodName = entry.foodName,
            grams = entry.grams,
            loggedAt = entry.loggedAt,
            nutrition = snapshot
        ))
    }

    // Parse a pulled sync payload back into entity fields.
    // Only called for non-tombstone payloads - the caller (SyncWorker)
    // detects tombstones via proper JSON parsing before calling this.
    // Throws IllegalArgumentException for valid JSON with wrong shape
    // (missing required fields) so the caller can count it as a parse
    // failure and avoid advancing the cursor past bad data (REV_0001).
    //
    // BUG_0002 (round 4): previously used data.contains("\"_deleted\"")
    // for tombstone detection, which false-positived on food names
    // containing that text. Tombstone detection now lives entirely in
    // the caller's JSON parsing.
    fun fromSyncPayload(data: String): DiarySyncPayload {
        return try {
            json.decodeFromString<DiarySyncPayload>(data)
        } catch (e: Exception) {
            throw IllegalArgumentException("Diary payload decode failed: ${e.message}", e)
        }
    }

    fun observeToday(userId: String, startOfDayMillis: Long): Flow<List<DiaryEntryEntity>> =
        diaryDao.observeForDay(userId, startOfDayMillis, endOfDayMillis(startOfDayMillis))

    fun observeDayTotals(userId: String, startOfDayMillis: Long): Flow<DayTotals> =
        observeToday(userId, startOfDayMillis).map { entries ->
            if (entries.isEmpty()) return@map DayTotals()

            // First entry initializes the accumulator (its micros may be null =
            // "no data" for that food, which is correct). Subsequent entries
            // sum macros and null-out micros when either side is null (D6).
            val first = NutritionSnapshot.fromJson(entries[0].nutritionSnapshot)
            entries.drop(1).fold(toDayTotals(first)) { acc, entry ->
                val snap = NutritionSnapshot.fromJson(entry.nutritionSnapshot)
                accumulate(acc, snap)
            }
        }

    // DST-safe end of day: use Calendar to find the next local midnight
    // instead of adding 86400000ms (fixes Devin BUG_0009: 23/25-hour days
    // on DST transition days).
    fun endOfDayMillis(startOfDayMillis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = startOfDayMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    // Start of the current local calendar day.
    fun startOfTodayMillis(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun toDayTotals(snap: NutritionSnapshot): DayTotals =
        DayTotals(
            kcal = snap.kcal,
            proteinG = snap.proteinG,
            carbsG = snap.carbsG,
            fatG = snap.fatG,
            fiberG = snap.fiberG,
            sodiumMg = snap.sodiumMg,
            potassiumMg = snap.potassiumMg,
            ironMg = snap.ironMg,
            calciumMg = snap.calciumMg,
            magnesiumMg = snap.magnesiumMg,
            zincMg = snap.zincMg,
            vitaminDUg = snap.vitaminDUg,
            vitaminB12Ug = snap.vitaminB12Ug,
            folateUg = snap.folateUg
        )

    // Micros: null if ANY contributing entry has null (no partial sums, D6).
    private fun accumulate(acc: DayTotals, snap: NutritionSnapshot): DayTotals =
        DayTotals(
            kcal = acc.kcal + snap.kcal,
            proteinG = acc.proteinG + snap.proteinG,
            carbsG = acc.carbsG + snap.carbsG,
            fatG = acc.fatG + snap.fatG,
            fiberG = acc.fiberG + snap.fiberG,
            sodiumMg = sumMicro(acc.sodiumMg, snap.sodiumMg),
            potassiumMg = sumMicro(acc.potassiumMg, snap.potassiumMg),
            ironMg = sumMicro(acc.ironMg, snap.ironMg),
            calciumMg = sumMicro(acc.calciumMg, snap.calciumMg),
            magnesiumMg = sumMicro(acc.magnesiumMg, snap.magnesiumMg),
            zincMg = sumMicro(acc.zincMg, snap.zincMg),
            vitaminDUg = sumMicro(acc.vitaminDUg, snap.vitaminDUg),
            vitaminB12Ug = sumMicro(acc.vitaminB12Ug, snap.vitaminB12Ug),
            folateUg = sumMicro(acc.folateUg, snap.folateUg)
        )

    private fun sumMicro(acc: Double?, value: Double?): Double? =
        if (acc == null || value == null) null else acc + value
}
