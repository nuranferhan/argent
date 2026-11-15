package com.argent.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.PerformanceDto
import com.argent.client.core.PerformancePointDto
import com.argent.client.core.askAssistant
import com.argent.client.core.fills
import com.argent.client.core.orders
import com.argent.client.core.performance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private enum class ReportPeriod(val tr: String, val en: String, val days: Long?) {
    WEEK("1H", "1W", 7), MONTH("1A", "1M", 30), QUARTER("3A", "3M", 90), ALL("Tümü", "All", null),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ReportsPage(api: ArgentApi, onMessage: (String) -> Unit) {
    val en = LocalUiLanguage.current == "en"
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var performance by remember { mutableStateOf<PerformanceDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var period by remember { mutableStateOf(ReportPeriod.ALL) }
    var contributions by remember { mutableStateOf<List<Pair<String, Double>>?>(null) }
    var aiSummary by remember { mutableStateOf<String?>(null) }
    var aiGeneratedAt by remember { mutableStateOf(0L) }
    var aiBusy by remember { mutableStateOf(false) }
    var exportMenu by remember { mutableStateOf(false) }
    var methodologySheet by remember { mutableStateOf(false) }

    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val report = performance
        if (uri != null && report != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { writePerformancePdf(context, uri, report, en) }
                    .onSuccess { onMessage(if (en) "PDF report saved." else "PDF raporu kaydedildi.") }
                    .onFailure { onMessage((if (en) "PDF export failed. " else "PDF dışa aktarılamadı. ") + userMessage(it, en)) }
            }
        }
    }
    LaunchedEffect(reload, period) {
        loading = true
        error = null
        runCatching { withTimeout(30_000) { api.performance(period.days?.toInt()) } }
            .onSuccess { performance = it }
            .onFailure { error = userMessage(it, en) }
        loading = false
        runCatching { symbolContributions(api.orders(), api.fills()) }.onSuccess { contributions = it }.onFailure { contributions = emptyList() }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val p = performance
        item {
            SectionHeader(
                if (en) "Reports" else "Raporlar",
                if (en) "Realized performance" else "Gerçekleşen performans",
                action = {
                    if (p != null) {
                        Box {
                            OutlinedButton(onClick = { exportMenu = true }) { Text(if (en) "Share" else "Paylaş", maxLines = 1, softWrap = false) }
                            DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                                DropdownMenuItem(text = { Text("CSV") }, onClick = { exportMenu = false; shareCsv(context, p, en) })
                                DropdownMenuItem(text = { Text("PDF") }, onClick = { exportMenu = false; pdfLauncher.launch("argent-performance-${p.generatedAt}.pdf") })
                                DropdownMenuItem(text = { Text(if (en) "Summary text" else "Özet metin") }, onClick = { exportMenu = false; shareSummary(context, p, en) })
                            }
                        }
                    }
                },
            )
        }
        if (loading && p == null) {
            item { LoadingSkeleton(3) }
        } else if (p == null) {
            item {
                EmptyState(
                    error ?: if (en) "Performance data is unavailable." else "Performans verisi şu anda alınamıyor.",
                    actionLabel = if (en) "Try again" else "Yeniden dene",
                    onAction = { reload++ },
                )
            }
        } else {
            val curve = p.equityCurve
            val realized = p.realizedPnl.toDoubleOrNull()
            val periodChange = if (curve.size >= 2) (curve.last().pnl.toDoubleOrNull() ?: 0.0) - (curve.first().pnl.toDoubleOrNull() ?: 0.0) else null
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReportPeriod.entries.forEach { r -> Choice(if (en) r.en else r.tr, period == r) { period = r } }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (en) "Realized P/L" else "Gerçekleşen K/Z", color = Muted, fontSize = 12.sp)
                        Text(
                            p.realizedPnl,
                            color = if ((realized ?: 0.0) >= 0) Green else Red,
                            fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        )
                        periodChange?.let {
                            Text(
                                "${if (en) "In period" else "Dönem içi"}: ${"%+.2f".format(it)}",
                                color = if (it >= 0) Green else Red, fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiCard(if (en) "Closed trades" else "Kapanan işlem", p.closedTrades.toString(), Modifier.weight(1f), note = if (en) "Sell executions" else "Satışla kapanan işlemler")
                        KpiCard(if (en) "Win rate" else "Kazanma oranı", "${p.winRate}%", Modifier.weight(1f), note = if (en) "Share of profitable trades" else "Kârlı işlem payı")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiCard(if (en) "Profit factor" else "Kâr faktörü", p.profitFactor ?: "–", Modifier.weight(1f), note = if (en) "Above 1 is profitable" else "1'in üstü kârlı")
                        KpiCard(if (en) "Max drawdown" else "En yüksek düşüş", p.maxDrawdown, Modifier.weight(1f), note = if (en) "Largest peak-to-trough fall" else "Zirveden en büyük düşüş")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiCard("Sharpe", p.sharpe ?: "–", Modifier.weight(1f), note = if (en) "Annualized" else "Yıllıklandırılmış")
                        Box(Modifier.weight(1f).clickable { methodologySheet = true }) {
                            KpiCard(if (en) "Methodology" else "Yöntem", "ⓘ", Modifier.fillMaxWidth(), note = if (en) "Tap for details" else "Ayrıntı için dokunun")
                        }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (en) "Realized P/L curve" else "Gerçekleşen K/Z eğrisi", color = Gold, fontWeight = FontWeight.Bold)
                        if (curve.size < 2) {
                            Text(if (en) "Not enough data for this period." else "Bu dönem için yeterli veri yok.", color = Muted, fontSize = 12.sp)
                        } else {
                            PnlCurve(curve, en)
                        }
                    }
                }
            }
            item { SectionHeader(if (en) "Contribution by symbol" else "Katkı analizi") }
            item { ContributionCard(contributions, en) }
            item(key = "contribution-donut") {
                val gains = contributions.orEmpty().filter { it.second > 0 }.map { DonutSlice(it.first, it.second) }
                DonutChart(
                    if (en) "PROFIT SHARE BY SYMBOL" else "SEMBOL BAZLI KÂR PAYI",
                    gains, "${gains.size}", if (en) "winners" else "kazandıran", if (en) "Other" else "Diğer",
                )
            }
            item(key = "contribution-heatmap") {
                ValueHeatmap(
                    if (en) "P/L HEATMAP BY SYMBOL" else "SEMBOL K/Z ISI HARİTASI",
                    contributions.orEmpty().map { HeatCell(it.first, it.second) },
                ) { "%+.2f".format(java.util.Locale.US, it) }
            }
            if (p.benchmarks.isNotEmpty()) {
                item { SectionHeader(if (en) "Market benchmarks" else "Piyasa karşılaştırmaları") }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            p.benchmarks.entries.forEach {
                                val v = it.value.toDoubleOrNull()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(it.key, color = Muted, fontSize = 12.sp)
                                    Text("${it.value}%", color = if ((v ?: 0.0) >= 0) Green else Red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
            item { SectionHeader(if (en) "AI summary" else "AI özeti") }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = !aiBusy, onClick = {
                                scope.launch {
                                    aiBusy = true
                                    runCatching {
                                        api.askAssistant(
                                            if (en) "Create a concise weekly portfolio performance report. Compare realized results with the previous period if data permits, state data limitations, and do not give personalized trading instructions." else "Haftalık portföy performansımı kısa bir raporla özetle. Veri elveriyorsa gerçekleşen sonucu önceki dönemle karşılaştır, veri kısıtlarını belirt ve kişiye özel işlem talimatı verme.",
                                            language = if (en) "en" else "tr",
                                        ).answer
                                    }.onSuccess { aiSummary = it; aiGeneratedAt = System.currentTimeMillis() }
                                        .onFailure { onMessage(userMessage(it, en)) }
                                    aiBusy = false
                                }
                            }) { Text(if (aiBusy) "…" else if (en) "Weekly report" else "Haftalık rapor", maxLines = 1, softWrap = false) }
                            OutlinedButton(enabled = !aiBusy, onClick = {
                                scope.launch {
                                    aiBusy = true
                                    runCatching {
                                        val rows = api.fills().take(50).joinToString("\n") { t -> "${t.symbol} ${t.quantity} @ ${t.price} (${t.executedAt})" }
                                        require(rows.isNotBlank()) { if (en) "There are no trades to summarize yet." else "Özetlenecek işlem henüz yok." }
                                        api.askAssistant(
                                            if (en) "Summarize these recent executed trades neutrally. Describe activity and data limits; do not recommend trades.\n$rows" else "Bu son gerçekleşen işlemleri tarafsız biçimde özetle. İşlem etkinliğini ve veri sınırlarını açıkla; işlem önerme.\n$rows",
                                            language = if (en) "en" else "tr",
                                        ).answer
                                    }.onSuccess { aiSummary = it; aiGeneratedAt = System.currentTimeMillis() }
                                        .onFailure { onMessage(userMessage(it, en)) }
                                    aiBusy = false
                                }
                            }) { Text(if (en) "Closed-trade summary" else "Kapanan işlem özeti", maxLines = 1, softWrap = false) }
                        }
                        val summary = aiSummary
                        if (summary == null) {
                            Text(if (en) "Generate an AI summary of your realized results." else "Gerçekleşen sonuçlarınızın AI özetini oluşturun.", color = Muted, fontSize = 11.sp)
                        } else {
                            Text("${if (en) "Generated" else "Oluşturuldu"}: ${fmt(aiGeneratedAt, if (en) "en" else "tr")}", color = Muted, fontSize = 10.sp)
                            AssistantFormattedAnswer(summary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("ARGENT", summary))
                                    onMessage(if (en) "Copied." else "Kopyalandı.")
                                }) { Text(if (en) "Copy" else "Kopyala") }
                                TextButton(onClick = {
                                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, summary) }
                                    context.startActivity(android.content.Intent.createChooser(send, if (en) "Share summary" else "Özeti paylaş"))
                                }) { Text(if (en) "Share" else "Paylaş") }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    "${if (en) "Cost assumptions" else "Maliyet varsayımları"}: ${p.commissionBps} bps ${if (en) "commission" else "komisyon"} + ${p.slippageBps} bps ${if (en) "slippage" else "kayma"}",
                    color = Muted, fontSize = 10.sp,
                )
            }
        }
    }
    if (methodologySheet) {
        val p = performance
        ModalBottomSheet(onDismissRequest = { methodologySheet = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (en) "Methodology" else "Yöntem notu", color = Gold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(p?.methodology.orEmpty(), color = Muted, fontSize = 12.sp)
                if (p != null) Text("${p.commissionBps} bps ${if (en) "commission" else "komisyon"} + ${p.slippageBps} bps ${if (en) "slippage" else "kayma"}", color = Muted, fontSize = 12.sp)
            }
        }
    }
}

