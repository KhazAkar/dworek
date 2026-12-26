package com.dworek.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dworek.app.data.db.DiaryEntryEntity
import com.dworek.app.data.model.NutritionSnapshot

// Shared Today screen building blocks, extracted from TodayScreen.kt
// to keep each composable under the 100-line limit (Devin REV_0004).

@Composable
fun NoTargetsPrompt() {
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Set targets in Setup",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "Configure your daily macro targets to see the ring.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun DiaryHeader() {
    Text(
        "Today's log",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
fun EmptyDiaryHint() {
    Text(
        "No entries yet. Tap + to log food.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
fun DiaryEntryRow(
    entry: DiaryEntryEntity,
    onEdit: () -> Unit,
    onDeleteRequest: (DiaryEntryEntity) -> Unit
) {
    val snapshot = remember(entry.nutritionSnapshot) {
        NutritionSnapshot.fromJson(entry.nutritionSnapshot)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                // BUG_0002 (round 5): TalkBack users get a labeled Delete
                // action on the focusable card; the swipe gesture alone is
                // not reachable without sight.
                customActions = listOf(
                    CustomAccessibilityAction(label = "Delete entry") {
                        onDeleteRequest(entry)
                        true
                    }
                )
            },
        onClick = onEdit
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.foodName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "${entry.grams.toInt()}g",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "${snapshot.kcal.toInt()} kcal",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "P ${snapshot.proteinG.toInt()}  C ${snapshot.carbsG.toInt()}  F ${snapshot.fatG.toInt()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ADR-2026-12-20-006: swipe left to delete, the confirmation dialog decides.
// confirmValueChange vetoes the dismiss, so a cancelled dialog leaves the
// row in place; a confirmed delete removes the entry from the list.
@Composable
fun SwipeToDeleteRow(
    entry: DiaryEntryEntity,
    onEdit: () -> Unit,
    onDeleteRequest: (DiaryEntryEntity) -> Unit
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onDeleteRequest(entry)
                false
            } else {
                true
            }
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        backgroundContent = { DeleteSwipeBackground() },
        enableDismissFromStartToEnd = false
    ) {
        DiaryEntryRow(entry = entry, onEdit = onEdit, onDeleteRequest = onDeleteRequest)
    }
}

@Composable
private fun DeleteSwipeBackground() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                MaterialTheme.colorScheme.errorContainer,
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        Icon(
            Icons.Filled.Delete,
            // Decorative: the labeled Delete action lives on the card
            // itself (BUG_0002 round 5), not on the swipe background.
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer
        )
    }
}
