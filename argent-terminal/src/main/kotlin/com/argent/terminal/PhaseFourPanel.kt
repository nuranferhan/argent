package com.argent.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.argent.client.core.createWatchlist
import com.argent.client.core.performance
import com.argent.client.core.askAssistant
import com.argent.client.core.saveSimulationPreferences
import com.argent.client.core.simulationPreferences
import com.argent.client.core.watchlists
import com.argent.client.core.history
import com.argent.client.core.simulateDca
import com.argent.client.core.fills
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentLine
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentPanelAlt
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private val exploreSections = listOf("analysis", "reports", "journal", "market_tools", "learn")
private const val HEAT_COLUMNS = 6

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
    onSectionChange: (String) -> Unit = {},
    onSelectSymbol: (String) -> Unit = {},
    onAskAssistant: (String) -> Unit = {},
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
    var commission by remember { mutableStateOf("0") }
    var slippage by remember { mutableStateOf("0") }
    var error by remember { mutableStateOf<String?>(null) }
    var screenerQuery by remember { mutableStateOf("") }
    var heatFilter by remember { mutableStateOf("all") }
    var classFilter by remember { mutableStateOf<String?>(null) }
    var closedTradeSummary by remember { mutableStateOf<String?>(null) }
    var performanceLoading by remember { mutableStateOf(false) }
    var performanceTick by remember { mutableStateOf(0) }
    LaunchedEffect(section, guestMode, performanceTick) {
        if (!guestMode && (section == "analysis" || section == "reports")) {
            performanceLoading = true
            var attempt = 0
            var loaded = false
            while (!loaded && attempt < 4) {
                attempt++
                runCatching { withTimeout(20_000) { api.performance() } }
                    .onSuccess { performance = it; error = null; loaded = true }
                    .onFailure { failure ->
                        error = failure.message?.takeIf { it.isNotBlank() }
                            ?: if (en) "Performance data could not be loaded." else "Performans verisi alınamadı."
                    }
                if (!loaded) delay(3_000)
            }
            performanceLoading = false
        }
        if (!guestMode) {
            if (section == "market_tools") {
                runCatching { lists = api.watchlists() }.onFailure { error = it.message }
                runCatching { api.simulationPreferences().also { commission = it.commissionBps; slippage = it.slippageBps } }
            }
        }
    }
    val currentHeight = rememberUpdatedState(height)
    val updateHeight = rememberUpdatedState(onHeightChange)
    Column(Modifier.fillMaxWidth().height(height).background(ArgentPanelAlt)) {
        // Fareyle yukarı/aşağı sürüklenerek panel yüksekliği değiştirilir (alt paneldeki tutamaçla aynı).
        Box(
            modifier =
                Modifier.fillMaxWidth().height(12.dp)
                    .pointerInput(Unit) {
                        var dragHeight = currentHeight.value
                        detectDragGestures(
                            onDragStart = { dragHeight = currentHeight.value },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragHeight = (dragHeight - dragAmount.y.toDp()).coerceIn(180.dp, 700.dp)
                                updateHeight.value(dragHeight)
                            },
                        )
                    },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.width(42.dp).height(3.dp).background(ArgentMuted, RoundedCornerShape(50)))
        }
        Row(
            Modifier.fillMaxWidth().background(ArgentPanel).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(if (en) "Explore" else "Keşfet", color = ArgentGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            exploreSections.forEach { item -> Chip(item.title(en), item == section, ArgentGold) { onSectionChange(item) } }
            Spacer(Modifier.weight(1f))
            CompactButton(if (en) "Close" else "Kapat", onClose, primary = false, color = ArgentMuted)
        }
        if (section == "learn") {
            // Kurs uygulamayla birlikte geldiği için misafir kullanıcılar ve çevrimdışı kullanım da desteklenir.
            LearnTab(
                api = api,
                guestMode = guestMode,
                onFlash = onFlash,
                onOpenOrder = {
                    onSelectSymbol(it)
                    onClose()
                },
                onAskAssistant = onAskAssistant,
                modifier = Modifier.weight(1f),
            )
        } else if (guestMode && section != "market_tools" && section != "analysis") {
            Text(
                if (en) "Sign in to access this personal feature." else "Bu kişisel özelliğe erişmek için giriş yapın.",
                color = ArgentMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                error?.let { item { Text(it, color = ArgentRed, fontSize = 11.sp) } }
                when (section) {
                    "analysis", "reports" -> {
                        val p = performance
                        if (section == "analysis") item { MarketSnapshotCard(instruments, tickers, en, onSelectSymbol) }
                        if (guestMode) {
                            item {
                                Text(
                                    if (en) "Sign in to see your realized performance." else "Gerçekleşen performansını görmek için giriş yap.",
                                    color = ArgentMuted,
                                    fontSize = 12.sp,
                                )
                            }
                        } else if (p == null) {
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        when {
                                            performanceLoading -> if (en) "Loading performance data…" else "Performans verisi yükleniyor…"
                                            else -> if (en) "Performance data is not available right now." else "Performans verisi şu an alınamıyor."
                                        },
                                        color = ArgentMuted,
                                        fontSize = 12.sp,
                                    )
                                    if (!performanceLoading) CompactButton(if (en) "Retry" else "Yeniden dene", onClick = { performanceTick++ })
                                }
                            }
                        } else if (section == "analysis") {
                            if (p.closedTrades == 0) {
                                item {
                                    Text(
                                        if (en) "No closed trades yet. Figures below fill in after your first closing sale." else "Henüz kapanmış işlem yok. Aşağıdaki değerler ilk kapanış satışından sonra dolar.",
                                        color = ArgentMuted,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            item {
                                val pnl = p.realizedPnl.toDoubleOrNull()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KpiCard(if (en) "Closed trades" else "Kapanan işlem", "${p.closedTrades}", ArgentSilver, Modifier.weight(1f))
                                    KpiCard(if (en) "Win rate" else "Kazanma", "${p.winRate}%", ArgentSilver, Modifier.weight(1f))
                                    KpiCard(
                                        if (en) "Realized PnL" else "Gerçekleşen K/Z",
                                        compact(p.realizedPnl),
                                        if (pnl != null && pnl < 0) ArgentRed else ArgentGreen,
                                        Modifier.weight(1f),
                                    )
                                    KpiCard(if (en) "Max drawdown" else "En yüksek düşüş", compact(p.maxDrawdown), ArgentRed, Modifier.weight(1f))
                                    KpiCard("PF", p.profitFactor?.let { compact(it) } ?: "—", ArgentSilver, Modifier.weight(1f))
                                    KpiCard("Sharpe", p.sharpe?.let { compact(it) } ?: "—", ArgentSilver, Modifier.weight(1f))
                                }
                            }
                            item {
                                val curve = p.equityCurve.mapNotNull { it.pnl.toDoubleOrNull() }.takeLast(200)
                                PanelCard(
                                    if (en) "Realized PnL curve" else "Gerçekleşen K/Z eğrisi",
                                    "${if (en) "Cost assumptions" else "Maliyet varsayımları"}: ${p.commissionBps} bps ${if (en) "commission" else "komisyon"} + ${p.slippageBps} bps ${if (en) "slippage" else "kayma"}",
                                ) {
                                    if (curve.size < 2) {
                                        Text(if (en) "Not enough points to draw a curve." else "Eğri için yeterli nokta yok.", color = ArgentMuted, fontSize = 11.sp)
                                    } else {
                                        Sparkline(curve, Modifier.fillMaxWidth().height(70.dp))
                                        Text(
                                            "${if (en) "Low" else "En düşük"} ${"%.2f".format(curve.min())}  ·  ${if (en) "High" else "En yüksek"} ${"%.2f".format(curve.max())}  ·  ${if (en) "Last" else "Son"} ${"%.2f".format(curve.last())}",
                                            color = ArgentMuted,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                }
                            }
                            item { PnlCalendarCard(p.equityCurve, en) }
                            item { TerminalDcaCard(api, en) }
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(p.methodology, color = ArgentMuted, fontSize = 9.sp)
                                    Text("${p.benchmarks}", color = ArgentMuted, fontSize = 10.sp)
                                }
                            }
                        } else {
                            item {
                                PanelCard(
                                    if (en) "Report snapshot" else "Rapor özeti",
                                    "${if (en) "Generated" else "Oluşturulma"}: ${p.generatedAt}",
                                ) {
                                    Text(
                                        if (en) {
                                            "${p.closedTrades} closed trades · ${p.winRate}% win rate · realized PnL ${compact(p.realizedPnl)}"
                                        } else {
                                            "${p.closedTrades} kapanan işlem · %${p.winRate} kazanma · gerçekleşen K/Z ${compact(p.realizedPnl)}"
                                        },
                                        color = ArgentSilver,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                            item {
                                PanelCard(if (en) "AI summaries & export" else "AI özetleri ve dışa aktarma") {
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        CompactButton(if (en) "AI closed-trade summary" else "AI kapanan işlem özeti", onClick = { scope.launch {
                                            closedTradeSummary = if (en) "Preparing summary…" else "Özet hazırlanıyor…"
                                            runCatching {
                                                val rows = api.fills().take(50).joinToString("\n") { "${it.symbol} ${it.quantity} @ ${it.price}" }
                                                require(rows.isNotBlank()) { if (en) "There are no executions to summarize." else "Özetlenecek gerçekleşmiş işlem yok." }
                                                api.askAssistant(if (en) "Summarize these recent executed trades neutrally. State data limits and do not recommend trades.\n$rows" else "Bu gerçekleşmiş işlemleri tarafsız özetle, veri sınırlarını belirt ve işlem önerme.\n$rows", language = if (en) "en" else "tr").answer
                                            }.onSuccess { closedTradeSummary = it }.onFailure { closedTradeSummary = it.message }
                                        } })
                                        CompactButton(if (en) "AI weekly report" else "AI haftalık rapor", onClick = { scope.launch {
                                            weeklySummary = if (en) "Generating report…" else "Rapor hazırlanıyor…"
                                            runCatching { api.askAssistant(if (en) "Create a concise weekly portfolio performance report. Compare realized results with the previous period if data permits, state data limitations, and do not give personalized trading instructions." else "Haftalık portföy performansımı kısa bir raporla özetle. Veri elveriyorsa gerçekleşen sonucu önceki dönemle karşılaştır, veri kısıtlarını belirt ve kişiye özel işlem talimatı verme.", language = if (en) "en" else "tr").answer }
                                                .onSuccess { weeklySummary = it }
                                                .onFailure { weeklySummary = it.message ?: if (en) "Report could not be generated." else "Rapor oluşturulamadı." }
                                        } })
                                        CompactButton(if (en) "Save PDF" else "PDF kaydet", primary = false, onClick = {
                                            val dialog = FileDialog(null as Frame?, if (en) "Save performance report" else "Performans raporunu kaydet", FileDialog.SAVE)
                                            dialog.file = "argent-performance-${DateTimeFormatter.ofPattern("yyyyMMdd-HHmm").withZone(ZoneId.systemDefault()).format(Instant.now())}.pdf"
                                            dialog.isVisible = true
                                            val target = dialog.file?.let { name -> dialog.directory?.let { directory -> File(directory, name) } }
                                            if (target != null) {
                                                runCatching { target.writeBytes(performancePdf(p, en)) }
                                                    .onSuccess { onFlash(if (en) "PDF report saved." else "PDF raporu kaydedildi.") }
                                                    .onFailure { error = it.message ?: if (en) "Could not save PDF." else "PDF kaydedilemedi." }
                                            }
                                        })
                                        CompactButton(if (en) "Copy CSV" else "CSV kopyala", primary = false, onClick = {
                                            val csv = buildString {
                                                appendLine("generated_at,closed_trades,win_rate_percent,profit_factor,max_drawdown,sharpe_annualized,realized_pnl")
                                                appendLine("${p.generatedAt},${p.closedTrades},${p.winRate},${p.profitFactor.orEmpty()},${p.maxDrawdown},${p.sharpe.orEmpty()},${p.realizedPnl}")
                                                appendLine(); appendLine("commission_bps,${p.commissionBps},slippage_bps,${p.slippageBps}")
                                                appendLine("timestamp,pnl")
                                                p.equityCurve.forEach { appendLine("${it.at},${it.pnl}") }
                                            }
                                            clipboard.setText(AnnotatedString(csv))
                                            onFlash(if (en) "Performance CSV copied to clipboard." else "Performans CSV panoya kopyalandı.")
                                        })
                                        CompactButton(if (en) "Copy summary" else "Özeti kopyala", primary = false, onClick = {
                                            val summary = if (en) "Weekly realized performance: ${p.closedTrades} closed trades, ${p.winRate}% win rate, realized PnL ${p.realizedPnl}. Configured commission and adverse slippage assumptions included. Not investment advice." else "Haftalık gerçekleşen performans: ${p.closedTrades} kapanan işlem, kazanma oranı %${p.winRate}, gerçekleşen K/Z ${p.realizedPnl}. Ayarlı komisyon ve olumsuz kayma varsayımları dahildir. Yatırım tavsiyesi değildir."
                                            clipboard.setText(AnnotatedString(summary))
                                            onFlash(if (en) "Weekly summary copied to clipboard." else "Haftalık özet panoya kopyalandı.")
                                        })
                                    }
                                    closedTradeSummary?.let { ResultBox(it) }
                                    weeklySummary?.let { ResultBox(it) }
                                }
                            }
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(p.methodology, color = ArgentMuted, fontSize = 9.sp)
                                    Text("${p.benchmarks}", color = ArgentMuted, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                    "journal" -> {
                        item { JournalView(api, scope, onFlash, en) }
                    }
                    "market_tools" -> {
                        item {
                            PanelCard(if (en) "Watchlists" else "İzleme listeleri") {
                                if (guestMode) {
                                    Text(if (en) "Sign in to save watchlists." else "İzleme listelerini kaydetmek için giriş yapın.", color = ArgentMuted, fontSize = 11.sp)
                                } else {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                                        CompactField(if (en) "New list" else "Yeni liste", listName, { listName = it }, Modifier.weight(1f))
                                        CompactButton(if (en) "Add list" else "Liste ekle", enabled = listName.isNotBlank(), onClick = { scope.launch { runCatching { api.createWatchlist(listName).also { lists = api.watchlists(); listName = "" } }.onFailure { error = it.message } } })
                                    }
                                    val targetList = lists.firstOrNull { it.id == selectedListId } ?: lists.firstOrNull()
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                                        CompactField(
                                            if (targetList != null) "${if (en) "Symbol" else "Sembol"} → ${targetList.name}" else if (en) "Symbol" else "Sembol",
                                            symbol,
                                            { symbol = it.uppercase() },
                                            Modifier.weight(1f),
                                        )
                                        CompactButton(if (en) "Add symbol" else "Sembol ekle", enabled = symbol.isNotBlank() && lists.isNotEmpty(), onClick = { scope.launch { val list = lists.firstOrNull { it.id == selectedListId } ?: lists.firstOrNull(); if (list != null) runCatching { api.addWatchlistSymbol(list.id, symbol).also { lists = api.watchlists(); symbol = "" } }.onFailure { error = it.message } } })
                                    }
                                    if (lists.isEmpty()) {
                                        Text(if (en) "No lists yet. Create one above." else "Henüz liste yok. Yukarıdan bir tane oluştur.", color = ArgentMuted, fontSize = 11.sp)
                                    }
                                    lists.forEach { list ->
                                        Column(Modifier.fillMaxWidth().background(ArgentPanelAlt, RoundedCornerShape(6.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(list.name, color = ArgentSilver, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                Text("${list.symbols.size}", color = ArgentMuted, fontSize = 10.sp)
                                                Spacer(Modifier.weight(1f))
                                                CompactButton(
                                                    if (selectedListId == list.id) if (en) "Selected" else "Seçili" else if (en) "Use" else "Kullan",
                                                    onClick = { selectedListId = list.id },
                                                    primary = selectedListId == list.id,
                                                )
                                                CompactButton(if (en) "Delete" else "Sil", primary = false, color = ArgentRed, onClick = { scope.launch { runCatching { api.deleteWatchlist(list.id); lists = api.watchlists(); if (selectedListId == list.id) selectedListId = null }.onFailure { error = it.message } } })
                                            }
                                            if (list.symbols.isNotEmpty()) {
                                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    list.symbols.forEach { entry ->
                                                        WatchSymbolChip(
                                                            entry,
                                                            onOpen = { onSelectSymbol(entry); onClose() },
                                                            onRemove = { scope.launch { runCatching { api.removeWatchlistSymbol(list.id, entry); lists = api.watchlists() }.onFailure { error = it.message } } },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            PanelCard(
                                if (en) "Market heatmap" else "Piyasa ısı haritası",
                                if (en) "Largest daily moves. Click a tile to open the symbol." else "Günlük en büyük hareketler. Sembolü açmak için kutucuğa tıkla.",
                            ) {
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Chip(if (en) "All moves" else "Tüm hareketler", heatFilter == "all", ArgentGold) { heatFilter = "all" }
                                    Chip(if (en) "Gainers" else "Yükselenler", heatFilter == "up", ArgentGreen) { heatFilter = "up" }
                                    Chip(if (en) "Losers" else "Düşenler", heatFilter == "down", ArgentRed) { heatFilter = "down" }
                                    Spacer(Modifier.width(10.dp))
                                    listOf(
                                        null to if (en) "All markets" else "Tüm piyasalar",
                                        "CRYPTO" to if (en) "Crypto" else "Kripto",
                                        "EQUITY" to "BIST",
                                        "US_EQUITY" to if (en) "US" else "ABD",
                                        "FUND" to if (en) "Funds" else "Fon",
                                    ).forEach { (code, label) -> Chip(label, classFilter == code, ArgentGold) { classFilter = code } }
                                }
                                CompactField(if (en) "Filter symbols or names" else "Sembol veya ada göre filtrele", screenerQuery, { screenerQuery = it }, Modifier.fillMaxWidth())
                            }
                        }
                        val heat =
                            instruments
                                .filter { it.active && (classFilter == null || it.assetClass == classFilter) && (screenerQuery.isBlank() || it.symbol.contains(screenerQuery, true) || it.displayName.contains(screenerQuery, true)) }
                                .map { it to tickers[it.symbol] }
                                .filter { (_, t) ->
                                    val c = dailyChange(t)
                                    when (heatFilter) {
                                        "up" -> c != null && c > 0.0
                                        "down" -> c != null && c < 0.0
                                        else -> true
                                    }
                                }
                        val ordered =
                            when (heatFilter) {
                                "up" -> heat.sortedByDescending { dailyChange(it.second) ?: 0.0 }
                                "down" -> heat.sortedBy { dailyChange(it.second) ?: 0.0 }
                                else -> heat.sortedByDescending { kotlin.math.abs(dailyChange(it.second) ?: 0.0) }
                            }.take(48)
                        if (ordered.isEmpty()) {
                            item { Text(if (en) "No matching instrument." else "Eşleşen enstrüman yok.", color = ArgentMuted, fontSize = 11.sp) }
                        }
                        items(ordered.chunked(HEAT_COLUMNS)) { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { (instrument, t) ->
                                    HeatTile(instrument.symbol, t?.price, dailyChange(t), Modifier.weight(1f)) { onSelectSymbol(instrument.symbol); onClose() }
                                }
                                repeat(HEAT_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        item { TerminalBacktestCard(api, symbol, { symbol = it.uppercase() }, en) }
                        if (!guestMode) {
                            item {
                                PanelCard(
                                    if (en) "Simulation assumptions" else "Simülasyon varsayımları",
                                    if (en) "Applied to performance and backtest estimates." else "Performans ve geri test tahminlerine uygulanır.",
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                                        CompactField(if (en) "Commission bps" else "Komisyon baz puan", commission, { commission = it }, Modifier.weight(1f))
                                        CompactField(if (en) "Slippage bps" else "Kayma baz puan", slippage, { slippage = it }, Modifier.weight(1f))
                                        CompactButton(if (en) "Save" else "Kaydet", onClick = { scope.launch { runCatching { api.saveSimulationPreferences(commission, slippage); onFlash(if (en) "Simulation assumptions saved." else "Simülasyon varsayımları kaydedildi.") }.onFailure { error = it.message } } })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun dailyChange(ticker: TickerDto?): Double? = ticker?.dailyChangePercent?.toDoubleOrNull()?.takeIf { it.isFinite() }

@Composable
private fun KpiCard(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Column(modifier.background(ArgentPanel, shape).border(1.dp, ArgentLine, shape).padding(horizontal = 10.dp, vertical = 8.dp)) {
        Text(label, color = ArgentMuted, fontSize = 10.sp, maxLines = 1, softWrap = false)
        Text(value, color = color, fontSize = 15.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ResultBox(text: String) {
    Text(
        text,
        color = ArgentSilver,
        fontSize = 11.sp,
        modifier = Modifier.fillMaxWidth().background(ArgentPanelAlt, RoundedCornerShape(6.dp)).padding(10.dp),
    )
}

@Composable
private fun Sparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
) {
    val color = if (values.last() >= values.first()) ArgentGreen else ArgentRed
    Canvas(modifier) {
        val low = values.min()
        val span = (values.max() - low).takeIf { it > 0.0 } ?: 1.0
        val stepX = size.width / (values.size - 1)
        var previous: Offset? = null
        values.forEachIndexed { index, value ->
            val point = Offset(index * stepX, (size.height - (value - low) / span * size.height).toFloat())
            previous?.let { drawLine(color, it, point, strokeWidth = 2f) }
            previous = point
        }
    }
}

@Composable
private fun HeatTile(
    symbol: String,
    price: String?,
    change: Double?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val intensity = (kotlin.math.abs(change ?: 0.0) / 6.0).coerceIn(0.0, 1.0).toFloat()
    val tint = if (change == null || change == 0.0) ArgentPanel else (if (change > 0) ArgentGreen else ArgentRed).copy(alpha = 0.10f + 0.40f * intensity)
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier.height(54.dp).clip(shape).background(ArgentPanel).background(tint).border(1.dp, ArgentLine, shape).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(symbol, color = ArgentSilver, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(price?.let { compact(it) } ?: "—", color = ArgentMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f, fill = false))
            Text(
                change?.let { "%+.2f%%".format(it) } ?: "—",
                color = if (change == null || change == 0.0) ArgentMuted else if (change > 0) ArgentGreen else ArgentRed,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun WatchSymbolChip(
    symbol: String,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val shape = RoundedCornerShape(5.dp)
    Row(Modifier.clip(shape).background(ArgentPanel).border(1.dp, ArgentLine, shape), verticalAlignment = Alignment.CenterVertically) {
        Text(symbol, color = ArgentSilver, fontSize = 11.sp, modifier = Modifier.clickable(onClick = onOpen).padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 4.dp))
        Text("×", color = ArgentMuted, fontSize = 13.sp, modifier = Modifier.clickable(onClick = onRemove).padding(start = 4.dp, end = 8.dp, top = 2.dp, bottom = 2.dp))
    }
}

@Composable
private fun TerminalDcaCard(api: ArgentApi, en: Boolean) {
    val scope = rememberCoroutineScope()
    var symbol by remember { mutableStateOf("BTCUSDT") }
    var budget by remember { mutableStateOf("1000") }
    var installment by remember { mutableStateOf("100") }
    var result by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    PanelCard(
        if (en) "Historical DCA simulator" else "Geçmiş veride düzenli alım simülatörü",
        if (en) "Evenly spaced available observations; illustrative only. No orders are sent. Fees and slippage are excluded." else "Mevcut gözlemler eşit aralıklarla kullanılır; yalnızca örneklemedir. Emir gönderilmez. Komisyon ve kayma hariçtir.",
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            CompactField(if (en) "Symbol" else "Sembol", symbol, { symbol = it.uppercase() }, Modifier.weight(1.2f))
            CompactField(if (en) "Total budget" else "Toplam bütçe", budget, { budget = it }, Modifier.weight(1f))
            CompactField(if (en) "Each purchase" else "Her alım", installment, { installment = it }, Modifier.weight(1f))
            CompactButton(if (loading) "…" else if (en) "Simulate" else "Simüle et", enabled = !loading && symbol.isNotBlank(), onClick = { scope.launch {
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
            } })
        }
        result?.let { ResultBox(it) }
    }
}

@Composable
private fun TerminalBacktestCard(api: ArgentApi, symbol: String, onSymbol: (String) -> Unit, en: Boolean) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    PanelCard(
        if (en) "Historical SMA crossover backtest" else "Geçmiş SMA kesişim testi",
        if (en) "Uses available history only. No orders are sent; costs and taxes are excluded." else "Yalnızca eldeki geçmişi kullanır. Emir gönderilmez; maliyet ve vergiler hariçtir.",
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            CompactField(if (en) "Symbol" else "Sembol", symbol, onSymbol, Modifier.weight(1f))
            CompactButton(if (loading) "…" else if (en) "Run" else "Çalıştır", enabled = !loading && symbol.isNotBlank(), onClick = { scope.launch {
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
            } })
        }
        result?.let { ResultBox(it) }
    }
}

private fun String.title(en: Boolean): String = when (this) {
    "analysis" -> if (en) "Analysis" else "Analiz"
    "reports" -> if (en) "Reports" else "Raporlar"
    "journal" -> if (en) "Trade journal" else "İşlem günlüğü"
    "learn" -> if (en) "Learn" else "Öğren"
    else -> if (en) "Screener & tools" else "Tarayıcı ve araçlar"
}

@Composable
private fun MarketSnapshotCard(
    instruments: List<InstrumentDto>,
    tickers: Map<String, TickerDto>,
    en: Boolean,
    onSelect: (String) -> Unit,
) {
    val moves =
        instruments.filter { it.active }.mapNotNull { instrument ->
            dailyChange(tickers[instrument.symbol])?.let { instrument.symbol to it }
        }
    PanelCard(
        if (en) "Market snapshot" else "Piyasa özeti",
        if (en) "Daily moves of instruments with a live price." else "Canlı fiyatı olan enstrümanların günlük hareketi.",
    ) {
        if (moves.isEmpty()) {
            Text(if (en) "Waiting for live prices…" else "Canlı fiyatlar bekleniyor…", color = ArgentMuted, fontSize = 11.sp)
        } else {
            val up = moves.count { it.second > 0 }
            val down = moves.count { it.second < 0 }
            Text(
                if (en) "${moves.size} priced · $up up · $down down · ${moves.size - up - down} flat" else "${moves.size} fiyatlı · $up yükselen · $down düşen · ${moves.size - up - down} yatay",
                color = ArgentSilver,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                moves.sortedByDescending { it.second }.take(4).forEach { (sym, c) ->
                    Chip("$sym ${"%+.2f%%".format(c)}", false, ArgentGreen) { onSelect(sym) }
                }
                moves.sortedBy { it.second }.take(4).filter { it.second < 0 }.forEach { (sym, c) ->
                    Chip("$sym ${"%+.2f%%".format(c)}", false, ArgentRed) { onSelect(sym) }
                }
            }
        }
    }
}
