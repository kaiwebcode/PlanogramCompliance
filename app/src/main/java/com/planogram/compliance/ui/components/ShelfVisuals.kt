package com.planogram.compliance.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.planogram.compliance.domain.model.PositionResult
import com.planogram.compliance.domain.model.PositionState
import com.planogram.compliance.domain.model.Shelf

@Composable
internal fun ShelfVisuals(shelves: List<Shelf>, results: List<PositionResult> = emptyList()) {
    val states = results.associateBy { it.shelf to it.position }
    shelves.forEach { shelf ->
        Text("Shelf ${shelf.number}", style = MaterialTheme.typography.labelLarge)
        if (shelf.orderedFacings.isEmpty()) Text("Empty shelf")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            shelf.orderedFacings.forEachIndexed { index, sku ->
                val result = states[shelf.number to index + 1]
                val shape = MaterialTheme.shapes.small
                val color = result?.state?.let { detectionColor(it) } ?: MaterialTheme.colorScheme.outlineVariant
                Column(
                    Modifier.widthIn(min = 66.dp).heightIn(min = 52.dp)
                        .background(MaterialTheme.colorScheme.surface, shape)
                        .then(if (result?.state == PositionState.MISSING) Modifier.drawWithContent {
                            drawContent()
                            drawRoundRect(color, cornerRadius = CornerRadius(8.dp.toPx()),
                                style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
                        } else Modifier.border(2.dp, color, shape))
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(if (result == null) sku else result.actualSku ?: if (result.state == PositionState.UNKNOWN) "Uncertain" else "Missing")
                    if (result != null) Text(result.state.label(), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

internal fun PositionState.label() = when (this) {
    PositionState.MATCH -> "Correct"
    PositionState.WRONG -> "Incorrect"
    PositionState.MISSING -> "Missing facing"
    PositionState.UNKNOWN -> "Uncertain"
}

@Composable
internal fun detectionColor(state: PositionState): Color {
    val darkSurface = androidx.compose.foundation.isSystemInDarkTheme()
    return when (state) {
        PositionState.MATCH -> if (darkSurface) Color(0xFF7CDBA7) else Color(0xFF117449)
        PositionState.WRONG, PositionState.MISSING -> if (darkSurface) Color(0xFFFFA19B) else Color(0xFFB3261E)
        PositionState.UNKNOWN -> if (darkSurface) Color(0xFFFFC46D) else Color(0xFF865600)
    }
}
