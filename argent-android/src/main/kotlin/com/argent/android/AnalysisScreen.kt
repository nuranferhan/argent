package com.argent.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.DcaSimulationResult
import com.argent.client.core.InstrumentDto
import com.argent.client.core.OrderDto
import com.argent.client.core.TechnicalAnalysisDto
import com.argent.client.core.TickerDto
import com.argent.client.core.TradeDto
import com.argent.client.core.fills
import com.argent.client.core.history
import com.argent.client.core.orders
import com.argent.client.core.simulateDca
import com.argent.client.core.technicalAnalysis
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class BacktestResult(
    val strategyPct: Double,
    val holdPct: Double,
    val switches: Int,
    val curve: List<Float>,
    val holdCurve: List<Float>,
    val maxDd: Double,
)

/** Realized P/L per symbol using average cost, from the user's own fills. */
internal fun symbolContributions(orders: List<OrderDto>, fills: List<TradeDto>): List<Pair<String, Double>> {
    val mine = orders.map { it.id }.toSet()
    val holdings = HashMap<String, DoubleArray>() // [quantity, average cost]
    val pnl = HashMap<String, Double>()
    fills.sortedBy { it.executedAt }.forEach { fill ->
        val qty = fill.quantity.toDoubleOrNull() ?: return@forEach
        val price = fill.price.toDoubleOrNull() ?: return@forEach
        val state = holdings.getOrPut(fill.symbol) { doubleArrayOf(0.0, 0.0) }
        when {
            fill.buyOrderId in mine -> {
                val newQty = state[0] + qty
                if (newQty > 0) state[1] = (state[0] * state[1] + qty * price) / newQty
                state[0] = newQty
            }
            fill.sellOrderId in mine -> {
                val closed = minOf(qty, state[0])
                if (closed > 0) pnl[fill.symbol] = (pnl[fill.symbol] ?: 0.0) + (price - state[1]) * closed
                state[0] = (state[0] - qty).coerceAtLeast(0.0)
            }
        }
    }
    return pnl.entries.map { it.key to it.value }.sortedByDescending { kotlin.math.abs(it.second) }
}

internal fun runSmaBacktest(prices: List<Double>): BacktestResult? {
    if (prices.size < 52) return null
    var equity = 1.0
    var previousLong = false
    var switches = 0
    val curve = ArrayList<Float>()
    val hold = ArrayList<Float>()
    val base = prices[49]
    var peak = 1.0
    var maxDd = 0.0
    for (i in 50 until prices.size) {
        val fast = prices.subList(i - 20, i).average()
        val slow = prices.subList(i - 50, i).average()
        val long = fast > slow
        if (long != previousLong) { switches++; previousLong = long }
        if (long) equity *= prices[i] / prices[i - 1]
        peak = maxOf(peak, equity)
        maxDd = maxOf(maxDd, (peak - equity) / peak)
        curve.add(((equity - 1.0) * 100).toFloat())
        hold.add(((prices[i] / base - 1.0) * 100).toFloat())
    }
    return BacktestResult(
        strategyPct = (equity - 1.0) * 100,
        holdPct = (prices.last() / base - 1.0) * 100,
        switches = switches,
        curve = curve,
        holdCurve = hold,
        maxDd = maxDd * 100,
    )
}

