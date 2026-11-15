package com.argent.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.InstrumentDto
import com.argent.client.core.TickerDto
import com.argent.client.core.WatchlistDto
import com.argent.client.core.addWatchlistSymbol
import com.argent.client.core.deleteWatchlist
import com.argent.client.core.removeWatchlistSymbol
import com.argent.client.core.completeLesson
import com.argent.client.core.learningLessons
import com.argent.client.core.LearningLessonDto
import com.argent.client.core.createWatchlist
import com.argent.client.core.performance
import com.argent.client.core.askAssistant
import com.argent.client.core.saveSimulationPreferences
import com.argent.client.core.simulationPreferences
import com.argent.client.core.watchlists
import com.argent.client.core.history
import com.argent.client.core.simulateDca
import com.argent.client.core.learningProgress
import com.argent.client.core.LearningProgressDto
import com.argent.client.core.fills
import com.argent.client.core.ContestDto
import com.argent.client.core.ContestLeaderboardDto
import com.argent.client.core.contests
import com.argent.client.core.contestLeaderboard
import com.argent.client.core.joinContest
import com.argent.client.core.createContest
import com.argent.client.core.me
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanelAlt
import com.argent.terminal.ui.ArgentSilver
import kotlinx.coroutines.launch

@Composable
internal fun PhaseFourPanel(
    section: String,
    api: ArgentApi,
    instruments: List<InstrumentDto>,
    tickers: Map<String, TickerDto>,
    guestMode: Boolean,
    height: Dp,
    onHeightChange: (Dp) -> Unit,
    onClose: () -> Unit,
    onFlash: (String) -> Unit,
) {
    val en = LocalUiLanguage.current == "en"
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf(emptyList<WatchlistDto>()) }
    var listName by remember { mutableStateOf("") }
    var symbol by remember { mutableStateOf("") }
    var selectedListId by remember { mutableStateOf<String?>(null) }
    var performance by remember { mutableStateOf<com.argent.client.core.PerformanceDto?>(null) }
    var weeklySummary by remember { mutableStateOf<String?>(null) }
    var lessons by remember { mutableStateOf(emptyList<LearningLessonDto>()) }
    var progress by remember { mutableStateOf(emptyList<LearningProgressDto>()) }
    var selectedAnswers by remember { mutableStateOf(emptyMap<String, String>()) }
    var commission by remember { mutableStateOf("0") }
    var slippage by remember { mutableStateOf("0") }
    var error by remember { mutableStateOf<String?>(null) }
    var screenerQuery by remember { mutableStateOf("") }
    var closedTradeSummary by remember { mutableStateOf<String?>(null) }
    var contests by remember { mutableStateOf(emptyList<ContestDto>()) }
    var contestBoard by remember { mutableStateOf<ContestLeaderboardDto?>(null) }
    var contestName by remember { mutableStateOf("") }
    var contestAdmin by remember { mutableStateOf(false) }
    LaunchedEffect(section, guestMode) {
        if (!guestMode) {
            if (section == "analysis" || section == "reports") runCatching { performance = api.performance() }.onFailure { error = it.message }
            if (section == "market_tools") {
                runCatching { lists = api.watchlists() }.onFailure { error = it.message }
                runCatching { api.simulationPreferences().also { commission = it.commissionBps; slippage = it.slippageBps } }
            }
            if (section == "learn") runCatching { lessons = api.learningLessons(); progress = api.learningProgress() }.onFailure { error = it.message }
            if (section == "community") runCatching { contests = api.contests(); contestAdmin = api.me().role == "ADMIN" }.onFailure { error = it.message }
        }
    }
    Column(Modifier.fillMaxWidth().height(height).background(ArgentPanelAlt)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(section.title(en), color = ArgentGold, fontSize = 15.sp)
            TextButton(onClick = onClose) { Text(if (en) "Close" else "Kapat") }
        }
        TabRow(selectedTabIndex = listOf("analysis", "reports", "community", "learn", "market_tools").indexOf(section).coerceAtLeast(0)) {
            listOf("analysis", "reports", "community", "learn", "market_tools").forEachIndexed { index, item ->
                Tab(selected = item == section, onClick = { onFlash(if (en) "Choose a section from Explore." else "Bölümü Keşfet menüsünden seçin.") }, text = { Text(item.title(en), fontSize = 10.sp) })
            }
        }
        if (guestMode && section != "market_tools" && section != "analysis") {
            Text(if (en) "Sign in to access this personal feature." else "Bu kişisel özelliğe erişmek için giriş yapın.", color = ArgentMuted, modifier = Modifier.padding(16.dp))
        } else LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            error?.let { item { Text(it, color = com.argent.terminal.ui.ArgentRed, fontSize = 11.sp) } }
            when (section) {
                "analysis", "reports" -> {
                    val p = performance
                    if (p == null) item { Text(if (en) "No realized performance data yet." else "Henüz gerçekleşmiş performans verisi yok.", color = ArgentMuted) }
                    else {
                        item { Text("${if (en) "Closed trades" else "Kapanan işlem"}: ${p.closedTrades}   ·   ${if (en) "Win rate" else "Kazanma"}: ${p.winRate}%   ·   ${if (en) "Realized PnL" else "Gerçekleşen K/Z"}: ${p.realizedPnl}", color = ArgentSilver, fontSize = 12.sp) }
                        item { Text("${if (en) "Max drawdown" else "En yüksek düşüş"}: ${p.maxDrawdown}   ·   PF ${p.profitFactor ?: "—"}   ·   Sharpe ${p.sharpe ?: "—"}", color = ArgentSilver, fontSize = 12.sp) }
                        item { Text("${if (en) "Cost assumptions" else "Maliyet varsayımları"}: ${p.commissionBps} bps ${if (en) "commission" else "komisyon"} + ${p.slippageBps} bps ${if (en) "slippage" else "kayma"}", color = ArgentMuted, fontSize = 10.sp) }
                        items(p.equityCurve.takeLast(20)) { point -> Text("${point.at}  ${point.pnl}", color = ArgentMuted, fontSize = 10.sp) }
                        item { Text(p.methodology, color = ArgentMuted, fontSize = 9.sp) }
                        item { Text("${p.benchmarks}", color = ArgentMuted, fontSize = 10.sp) }
                        item { TerminalDcaCard(api, en) }
                        item { Button(onClick = { scope.launch {
                            closedTradeSummary = if (en) "Preparing summary…" else "Özet hazırlanıyor…"
                            runCatching {
                                val rows = api.fills().take(50).joinToString("\n") { "${it.symbol} ${it.quantity} @ ${it.price}" }
                                require(rows.isNotBlank()) { if (en) "There are no executions to summarize." else "Özetlenecek gerçekleşmiş işlem yok." }
                                api.askAssistant(if (en) "Summarize these recent executed trades neutrally. State data limits and do not recommend trades.\n$rows" else "Bu gerçekleşmiş işlemleri tarafsız özetle, veri sınırlarını belirt ve işlem önerme.\n$rows", language = if (en) "en" else "tr").answer
                            }.onSuccess { closedTradeSummary = it }.onFailure { closedTradeSummary = it.message }
                        } }) { Text(if (en) "AI closed-trade summary" else "AI kapanan işlem özeti") } }
                        closedTradeSummary?.let { item { Text(it, color = ArgentSilver, fontSize = 11.sp) } }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    val dialog = FileDialog(null as Frame?, if (en) "Save performance report" else "Performans raporunu kaydet", FileDialog.SAVE)
                                    dialog.file = "argent-performance-${DateTimeFormatter.ofPattern("yyyyMMdd-HHmm").withZone(ZoneId.systemDefault()).format(Instant.now())}.pdf"
                                    dialog.isVisible = true
                                    val target = dialog.file?.let { name -> dialog.directory?.let { directory -> File(directory, name) } }
                                    if (target != null) {
                                        runCatching { target.writeBytes(performancePdf(p, en)) }
                                            .onSuccess { onFlash(if (en) "PDF report saved." else "PDF raporu kaydedildi.") }
                                            .onFailure { error = it.message ?: if (en) "Could not save PDF." else "PDF kaydedilemedi." }
                                    }
                                }) { Text(if (en) "Save PDF" else "PDF kaydet") }
                                Button(onClick = {
                                    val csv = buildString {
                                        appendLine("generated_at,closed_trades,win_rate_percent,profit_factor,max_drawdown,sharpe_annualized,realized_pnl")
                                        appendLine("${p.generatedAt},${p.closedTrades},${p.winRate},${p.profitFactor.orEmpty()},${p.maxDrawdown},${p.sharpe.orEmpty()},${p.realizedPnl}")
                                        appendLine(); appendLine("commission_bps,${p.commissionBps},slippage_bps,${p.slippageBps}")
                                        appendLine("timestamp,pnl")
                                        p.equityCurve.forEach { appendLine("${it.at},${it.pnl}") }
                                    }
                                    clipboard.setText(AnnotatedString(csv))
                                    onFlash(if (en) "Performance CSV copied to clipboard." else "Performans CSV panoya kopyalandı.")
                                }) { Text(if (en) "Copy CSV" else "CSV kopyala") }
                                Button(onClick = {
                                    val summary = if (en) "Weekly realized performance: ${p.closedTrades} closed trades, ${p.winRate}% win rate, realized PnL ${p.realizedPnl}. Configured commission and adverse slippage assumptions included. Not investment advice." else "Haftalık gerçekleşen performans: ${p.closedTrades} kapanan işlem, kazanma oranı %${p.winRate}, gerçekleşen K/Z ${p.realizedPnl}. Ayarlı komisyon ve olumsuz kayma varsayımları dahildir. Yatırım tavsiyesi değildir."
                                    clipboard.setText(AnnotatedString(summary))
                                    onFlash(if (en) "Weekly summary copied to clipboard." else "Haftalık özet panoya kopyalandı.")
                                }) { Text(if (en) "Copy summary" else "Özeti kopyala") }
                                Button(onClick = { scope.launch {
                                    weeklySummary = if (en) "Generating report…" else "Rapor hazırlanıyor…"
                                    runCatching { api.askAssistant(if (en) "Create a concise weekly portfolio performance report. Compare realized results with the previous period if data permits, state data limitations, and do not give personalized trading instructions." else "Haftalık portföy performansımı kısa bir raporla özetle. Veri elveriyorsa gerçekleşen sonucu önceki dönemle karşılaştır, veri kısıtlarını belirt ve kişiye özel işlem talimatı verme.", language = if (en) "en" else "tr").answer }
                                        .onSuccess { weeklySummary = it }
                                        .onFailure { weeklySummary = it.message ?: if (en) "Report could not be generated." else "Rapor oluşturulamadı." }
                                } }) { Text(if (en) "AI weekly report" else "AI haftalık rapor") }
                            }
                        }
                        weeklySummary?.let { summary -> item { Text(summary, color = ArgentSilver, fontSize = 11.sp) } }
                    }
                }
                "market_tools" -> {
                    item { Text(if (en) "Watchlists" else "İzleme listeleri", color = ArgentGold) }
                    if (!guestMode) {
                        item { Row { OutlinedTextField(listName, { listName = it }, Modifier.weight(1f), label = { Text(if (en) "New list" else "Yeni liste") }, singleLine = true); Spacer(Modifier.width(6.dp)); Button(onClick = { scope.launch { runCatching { api.createWatchlist(listName).also { lists = api.watchlists(); listName = "" } }.onFailure { error = it.message } } }, enabled = listName.isNotBlank()) { Text(if (en) "Add" else "Ekle") } } }
                        item { Row { OutlinedTextField(symbol, { symbol = it.uppercase() }, Modifier.weight(1f), label = { Text(if (en) "Symbol" else "Sembol") }, singleLine = true); Spacer(Modifier.width(6.dp)); Button(onClick = { scope.launch { val list = lists.firstOrNull { it.id == selectedListId } ?: lists.firstOrNull(); if (list != null) runCatching { api.addWatchlistSymbol(list.id, symbol).also { lists = api.watchlists(); symbol = "" } }.onFailure { error = it.message } } }, enabled = symbol.isNotBlank() && lists.isNotEmpty()) { Text(if (en) "Add" else "Ekle") } } }
                        items(lists) { list ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("${list.name} · ${list.symbols.joinToString()}", color = ArgentSilver, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = { selectedListId = list.id }) { Text(if (selectedListId == list.id) if (en) "Selected" else "Seçili" else if (en) "Use" else "Kullan") }
                                TextButton(onClick = { scope.launch { runCatching { api.deleteWatchlist(list.id); lists = api.watchlists(); if (selectedListId == list.id) selectedListId = null }.onFailure { error = it.message } } }) { Text(if (en) "Delete" else "Sil") }
                                list.symbols.forEach { entry -> TextButton(onClick = { scope.launch { runCatching { api.removeWatchlistSymbol(list.id, entry); lists = api.watchlists() }.onFailure { error = it.message } } }) { Text("−$entry") } }
                            }
                        }
                    } else item { Text(if (en) "Sign in to save watchlists." else "İzleme listelerini kaydetmek için giriş yapın.", color = ArgentMuted) }
                    item { Text(if (en) "Market heatmap · largest daily moves" else "Piyasa ısı haritası · günlük en büyük hareketler", color = ArgentGold) }
                    item { OutlinedTextField(screenerQuery, { screenerQuery = it }, Modifier.fillMaxWidth(), label = { Text(if (en) "Filter symbols or names" else "Sembol veya ada göre filtrele") }, singleLine = true) }
                    items(instruments.filter { it.active && (screenerQuery.isBlank() || it.symbol.contains(screenerQuery, true) || it.displayName.contains(screenerQuery, true)) }.sortedByDescending { kotlin.math.abs(tickers[it.symbol]?.dailyChangePercent?.toDoubleOrNull() ?: 0.0) }.take(40)) { instrument ->
                        val t = tickers[instrument.symbol]
                        Text("${instrument.symbol}  ${t?.price ?: "—"}  ${t?.dailyChangePercent ?: "—"}%", color = ArgentSilver, fontSize = 11.sp)
                    }
                    item { TerminalBacktestCard(api, symbol, { symbol = it.uppercase() }, en) }
                    if (!guestMode) item { Row { OutlinedTextField(commission, { commission = it }, Modifier.weight(1f), label = { Text(if (en) "Commission bps" else "Komisyon baz puan") }, singleLine = true); Spacer(Modifier.width(6.dp)); OutlinedTextField(slippage, { slippage = it }, Modifier.weight(1f), label = { Text(if (en) "Slippage bps" else "Kayma baz puan") }, singleLine = true); Button(onClick = { scope.launch { runCatching { api.saveSimulationPreferences(commission, slippage); onFlash(if (en) "Simulation assumptions saved." else "Simülasyon varsayımları kaydedildi.") }.onFailure { error = it.message } } }) { Text(if (en) "Save" else "Kaydet") } } }
                }
                "learn" -> {
                    val completed = progress.count { it.quizScore >= 70 }
                    val streak = learningStreakDays(progress)
                    item { Text(if (en) "Progress · $completed lessons passed · $streak-day streak" else "İlerleme · $completed ders geçildi · $streak günlük seri", color = ArgentGold) }
                    item { Text(if (en) "Daily quest · pass one quiz today" else "Günlük görev · bugün bir testi geç", color = ArgentMuted, fontSize = 10.sp) }
                    if (completed >= 1) item { Text(if (en) "Badge earned · First lesson" else "Rozet kazanıldı · İlk ders", color = ArgentGold, fontSize = 10.sp) }
                    if (completed >= 5) item { Text(if (en) "Badge earned · Consistent learner" else "Rozet kazanıldı · Düzenli öğrenen", color = ArgentGold, fontSize = 10.sp) }
                    lessons.forEach { lesson ->
                        item { Text(if (en) lesson.title else lesson.titleTr, color = ArgentGold) }
                        item { Text(if (en) lesson.body else lesson.bodyTr, color = ArgentSilver, fontSize = 12.sp) }
                        lesson.questions.forEach { question ->
                            item { Text(if (en) question.prompt else question.promptTr, color = ArgentSilver, fontSize = 12.sp) }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    question.options.forEachIndexed { optionIndex, option ->
                                        val shownOption = if (en) option else question.optionsTr.getOrNull(optionIndex) ?: option
                                        TextButton(onClick = { selectedAnswers = selectedAnswers + (question.id to option) }) {
                                            Text(if (selectedAnswers[question.id] == option) "✓ $shownOption" else shownOption, color = if (selectedAnswers[question.id] == option) ArgentGold else ArgentMuted, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Button(enabled = !guestMode && selectedAnswers.keys.containsAll(lesson.questions.map { it.id }), onClick = { scope.launch {
                                runCatching { api.completeLesson(lesson.id, selectedAnswers.filterKeys { key -> lesson.questions.any { it.id == key } }) }
                                    .onSuccess { onFlash(if (en) "Passed · ${it.quizScore}%" else "Başarılı · %${it.quizScore}") }
                                    .onFailure { error = it.message }
                            } }) { Text(if (guestMode) if (en) "Sign in to save progress" else "İlerlemeyi kaydetmek için giriş yapın" else if (en) "Submit answers" else "Cevapları gönder") }
                        }
                    }
                }
                "community" -> {
                    item { Text(if (en) "Verified accounts · complete USD valuation · daily return normalized from the recorded entry baseline. Names are anonymized." else "Doğrulanmış hesaplar · tam USD değerlemesi · günlük getiri katılımda kaydedilen başlangıç değerine göre normalize edilir. İsimler gizlenir.", color = ArgentMuted, fontSize = 11.sp) }
                    if (contestAdmin) item {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(contestName, { contestName = it }, Modifier.weight(1f), label = { Text(if (en) "New contest" else "Yeni yarışma") }, singleLine = true)
                            Button(enabled = contestName.trim().length >= 3, onClick = { scope.launch {
                                val start = System.currentTimeMillis() + 10 * 60_000L
                                runCatching { api.createContest(contestName.trim(), start, start + 7L * 86_400_000L) }
                                    .onSuccess { contests = api.contests(); contestName = "" }
                                    .onFailure { error = it.message }
                            } }) { Text(if (en) "Create 7-day" else "7 günlük oluştur") }
                        }
                    }
                    if (contests.isEmpty()) item { Text(if (en) "No open contests." else "Açık yarışma yok.", color = ArgentMuted) }
                    items(contests) { contest ->
                        androidx.compose.material3.Card {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(contest.name, color = ArgentGold)
                                Text("${if (en) "Starts" else "Başlangıç"}: ${Instant.ofEpochMilli(contest.startsAt)} · ${if (en) "Ends" else "Bitiş"}: ${Instant.ofEpochMilli(contest.endsAt)} · ${contest.participants}", color = ArgentMuted, fontSize = 10.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (!contest.joined) TextButton(onClick = { scope.launch { runCatching { api.joinContest(contest.id) }.onSuccess { contests = api.contests() }.onFailure { error = it.message } } }) { Text(if (en) "Join" else "Katıl") }
                                    TextButton(onClick = { scope.launch { runCatching { api.contestLeaderboard(contest.id) }.onSuccess { contestBoard = it }.onFailure { error = it.message } } }) { Text(if (en) "Leaderboard" else "Sıralama") }
                                }
                            }
                        }
                    }
                    contestBoard?.let { board ->
                        item { Text(board.contest.name, color = ArgentGold) }
                        items(board.entries) { entry -> Text("${entry.rank}. ${entry.participant} · ${entry.returnPercent}%", color = ArgentSilver) }
                    }
                }
            }
        }
    }
}

