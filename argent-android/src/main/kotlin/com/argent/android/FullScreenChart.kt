package com.argent.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.argent.client.core.TechnicalAnalysisDto
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Full-screen, theme-aware market chart. It is drawn natively with Compose (no WebView), so it is visible the moment
 * it opens in both the light and the dark theme. Closing it simply removes the dialog, which brings the screen back to
 * the collapsed chart underneath.
 */
@Composable
internal fun FullScreenChartDialog(
    symbol: String,
    ticks: List<ChartTick>,
    trades: List<ChartTrade>,
    analysis: TechnicalAnalysisDto?,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                dismissOnClickOutside = false,
            ),
    ) {
        FullScreenChartContent(symbol, ticks, trades, analysis, onClose)
    }
}

private class Candle(val t: Long, val o: Double, val h: Double, val l: Double, val c: Double, val v: Double)

private class Indicators(
    val ema12: DoubleArray,
    val ema26: DoubleArray,
    val bbUp: DoubleArray,
    val bbLow: DoubleArray,
    val macd: DoubleArray,
    val signal: DoubleArray,
    val hist: DoubleArray,
    val rsi: DoubleArray,
)

private class ViewWindow(val start: Int, val end: Int)

private val INTERVAL_LABELS = listOf("Oto", "5sn", "30sn", "1dk", "5dk", "15dk", "1sa")
private val INTERVAL_LABELS_EN = listOf("Auto", "5s", "30s", "1m", "5m", "15m", "1h")
private val INTERVAL_MS = longArrayOf(0L, 5_000L, 30_000L, 60_000L, 300_000L, 900_000L, 3_600_000L)
private val RANGE_LABELS = listOf("Tümü", "1sa", "15dk", "5dk")
private val RANGE_LABELS_EN = listOf("All", "1h", "15m", "5m")
private val RANGE_MS = longArrayOf(0L, 3_600_000L, 900_000L, 300_000L)
private val AUTO_BUCKETS_MS =
    longArrayOf(1_000L, 2_000L, 5_000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L, 600_000L, 900_000L, 1_800_000L, 3_600_000L, 14_400_000L, 86_400_000L)
private const val MIN_BARS = 10
private const val DEFAULT_BARS = 70f

private val ColorEma12 = Color(0xFFE0B82F)
private val ColorEma26 = Color(0xFF4795FF)
private val ColorBoll = Color(0xFFBA85FF)
private val ColorVwap = Color(0xFFFF9F43)
private val ColorVolume = Color(0xFF4FB3A9)
private val ColorRsi = Color(0xFFA67CE0)