private fun trendLabel(trend: String, en: Boolean): String = when (trend) {
    "UPWARD" -> if (en) "Up" else "Yukarı"
    "DOWNWARD" -> if (en) "Down" else "Aşağı"
    "MIXED" -> if (en) "Sideways" else "Yatay"
    else -> if (en) "Insufficient data" else "Yetersiz veri"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnalysisPage(
    api: ArgentApi,
    instruments: List<InstrumentDto>,
    tickers: Map<String, TickerDto>,
    onMessage: (String) -> Unit,
) {
    val en = LocalUiLanguage.current == "en"
    val scope = rememberCoroutineScope()
    val symbols =
        instruments.filter { it.active && it.assetClass != "OPTION" && it.assetClass != "VIOP" }.map { it.symbol }
    var symbol by remember { mutableStateOf("") }
    LaunchedEffect(symbols.size) {
        if (symbol.isBlank() && symbols.isNotEmpty()) symbol = if ("BTCUSDT" in symbols) "BTCUSDT" else symbols.first()
    }
    var analysis by remember { mutableStateOf<TechnicalAnalysisDto?>(null) }
    var analysisFailed by remember { mutableStateOf(false) }
    val chartPoints = remember { mutableStateListOf<Float>() }
    LaunchedEffect(symbol) {
        if (symbol.isBlank()) return@LaunchedEffect
        // Show the last known values of this symbol at once (cache) instead of an empty card while the server answers.
        analysis = TechnicalAnalysisCache.get(symbol)
        analysisFailed = false
        chartPoints.clear()
        while (true) {
            val requested = symbol
            runCatching { api.history(requested).filter { it.symbol.isBlank() || it.symbol == requested }.takeLast(300).mapNotNull { it.price.toFloatOrNull() } }
                .onSuccess { points -> if (isActive && requested == symbol) { chartPoints.clear(); chartPoints.addAll(points) } }
            runCatching { api.technicalAnalysis(symbol) }
                .onSuccess {
                    TechnicalAnalysisCache.put(it.symbol, it)
                    if (it.symbol == symbol && TechnicalAnalysisCache.shouldReplace(analysis, it)) analysis = it
                    analysisFailed = false
                }
                .onFailure { analysisFailed = true }
            delay(3_000)
        }
    }
    var contributions by remember { mutableStateOf<List<Pair<String, Double>>?>(null) }
    LaunchedEffect(Unit) {
        runCatching { symbolContributions(api.orders(), api.fills()) }
            .onSuccess { contributions = it }
            .onFailure { contributions = emptyList(); onMessage(userMessage(it, en)) }
    }
    var budget by remember { mutableStateOf("1000") }
    var installment by remember { mutableStateOf("100") }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { SectionHeader(if (en) "Analysis" else "Analiz", if (en) "Simulation · session data" else "Simülasyon · oturum verisi") }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(symbols.take(60), key = { it }) { sym -> Choice(sym, sym == symbol) { symbol = sym } }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(symbol.ifBlank { "–" }, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(tickers[symbol]?.price ?: "–", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        PercentBadge(tickers[symbol]?.dailyChangePercent?.toDoubleOrNull())
                    }
                    if (chartPoints.size < 3) {
                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                            Text(if (en) "Collecting data…" else "Veri toplanıyor…", color = Muted)
                        }
                    } else {
                        NativeLineChart(chartPoints.toList(), Modifier.fillMaxWidth().height(160.dp))
                    }
                }
            }
        }
        item {
            val a = analysis
            val none = if (en) "Insufficient data" else "Yetersiz veri"
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val trend = a?.trend ?: "INSUFFICIENT_DATA"
                    KpiCard(
                        if (en) "Trend" else "Trend",
                        trendLabel(trend, en),
                        Modifier.weight(1f),
                        valueColor = when (trend) { "UPWARD" -> Green; "DOWNWARD" -> Red; else -> Gold },
                    )
                    KpiCard("RSI 14", a?.rsi14 ?: "–", Modifier.weight(1f), note = if (a?.rsi14 == null) none else null)
                }
                RsiGauge(a?.rsi14?.toDoubleOrNull(), en)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiCard("MACD", a?.macd ?: "–", Modifier.weight(1f), note = a?.macdSignal?.let { "signal $it" } ?: none)
                    KpiCard("VWAP", a?.vwap ?: "–", Modifier.weight(1f), note = if (a?.vwap == null) none else null)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiCard("Bollinger 20", a?.bollingerLower20?.let { "$it / ${a?.bollingerUpper20 ?: "–"}" } ?: "–", Modifier.weight(1f), note = if (a?.bollingerLower20 == null) none else if (en) "lower / upper" else "alt / üst")
                    KpiCard("SMA 20 / 50", "${a?.sma20 ?: "–"} / ${a?.sma50 ?: "–"}", Modifier.weight(1f), note = if (a?.sma20 == null) none else null)
                }
                if (analysisFailed && a == null) {
                    Text(if (en) "Technical data is not available for this symbol yet." else "Bu sembol için teknik veri henüz hazır değil.", color = Muted, fontSize = 11.sp)
                }
            }
        }
        item {
            SectionHeader(if (en) "Contribution by symbol" else "Katkı analizi", if (en) "Realized P/L from your fills (average cost)" else "Gerçekleşen işlemlerden sembol bazlı K/Z (ortalama maliyet)")
        }
        item { ContributionCard(contributions, en) }
        item { SmaBacktestCard(api, symbol, en) }
        item { DcaCard(api, symbol, budget, installment, { budget = it }, { installment = it }, en) }
        item {
            Text(
                if (en) "Analysis uses the observations the app has collected; it is not investment advice." else "Analiz, uygulamanın topladığı gözlemleri kullanır; yatırım tavsiyesi değildir.",
                color = Muted, fontSize = 10.sp,
            )
        }
    }
}

