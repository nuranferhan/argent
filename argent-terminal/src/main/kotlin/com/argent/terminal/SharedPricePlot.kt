package com.argent.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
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
    crosshair: Boolean = false,
    lastPriceTag: Boolean = false,
) {
    var hoverX by remember { mutableStateOf<Float?>(null) }
    val measurer = rememberTextMeasurer()
    val tagStyle = remember { TextStyle(color = Color(0xFF07090C), fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
    val tipStyle = remember { TextStyle(color = Color(0xFFE6EAF0), fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
    val hoverModifier =
        if (crosshair) {
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            PointerEventType.Exit -> hoverX = null
                            PointerEventType.Enter, PointerEventType.Move, PointerEventType.Press ->
                                hoverX = event.changes.firstOrNull()?.position?.x
                            else -> Unit
                        }
                    }
                }
            }
        } else {
            Modifier
        }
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
    Canvas(modifier.then(hoverModifier)) {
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
        val shown = mainValues
        if (lastPriceTag && shown.isNotEmpty()) {
            val lastValue = shown.last()
            val y = yFor(lastValue)
            drawLine(
                lineColor.copy(alpha = 0.55f),
                Offset(0f, y),
                Offset(size.width, y),
                strokeWidth = 1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
            )
            val layout = measurer.measure(AnnotatedString(ChartInteraction.formatPrice(lastValue)), style = tagStyle, maxLines = 1)
            val boxWidth = layout.size.width + 10f
            val boxHeight = layout.size.height + 4f
            val top = (y - boxHeight / 2f).coerceIn(0f, (size.height - boxHeight).coerceAtLeast(0f))
            drawRoundRect(lineColor, Offset(size.width - boxWidth, top), Size(boxWidth, boxHeight), CornerRadius(4f))
            drawText(layout, topLeft = Offset(size.width - boxWidth + 5f, top + 2f))
        }
        val cursorX = hoverX
        if (crosshair && cursorX != null && shown.isNotEmpty()) {
            val index = ChartInteraction.indexAt(cursorX, size.width, shown.size)
            if (index != null) {
                val value = shown[index]
                val x = ChartInteraction.xFor(index, size.width, shown.size)
                val y = yFor(value)
                val guide = gridColor.copy(alpha = 1f)
                drawLine(guide, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
                drawLine(guide, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
                drawCircle(lineColor, radius = 4f, center = Offset(x, y))
                val label = "#${index + 1}  ${ChartInteraction.formatPrice(value)}"
                val layout = measurer.measure(AnnotatedString(label), style = tipStyle, maxLines = 1)
                val boxWidth = layout.size.width + 12f
                val boxHeight = layout.size.height + 6f
                val left = (x + 10f).coerceAtMost((size.width - boxWidth).coerceAtLeast(0f))
                val top = (y - boxHeight - 8f).coerceAtLeast(0f)
                drawRoundRect(Color(0xE6161C25), Offset(left, top), Size(boxWidth, boxHeight), CornerRadius(5f))
                drawText(layout, topLeft = Offset(left + 6f, top + 3f))
            }
        }
    }
}

internal data class PriceOverlay(val points: List<Float>, val color: Color)
