package com.dworek.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.koin.androidx.compose.koinViewModel

// AddFoodScreen per ADR-2026-12-20-006.
// Custom food entry form. Create mode (from FAB) and edit mode (from diary row tap).
// Form body extracted to AddFoodForm to stay under the 100-line limit (REV_0004).

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFoodScreen(
    entityId: String? = null,
    onNavigateBack: () -> Unit = {},
    viewModel: AddFoodViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(entityId) {
        if (entityId != null) {
            viewModel.loadForEdit(entityId)
        }
    }

    LaunchedEffect(uiState.isSaved) {
        if (uiState.isSaved) {
            onNavigateBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (uiState.isEditMode) "Edit food" else "Add food") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        AddFoodForm(
            uiState = uiState,
            viewModel = viewModel,
            modifier = Modifier.padding(innerPadding)
        )
    }
}

@Composable
private fun AddFoodForm(
    uiState: AddFoodUiState,
    viewModel: AddFoodViewModel,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = uiState.foodName,
            onValueChange = viewModel::onNameChange,
            label = { Text("Food name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        OutlinedTextField(
            value = uiState.grams,
            onValueChange = viewModel::onGramsChange,
            label = { Text("Amount (grams)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )

        Text(
            "Nutrition per 100g",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 8.dp)
        )

        MacroField(
            value = uiState.kcalPer100g,
            onValueChange = viewModel::onKcalChange,
            label = "kcal"
        )
        MacroField(
            value = uiState.proteinPer100g,
            onValueChange = viewModel::onProteinChange,
            label = "Protein (g)"
        )
        MacroField(
            value = uiState.carbsPer100g,
            onValueChange = viewModel::onCarbsChange,
            label = "Carbs (g)"
        )
        MacroField(
            value = uiState.fatPer100g,
            onValueChange = viewModel::onFatChange,
            label = "Fat (g)"
        )
        MacroField(
            value = uiState.fiberPer100g,
            onValueChange = viewModel::onFiberChange,
            label = "Fiber (g)"
        )

        uiState.error?.let { error ->
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = viewModel::save,
            enabled = !uiState.isSaving,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (uiState.isSaving) "Saving..."
                else if (uiState.isEditMode) "Save changes"
                else "Log food"
            )
        }
    }
}

@Composable
private fun MacroField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
}
