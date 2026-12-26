package com.dworek.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.dworek.app.data.db.DiaryEntryEntity
import com.dworek.app.ui.components.DiaryHeader
import com.dworek.app.ui.components.EmptyDiaryHint
import com.dworek.app.ui.components.MacrosRing
import com.dworek.app.ui.components.NoTargetsPrompt
import com.dworek.app.ui.components.SwipeToDeleteRow
import org.koin.androidx.compose.koinViewModel

// TodayScreen per ADR-2026-12-20-006.
// Macros ring + diary list + FAB for adding food.
// Tandoor plan section and barcode/search buttons land in Phase 4b (ADR-007).

@Composable
fun TodayScreen(
    onNavigateToAddFood: () -> Unit = {},
    onNavigateToEditFood: (String) -> Unit = {},
    viewModel: TodayViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var entryToDelete by remember { mutableStateOf<DiaryEntryEntity?>(null) }

    // Recompute the day boundary on each resume (fixes Devin BUG_0004:
    // screen showed yesterday's entries after midnight).
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.refresh()
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = onNavigateToAddFood) {
                Icon(Icons.Filled.Add, contentDescription = "Add food")
            }
        }
    ) { innerPadding ->
        if (uiState.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            TodayContent(
                uiState = uiState,
                innerPadding = innerPadding,
                onEdit = onNavigateToEditFood,
                onDelete = { entryToDelete = it }
            )
        }
    }

    entryToDelete?.let { entry ->
        DeleteConfirmDialog(
            entry = entry,
            onConfirm = {
                viewModel.deleteEntry(entry.entityId)
                entryToDelete = null
            },
            onDismiss = { entryToDelete = null }
        )
    }
}

@Composable
private fun TodayContent(
    uiState: TodayUiState,
    innerPadding: PaddingValues,
    onEdit: (String) -> Unit,
    onDelete: (DiaryEntryEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(innerPadding),
        contentPadding = PaddingValues(bottom = 80.dp)
    ) {
        item {
            val targets = uiState.targets
            if (targets != null) {
                MacrosRing(totals = uiState.totals, targets = targets)
            } else {
                NoTargetsPrompt()
            }
        }

        item {
            DiaryHeader()
        }

        if (uiState.entries.isEmpty()) {
            item { EmptyDiaryHint() }
        } else {
            items(uiState.entries, key = { it.entityId }) { entry ->
                SwipeToDeleteRow(
                    entry = entry,
                    onEdit = { onEdit(entry.entityId) },
                    onDeleteRequest = onDelete
                )
            }
        }
    }
}

@Composable
private fun DeleteConfirmDialog(
    entry: DiaryEntryEntity,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete entry?") },
        text = { Text("Remove ${entry.foodName} from today's log?") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
