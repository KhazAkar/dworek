package com.dworek.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dworek.app.data.api.ApiException
import com.dworek.app.data.api.SyncClient
import com.dworek.app.di.AuthStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ViewModel survives configuration changes (rotation), so an in-flight
// invite claim is not cancelled. Fixes Devin finding BUG_0006.

data class SetupUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val connected: Boolean = false
)

class SetupViewModel(
    private val syncApi: SyncClient,
    private val authStore: AuthStore
) : ViewModel() {

    // Scope is overridable for tests. Production uses viewModelScope
    // (survives config changes); tests inject a test-controlled scope.
    internal var scope: kotlinx.coroutines.CoroutineScope = viewModelScope

    private val _uiState = MutableStateFlow(SetupUiState())
    val uiState: StateFlow<SetupUiState> = _uiState.asStateFlow()

    fun claimInvite(inviteCode: String) {
        if (_uiState.value.isLoading) return
        scope.launch {
            _uiState.value = SetupUiState(isLoading = true)
            syncApi.claimInvite(inviteCode)
                .onSuccess { auth ->
                    authStore.authToken = auth.token
                    authStore.userId = auth.userId
                    authStore.householdId = auth.householdId
                    _uiState.value = SetupUiState(connected = true)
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
}
