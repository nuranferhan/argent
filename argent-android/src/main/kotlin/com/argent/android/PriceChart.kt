package com.argent.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.TechnicalAnalysisDto

@Composable
internal fun PriceChart(
    symbol: String,
    ticks: List<ChartTick>,
    trades: List<ChartTrade>,
    modifier: Modifier = Modifier,
    analysis: TechnicalAnalysisDto? = null,
    compact: Boolean = false,
) {
    if (ticks.isEmpty()) {
        val en = LocalUiLanguage.current == "en"
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(if (en) "Collecting data…" else "Veri toplanıyor…", color = Muted, fontSize = 12.sp)
        }
        return
    }
    // A single observation is drawn as a flat line so the chart is never an empty box.
    val points = ticks.withoutOutliers().map { it.p }.let { if (it.size == 1) listOf(it[0], it[0]) else it }
    if (compact) {
        // The default view is drawn natively: no WebView, no JavaScript, so it is visible the instant the screen
        // appears and after every tab switch. The interactive candle chart is only used in the expanded view.
        NativeMarketChart(points, modifier)
        return
    }
    LightweightMarketChart(symbol, ticks, trades, analysis, modifier, compact)
}

/** Compose-native line chart; used where a WebView would be too heavy or fails. */
@Composable
internal fun NativeLineChart(points: List<Float>, modifier: Modifier = Modifier.fillMaxWidth().height(120.dp), color: androidx.compose.ui.graphics.Color = Gold) {
    Canvas(modifier) {
        val values = points.filter(Float::isFinite)
        if (values.size < 2) return@Canvas
        val min = values.min(); val max = values.max(); val span = (max - min).coerceAtLeast(0.0001f)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1).toFloat()
            val y = size.height - ((v - min) / span) * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
    }
}

/**
 * Always-available market chart drawn natively: a filled price line with high / low / last labels. It appears the
 * moment two observations exist (no WebView, no JavaScript), and the interactive candle chart fades in on top of it
 * once that has finished rendering.
 */
@Composable
internal fun NativeMarketChart(points: List<Float>, modifier: Modifier = Modifier) {
    val values = points.filter(Float::isFinite)
    val up = values.size >= 2 && values.last() >= values.first()
    val color = if (up) Green else Red
    Box(modifier) {
        Canvas(Modifier.matchParentSize().padding(top = 18.dp, bottom = 6.dp)) {
            if (values.size < 2) return@Canvas
            val min = values.min()
            val max = values.max()
            val span = (max - min).coerceAtLeast(0.0001f)
            val rightGutter = 8.dp.toPx()
            val w = size.width - rightGutter
            fun x(i: Int) = w * i / (values.size - 1).toFloat()
            fun y(v: Float) = size.height - ((v - min) / span) * size.height
            val line = Path()
            values.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
            val fill = Path().apply {
                addPath(line)
                lineTo(x(values.size - 1), size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0f))))
            drawPath(line, color, style = Stroke(width = 2.dp.toPx()))
            drawLine(
                color.copy(alpha = 0.6f),
                androidx.compose.ui.geometry.Offset(0f, y(values.last())),
                androidx.compose.ui.geometry.Offset(w, y(values.last())),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
            )
        }
        if (values.size >= 2) {
            fun label(v: Float): String =
                if (kotlin.math.abs(v) >= 100f) String.format(java.util.Locale.US, "%.2f", v) else String.format(java.util.Locale.US, "%.4f", v)
            Text(
                label(values.max()),
                color = Muted,
                fontSize = 9.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 2.dp),
            )
            Text(
                label(values.min()),
                color = Muted,
                fontSize = 9.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp),
            )
            Text(
                label(values.last()),
                color = color,
                fontSize = 10.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = 2.dp),
            )
        }
    }
}
