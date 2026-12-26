package com.dworek.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dworek.app.data.api.ApiException
import com.dworek.app.data.api.SyncClient
import com.dworek.app.data.db.TargetEntity
import com.dworek.app.data.repository.TargetRepository
import com.dworek.app.di.AuthStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ViewModel survives configuration changes (rotation), so an in-flight
// invite claim is not cancelled. Fixes Devin finding BUG_0006.
//
// Also handles manual target entry (ADR-2026-12-20-006).
// Targets are internally-agentic: user edits here, Phase 7 AI writes
// to the same TargetRepository.

data class SetupUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val connected: Boolean = false,
    val justConnected: Boolean = false,
    val targets: TargetEntity? = null,
    val targetsSaved: Boolean = false,
    val targetsError: String? = null
)

class SetupViewModel(
    private val syncApi: SyncClient,
    private val authStore: AuthStore,
    private val targetRepo: TargetRepository
) : ViewModel() {

    // Scope is overridable for tests. Production uses viewModelScope
    // (survives config changes); tests inject a test-controlled scope.
    internal var scope: kotlinx.coroutines.CoroutineScope = viewModelScope

    private val _uiState = MutableStateFlow(SetupUiState())
    val uiState: StateFlow<SetupUiState> = _uiState.asStateFlow()

    init {
        if (authStore.isAuthenticated) {
            _uiState.value = SetupUiState(connected = true)
            // Collect targets ONCE for the lifetime of this ViewModel.
            // Previously loadTargets() started a new collector on every
            // save, leaking Room observers (fixes Devin BUG_0008).
            scope.launch {
                val userId = authStore.userId ?: return@launch
                targetRepo.observeTargets(userId).collect { targets ->
                    _uiState.value = _uiState.value.copy(targets = targets)
                }
            }
        }
    }

    fun claimInvite(inviteCode: String) {
        if (_uiState.value.isLoading) return
        scope.launch {
            _uiState.value = SetupUiState(isLoading = true)
            syncApi.claimInvite(inviteCode)
                .onSuccess { auth ->
                    authStore.authToken = auth.token
                    authStore.userId = auth.userId
                    authStore.householdId = auth.householdId
                    _uiState.value = SetupUiState(connected = true, justConnected = true)
                    // Start the single targets collector after auth.
                    scope.launch {
                        targetRepo.observeTargets(auth.userId).collect { targets ->
                            _uiState.value = _uiState.value.copy(targets = targets)
                        }
                    }
                }
                .onFailure { e ->
                    val message = when (e) {
                        is ApiException -> when (e.statusCode) {
                            401 -> "Invalid invite code"
                            409 -> "Invite code already used"
                            else -> "Server error: ${e.message}"
                        }
                        else -> "Connection failed: ${e.message}"
                    }
                    _uiState.value = SetupUiState(errorMessage = message)
                }
        }
    }

    // Validates all four target fields before saving. Invalid input shows
    // an error and preserves existing targets (fixes Devin BUG_0010:
    // toIntOrNull() ?: 0 silently zeroed invalid input).
    fun saveTargets(kcalStr: String, proteinStr: String, carbsStr: String, fatStr: String) {
        val kcal = kcalStr.toIntOrNull()
        val protein = proteinStr.toIntOrNull()
        val carbs = carbsStr.toIntOrNull()
        val fat = fatStr.toIntOrNull()

        if (kcal == null || kcal <= 0) {
            _uiState.value = _uiState.value.copy(targetsError = "Calories must be a positive number")
            return
        }
        if (protein == null || protein < 0) {
            _uiState.value = _uiState.value.copy(targetsError = "Protein must be a non-negative number")
            return
        }
        if (carbs == null || carbs < 0) {
            _uiState.value = _uiState.value.copy(targetsError = "Carbs must be a non-negative number")
            return
        }
        if (fat == null || fat < 0) {
            _uiState.value = _uiState.value.copy(targetsError = "Fat must be a non-negative number")
            return
        }

        val userId = authStore.userId ?: run {
            // Round-6 REV_0010: a missing user ID must not silently skip
            // the save. Surface the error like AddFoodViewModel does.
            _uiState.value = _uiState.value.copy(targetsError = "Not authenticated")
            return
        }
        scope.launch {
            targetRepo.setTargets(userId, kcal, protein, carbs, fat)
            _uiState.value = _uiState.value.copy(targetsSaved = true, targetsError = null)
        }
    }
}
