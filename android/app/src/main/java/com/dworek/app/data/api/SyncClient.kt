package com.dworek.app.data.api

// Abstraction over the sync API. ViewModels and SyncWorker depend on
// this interface, not the concrete Ktor client. Enables pure-fake
// testing without HTTP or dispatcher concerns.

interface SyncClient {
    suspend fun claimInvite(inviteCode: String): Result<AuthResponse>
    suspend fun pull(entityType: String, since: Long): Result<PullResponse>
    suspend fun push(entityType: String, entities: List<PushEntityDto>): Result<PushResponse>
    suspend fun getHome(): Result<HomeResponse>
    suspend fun applyHomeSetting(key: String, value: String): Result<Unit>
}