@Composable
private fun RsiGauge(rsi: Double?, en: Boolean) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (en) "RSI zones (30 / 70)" else "RSI bölgeleri (30 / 70)", color = Muted, fontSize = 11.sp)
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
                Row(Modifier.fillMaxSize().clip(RoundedCornerShape(7.dp))) {
                    Box(Modifier.weight(30f).fillMaxHeight().background(Green.copy(alpha = .45f)))
                    Box(Modifier.weight(40f).fillMaxHeight().background(Line))
                    Box(Modifier.weight(30f).fillMaxHeight().background(Red.copy(alpha = .45f)))
                }
                if (rsi != null) {
                    Box(Modifier.offset(x = maxWidth * (rsi / 100.0).coerceIn(0.0, 1.0).toFloat() - 1.5.dp).width(3.dp).fillMaxHeight().background(Gold))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (en) "Oversold" else "Aşırı satım", color = Muted, fontSize = 9.sp)
                Text(if (en) "Overbought" else "Aşırı alım", color = Muted, fontSize = 9.sp)
            }
        }
    }
}

/** Two-line chart (strategy vs buy-and-hold) on a shared scale. */
@Composable
internal fun DualLineChart(first: List<Float>, second: List<Float>, modifier: Modifier = Modifier.fillMaxWidth().height(140.dp)) {
    Canvas(modifier) {
        val all = (first + second).filter(Float::isFinite)
        if (all.size < 4) return@Canvas
        val min = all.min(); val max = all.max(); val span = (max - min).coerceAtLeast(0.0001f)
        fun draw(values: List<Float>, color: Color) {
            if (values.size < 2) return
            val path = Path()
            values.forEachIndexed { i, v ->
                val x = size.width * i / (values.size - 1).toFloat()
                val y = size.height - ((v - min) / span) * size.height
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
        }
        if (min < 0f && max > 0f) {
            val zeroY = size.height - ((0f - min) / span) * size.height
            drawLine(Color.Gray.copy(alpha = .4f), androidx.compose.ui.geometry.Offset(0f, zeroY), androidx.compose.ui.geometry.Offset(size.width, zeroY), strokeWidth = 1.dp.toPx())
        }
        draw(second, Muted)
        draw(first, Gold)
    }
}

@Composable
private fun SmaBacktestCard(api: ArgentApi, symbol: String, en: Boolean) {
    val scope = rememberCoroutineScope()
    var result by KeptState.of<BacktestResult?>("sma-result:$symbol", null)
    var error by KeptState.of<String?>("sma-error:$symbol", null)
    var loading by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (en) "SMA 20/50 crossover backtest" else "SMA 20/50 kesişim testi", color = Gold, fontWeight = FontWeight.Bold)
            Text(if (en) "Read-only simulation on collected price history; no orders are sent." else "Toplanan fiyat geçmişinde salt okunur simülasyon; emir gönderilmez.", color = Muted, fontSize = 11.sp)
            Button(enabled = !loading && symbol.isNotBlank(), onClick = {
                scope.launch {
                    loading = true; error = null; result = null
                    runCatching { api.history(symbol).mapNotNull { it.price.toDoubleOrNull()?.takeIf(Double::isFinite) } }
                        .onSuccess { prices ->
                            result = runSmaBacktest(prices)
                            if (result == null) error = if (en) "Not enough price history yet (at least 52 observations)." else "Henüz yeterli fiyat geçmişi yok (en az 52 gözlem)."
                        }
                        .onFailure { error = userMessage(it, en) }
                    loading = false
                }
            }) { Text(if (loading) "…" else if (en) "Run for $symbol" else "$symbol için çalıştır", maxLines = 1) }
            error?.let { EmptyState(it, glyph = "∅") }
            result?.let { r ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiCard(if (en) "Strategy" else "Strateji", "%+.2f%%".format(r.strategyPct), Modifier.weight(1f), valueColor = if (r.strategyPct >= 0) Green else Red)
                    KpiCard(if (en) "Buy & hold" else "Al-tut", "%+.2f%%".format(r.holdPct), Modifier.weight(1f), valueColor = if (r.holdPct >= 0) Green else Red)
                    KpiCard(if (en) "Signals" else "İşlem", r.switches.toString(), Modifier.weight(1f))
                }
                DualLineChart(r.curve, r.holdCurve)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("— ${if (en) "Strategy" else "Strateji"}", color = Gold, fontSize = 10.sp)
                    Text("— ${if (en) "Buy & hold" else "Al-tut"}", color = Muted, fontSize = 10.sp)
                    Text("${if (en) "Max drawdown" else "En yüksek düşüş"} %${"%.1f".format(r.maxDd)}", color = Muted, fontSize = 10.sp)
                }
                Text(if (en) "Excludes fees, slippage, taxes and execution limits." else "Komisyon, kayma, vergi ve gerçekleşme kısıtları hariçtir.", color = Muted, fontSize = 10.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DcaCard(api: ArgentApi, symbol: String, total: String, installment: String, onTotal: (String) -> Unit, onInstallment: (String) -> Unit, en: Boolean) {
    val scope = rememberCoroutineScope()
    var result by KeptState.of<DcaSimulationResult?>("dca-result:$symbol", null)
    var error by KeptState.of<String?>("dca-error:$symbol", null)
    var loading by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (en) "Historical DCA simulator" else "Geçmiş veride düzenli alım simülatörü", color = Gold, fontWeight = FontWeight.Bold)
            Text(if (en) "Evenly spaced observations; illustrative only. No orders are sent. Fees and slippage are excluded." else "Gözlemler eşit aralıklarla kullanılır; yalnızca örnektir. Emir gönderilmez. Komisyon ve kayma hariçtir.", color = Muted, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(total, onTotal, Modifier.weight(1f), label = { Text(if (en) "Total budget" else "Toplam bütçe") }, singleLine = true)
                OutlinedTextField(installment, onInstallment, Modifier.weight(1f), label = { Text(if (en) "Each purchase" else "Her alım") }, singleLine = true)
            }
            Button(enabled = !loading && symbol.isNotBlank(), onClick = {
                scope.launch {
                    loading = true; error = null; result = null
                    val budget = total.replace(',', '.').toDoubleOrNull()
                    val amount = installment.replace(',', '.').toDoubleOrNull()
                    runCatching { api.history(symbol).map { it.price } }
                        .onSuccess { prices ->
                            result = if (budget != null && amount != null) simulateDca(prices, budget, amount) else null
                            if (result == null) error = if (en) "Enter valid amounts; at least two price observations are required." else "Geçerli tutarlar girin; en az iki fiyat gözlemi gerekli."
                        }
                        .onFailure { error = userMessage(it, en) }
                    loading = false
                }
            }) { Text(if (loading) "…" else if (en) "Simulate $symbol" else "$symbol için simüle et", maxLines = 1) }
            error?.let { EmptyState(it, glyph = "∅") }
            result?.let { r ->
                val averageCost = if (r.units > 0) r.invested / r.units else 0.0
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiCard(if (en) "Units" else "Birim", "%.4f".format(r.units), Modifier.weight(1f), note = "${r.purchases} ${if (en) "purchases" else "alım"}")
                    KpiCard(if (en) "Avg. cost" else "Ort. maliyet", "%.2f".format(averageCost), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiCard("DCA", "%+.2f%%".format(r.dcaReturnPercent), Modifier.weight(1f), valueColor = if (r.dcaReturnPercent >= 0) Green else Red)
                    KpiCard(if (en) "Lump sum" else "Tek alım", "%+.2f%%".format(r.lumpSumReturnPercent), Modifier.weight(1f), valueColor = if (r.lumpSumReturnPercent >= 0) Green else Red)
                }
            }
        }
    }
}

@Composable
internal fun ContributionCard(rows: List<Pair<String, Double>>?, en: Boolean) {
    when {
        rows == null -> LoadingSkeleton(2)
        rows.isEmpty() -> EmptyState(
            if (en) "No closed trades yet" else "Henüz kapanan işlem yok",
            if (en) "Realized results appear after you sell a position." else "Gerçekleşen sonuçlar bir pozisyonu sattıktan sonra görünür.",
        )
        else -> {
            val maxAbs = rows.maxOf { kotlin.math.abs(it.second) }.coerceAtLeast(1e-9)
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.take(12).forEach { (sym, value) ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(sym, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                Text("%+.2f".format(value), color = if (value >= 0) Green else Red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Line)) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth((kotlin.math.abs(value) / maxAbs).toFloat().coerceIn(0.02f, 1f)).background(if (value >= 0) Green else Red))
                            }
                        }
                    }
                }
            }
        }
    }
}
