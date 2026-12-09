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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun CandleChart(
    candles: List<Candle>,
    modifier: Modifier = Modifier,
    upColor: Color,
    downColor: Color,
    gridColor: Color,
    tagColor: Color,
    overlays: List<PriceOverlay> = emptyList(),
    timeframeSeconds: Int,
) {
    var hoverX by remember { mutableStateOf<Float?>(null) }
    val measurer = rememberTextMeasurer()
    val tagStyle = remember { TextStyle(color = Color(0xFF07090C), fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
    val tipStyle = remember { TextStyle(color = Color(0xFFE6EAF0), fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
    val clock = remember(timeframeSeconds) { SimpleDateFormat(if (timeframeSeconds >= 86_400) "dd.MM" else "HH:mm:ss", Locale.getDefault()) }
    val snapshot = candles.toList()
    val overlaySnapshot = overlays.map { it.points.toList() to it.color }
    val scaleValues = snapshot.flatMap { listOf(it.high, it.low) } + overlaySnapshot.flatMap { (values, _) -> values.filter(Float::isFinite) }
    val scale = remember(scaleValues) { ChartGeometry.scale(scaleValues) }
    val finite = scaleValues.filter(Float::isFinite)
    val min = finite.minOrNull() ?: 0f
    val max = finite.maxOrNull() ?: min
    val padding = ((max - min) * 0.08f).coerceAtLeast(kotlin.math.abs(max) * 0.0005f).coerceAtLeast(0.01f)
    val low = min - padding
    val spread = (max + padding - low).coerceAtLeast(0.000001f)
    val pointer =
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    when (event.type) {
                        PointerEventType.Exit -> hoverX = null
                        PointerEventType.Enter, PointerEventType.Move, PointerEventType.Press -> hoverX = event.changes.firstOrNull()?.position?.x
                        else -> Unit
                    }
                }
            }
        }
    Canvas(modifier.then(pointer)) {
        repeat(scale.axisValues.size) { index ->
            val y = size.height * index / (scale.axisValues.size - 1).coerceAtLeast(1)
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        if (snapshot.isEmpty()) return@Canvas
        fun yFor(value: Float): Float = size.height * (1f - ((value - low) / spread).coerceIn(0f, 1f))
        val slot = size.width / snapshot.size
        val bodyWidth = (slot * 0.68f).coerceIn(1f, 28f)
        fun centerX(index: Int) = slot * (index + 0.5f)
        snapshot.forEachIndexed { index, candle ->
            val color = if (candle.bullish) upColor else downColor
            val x = centerX(index)
            drawLine(color, Offset(x, yFor(candle.high)), Offset(x, yFor(candle.low)), strokeWidth = 1.4f)
            val top = yFor(maxOf(candle.open, candle.close))
            val bottom = yFor(minOf(candle.open, candle.close))
            drawRect(color, Offset(x - bodyWidth / 2f, top), Size(bodyWidth, (bottom - top).coerceAtLeast(1.5f)))
        }
        overlaySnapshot.forEach { (values, color) ->
            val line = Path()
            var started = false
            values.forEachIndexed { index, value ->
                if (value.isFinite() && index < snapshot.size) {
                    val x = centerX(index)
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
        val last = snapshot.last()
        val lastY = yFor(last.close)
        val lastColor = if (last.bullish) upColor else downColor
        drawLine(lastColor.copy(alpha = 0.6f), Offset(0f, lastY), Offset(size.width, lastY), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        val tag = measurer.measure(AnnotatedString(ChartInteraction.formatPrice(last.close)), style = tagStyle, maxLines = 1)
        val tagWidth = tag.size.width + 10f
        val tagHeight = tag.size.height + 4f
        val tagTop = (lastY - tagHeight / 2f).coerceIn(0f, (size.height - tagHeight).coerceAtLeast(0f))
        drawRoundRect(tagColor.copy(alpha = 1f), Offset(size.width - tagWidth, tagTop), Size(tagWidth, tagHeight), CornerRadius(4f))
        drawText(tag, topLeft = Offset(size.width - tagWidth + 5f, tagTop + 2f))
        val cursor = hoverX
        if (cursor != null) {
            val index = (cursor / slot).toInt().coerceIn(0, snapshot.size - 1)
            val candle = snapshot[index]
            val x = centerX(index)
            val guide = gridColor.copy(alpha = 1f)
            drawLine(guide, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
            val label =
                "${clock.format(Date(candle.openTime))}  O ${ChartInteraction.formatPrice(candle.open)}  H ${ChartInteraction.formatPrice(candle.high)}  " +
                    "L ${ChartInteraction.formatPrice(candle.low)}  C ${ChartInteraction.formatPrice(candle.close)}  n=${candle.ticks}"
            val layout = measurer.measure(AnnotatedString(label), style = tipStyle, maxLines = 1)
            val boxWidth = layout.size.width + 12f
            val boxHeight = layout.size.height + 6f
            val left = (x - boxWidth / 2f).coerceIn(0f, (size.width - boxWidth).coerceAtLeast(0f))
            drawRoundRect(Color(0xE6161C25), Offset(left, 4f), Size(boxWidth, boxHeight), CornerRadius(5f))
            drawText(layout, topLeft = Offset(left + 6f, 7f))
        }
    }
}