private fun learningStreakDays(progress: List<LearningProgressDto>): Int {
    if (progress.isEmpty()) return 0
    val zone = java.time.ZoneId.of("Europe/Istanbul")
    val dates = progress.mapNotNull { row -> row.completedAt.takeIf { it > 0 }?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } }.toSet()
    val today = java.time.LocalDate.now(zone)
    var cursor = if (today in dates) today else today.minusDays(1)
    if (cursor !in dates) return 0
    var streak = 0
    while (cursor in dates) { streak++; cursor = cursor.minusDays(1) }
    return streak
}

@Composable
private fun TerminalDcaCard(api: ArgentApi, en: Boolean) {
    val scope = rememberCoroutineScope()
    var symbol by remember { mutableStateOf("BTCUSDT") }
    var budget by remember { mutableStateOf("1000") }
    var installment by remember { mutableStateOf("100") }
    var result by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    androidx.compose.material3.Card {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (en) "Historical DCA simulator" else "Geçmiş veride düzenli alım simülatörü", color = ArgentGold)
            Text(if (en) "Evenly spaced available observations; illustrative only. No orders are sent. Fees and slippage are excluded." else "Mevcut gözlemler eşit aralıklarla kullanılır; yalnızca örneklemedir. Emir gönderilmez. Komisyon ve kayma hariçtir.", color = ArgentMuted, fontSize = 10.sp)
            OutlinedTextField(symbol, { symbol = it.uppercase() }, Modifier.fillMaxWidth(), label = { Text(if (en) "Symbol" else "Sembol") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(budget, { budget = it }, Modifier.weight(1f), label = { Text(if (en) "Total budget" else "Toplam bütçe") }, singleLine = true)
                OutlinedTextField(installment, { installment = it }, Modifier.weight(1f), label = { Text(if (en) "Each purchase" else "Her alım") }, singleLine = true)
                Button(enabled = !loading && symbol.isNotBlank(), onClick = { scope.launch {
                    loading = true
                    result = null
                    val total = budget.toDoubleOrNull()
                    val amount = installment.toDoubleOrNull()
                    runCatching { api.history(symbol.trim()).map { it.price } }
                        .onSuccess { prices ->
                            val simulation = if (total != null && amount != null) simulateDca(prices, total, amount) else null
                            result = if (simulation == null) {
                                if (en) "Valid amounts and at least two usable price observations are required." else "Geçerli tutarlar ve en az iki kullanılabilir fiyat gözlemi gerekli."
                            } else if (en) {
                                "${simulation.purchases} purchases · ${"%.6f".format(simulation.units)} units · ending value ${"%.2f".format(simulation.endingValue)} · DCA ${"%.2f".format(simulation.dcaReturnPercent)}% vs lump sum ${"%.2f".format(simulation.lumpSumReturnPercent)}%."
                            } else {
                                "${simulation.purchases} alım · ${"%.6f".format(simulation.units)} birim · dönem sonu ${"%.2f".format(simulation.endingValue)} · düzenli alım %${"%.2f".format(simulation.dcaReturnPercent)}, tek alım %${"%.2f".format(simulation.lumpSumReturnPercent)}."
                            }
                        }.onFailure { result = it.message ?: if (en) "Historical simulation unavailable." else "Geçmiş veri simülasyonu alınamadı." }
                    loading = false
                } }) { Text(if (loading) "…" else if (en) "Simulate" else "Simüle et") }
            }
            result?.let { Text(it, color = ArgentSilver, fontSize = 10.sp) }
        }
    }
}

