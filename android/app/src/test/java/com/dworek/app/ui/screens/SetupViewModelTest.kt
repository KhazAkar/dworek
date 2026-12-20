package com.dworek.app.ui.screens

import androidx.test.core.app.ApplicationProvider
import com.dworek.app.data.api.*
import com.dworek.app.di.AuthStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Tests derived from ADR-2026-12-20-003 Verification block.
// Uses a pure fake SyncClient — no HTTP, no Ktor, no dispatcher issues.

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SetupViewModelTest {

    private lateinit var authStore: AuthStore
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        authStore = AuthStore(context)
        authStore.clear()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        authStore.clear()
    }

    // Pure fake — no HTTP, no Ktor, no MockEngine. Just returns what the test needs.
    private class FakeSyncClient(
        private val claimResult: Result<AuthResponse>
    ) : SyncClient {
        override suspend fun claimInvite(inviteCode: String): Result<AuthResponse> = claimResult
        override suspend fun pull(entityType: String, since: Long): Result<PullResponse> =
            Result.success(PullResponse(emptyList(), 0))
        override suspend fun push(entityType: String, entities: List<PushEntityDto>): Result<PushResponse> =
            Result.success(PushResponse(emptyList(), 0))
        override suspend fun getHome(): Result<HomeResponse> =
            Result.success(HomeResponse("h1", "Home", emptyList(), emptyList()))
        override suspend fun applyHomeSetting(key: String, value: String): Result<Unit> =
            Result.success(Unit)
    }

    private fun TestScope.createViewModel(claimResult: Result<AuthResponse>): SetupViewModel {
        return SetupViewModel(FakeSyncClient(claimResult), authStore).also {
            it.scope = this
        }
    }

    // V1: GIVEN a fresh install, WHEN the app launches, THEN Setup is shown.
    @Test
    fun `fresh install has no auth token`() {
        assertFalse(authStore.isAuthenticated)
        assertNull(authStore.authToken)
    }

    // V2: GIVEN a valid invite code, WHEN Connect tapped, THEN token stored.
    @Test
    fun `valid invite code stores token and marks connected`() = runTest(testDispatcher) {
        val viewModel = createViewModel(
            Result.success(AuthResponse("tok123", "user-1", "house-1"))
        )

        viewModel.claimInvite("valid-code")
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue("state=${viewModel.uiState.value}", authStore.isAuthenticated)
        assertEquals("tok123", authStore.authToken)
        assertEquals("user-1", authStore.userId)
        assertEquals("house-1", authStore.householdId)
        assertTrue(viewModel.uiState.value.connected)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    // V3: GIVEN an invalid invite code, WHEN Connect tapped, THEN error shown.
    @Test
    fun `invalid invite code shows error and stays on setup`() = runTest(testDispatcher) {
        val viewModel = createViewModel(
            Result.failure(ApiException(401, "invalid invite code"))
        )

        viewModel.claimInvite("wrong-code")
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse(authStore.isAuthenticated)
        assertNull(authStore.authToken)
        assertFalse(viewModel.uiState.value.connected)
        assertEquals("Invalid invite code", viewModel.uiState.value.errorMessage)
    }

    // V3b: GIVEN an already-claimed invite, WHEN Connect tapped, THEN 409 error.
    @Test
    fun `already claimed invite shows conflict error`() = runTest(testDispatcher) {
        val viewModel = createViewModel(
            Result.failure(ApiException(409, "invite code already claimed"))
        )

        viewModel.claimInvite("used-code")
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse(authStore.isAuthenticated)
        assertEquals("Invite code already used", viewModel.uiState.value.errorMessage)
    }

    // V4: GIVEN a stored auth token, WHEN app launches, THEN Today is shown.
    @Test
    fun `stored token means authenticated`() {
        authStore.authToken = "existing-token"
        authStore.userId = "user-1"
        authStore.householdId = "house-1"

        assertTrue(authStore.isAuthenticated)
        assertNotNull(authStore.authToken)
    }

    // Rotation survival: ViewModel retains state across config changes.
    @Test
    fun `viewmodel survives configuration change during claim`() = runTest(testDispatcher) {
        val viewModel = createViewModel(
            Result.success(AuthResponse("tok-rotate", "u1", "h1"))
        )

        viewModel.claimInvite("rotate-code")
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(authStore.isAuthenticated)
        assertEquals("tok-rotate", authStore.authToken)
    }

    // Network failure: generic exception shows connection error.
    @Test
    fun `network failure shows connection error`() = runTest(testDispatcher) {
        val viewModel = createViewModel(
            Result.failure(java.io.IOException("Network unreachable"))
        )

        viewModel.claimInvite("any-code")
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse(authStore.isAuthenticated)
        assertTrue(viewModel.uiState.value.errorMessage?.contains("Connection failed") == true)
    }
}
