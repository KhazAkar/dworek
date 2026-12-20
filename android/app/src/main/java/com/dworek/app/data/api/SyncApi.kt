package com.dworek.app.data.api

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.android.Android
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

// Ktor client for the sync protocol (ADR-2026-12-20-001).
// Timeouts are bounded per code standards: 30s connect, 30s read, 60s total.

class SyncApi(
    private val baseUrl: String,
    private val tokenProvider: () -> String?,
    private val engine: HttpClientEngine = Android.create()
) : SyncClient {
    private val client = HttpClient(engine) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
        install(Logging) {
            level = LogLevel.INFO
        }
        defaultRequest {
            url(baseUrl)
            header("User-Agent", "Dworek/0.1.0 (Android; com.dworek.app; sync-client)")
            tokenProvider()?.let { token ->
                header("Authorization", "Bearer $token")
            }
        }
        // Total request deadline (fixes REVIEW_0006, restored after debugging).
        install(io.ktor.client.plugins.HttpTimeout) {
            requestTimeoutMillis = 60_000
            connectTimeoutMillis = 30_000
            socketTimeoutMillis = 30_000
        }
    }

    override suspend fun claimInvite(inviteCode: String): Result<AuthResponse> =
        safeCall {
            val response = client.post("/api/v1/auth/token") {
                contentType(ContentType.Application.Json)
                setBody(AuthRequest(inviteCode))
            }
            expectSuccess(response)
            response.body<AuthResponse>()
        }

    override suspend fun pull(entityType: String, since: Long): Result<PullResponse> =
        safeCall {
            val response = client.get("/api/v1/sync/$entityType?since=$since")
            expectSuccess(response)
            response.body<PullResponse>()
        }

    override suspend fun push(entityType: String, entities: List<PushEntityDto>): Result<PushResponse> =
        safeCall {
            val response = client.post("/api/v1/sync/$entityType") {
                contentType(ContentType.Application.Json)
                setBody(PushRequest(entities))
            }
            expectSuccess(response)
            response.body<PushResponse>()
        }

    override suspend fun getHome(): Result<HomeResponse> =
        safeCall {
            val response = client.get("/api/v1/home")
            expectSuccess(response)
            response.body<HomeResponse>()
        }

    override suspend fun applyHomeSetting(key: String, value: String): Result<Unit> =
        safeCall {
            val response = client.post("/api/v1/home/apply") {
                contentType(ContentType.Application.Json)
                setBody(HomeApplyRequest(key, value))
            }
            expectSuccess(response)
        }

    // Wraps a suspend API call in Result, converting HTTP errors to ApiException.
    // Uses try-catch instead of runCatching for proper suspend function support.
    private suspend fun <T> safeCall(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: ApiException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun expectSuccess(response: HttpResponse) {
        if (!response.status.isSuccess()) {
            val error = try {
                response.body<ErrorResponse>()
            } catch (e: Exception) {
                ErrorResponse("HTTP ${response.status.value}")
            }
            throw ApiException(response.status.value, error.error)
        }
    }
}

class ApiException(val statusCode: Int, message: String) : Exception(message)
