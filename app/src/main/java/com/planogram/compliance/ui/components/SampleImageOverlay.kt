package com.planogram.compliance.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.planogram.compliance.domain.model.NormalizedBox
import com.planogram.compliance.domain.model.PositionResult
import com.planogram.compliance.domain.model.PositionState

internal fun projectBox(
    box: NormalizedBox, imageWidth: Float, imageHeight: Float, viewportWidth: Float, viewportHeight: Float,
    rotationDegrees: Int = 0,
): NormalizedBox? {
    if (listOf(imageWidth, imageHeight, viewportWidth, viewportHeight).any { !it.isFinite() || it <= 0 }) return null
    if (listOf(box.x, box.y, box.width, box.height).any { !it.isFinite() } ||
        box.x < 0 || box.y < 0 || box.width <= 0 || box.height <= 0 ||
        box.x + box.width > 1.00001f || box.y + box.height > 1.00001f
    ) return null
    val rotation = ((rotationDegrees % 360) + 360) % 360
    val rotated = when (rotation) {
        0 -> box
        90 -> NormalizedBox(1 - box.y - box.height, box.x, box.height, box.width)
        180 -> NormalizedBox(1 - box.x - box.width, 1 - box.y - box.height, box.width, box.height)
        270 -> NormalizedBox(box.y, 1 - box.x - box.width, box.height, box.width)
        else -> return null
    }
    val swap = rotation == 90 || rotation == 270
    val width = if (swap) imageHeight else imageWidth
    val height = if (swap) imageWidth else imageHeight
    val scale = minOf(viewportWidth / width, viewportHeight / height)
    val drawnWidth = width * scale
    val drawnHeight = height * scale
    return NormalizedBox(
        (viewportWidth - drawnWidth) / 2 + drawnWidth * rotated.x,
        (viewportHeight - drawnHeight) / 2 + drawnHeight * rotated.y,
        drawnWidth * rotated.width,
        drawnHeight * rotated.height,
    )
}

@Composable
internal fun SampleImageOverlay(drawable: Int, positions: List<PositionResult>) {
    val painter = painterResource(drawable)
    val intrinsic = painter.intrinsicSize
    val colors = positions.map { detectionColor(it.state) }
    Box(Modifier.fillMaxWidth().height(180.dp)) {
        Image(painter, "Synthetic shelf illustration. Detection details follow.", Modifier.matchParentSize(), contentScale = ContentScale.Fit)
        Canvas(Modifier.matchParentSize()) {
            positions.forEachIndexed { index, detection ->
                val box = detection.box?.let { projectBox(it, intrinsic.width, intrinsic.height, size.width, size.height) }
                    ?: return@forEachIndexed
                val dash = if (detection.state == PositionState.MISSING) {
                    PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                } else null
                drawRect(colors[index], Offset(box.x, box.y), Size(box.width, box.height),
                    style = Stroke(width = 3.dp.toPx(), pathEffect = dash))
            }
        }
    }
}