private fun filteredCurve(curve: List<PerformancePointDto>, period: ReportPeriod): List<PerformancePointDto> {
    val days = period.days ?: return curve
    val cutoff = System.currentTimeMillis() - days * 86_400_000L
    return curve.filter { it.at >= cutoff }
}

@Composable
private fun PnlCurve(points: List<PerformancePointDto>, en: Boolean) {
    val values = points.mapNotNull { it.pnl.toFloatOrNull() }
    if (values.size < 2) return
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val shown = selected?.coerceIn(0, values.lastIndex)
    Text(
        if (shown == null) (if (en) "Touch the chart to see values" else "Değer görmek için grafiğe dokunun")
        else "${fmt(points[shown].at, if (en) "en" else "tr")} · ${"%.2f".format(values[shown])}",
        color = if (shown == null) Muted else AppText, fontSize = 11.sp,
    )
    Canvas(
        Modifier.fillMaxWidth().height(170.dp)
            .pointerInput(values) {
                detectTapGestures { offset -> selected = ((offset.x / size.width) * (values.size - 1)).toInt().coerceIn(0, values.lastIndex) }
            }
            .pointerInput(values) {
                detectHorizontalDragGestures(
                    onDragStart = { offset -> selected = ((offset.x / size.width) * (values.size - 1)).toInt().coerceIn(0, values.lastIndex) },
                    onHorizontalDrag = { change, _ -> selected = ((change.position.x / size.width) * (values.size - 1)).toInt().coerceIn(0, values.lastIndex) },
                )
            },
    ) {
        val min = minOf(values.min(), 0f)
        val max = maxOf(values.max(), 0f)
        val span = (max - min).coerceAtLeast(0.0001f)
        fun x(i: Int) = size.width * i / (values.size - 1).toFloat()
        fun y(v: Float) = size.height - ((v - min) / span) * size.height
        // grid
        for (i in 0..4) {
            val gy = size.height * i / 4f
            drawLine(Line.copy(alpha = .6f), Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.dp.toPx())
        }
        // zero line
        drawLine(Muted.copy(alpha = .7f), Offset(0f, y(0f)), Offset(size.width, y(0f)), strokeWidth = 1.dp.toPx())
        val line = Path()
        values.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
        val fill = Path().apply {
            addPath(line)
            lineTo(x(values.lastIndex), size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fill, brush = Brush.verticalGradient(listOf(Gold.copy(alpha = .30f), Color.Transparent)))
        drawPath(line, Gold, style = Stroke(width = 3.dp.toPx()))
        shown?.let { i ->
            drawLine(AppText.copy(alpha = .6f), Offset(x(i), 0f), Offset(x(i), size.height), strokeWidth = 1.dp.toPx())
            drawCircle(Gold, radius = 5.dp.toPx(), center = Offset(x(i), y(values[i])))
        }
    }
}

private fun shareCsv(context: android.content.Context, p: PerformanceDto, en: Boolean) {
    val csv = buildString {
        appendLine("generated_at,closed_trades,win_rate_percent,profit_factor,max_drawdown,sharpe_annualized,realized_pnl")
        appendLine("${p.generatedAt},${p.closedTrades},${p.winRate},${p.profitFactor.orEmpty()},${p.maxDrawdown},${p.sharpe.orEmpty()},${p.realizedPnl}")
        appendLine(); appendLine("commission_bps,${p.commissionBps},slippage_bps,${p.slippageBps}")
        appendLine("timestamp,pnl")
        p.equityCurve.forEach { appendLine("${it.at},${it.pnl}") }
    }
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(android.content.Intent.EXTRA_SUBJECT, if (en) "ARGENT performance report" else "ARGENT performans raporu")
        putExtra(android.content.Intent.EXTRA_TEXT, csv)
    }
    context.startActivity(android.content.Intent.createChooser(send, if (en) "Share CSV report" else "CSV raporunu paylaş"))
}

private fun shareSummary(context: android.content.Context, p: PerformanceDto, en: Boolean) {
    val summary =
        if (en) "Weekly realized performance: ${p.closedTrades} closed trades, ${p.winRate}% win rate, realized PnL ${p.realizedPnl}. Configured commission and adverse slippage assumptions included. Not investment advice."
        else "Haftalık gerçekleşen performans: ${p.closedTrades} kapanan işlem, kazanma oranı %${p.winRate}, gerçekleşen K/Z ${p.realizedPnl}. Ayarlı komisyon ve olumsuz kayma varsayımları dahildir. Yatırım tavsiyesi değildir."
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, summary) }
    context.startActivity(android.content.Intent.createChooser(send, if (en) "Share summary" else "Özeti paylaş"))
}
