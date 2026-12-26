package com.dworek.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dworek.app.data.db.DiaryEntryEntity
import com.dworek.app.data.db.TargetEntity
import com.dworek.app.data.model.DayTotals
import com.dworek.app.data.repository.DiaryRepository
import com.dworek.app.data.repository.TargetRepository
import com.dworek.app.di.AuthStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// TodayViewModel per ADR-2026-12-20-006.
// Combines diary entries, day totals, and targets into UI state.

data class TodayUiState(
    val entries: List<DiaryEntryEntity> = emptyList(),
    val totals: DayTotals = DayTotals(),
    val targets: TargetEntity? = null,
    val isLoading: Boolean = true
)

class TodayViewModel(
    private val diaryRepo: DiaryRepository,
    private val targetRepo: TargetRepository,
    private val authStore: AuthStore
) : ViewModel() {

    // Day boundary is a mutable trigger, not a captured value. refresh()
    // recomputes it, and flatMapLatest switches the Room queries to the
    // new day (fixes Devin BUG_0004: screen showed yesterday after midnight).
    private val dayTrigger = MutableStateFlow(diaryRepo.startOfTodayMillis())

    val uiState: StateFlow<TodayUiState> = dayTrigger.flatMapLatest { startOfDay ->
        combine(
            diaryRepo.observeToday(currentUserId(), startOfDay),
            diaryRepo.observeDayTotals(currentUserId(), startOfDay),
            targetRepo.observeTargets(currentUserId())
        ) { entries, totals, targets ->
            TodayUiState(
                entries = entries,
                totals = totals,
                targets = targets,
                isLoading = false
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TodayUiState()
    )

    // Called by the screen on each resume. Recomputes the day boundary
    // so entries logged after midnight appear without an app restart.
    fun refresh() {
        dayTrigger.value = diaryRepo.startOfTodayMillis()
    }

    fun deleteEntry(entityId: String) {
        viewModelScope.launch {
            diaryRepo.deleteEntry(entityId)
        }
    }

    private fun currentUserId(): String =
        authStore.userId ?: "unknown"
}
