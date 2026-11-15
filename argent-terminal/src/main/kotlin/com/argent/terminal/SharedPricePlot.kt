package com.argent.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import com.argent.client.core.ChartGeometry

/** Desktop renderer for the shared chart geometry. */
@Composable
internal fun SharedPricePlot(
    points: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color,
    gridColor: Color,
    fillColor: Color? = null,
    overlays: List<PriceOverlay> = emptyList(),
) {
    val pointSnapshot = points.toList()
    val overlaySnapshot = overlays.map { it.points.toList() to it.color }
    val allValues = pointSnapshot + overlaySnapshot.flatMap { (values, _) -> values.filter(Float::isFinite) }
    val scale = remember(allValues) { ChartGeometry.scale(allValues) }
    val finiteValues = allValues.filter(Float::isFinite)
    val min = finiteValues.minOrNull() ?: 0f
    val max = finiteValues.maxOrNull() ?: min
    val padding = ((max - min) * 0.08f).coerceAtLeast(kotlin.math.abs(max) * 0.0005f).coerceAtLeast(0.01f)
    val low = min - padding
    val spread = (max + padding - low).coerceAtLeast(0.000001f)
    Canvas(modifier) {
        repeat(scale.axisValues.size) { index ->
            val y = size.height * index / (scale.axisValues.size - 1).coerceAtLeast(1)
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        val mainValues = pointSnapshot.filter(Float::isFinite)
        fun yFor(value: Float): Float = size.height * (1f - ((value - low) / spread).coerceIn(0f, 1f))
        when (mainValues.size) {
            0 -> Unit
            1 -> {
                val y = yFor(mainValues.single())
                drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.5f)
            }
            else -> {
                val line = Path()
                val area = Path()
                mainValues.forEachIndexed { index, value ->
                    val x = size.width * index / (mainValues.size - 1)
                    val y = yFor(value)
                    if (index == 0) {
                        line.moveTo(x, y)
                        area.moveTo(x, size.height)
                        area.lineTo(x, y)
                    } else {
                        line.lineTo(x, y)
                        area.lineTo(x, y)
                    }
                }
                fillColor?.let { color ->
                    area.lineTo(size.width, size.height)
                    area.close()
                    drawPath(area, color.copy(alpha = 0.16f))
                }
                drawPath(line, lineColor, style = Stroke(width = 2.5f))
            }
        }
        overlaySnapshot.forEach { (values, color) ->
            val line = Path()
            var started = false
            val finiteCount = values.count(Float::isFinite)
            if (finiteCount == 1) {
                val value = values.firstOrNull(Float::isFinite) ?: return@forEach
                val y = yFor(value)
                drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f)
            } else if (finiteCount > 1) {
                values.forEachIndexed { index, value ->
                    if (value.isFinite()) {
                        val x = size.width * index / (values.size - 1).coerceAtLeast(1)
                        val y = yFor(value)
                        if (!started) {
                            line.moveTo(x, y)
                            started = true
                        } else {
                            line.lineTo(x, y)
                        }
                    } else {
                        started = false
                    }
                }
                drawPath(line, color, style = Stroke(width = 1.5f))
            }
        }
    }
}

internal data class PriceOverlay(val points: List<Float>, val color: Color)
