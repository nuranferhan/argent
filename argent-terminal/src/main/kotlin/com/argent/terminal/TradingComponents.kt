package com.argent.terminal

import com.argent.client.core.*

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ChartGeometry
import com.argent.client.core.OrderBookDto
import com.argent.client.core.TechnicalAnalysisDto
import com.argent.client.core.TickerDto
import com.argent.client.core.UiStrings
import com.argent.client.core.UiTextKey
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentGreenDim
import com.argent.terminal.ui.ArgentLine
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentRedDim
import com.argent.terminal.ui.ArgentSilver
import java.math.BigDecimal
import java.util.Locale

@Composable
internal fun ChartPanel(
    symbol: String,
    ticker: TickerDto?,
    points: List<Float>,
    book: OrderBookDto,
    serverAnalysis: TechnicalAnalysisDto?,
    ticks: List<TickPoint> = emptyList(),
    candleMode: Boolean = false,
    timeframeSeconds: Int = 60,
    onCandleMode: (Boolean) -> Unit = {},
    onTimeframe: (Int) -> Unit = {},
    expanded: Boolean = false,
    onExpand: () -> Unit = {},
) {
    val language = LocalUiLanguage.current
    var showEma by remember(symbol) { mutableStateOf(false) }
    var showBollinger by remember(symbol) { mutableStateOf(false) }
    var showVwap by remember(symbol) { mutableStateOf(false) }
    var showMacd by remember(symbol) { mutableStateOf(false) }
    var showSma by remember(symbol) { mutableStateOf(false) }
    var showRsi by remember(symbol) { mutableStateOf(false) }
    val change = if (points.size >= 2) points.last() - points.first() else 0f
    val changePct = if (points.size >= 2 && points.first() != 0f) change / points.first() * 100f else 0f
    Column(
        Modifier.fillMaxWidth().height(if (expanded) 760.dp else 360.dp).padding(8.dp).background(ArgentPanel, RoundedCornerShape(8.dp)).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(symbol, color = ArgentSilver, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
            Spacer(Modifier.width(12.dp))
            Text(ticker?.price ?: "—", color = ArgentGold, fontFamily = FontFamily.Monospace, fontSize = 24.sp)
            Spacer(Modifier.width(12.dp))
            Text(
                (if (changePct >= 0) "+" else "") + String.format("%.2f%%", changePct),
                color = if (changePct >= 0) ArgentGreen else ArgentRed,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
            )
            Spacer(Modifier.width(16.dp))
            Text(
                UiStrings.formatted(
                    UiTextKey.MARKET_BID_ASK,
                    language,
                    book.bestBid ?: ticker?.bid ?: "—",
                    book.bestAsk ?: ticker?.ask ?: "—",
                ),
                color = ArgentMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp),
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onExpand) { Text(if (expanded) "Kapat" else "⛶", color = ArgentGold) }
        }
        Spacer(Modifier.height(8.dp))
        val pointSnapshot = points.toList()
        val safePoints =
            pointSnapshot.ifEmpty {
                listOfNotNull(ticker?.price?.toFloatOrNull()?.takeIf(Float::isFinite))
            }
        val priceScale = ticker?.price?.substringAfter('.', "")?.length?.coerceIn(0, 8) ?: 2
        val analysis: TechnicalAnalysisDto? =
            remember(serverAnalysis, safePoints.size, safePoints.lastOrNull(), symbol) {
                if (safePoints.isEmpty() && serverAnalysis == null) {
                    null
                } else {
                    val local =
                        LocalTechnicalAnalysis.compute(
                            symbol,
                            safePoints,
                            ticker?.source,
                            ticker?.timestamp?.takeIf { it > 0 } ?: System.currentTimeMillis(),
                            priceScale,
                        )
                    LocalTechnicalAnalysis.merge(serverAnalysis, local)
                }
            }
        var heikin by remember(symbol) { mutableStateOf(false) }
        val tickSnapshot = ticks.toList()
        val candles =
            remember(tickSnapshot.size, tickSnapshot.lastOrNull(), timeframeSeconds, heikin) {
                val raw = CandleAggregator.aggregate(tickSnapshot, timeframeSeconds)
                CandleAggregator.truncate(if (heikin) CandleAggregator.heikinAshi(raw) else raw, 240)
            }
        val useCandles = candleMode && candles.isNotEmpty()
        val series = if (useCandles) CandleAggregator.closes(candles) else safePoints
        val ema12 = remember(series) { ChartIndicators.ema(series, 12) }
        val ema26 = remember(series) { ChartIndicators.ema(series, 26) }
        val (bollingerUpper, bollingerLower) = remember(series) { ChartIndicators.bollinger(series) }
        val sma20 = remember(series) { ChartIndicators.sma(series, 20) }
        val sma50 = remember(series) { ChartIndicators.sma(series, 50) }
        val vwapValue = analysis?.vwap?.toFloatOrNull()?.takeIf(Float::isFinite)
        val overlays = buildList {
            if (showEma) {
                add(PriceOverlay(ema12, ArgentGreen))
                add(PriceOverlay(ema26, Color(0xFF4795FF)))
            }
            if (showSma) {
                add(PriceOverlay(sma20, Color(0xFFFFB347)))
                add(PriceOverlay(sma50, Color(0xFF5CE1E6)))
            }
            if (showBollinger) {
                add(PriceOverlay(bollingerUpper, Color(0xFFBA85FF)))
                add(PriceOverlay(bollingerLower, Color(0xFFBA85FF)))
            }
            if (showVwap && vwapValue != null) add(PriceOverlay(List(series.size) { vwapValue }, ArgentRed))
        }
        val chartScale = remember(safePoints, candles, useCandles, overlays) {
            val base = if (useCandles) candles.flatMap { listOf(it.high, it.low) } else safePoints
            ChartGeometry.scale(base + overlays.flatMap { it.points.filter(Float::isFinite) })
        }
        val axisValues = chartScale.axisValues
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IndicatorToggle(if (language == "en") "EMA" else "EMA", showEma) { showEma = !showEma }
            IndicatorToggle("SMA", showSma) { showSma = !showSma }
            IndicatorToggle(if (language == "en") "Bollinger" else "Bollinger", showBollinger) { showBollinger = !showBollinger }
            IndicatorToggle(if (language == "en") "VWAP" else "VWAP", showVwap, enabled = vwapValue != null) { showVwap = !showVwap }
            IndicatorToggle("MACD", showMacd) { showMacd = !showMacd }
            IndicatorToggle("RSI", showRsi) { showRsi = !showRsi }
            Spacer(Modifier.width(8.dp))
            IndicatorToggle(if (language == "en") "Candles" else "Mum", candleMode) { onCandleMode(!candleMode) }
            if (candleMode) {
                IndicatorToggle("HA", heikin) { heikin = !heikin }
                CandleAggregator.timeframes.forEach { seconds ->
                    IndicatorToggle(CommandLine.timeframeLabel(seconds), timeframeSeconds == seconds) { onTimeframe(seconds) }
                }
            }
        }
        if (candleMode && candles.isEmpty()) {
            Text(
                if (language == "en") "Waiting for timestamped ticks to build candles…" else "Mum oluşturmak için zaman damgalı veri bekleniyor…",
                color = ArgentMuted,
                fontSize = 9.sp,
            )
        }
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(68.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                axisValues.forEach { value ->
                    Text(
                        String.format(Locale.US, "%.2f", value),
                        color = ArgentMuted,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            if (useCandles) {
                CandleChart(
                    candles = candles,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    upColor = ArgentGreen,
                    downColor = ArgentRed,
                    gridColor = ArgentLine.copy(alpha = 0.65f),
                    tagColor = ArgentGold,
                    overlays = overlays,
                    timeframeSeconds = timeframeSeconds,
                )
            } else {
                SharedPricePlot(
                    points = safePoints,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    lineColor = ArgentGold,
                    gridColor = ArgentLine.copy(alpha = 0.65f),
                    fillColor = ArgentGold,
                    overlays = overlays,
                    crosshair = true,
                    lastPriceTag = true,
                )
            }
        }
        if (showMacd) {
            val macdPoints = remember(series) { ChartIndicators.macd(series) }
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("MACD", color = ArgentMuted, fontSize = 9.sp, modifier = Modifier.width(68.dp))
                SharedPricePlot(
                    points = macdPoints,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    lineColor = ArgentGreen,
                    gridColor = ArgentLine.copy(alpha = 0.45f),
                    crosshair = true,
                )
            }
        }
        if (showRsi) {
            val rsiPoints = remember(series) { ChartIndicators.rsi(series) }
            val rsiGuides = remember(series) { rsiGuideOverlays(rsiPoints.size) }
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("RSI 14", color = ArgentMuted, fontSize = 9.sp, modifier = Modifier.width(68.dp))
                SharedPricePlot(
                    points = rsiPoints,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    lineColor = Color(0xFF4795FF),
                    gridColor = ArgentLine.copy(alpha = 0.45f),
                    overlays = rsiGuides,
                    crosshair = true,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 68.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            chartScale.sampleLabels.forEach { label ->
                Text(label.toString(), color = ArgentMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TechnicalMetric(
                UiStrings.text(UiTextKey.TREND, language),
                when (analysis?.trend) {
                    "UPWARD" -> UiStrings.text(UiTextKey.UPWARD, language)
                    "DOWNWARD" -> UiStrings.text(UiTextKey.DOWNWARD, language)
                    "MIXED" -> UiStrings.text(UiTextKey.MIXED, language)
                    "INSUFFICIENT_DATA" ->
                        if ((analysis?.sampleCount ?: 0) > 0) {
                            (if (language == "en") "Collecting " else "Veri toplanıyor ") + "${analysis?.sampleCount}/50"
                        } else {
                            UiStrings.text(UiTextKey.WAITING_FOR_DATA, language)
                        }
                    else -> UiStrings.text(UiTextKey.WAITING_FOR_DATA, language)
                },
            )
            TechnicalMetric("RSI 14", analysis?.rsi14 ?: "—")
            TechnicalMetric("SMA 20", analysis?.sma20 ?: "—")
            TechnicalMetric("SMA 50", analysis?.sma50 ?: "—")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TechnicalMetric("EMA 12 / 26", "${analysis?.ema12 ?: "—"} / ${analysis?.ema26 ?: "—"}")
            TechnicalMetric("MACD / signal", "${analysis?.macd ?: "—"} / ${analysis?.macdSignal ?: "—"}")
            TechnicalMetric("Bollinger 20", "${analysis?.bollingerLower20 ?: "—"} / ${analysis?.bollingerUpper20 ?: "—"}")
            TechnicalMetric("VWAP · 1m", analysis?.vwap ?: "—")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TechnicalMetric(UiStrings.text(UiTextKey.TWENTY_SAMPLE_CHANGE, language), analysis?.change20Pct ?: "—")
            TechnicalMetric(UiStrings.text(UiTextKey.SAMPLE_COUNT, language), analysis?.sampleCount?.toString() ?: "0")
        }
        val observedAt =
            analysis?.timestamp?.takeIf { it > 0 }?.let {
                java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(it))
            } ?: "—"
        Text(
            UiStrings.formatted(
                UiTextKey.RECENT_PRICE_OBSERVATIONS,
                language,
                analysis?.source ?: ticker?.source ?: if (language == "en") "source pending" else "kaynak bekleniyor",
                observedAt,
            ),
            color = ArgentMuted,
            fontSize = 9.sp,
        )
    }
}

/** Dotted reference levels for the RSI pane: 30 (oversold) and 70 (overbought). */
private fun rsiGuideOverlays(size: Int): List<PriceOverlay> =
    listOf(
        PriceOverlay(List(size) { 30f }, ArgentGreen.copy(alpha = 0.55f)),
        PriceOverlay(List(size) { 70f }, ArgentRed.copy(alpha = 0.55f)),
    )

@Composable
private fun IndicatorToggle(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Text(
        label,
        color = when {
            !enabled -> ArgentMuted.copy(alpha = 0.45f)
            selected -> ArgentGold
            else -> ArgentMuted
        },
        fontSize = 9.sp,
        modifier = Modifier
            .background(if (selected && enabled) ArgentGold.copy(alpha = 0.12f) else ArgentPanel, RoundedCornerShape(5.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    )
}

@Composable
internal fun TechnicalMetric(
    label: String,
    value: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = ArgentMuted, fontSize = 9.sp)
        Text(value, color = ArgentSilver, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
internal fun OrderBookPanel(
    book: OrderBookDto,
    onPrice: (String) -> Unit,
) {
    val english = LocalUiLanguage.current == "en"
    val bids = remember(book.bids) { OrderBookAnalytics.ranked(book.bids, descending = true) }
    val asks = remember(book.asks) { OrderBookAnalytics.ranked(book.asks, descending = false) }
    val stats = remember(book) { OrderBookAnalytics.stats(book) }
    val maxCumulative = maxOf(bids.lastOrNull()?.cumulative ?: 0.0, asks.lastOrNull()?.cumulative ?: 0.0).toFloat()
    Row(Modifier.fillMaxWidth().height(300.dp).padding(8.dp)) {
        BookSide(
            if (english) "BUY" else "ALIŞ",
            bids,
            ArgentGreen,
            ArgentGreenDim,
            maxCumulative,
            Modifier.weight(1f),
            onPrice,
        )
        Column(
            Modifier.width(112.dp).fillMaxHeight().padding(horizontal = 6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SPREAD", color = ArgentMuted, fontSize = 10.sp)
            Text(
                spread(book),
                color = ArgentGold,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                OrderBookAnalytics.formatPercent(stats.spreadPercent),
                color = ArgentMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
            )
            Spacer(Modifier.height(10.dp))
            Text("MID", color = ArgentMuted, fontSize = 10.sp)
            Text(
                OrderBookAnalytics.formatMid(stats.mid),
                color = ArgentSilver,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                maxLines = 1,
            )
            stats.bidShare?.let { share ->
                val bidWeight = share.toFloat().coerceIn(0.02f, 0.98f)
                Spacer(Modifier.height(10.dp))
                Text(if (english) "IMBALANCE" else "DENGE", color = ArgentMuted, fontSize = 10.sp)
                Row(Modifier.fillMaxWidth().height(5.dp).padding(vertical = 1.dp)) {
                    Box(Modifier.weight(bidWeight).fillMaxHeight().background(ArgentGreen))
                    Box(Modifier.weight(1f - bidWeight).fillMaxHeight().background(ArgentRed))
                }
                Text(
                    String.format(Locale.US, "%.0f%% / %.0f%%", share * 100.0, (1.0 - share) * 100.0),
                    color = ArgentMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                )
            }
        }
        BookSide(
            if (english) "SELL" else "SATIŞ",
            asks,
            ArgentRed,
            ArgentRedDim,
            maxCumulative,
            Modifier.weight(1f),
            onPrice,
        )
    }
}

@Composable
internal fun BookSide(
    title: String,
    levels: List<BookLevel>,
    color: Color,
    bar: Color,
    maxCumulative: Float,
    modifier: Modifier,
    onPrice: (String) -> Unit,
) {
    Column(modifier.background(ArgentPanel, RoundedCornerShape(8.dp)).padding(10.dp)) {
        Text(title, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        if (levels.isEmpty()) {
            Text(
                if (LocalUiLanguage.current == "en") "No public levels" else "Açık seviye yok",
                color = ArgentMuted,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Row(Modifier.fillMaxWidth()) {
            Text(
                if (LocalUiLanguage.current == "en") "Price" else "Fiyat",
                color = ArgentMuted,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (LocalUiLanguage.current == "en") "Quantity" else "Miktar",
                color = ArgentMuted,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f),
            )
            Text("Σ", color = ArgentMuted, fontSize = 10.sp, modifier = Modifier.width(54.dp))
            Text("#", color = ArgentMuted, fontSize = 10.sp, modifier = Modifier.width(28.dp))
        }
        LazyColumn {
            itemsIndexed(levels) { index, lvl ->
                val frac = (lvl.cumulative.toFloat() / maxCumulative.coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth().clickable { onPrice(lvl.price) }.padding(vertical = 1.dp)) {
                    Canvas(Modifier.matchParentSize()) {
                        drawRect(
                            bar,
                            topLeft = Offset(size.width * (1f - frac), 0f),
                            size = Size(size.width * frac, size.height),
                        )
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp, horizontal = 2.dp)) {
                        Text(
                            lvl.price,
                            color = color,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = if (index == 0) FontWeight.Bold else null,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            compact(lvl.quantity),
                            color = ArgentSilver,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            OrderBookAnalytics.formatSize(lvl.cumulative),
                            color = ArgentMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            modifier = Modifier.width(54.dp),
                        )
                        Text(
                            lvl.orderCount.toString(),
                            color = ArgentMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.width(28.dp),
                        )
                    }
                }
            }
        }
    }
}

internal fun spread(book: OrderBookDto): String {
    val bid = book.bestBid?.let { runCatching { BigDecimal(it) }.getOrNull() } ?: return "—"
    val ask = book.bestAsk?.let { runCatching { BigDecimal(it) }.getOrNull() } ?: return "—"
    return compact((ask - bid).toPlainString())
}