@Composable
private fun TerminalBacktestCard(api: ArgentApi, symbol: String, onSymbol: (String) -> Unit, en: Boolean) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    androidx.compose.material3.Card {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (en) "Historical SMA crossover backtest" else "Geçmiş SMA kesişim testi", color = ArgentGold)
            Text(if (en) "Uses available history only. No orders are sent; costs and taxes are excluded." else "Yalnızca eldeki geçmişi kullanır. Emir gönderilmez; maliyet ve vergiler hariçtir.", color = ArgentMuted, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(symbol, onSymbol, Modifier.weight(1f), label = { Text(if (en) "Symbol" else "Sembol") }, singleLine = true)
                Button(enabled = !loading && symbol.isNotBlank(), onClick = { scope.launch {
                    loading = true
                    result = null
                    runCatching { api.history(symbol.trim().uppercase()).mapNotNull { it.price.toDoubleOrNull()?.takeIf(Double::isFinite) } }
                        .onSuccess { prices ->
                            result = if (prices.size < 52) {
                                if (en) "Insufficient history for SMA20/50." else "SMA20/50 için yeterli geçmiş yok."
                            } else {
                                var strategy = 1.0
                                var active = false
                                var switches = 0
                                for (i in 50 until prices.size) {
                                    val signal = prices.subList(i - 20, i).average() > prices.subList(i - 50, i).average()
                                    if (signal != active) switches++
                                    active = signal
                                    if (active) strategy *= prices[i] / prices[i - 1]
                                }
                                val hold = prices.last() / prices.first()
                                val strategyReturn = (strategy - 1.0) * 100
                                val holdReturn = (hold - 1.0) * 100
                                if (en) "${prices.size} observations · strategy ${"%.2f".format(strategyReturn)}% · buy and hold ${"%.2f".format(holdReturn)}% · $switches signal changes" else "${prices.size} gözlem · strateji %${"%.2f".format(strategyReturn)} · al ve tut %${"%.2f".format(holdReturn)} · $switches sinyal değişimi"
                            }
                        }.onFailure { result = it.message ?: if (en) "Backtest unavailable." else "Geri test alınamadı." }
                    loading = false
                } }) { Text(if (loading) "…" else if (en) "Run" else "Çalıştır") }
            }
            result?.let { Text(it, color = ArgentSilver, fontSize = 10.sp) }
        }
    }
}

private fun String.title(en: Boolean): String = when (this) {
    "analysis" -> if (en) "Analysis" else "Analiz"
    "reports" -> if (en) "Reports" else "Raporlar"
    "community" -> if (en) "Community" else "Topluluk"
    "learn" -> if (en) "Learn" else "Öğren"
    else -> if (en) "Market tools" else "Piyasa araçları"
}
