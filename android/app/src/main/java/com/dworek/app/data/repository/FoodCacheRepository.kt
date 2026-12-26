package com.dworek.app.data.repository

import com.dworek.app.data.db.FoodCacheDao
import com.dworek.app.data.db.FoodCacheEntity
import com.dworek.app.data.model.NutritionSnapshot

// Food cache repository per ADR-2026-12-20-006.
// Local-only. Populated from OFF, Tandoor, or custom entry.
// Cache key format: "<source>:<source_id>" (e.g. "off:5900951000012").

class FoodCacheRepository(
    private val foodCacheDao: FoodCacheDao
) {
    suspend fun getByKey(cacheKey: String): FoodCacheEntity? =
        foodCacheDao.getByKey(cacheKey)

    suspend fun searchByName(query: String): List<FoodCacheEntity> =
        foodCacheDao.searchByName(query)

    suspend fun getRecent(limit: Int = 10): List<FoodCacheEntity> =
        foodCacheDao.observeRecent(limit)

    suspend fun upsert(
        cacheKey: String,
        source: String,
        sourceId: String,
        name: String,
        per100g: NutritionSnapshot
    ) {
        foodCacheDao.upsert(
            FoodCacheEntity(
                cacheKey = cacheKey,
                source = source,
                sourceId = sourceId,
                name = name,
                per100gJson = NutritionSnapshot.toJson(per100g),
                cachedAt = System.currentTimeMillis()
            )
        )
    }

    fun parsePer100g(entity: FoodCacheEntity): NutritionSnapshot =
        NutritionSnapshot.fromJson(entity.per100gJson)
}