@Composable
private fun FullScreenChartContent(
    symbol: String,
    ticks: List<ChartTick>,
    trades: List<ChartTrade>,
    analysis: TechnicalAnalysisDto?,
    onClose: () -> Unit,
) {
    val en = LocalUiLanguage.current == "en"
    val density = LocalDensity.current

    // Palette: read once per composition so the dialog follows the light / dark theme of the app.
    val bg = Ink
    val panel = Panel
    val gridColor = Line.copy(alpha = 0.55f)
    val up = Green
    val down = Red
    val gold = Gold
    val muted = Muted
    val strong = AppText

    var chartType by remember(symbol) { mutableIntStateOf(0) } // 0 candles, 1 line, 2 area
    var range by remember(symbol) { mutableIntStateOf(0) }
    var interval by remember(symbol) { mutableIntStateOf(0) }
    var showEma by remember(symbol) { mutableStateOf(true) }
    var showBoll by remember(symbol) { mutableStateOf(false) }
    var showVwap by remember(symbol) { mutableStateOf(false) }
    var showVolume by remember(symbol) { mutableStateOf(true) }
    var sub by remember(symbol) { mutableIntStateOf(0) } // 0 none, 1 MACD, 2 RSI

    // The price list is mutated in place by the live feed, so recompute whenever its size or last tick changes.
    val version = ticks.size to ticks.lastOrNull()?.t
    val clean = remember(version) { ticks.toList().withoutOutliers() }
    val scoped =
        remember(clean, range) {
            val windowMs = RANGE_MS[range]
            if (windowMs == 0L || clean.size < 2) {
                clean
            } else {
                val from = clean.last().t - windowMs
                clean.filter { it.t >= from }.let { if (it.size >= 2) it else clean }
            }
        }
    val bucketMs = remember(scoped, interval) { if (interval > 0) INTERVAL_MS[interval] else autoBucket(scoped) }
    val tradeVersion = trades.size to trades.lastOrNull()?.t
    val candles = remember(scoped, bucketMs, tradeVersion) { buildCandles(scoped, trades.toList(), bucketMs) }
    val indicators = remember(candles) { computeIndicators(candles) }
    val vwapValue = analysis?.vwap?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }

    var visible by remember(symbol, bucketMs, range) { mutableFloatStateOf(DEFAULT_BARS) }
    var offset by remember(symbol, bucketMs, range) { mutableFloatStateOf(0f) }
    var selected by remember(symbol, bucketMs, range) { mutableIntStateOf(-1) }
    var plotWidthPx by remember { mutableFloatStateOf(1f) }
    val axisPx = with(density) { AXIS_WIDTH_DP.dp.toPx() }
    val candleCount = rememberUpdatedState(candles.size)

    val pattern =
        when {
            bucketMs < 60_000L -> "HH:mm:ss"
            (scoped.lastOrNull()?.t ?: 0L) - (scoped.firstOrNull()?.t ?: 0L) > 20 * 3_600_000L -> "dd.MM HH:mm"
            else -> "HH:mm"
        }
    val timeFormat = remember(pattern) { java.text.SimpleDateFormat(pattern, Locale.getDefault()) }
    val measurer = rememberTextMeasurer()

    val n = candles.size
    val window = computeWindow(n, visible, offset)
    val last = candles.lastOrNull()
    val shown = candles.getOrNull(selected) ?: last
    val periodFirst = scoped.firstOrNull()?.p?.toDouble()
    val periodChange = if (periodFirst != null && periodFirst != 0.0 && last != null) (last.c - periodFirst) / periodFirst * 100.0 else 0.0
    val trendColor = if (periodChange >= 0.0) up else down

    Box(Modifier.fillMaxSize().background(bg).systemBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            // ---- header ----
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(symbol, color = strong, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(last?.let { formatPrice(it.c) } ?: "—", color = trendColor, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            (if (periodChange >= 0.0) "+" else "") + String.format(Locale.US, "%.2f%%", periodChange),
                            color = trendColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(panel)
                        .border(1.dp, Line, CircleShape)
                        .semantics { contentDescription = if (en) "Close chart" else "Grafiği kapat" }
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", color = strong, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }

            // ---- legend of the selected (or latest) candle ----
            if (shown != null) {
                val col = if (shown.c >= shown.o) up else down
                val chg = if (shown.o != 0.0) (shown.c - shown.o) / shown.o * 100.0 else 0.0
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LegendItem(if (en) "O" else "A", formatPrice(shown.o), col, muted)
                    LegendItem(if (en) "H" else "Y", formatPrice(shown.h), col, muted)
                    LegendItem(if (en) "L" else "D", formatPrice(shown.l), col, muted)
                    LegendItem(if (en) "C" else "K", formatPrice(shown.c), col, muted)
                    LegendItem("%", (if (chg >= 0.0) "+" else "") + String.format(Locale.US, "%.2f", chg), col, muted)
                    LegendItem(if (en) "Vol" else "Hac", formatVolume(shown.v), ColorVolume, muted)
                    if (selected >= 0) {
                        LegendItem("", timeFormat.format(java.util.Date(shown.t)), muted, muted)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))

            // ---- controls ----
            ChipRow {
                ChartChip(if (en) "Candles" else "Mum", chartType == 0, gold, panel) { chartType = 0 }
                ChartChip(if (en) "Line" else "Çizgi", chartType == 1, gold, panel) { chartType = 1 }
                ChartChip(if (en) "Area" else "Alan", chartType == 2, gold, panel) { chartType = 2 }
                Spacer(Modifier.width(6.dp))
                (if (en) RANGE_LABELS_EN else RANGE_LABELS).forEachIndexed { i, label ->
                    ChartChip(label, range == i, strong, panel) { range = i }
                }
            }
            Spacer(Modifier.height(4.dp))
            ChipRow {
                (if (en) INTERVAL_LABELS_EN else INTERVAL_LABELS).forEachIndexed { i, label ->
                    ChartChip(label, interval == i, strong, panel) { interval = i }
                }
            }
            Spacer(Modifier.height(4.dp))
            ChipRow {
                ChartChip("EMA 12/26", showEma, ColorEma12, panel) { showEma = !showEma }
                ChartChip("Bollinger", showBoll, ColorBoll, panel) { showBoll = !showBoll }
                ChartChip("VWAP", showVwap, ColorVwap, panel) { showVwap = !showVwap }
                ChartChip(if (en) "Volume" else "Hacim", showVolume, ColorVolume, panel) { showVolume = !showVolume }
                ChartChip("MACD", sub == 1, up, panel) { sub = if (sub == 1) 0 else 1 }
                ChartChip("RSI", sub == 2, ColorRsi, panel) { sub = if (sub == 2) 0 else 2 }
            }
            Spacer(Modifier.height(6.dp))

            // ---- chart ----
            if (n < 2) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(if (en) "Collecting data…" else "Veri toplanıyor…", color = muted, fontSize = 13.sp)
                }
            } else {
                Canvas(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(start = 4.dp, bottom = 6.dp)
                        .onSizeChanged { plotWidthPx = (it.width - axisPx).coerceAtLeast(1f) }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val total = candleCount.value
                                val maxBars = total.toFloat().coerceAtLeast(2f)
                                val minBars = min(MIN_BARS, total).toFloat().coerceAtLeast(2f)
                                val barW = (plotWidthPx / (visible + 1.5f)).coerceAtLeast(1f)
                                visible = (visible / zoom).coerceIn(minBars, maxBars)
                                offset = (offset + pan.x / barW).coerceIn(0f, (total - visible).coerceAtLeast(0f))
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    visible = DEFAULT_BARS
                                    offset = 0f
                                    selected = -1
                                },
                                onTap = { pos ->
                                    val total = candleCount.value
                                    val w = computeWindow(total, visible, offset)
                                    val count = w.end - w.start
                                    if (count > 0 && pos.x <= plotWidthPx) {
                                        val barW = plotWidthPx / (count + 1.5f)
                                        val idx = (w.start + (pos.x / barW).toInt()).coerceIn(w.start, w.end - 1)
                                        selected = if (selected == idx) -1 else idx
                                    }
                                },
                            )
                        },
                ) {
                    drawChart(
                        ChartDraw(
                            candles = candles,
                            ind = indicators,
                            window = window,
                            chartType = chartType,
                            showEma = showEma,
                            showBoll = showBoll,
                            showVwap = showVwap,
                            showVolume = showVolume,
                            sub = sub,
                            vwap = vwapValue,
                            selected = selected,
                            axisPx = axisPx,
                            grid = gridColor,
                            up = up,
                            down = down,
                            gold = gold,
                            muted = muted,
                            strong = strong,
                            bg = bg,
                            measurer = measurer,
                            timeFormat = timeFormat,
                        ),
                    )
                }
            }
            Text(
                if (en) "Pinch to zoom · drag to pan · tap a candle for details · double-tap to reset" else "Yakınlaştırmak için çimdikleyin · kaydırın · ayrıntı için mumlara dokunun · sıfırlamak için çift dokunun",
                color = muted,
                fontSize = 9.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
    }
}

