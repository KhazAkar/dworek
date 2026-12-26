package com.dworek.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dworek.app.data.model.NutritionSnapshot
import com.dworek.app.data.repository.DiaryRepository
import com.dworek.app.data.repository.FoodCacheRepository
import com.dworek.app.di.AuthStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// AddFoodViewModel per ADR-2026-12-20-006.
// Handles custom food entry (create + edit modes).

data class AddFoodUiState(
    val foodName: String = "",
    val grams: String = "100",
    val kcalPer100g: String = "",
    val proteinPer100g: String = "",
    val carbsPer100g: String = "",
    val fatPer100g: String = "",
    val fiberPer100g: String = "",
    val isEditMode: Boolean = false,
    val entityId: String? = null,
    val error: String? = null,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false
)

class AddFoodViewModel(
    private val diaryRepo: DiaryRepository,
    private val foodCacheRepo: FoodCacheRepository,
    private val authStore: AuthStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(AddFoodUiState())
    val uiState: StateFlow<AddFoodUiState> = _uiState.asStateFlow()

    fun loadForEdit(entityId: String) {
        viewModelScope.launch {
            val entry = diaryRepo.getById(entityId) ?: run {
                _uiState.value = _uiState.value.copy(error = "Entry not found")
                return@launch
            }
            val snapshot = NutritionSnapshot.fromJson(entry.nutritionSnapshot)
            // Reverse-scale: snapshot is per-consumed-amount, form needs per-100g.
            val factor = if (entry.grams > 0) 100.0 / entry.grams else 1.0
            _uiState.value = AddFoodUiState(
                foodName = entry.foodName,
                grams = entry.grams.toString(),
                kcalPer100g = (snapshot.kcal * factor).toString(),
                proteinPer100g = (snapshot.proteinG * factor).toString(),
                carbsPer100g = (snapshot.carbsG * factor).toString(),
                fatPer100g = (snapshot.fatG * factor).toString(),
                fiberPer100g = (snapshot.fiberG * factor).toString(),
                isEditMode = true,
                entityId = entityId
            )
        }
    }

    fun onNameChange(value: String) {
        _uiState.value = _uiState.value.copy(foodName = value, error = null)
    }

    fun onGramsChange(value: String) {
        _uiState.value = _uiState.value.copy(grams = value, error = null)
    }

    fun onKcalChange(value: String) {
        _uiState.value = _uiState.value.copy(kcalPer100g = value, error = null)
    }

    fun onProteinChange(value: String) {
        _uiState.value = _uiState.value.copy(proteinPer100g = value, error = null)
    }

    fun onCarbsChange(value: String) {
        _uiState.value = _uiState.value.copy(carbsPer100g = value, error = null)
    }

    fun onFatChange(value: String) {
        _uiState.value = _uiState.value.copy(fatPer100g = value, error = null)
    }

    fun onFiberChange(value: String) {
        _uiState.value = _uiState.value.copy(fiberPer100g = value, error = null)
    }

    // Parse a numeric field, accepting both dot and comma decimal
    // separators (fixes Devin BUG_0005: PL locale keyboards produce
    // "12,5" which toDoubleOrNull() rejected, silently storing 0).
    private fun parseNumeric(value: String): Double? =
        value.trim().replace(',', '.').toDoubleOrNull()

    fun save() {
        val state = _uiState.value
        if (state.isSaving) return // Guard against double-tap (BUG_0006).

        // Validate
        if (state.foodName.isBlank()) {
            _uiState.value = state.copy(error = "Food name is required")
            return
        }
        val grams = parseNumeric(state.grams)
        if (grams == null || grams <= 0) {
            _uiState.value = state.copy(error = "Grams must be a positive number")
            return
        }
        val kcal = parseNumeric(state.kcalPer100g)
        if (kcal == null || kcal < 0) {
            _uiState.value = state.copy(error = "kcal per 100g must be a non-negative number")
            return
        }

        // REV_0008 (round 4): validate all macro fields. Previously
        // parseNumeric() ?: 0.0 silently converted invalid input to zero.
        // Now each field is validated and errors are shown.
        val protein = parseNumeric(state.proteinPer100g)
        if (state.proteinPer100g.isNotBlank() && (protein == null || protein < 0)) {
            _uiState.value = state.copy(error = "Protein must be a non-negative number")
            return
        }
        val carbs = parseNumeric(state.carbsPer100g)
        if (state.carbsPer100g.isNotBlank() && (carbs == null || carbs < 0)) {
            _uiState.value = state.copy(error = "Carbs must be a non-negative number")
            return
        }
        val fat = parseNumeric(state.fatPer100g)
        if (state.fatPer100g.isNotBlank() && (fat == null || fat < 0)) {
            _uiState.value = state.copy(error = "Fat must be a non-negative number")
            return
        }
        val fiber = parseNumeric(state.fiberPer100g)
        if (state.fiberPer100g.isNotBlank() && (fiber == null || fiber < 0)) {
            _uiState.value = state.copy(error = "Fiber must be a non-negative number")
            return
        }

        val per100g = NutritionSnapshot(
            kcal = kcal,
            proteinG = protein ?: 0.0,
            carbsG = carbs ?: 0.0,
            fatG = fat ?: 0.0,
            fiberG = fiber ?: 0.0
        )

        _uiState.value = state.copy(isSaving = true, error = null)

        viewModelScope.launch {
            val userId = authStore.userId ?: run {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = "Not authenticated"
                )
                return@launch
            }

            if (state.isEditMode && state.entityId != null) {
                val updated = diaryRepo.updateEntry(
                    state.entityId,
                    state.foodName,
                    grams,
                    per100g
                )
                if (updated == null) {
                    // Entry was deleted or never existed (REV_0006).
                    _uiState.value = _uiState.value.copy(
                        isSaving = false,
                        error = "Entry no longer exists"
                    )
                    return@launch
                }
            } else {
                val cacheKey = "custom:${java.util.UUID.randomUUID()}"
                diaryRepo.logFood(
                    userId = userId,
                    foodName = state.foodName,
                    grams = grams,
                    per100g = per100g,
                    cacheKey = cacheKey
                )
            }
            _uiState.value = _uiState.value.copy(isSaving = false, isSaved = true)
        }
    }
}
