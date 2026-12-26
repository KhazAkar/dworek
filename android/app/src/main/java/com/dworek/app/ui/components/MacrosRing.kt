package com.dworek.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dworek.app.data.model.DayTotals
import com.dworek.app.data.db.TargetEntity
import kotlin.math.min

// Macros ring per ADR-2026-12-20-006.
// Four arc indicators (kcal, protein, carbs, fat) showing consumed/target.
// Center shows remaining kcal. Uses Compose Canvas drawArc - no chart library.

@Composable
fun MacrosRing(
    totals: DayTotals,
    targets: TargetEntity,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(200.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(200.dp)) {
                val strokeWidth = 16.dp.toPx()
                val radius = (size.minDimension - strokeWidth) / 2
                val center = Offset(size.width / 2, size.height / 2)
                val arcSize = Size(radius * 2, radius * 2)
                val topLeft = Offset(center.x - radius, center.y - radius)

                val macros = listOf(
                    MacroArc("kcal", totals.kcal, targets.kcal.toDouble(), Color(0xFFE57373)),
                    MacroArc("protein", totals.proteinG, targets.proteinG.toDouble(), Color(0xFF64B5F6)),
                    MacroArc("carbs", totals.carbsG, targets.carbsG.toDouble(), Color(0xFF81C784)),
                    MacroArc("fat", totals.fatG, targets.fatG.toDouble(), Color(0xFFFFB74D))
                )

                val arcGap = 8f
                val sweepPerArc = (360f - arcGap * macros.size) / macros.size

                macros.forEachIndexed { index, macro ->
                    val startAngle = index * (sweepPerArc + arcGap) - 90f
                    val fraction = if (macro.target > 0) {
                        min(macro.consumed / macro.target, 1.0).toFloat()
                    } else 0f

                    // Background track
                    drawArc(
                        color = Color.Gray.copy(alpha = 0.2f),
                        startAngle = startAngle,
                        sweepAngle = sweepPerArc,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )

                    // Filled portion
                    if (fraction > 0f) {
                        drawArc(
                            color = macro.color,
                            startAngle = startAngle,
                            sweepAngle = sweepPerArc * fraction,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }
                }
            }

            // Center: remaining kcal
            val remainingKcal = (targets.kcal - totals.kcal).toInt()
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$remainingKcal",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "kcal left",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Legend row
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            MacroLegend("kcal", totals.kcal.toInt(), targets.kcal, Color(0xFFE57373))
            MacroLegend("P", totals.proteinG.toInt(), targets.proteinG, Color(0xFF64B5F6))
            MacroLegend("C", totals.carbsG.toInt(), targets.carbsG, Color(0xFF81C784))
            MacroLegend("F", totals.fatG.toInt(), targets.fatG, Color(0xFFFFB74D))
        }
    }
}

@Composable
private fun MacroLegend(label: String, consumed: Int, target: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(8.dp).padding(end = 4.dp)) {
                Canvas(modifier = Modifier.size(8.dp)) {
                    drawCircle(color = color)
                }
            }
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
        Text(
            "$consumed/$target",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private data class MacroArc(
    val name: String,
    val consumed: Double,
    val target: Double,
    val color: Color
)