private const val AXIS_WIDTH_DP = 62

@Composable
private fun LegendItem(
    label: String,
    value: String,
    valueColor: Color,
    labelColor: Color,
) {
    Row {
        if (label.isNotEmpty()) {
            Text(label, color = labelColor, fontSize = 11.sp)
            Spacer(Modifier.width(3.dp))
        }
        Text(value, color = valueColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun ChartChip(
    text: String,
    selected: Boolean,
    accent: Color,
    panel: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.16f) else panel)
            .border(1.dp, if (selected) accent else Line, shape)
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp),
    ) {
        Text(text, color = if (selected) accent else Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Data preparation
// ---------------------------------------------------------------------------------------------------------------

private fun autoBucket(ticks: List<ChartTick>): Long {
    if (ticks.size < 2) return AUTO_BUCKETS_MS[0]
    val span = ticks.last().t - ticks.first().t
    for (b in AUTO_BUCKETS_MS) if (span / b <= 80) return b
    return AUTO_BUCKETS_MS.last()
}

private class CandleBuilder(var t: Long, var o: Double, var h: Double, var l: Double, var c: Double, var v: Double)

private fun buildCandles(
    ticks: List<ChartTick>,
    trades: List<ChartTrade>,
    bucketMs: Long,
): List<Candle> {
    if (ticks.isEmpty() || bucketMs <= 0L) return emptyList()
    val map = LinkedHashMap<Long, CandleBuilder>()
    var prevClose: Double? = null
    for (tick in ticks) {
        val key = (tick.t / bucketMs) * bucketMs
        val p = tick.p.toDouble()
        val b = map[key]
        if (b == null) {
            val open = prevClose ?: p
            map[key] = CandleBuilder(key, open, max(open, p), min(open, p), p, 0.0)
        } else {
            if (p > b.h) b.h = p
            if (p < b.l) b.l = p
            b.c = p
        }
        prevClose = p
    }
    val firstKey = map.keys.first()
    for (trade in trades) {
        val key = (trade.t / bucketMs) * bucketMs
        if (key < firstKey) continue
        map[key]?.let { it.v += trade.qty }
    }
    return map.values.map { Candle(it.t, it.o, it.h, it.l, it.c, it.v) }
}

private fun ema(
    values: DoubleArray,
    period: Int,
): DoubleArray {
    val out = DoubleArray(values.size)
    if (values.isEmpty()) return out
    val k = 2.0 / (period + 1)
    out[0] = values[0]
    for (i in 1 until values.size) out[i] = values[i] * k + out[i - 1] * (1 - k)
    return out
}

private fun computeIndicators(candles: List<Candle>): Indicators {
    val n = candles.size
    val closes = DoubleArray(n) { candles[it].c }
    val e12 = ema(closes, 12)
    val e26 = ema(closes, 26)
    val up = DoubleArray(n) { Double.NaN }
    val low = DoubleArray(n) { Double.NaN }
    for (i in 19 until n) {
        var sum = 0.0
        for (j in i - 19..i) sum += closes[j]
        val mean = sum / 20.0
        var variance = 0.0
        for (j in i - 19..i) variance += (closes[j] - mean) * (closes[j] - mean)
        val d = sqrt(variance / 20.0)
        up[i] = mean + 2 * d
        low[i] = mean - 2 * d
    }
    val macd = DoubleArray(n) { e12[it] - e26[it] }
    val signal = ema(macd, 9)
    val hist = DoubleArray(n) { macd[it] - signal[it] }
    val rsi = DoubleArray(n) { Double.NaN }
    if (n > 14) {
        var gain = 0.0
        var loss = 0.0
        for (i in 1..14) {
            val ch = closes[i] - closes[i - 1]
            if (ch >= 0) gain += ch else loss -= ch
        }
        gain /= 14.0
        loss /= 14.0
        rsi[14] = if (loss == 0.0) 100.0 else 100.0 - 100.0 / (1.0 + gain / loss)
        for (i in 15 until n) {
            val ch = closes[i] - closes[i - 1]
            gain = (gain * 13 + max(ch, 0.0)) / 14.0
            loss = (loss * 13 + max(-ch, 0.0)) / 14.0
            rsi[i] = if (loss == 0.0) 100.0 else 100.0 - 100.0 / (1.0 + gain / loss)
        }
    }
    return Indicators(e12, e26, up, low, macd, signal, hist, rsi)
}

private fun computeWindow(
    n: Int,
    visible: Float,
    offset: Float,
): ViewWindow {
    if (n <= 0) return ViewWindow(0, 0)
    val vc = visible.roundToInt().coerceIn(min(MIN_BARS, n), n)
    val off = offset.roundToInt().coerceIn(0, (n - vc).coerceAtLeast(0))
    val end = n - off
    return ViewWindow((end - vc).coerceAtLeast(0), end)
}

private fun priceDecimals(v: Double): Int {
    val a = abs(v)
    return when {
        a >= 100.0 -> 2
        a >= 1.0 -> 3
        a >= 0.01 -> 5
        else -> 8
    }
}

private fun formatPrice(v: Double): String = String.format(Locale.US, "%." + priceDecimals(v) + "f", v)

private fun formatVolume(v: Double): String =
    when {
        v <= 0.0 -> "0"
        v >= 1e9 -> String.format(Locale.US, "%.2fB", v / 1e9)
        v >= 1e6 -> String.format(Locale.US, "%.2fM", v / 1e6)
        v >= 1e3 -> String.format(Locale.US, "%.2fK", v / 1e3)
        v >= 100 -> String.format(Locale.US, "%.0f", v)
        else -> String.format(Locale.US, "%.2f", v)
    }

// ---------------------------------------------------------------------------------------------------------------
// Drawing
// ---------------------------------------------------------------------------------------------------------------

private class ChartDraw(
    val candles: List<Candle>,
    val ind: Indicators,
    val window: ViewWindow,
    val chartType: Int,
    val showEma: Boolean,
    val showBoll: Boolean,
    val showVwap: Boolean,
    val showVolume: Boolean,
    val sub: Int,
    val vwap: Double?,
    val selected: Int,
    val axisPx: Float,
    val grid: Color,
    val up: Color,
    val down: Color,
    val gold: Color,
    val muted: Color,
    val strong: Color,
    val bg: Color,
    val measurer: TextMeasurer,
    val timeFormat: java.text.SimpleDateFormat,
)

private fun DrawScope.label(
    m: TextMeasurer,
    text: String,
    x: Float,
    yCenter: Float,
    color: Color,
    sizeSp: Float,
    anchor: Int = 0, // 0 = left edge at x, 1 = centred on x, 2 = right edge at x
    bold: Boolean = false,
) {
    val layout =
        m.measure(
            text,
            TextStyle(color = color, fontSize = sizeSp.sp, fontFamily = FontFamily.Monospace, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal),
        )
    val w = layout.size.width.toFloat()
    val px =
        when (anchor) {
            1 -> x - w / 2f
            2 -> x - w
            else -> x
        }
    drawText(layout, topLeft = Offset(px, yCenter - layout.size.height / 2f))
}

private fun DrawScope.tag(
    m: TextMeasurer,
    text: String,
    xLeft: Float,
    yCenter: Float,
    fill: Color,
    textColor: Color,
    width: Float,
) {
    val layout = m.measure(text, TextStyle(color = textColor, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold))
    val h = layout.size.height + 4.dp.toPx()
    drawRoundRect(
        fill,
        topLeft = Offset(xLeft, yCenter - h / 2f),
        size = Size(width, h),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
    )
    drawText(layout, topLeft = Offset(xLeft + 4.dp.toPx(), yCenter - layout.size.height / 2f))
}

private fun DrawScope.drawChart(p: ChartDraw) {
    val c = p.candles
    val start = p.window.start
    val end = p.window.end
    val count = end - start
    if (count < 1) return

    val plotW = size.width - p.axisPx
    val timeH = 20.dp.toPx()
    val totalH = size.height - timeH
    val subH = if (p.sub != 0) totalH * 0.27f else 0f
    val gap = if (p.sub != 0) 8.dp.toPx() else 0f
    val mainH = totalH - subH - gap
    val volZone = if (p.showVolume) mainH * 0.18f else 0f
    val priceH = mainH - volZone * 0.7f
    val barW = plotW / (count + 1.5f)
    fun xAt(i: Int): Float = (i - start + 0.5f) * barW

    // ---- visible price range ----
    var hi = Double.NEGATIVE_INFINITY
    var lo = Double.POSITIVE_INFINITY
    var hiIdx = start
    var loIdx = start
    for (i in start until end) {
        if (c[i].h > hi) {
            hi = c[i].h
            hiIdx = i
        }
        if (c[i].l < lo) {
            lo = c[i].l
            loIdx = i
        }
    }
    val baseRange = (hi - lo).coerceAtLeast(abs(hi) * 0.0005)
    if (p.showBoll) {
        for (i in start until end) {
            val u = p.ind.bbUp[i]
            val d = p.ind.bbLow[i]
            if (!u.isNaN()) hi = max(hi, u)
            if (!d.isNaN()) lo = min(lo, d)
        }
    }
    val vwapInRange = p.vwap?.takeIf { p.showVwap && it > lo - baseRange * 0.5 && it < hi + baseRange * 0.5 }
    if (vwapInRange != null) {
        hi = max(hi, vwapInRange)
        lo = min(lo, vwapInRange)
    }
    if (hi <= lo) {
        hi = lo + max(abs(lo) * 0.001, 0.0001)
    }
    val pad = (hi - lo) * 0.08
    hi += pad
    lo -= pad
    fun yAt(v: Double): Float = ((hi - v) / (hi - lo)).toFloat() * priceH

    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))

    // ---- grid + price axis ----
    for (k in 0..4) {
        val v = hi - (hi - lo) * k / 4.0
        val y = (hi - v).toFloat() / (hi - lo).toFloat() * priceH
        drawLine(p.grid, Offset(0f, y), Offset(plotW, y), strokeWidth = 1f)
        label(p.measurer, formatPrice(v), plotW + 6.dp.toPx(), y.coerceIn(8.dp.toPx(), mainH - 8.dp.toPx()), p.muted, 10f)
    }
    val timeLabels = if (count >= 4) 4 else count
    for (k in 0 until timeLabels) {
        val idx = if (timeLabels <= 1) start else start + (count - 1) * k / (timeLabels - 1)
        val x = xAt(idx)
        drawLine(p.grid.copy(alpha = p.grid.alpha * 0.6f), Offset(x, 0f), Offset(x, totalH), strokeWidth = 1f)
        val text = p.timeFormat.format(java.util.Date(c[idx].t))
        label(p.measurer, text, x.coerceIn(26.dp.toPx(), plotW - 26.dp.toPx()), totalH + timeH / 2f, p.muted, 9f, anchor = 1)
    }

    val upColor = p.up
    val downColor = p.down
    val trendColor = if (c[end - 1].c >= c[start].o) upColor else downColor

    clipRect(0f, 0f, plotW, mainH) {
        // ---- volume bars ----
        if (p.showVolume && volZone > 0f) {
            var maxVol = 0.0
            for (i in start until end) maxVol = max(maxVol, c[i].v)
            if (maxVol > 0.0) {
                for (i in start until end) {
                    val h = (c[i].v / maxVol).toFloat() * volZone
                    if (h <= 0f) continue
                    val col = (if (c[i].c >= c[i].o) upColor else downColor).copy(alpha = 0.35f)
                    drawRect(col, Offset(xAt(i) - barW * 0.35f, mainH - h), Size(barW * 0.7f, h))
                }
            }
        }

        // ---- Bollinger band ----
        if (p.showBoll) {
            val first = max(start, 19)
            if (first < end) {
                val band = Path()
                band.moveTo(xAt(first), yAt(p.ind.bbUp[first]))
                for (i in first + 1 until end) band.lineTo(xAt(i), yAt(p.ind.bbUp[i]))
                for (i in end - 1 downTo first) band.lineTo(xAt(i), yAt(p.ind.bbLow[i]))
                band.close()
                drawPath(band, ColorBoll.copy(alpha = 0.10f))
                val upper = Path()
                val lower = Path()
                upper.moveTo(xAt(first), yAt(p.ind.bbUp[first]))
                lower.moveTo(xAt(first), yAt(p.ind.bbLow[first]))
                for (i in first + 1 until end) {
                    upper.lineTo(xAt(i), yAt(p.ind.bbUp[i]))
                    lower.lineTo(xAt(i), yAt(p.ind.bbLow[i]))
                }
                drawPath(upper, ColorBoll.copy(alpha = 0.9f), style = Stroke(width = 1.2.dp.toPx()))
                drawPath(lower, ColorBoll.copy(alpha = 0.9f), style = Stroke(width = 1.2.dp.toPx()))
            }
        }

        // ---- main series ----
        when (p.chartType) {
            0 -> {
                val bodyW = (barW * 0.68f).coerceAtLeast(1.5f)
                val wick = 1.2.dp.toPx()
                for (i in start until end) {
                    val k = c[i]
                    val col = if (k.c >= k.o) upColor else downColor
                    val x = xAt(i)
                    drawLine(col, Offset(x, yAt(k.h)), Offset(x, yAt(k.l)), strokeWidth = wick)
                    val top = yAt(max(k.o, k.c))
                    val bottom = yAt(min(k.o, k.c))
                    drawRect(col, Offset(x - bodyW / 2f, top), Size(bodyW, max(bottom - top, 1.dp.toPx())))
                }
            }
            else -> {
                val line = Path()
                for (i in start until end) {
                    if (i == start) line.moveTo(xAt(i), yAt(c[i].c)) else line.lineTo(xAt(i), yAt(c[i].c))
                }
                val lineColor = if (p.chartType == 1) p.gold else trendColor
                if (p.chartType == 2) {
                    val fill = Path()
                    fill.addPath(line)
                    fill.lineTo(xAt(end - 1), priceH)
                    fill.lineTo(xAt(start), priceH)
                    fill.close()
                    drawPath(fill, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.38f), lineColor.copy(alpha = 0f)), startY = 0f, endY = priceH))
                }
                drawPath(line, lineColor, style = Stroke(width = 2.dp.toPx()))
            }
        }

        // ---- EMA ----
        if (p.showEma) {
            val e12 = Path()
            val e26 = Path()
            for (i in start until end) {
                if (i == start) {
                    e12.moveTo(xAt(i), yAt(p.ind.ema12[i]))
                    e26.moveTo(xAt(i), yAt(p.ind.ema26[i]))
                } else {
                    e12.lineTo(xAt(i), yAt(p.ind.ema12[i]))
                    e26.lineTo(xAt(i), yAt(p.ind.ema26[i]))
                }
            }
            drawPath(e12, ColorEma12, style = Stroke(width = 1.4.dp.toPx()))
            drawPath(e26, ColorEma26, style = Stroke(width = 1.4.dp.toPx()))
        }

        // ---- VWAP ----
        if (vwapInRange != null) {
            val y = yAt(vwapInRange)
            drawLine(ColorVwap, Offset(0f, y), Offset(plotW, y), strokeWidth = 1.2.dp.toPx(), pathEffect = dash)
        }

        // ---- high / low markers ----
        val markX = { i: Int -> xAt(i).coerceIn(34.dp.toPx(), plotW - 34.dp.toPx()) }
        if (hiIdx != loIdx || count > 1) {
            label(p.measurer, formatPrice(c[hiIdx].h), markX(hiIdx), (yAt(c[hiIdx].h) - 9.dp.toPx()).coerceAtLeast(6.dp.toPx()), p.strong, 9f, anchor = 1)
            label(p.measurer, formatPrice(c[loIdx].l), markX(loIdx), (yAt(c[loIdx].l) + 9.dp.toPx()).coerceAtMost(priceH + 4.dp.toPx()), p.strong, 9f, anchor = 1)
        }
    }

    // ---- last price line + tag ----
    val lastClose = c[c.size - 1].c
    val lastColor = if (c[c.size - 1].c >= c[c.size - 1].o) upColor else downColor
    val yLast = yAt(lastClose)
    if (yLast in 0f..priceH) {
        drawLine(lastColor.copy(alpha = 0.75f), Offset(0f, yLast), Offset(plotW, yLast), strokeWidth = 1.dp.toPx(), pathEffect = dash)
        tag(p.measurer, formatPrice(lastClose), plotW + 2.dp.toPx(), yLast, lastColor, Color.White, p.axisPx - 4.dp.toPx())
    }
    if (vwapInRange != null) {
        tag(p.measurer, "VWAP", plotW + 2.dp.toPx(), yAt(vwapInRange), ColorVwap, Color.White, p.axisPx - 4.dp.toPx())
    }

    // ---- sub panel ----
    if (p.sub != 0 && subH > 0f) {
        val top = mainH + gap
        drawRect(p.grid.copy(alpha = 0.12f), Offset(0f, top), Size(plotW, subH))
        drawLine(p.grid, Offset(0f, top), Offset(plotW, top), strokeWidth = 1f)
        clipRect(0f, top, plotW, top + subH) {
            if (p.sub == 1) {
                var sHi = Double.NEGATIVE_INFINITY
                var sLo = Double.POSITIVE_INFINITY
                for (i in start until end) {
                    for (v in doubleArrayOf(p.ind.macd[i], p.ind.signal[i], p.ind.hist[i])) {
                        if (v > sHi) sHi = v
                        if (v < sLo) sLo = v
                    }
                }
                sHi = max(sHi, 0.0)
                sLo = min(sLo, 0.0)
                if (sHi - sLo < 1e-12) {
                    sHi += 1e-6
                    sLo -= 1e-6
                }
                val m = (sHi - sLo) * 0.1
                sHi += m
                sLo -= m
                fun sy(v: Double): Float = top + ((sHi - v) / (sHi - sLo)).toFloat() * subH
                val zero = sy(0.0)
                drawLine(p.muted.copy(alpha = 0.5f), Offset(0f, zero), Offset(plotW, zero), strokeWidth = 1f, pathEffect = dash)
                for (i in start until end) {
                    val h = p.ind.hist[i]
                    val col = (if (h >= 0) upColor else downColor).copy(alpha = 0.65f)
                    val y = sy(h)
                    drawRect(col, Offset(xAt(i) - barW * 0.3f, min(y, zero)), Size(barW * 0.6f, max(abs(y - zero), 1f)))
                }
                val mLine = Path()
                val sLine = Path()
                for (i in start until end) {
                    if (i == start) {
                        mLine.moveTo(xAt(i), sy(p.ind.macd[i]))
                        sLine.moveTo(xAt(i), sy(p.ind.signal[i]))
                    } else {
                        mLine.lineTo(xAt(i), sy(p.ind.macd[i]))
                        sLine.lineTo(xAt(i), sy(p.ind.signal[i]))
                    }
                }
                drawPath(mLine, upColor, style = Stroke(width = 1.6.dp.toPx()))
                drawPath(sLine, ColorEma26, style = Stroke(width = 1.2.dp.toPx()))
            } else {
                fun ry(v: Double): Float = top + ((100.0 - v) / 100.0).toFloat() * subH
                drawRect(ColorRsi.copy(alpha = 0.08f), Offset(0f, ry(70.0)), Size(plotW, ry(30.0) - ry(70.0)))
                drawLine(downColor.copy(alpha = 0.6f), Offset(0f, ry(70.0)), Offset(plotW, ry(70.0)), strokeWidth = 1f, pathEffect = dash)
                drawLine(upColor.copy(alpha = 0.6f), Offset(0f, ry(30.0)), Offset(plotW, ry(30.0)), strokeWidth = 1f, pathEffect = dash)
                val line = Path()
                var started = false
                for (i in start until end) {
                    val v = p.ind.rsi[i]
                    if (v.isNaN()) continue
                    if (!started) {
                        line.moveTo(xAt(i), ry(v))
                        started = true
                    } else {
                        line.lineTo(xAt(i), ry(v))
                    }
                }
                drawPath(line, ColorRsi, style = Stroke(width = 1.6.dp.toPx()))
            }
        }
        if (p.sub == 2) {
            label(p.measurer, "70", plotW + 6.dp.toPx(), top + (1f - 0.70f) * subH, p.muted, 9f)
            label(p.measurer, "30", plotW + 6.dp.toPx(), top + (1f - 0.30f) * subH, p.muted, 9f)
        }
        val title =
            if (p.sub == 1) {
                "MACD 12·26·9"
            } else {
                val v = p.ind.rsi[end - 1]
                "RSI 14" + if (v.isNaN()) "" else "  " + String.format(Locale.US, "%.1f", v)
            }
        label(p.measurer, title, 6.dp.toPx(), top + 9.dp.toPx(), if (p.sub == 1) upColor else ColorRsi, 9f, bold = true)
    }

    // ---- crosshair ----
    if (p.selected in start until end) {
        val k = c[p.selected]
        val x = xAt(p.selected)
        val cross = p.strong.copy(alpha = 0.55f)
        drawLine(cross, Offset(x, 0f), Offset(x, totalH), strokeWidth = 1.dp.toPx(), pathEffect = dash)
        val y = yAt(k.c)
        if (y in 0f..priceH) {
            drawLine(cross, Offset(0f, y), Offset(plotW, y), strokeWidth = 1.dp.toPx(), pathEffect = dash)
            tag(p.measurer, formatPrice(k.c), plotW + 2.dp.toPx(), y, p.gold, Color.Black, p.axisPx - 4.dp.toPx())
        }
        drawCircle(if (k.c >= k.o) upColor else downColor, radius = 4.dp.toPx(), center = Offset(x, y.coerceIn(0f, priceH)))
        val text = p.timeFormat.format(java.util.Date(k.t))
        val layout = p.measurer.measure(text, TextStyle(color = Color.Black, fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold))
        val tw = layout.size.width + 10.dp.toPx()
        val tx = (x - tw / 2f).coerceIn(0f, plotW - tw)
        drawRoundRect(p.gold, Offset(tx, totalH + 1.dp.toPx()), Size(tw, timeH - 2.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
        drawText(layout, topLeft = Offset(tx + 5.dp.toPx(), totalH + timeH / 2f - layout.size.height / 2f))
    }
}
