package com.dworek.app.data.repository

import com.dworek.app.data.db.TargetDao
import com.dworek.app.data.db.TargetEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

// Target repository per ADR-2026-12-20-006.
// One target row per user (v1: single target set).
// Manual entry is a permanent settings surface; Phase 7 AI writes here too.

class TargetRepository(
    private val targetDao: TargetDao
) {
    fun observeTargets(userId: String): Flow<TargetEntity?> =
        targetDao.observeForUser(userId)

    suspend fun setTargets(
        userId: String,
        kcal: Int,
        proteinG: Int,
        carbsG: Int,
        fatG: Int
    ) {
        // Reuse the existing entity ID when a target row already exists
        // for this user; otherwise generate a fresh UUID. The server
        // rejects non-UUID entity IDs on push (fixes Devin BUG_0001:
        // "target-$userId" was rejected, blocking all target sync).
        val existing = targetDao.getForUser(userId)
        val hasValidUuid = existing != null && isValidUuid(existing.entityId)
        val entityId = if (hasValidUuid) existing!!.entityId else UUID.randomUUID().toString()
        val newVersion = (existing?.localVersion ?: 0) + 1

        val newTarget = TargetEntity(
            entityId = entityId,
            userId = userId,
            kcal = kcal,
            proteinG = proteinG,
            carbsG = carbsG,
            fatG = fatG,
            serverSeq = existing?.serverSeq ?: 0,
            isDirty = true,
            isDeleted = false,
            localVersion = newVersion
        )

        if (existing != null && !hasValidUuid) {
            // BUG_0003 (round 3+4): legacy row with non-UUID ID. The server
            // never accepted it, so it was never synced. Replace atomically
            // in a transaction - a crash between delete and insert would
            // otherwise erase the user's targets (round 4 finding).
            targetDao.replaceLegacyTarget(existing.entityId, newTarget)
        } else {
            targetDao.upsert(newTarget)
        }
    }

    // Server validates entity_id as UUID on push. Pre-fix rows used
    // "target-$userId" which is rejected. Check format before reusing.
    private fun isValidUuid(id: String): Boolean =
        try {
            UUID.fromString(id)
            true
        } catch (e: IllegalArgumentException) {
            false
        }
}
