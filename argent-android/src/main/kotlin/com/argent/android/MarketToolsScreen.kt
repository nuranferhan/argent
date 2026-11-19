package com.argent.android

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.InstrumentDto
import com.argent.client.core.TickerDto
import com.argent.client.core.WatchlistDto
import com.argent.client.core.addWatchlistSymbol
import com.argent.client.core.createWatchlist
import com.argent.client.core.deleteWatchlist
import com.argent.client.core.removeWatchlistSymbol
import com.argent.client.core.watchlists
import kotlinx.coroutines.launch

private enum class MarketToolsTab { WATCHLISTS, HEATMAP, SCREENER }

private enum class ClassFilter(val code: String?, val tr: String, val en: String) {
    ALL(null, "Tümü", "All"),
    CRYPTO("CRYPTO", "Kripto", "Crypto"),
    BIST("EQUITY", "BIST", "BIST"),
    US("US_EQUITY", "ABD", "US"),
    FUND("FUND", "Fon", "Funds"),
}

private fun InstrumentDto.isOptionLike(): Boolean = assetClass == "OPTION" || assetClass == "VIOP"

private fun TickerDto?.percent(): Double? = this?.dailyChangePercent?.toDoubleOrNull()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarketToolsPage(
    api: ArgentApi,
    instruments: List<InstrumentDto>,
    tickers: Map<String, TickerDto>,
    isGuest: Boolean,
    onMessage: (String) -> Unit,
    onSymbolSelected: (String) -> Unit,
) {
    val en = LocalUiLanguage.current == "en"
    var tab by remember { mutableStateOf(MarketToolsTab.HEATMAP) }
    // Live mini-series built from the ticker stream, used by screener sparklines.
    val sparks = remember { mutableStateMapOf<String, List<Float>>() }
    LaunchedEffect(tickers) {
        tickers.forEach { (sym, t) ->
            val p = t.price.toFloatOrNull() ?: return@forEach
            val old = sparks[sym].orEmpty()
            if (old.lastOrNull() != p) sparks[sym] = (old + p).takeLast(40)
        }
    }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = Ink) {
            MarketToolsTab.entries.forEach { entry ->
                Tab(
                    selected = tab == entry,
                    onClick = { tab = entry },
                    text = {
                        Text(
                            when (entry) {
                                MarketToolsTab.WATCHLISTS -> if (en) "Watchlists" else "İzleme listeleri"
                                MarketToolsTab.HEATMAP -> if (en) "Heatmap" else "Isı haritası"
                                MarketToolsTab.SCREENER -> if (en) "Screener" else "Tarayıcı"
                            },
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                )
            }
        }
        when (tab) {
            MarketToolsTab.WATCHLISTS -> WatchlistsTab(api, instruments, tickers, isGuest, en, onMessage, onSymbolSelected)
            MarketToolsTab.HEATMAP -> HeatmapTab(instruments, tickers, en, onSymbolSelected)
            MarketToolsTab.SCREENER -> ScreenerTab(instruments, tickers, sparks, en, onSymbolSelected)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Heatmap
// ---------------------------------------------------------------------------------------------

@Composable
internal fun HeatTile(sym: String, price: String, pct: Double, onClick: () -> Unit) {
    val t = (kotlin.math.abs(pct) / 5.0).coerceIn(0.0, 1.0).toFloat() // saturates at 5 %
    val base = if (pct >= 0) Green else Red
    val bg = lerp(Panel, base, 0.25f + 0.55f * t)
    val onTile = if (bg.luminance() > 0.45f) Color(0xFF14202B) else Color.White
    Column(
        Modifier.aspectRatio(1.15f).clip(RoundedCornerShape(12.dp)).background(bg)
            .clickable(onClick = onClick).padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(sym, fontWeight = FontWeight.Bold, color = onTile, maxLines = 1, fontSize = 13.sp)
        Column {
            Text(price, color = onTile.copy(.85f), fontSize = 11.sp, maxLines = 1)
            Text("%+.2f%%".format(pct), color = onTile, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeatmapTab(
    instruments: List<InstrumentDto>,
    tickers: Map<String, TickerDto>,
    en: Boolean,
    onSymbolSelected: (String) -> Unit,
) {
    var filter by remember { mutableStateOf(ClassFilter.ALL) }
    val rows =
        instruments
            .filter { it.active && !it.isOptionLike() && (filter.code == null || it.assetClass == filter.code) }
            .mapNotNull { inst -> tickers[inst.symbol]?.let { t -> Triple(inst, t, t.percent()) } }
            .filter { it.third != null }
            .sortedByDescending { kotlin.math.abs(it.third ?: 0.0) }
    val up = rows.count { (it.third ?: 0.0) >= 0 }
    val down = rows.size - up
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    if (en) "Market heatmap" else "Piyasa ısı haritası",
                    if (en) "Daily change since the first quote this session" else "Oturumdaki ilk kotasyona göre değişim",
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ClassFilter.entries.forEach { f -> Choice(if (en) f.en else f.tr, filter == f) { filter = f } }
                }
                if (rows.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("▲ $up", color = Green, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Text("▼ $down", color = Red, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                    Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Red.copy(alpha = .6f))) {
                        if (up > 0) Box(Modifier.weight(up.toFloat()).fillMaxSize().background(Green))
                        if (down > 0) Box(Modifier.weight(down.toFloat()).fillMaxSize())
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(
                    if (en) "No quotes yet" else "Henüz kotasyon yok",
                    if (en) "Quotes appear as soon as the market stream connects." else "Piyasa akışı bağlanınca kotasyonlar burada görünür.",
                )
            }
        }
        gridItems(rows, key = { it.first.symbol }) { (inst, t, pct) ->
            HeatTile(inst.symbol, t.price, pct ?: 0.0) { onSymbolSelected(inst.symbol) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                if (en) "Simulation data · tap a tile to open the symbol." else "Simülasyon verisi · sembolü açmak için kutucuğa dokunun.",
                color = Muted, fontSize = 10.sp,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Screener
// ---------------------------------------------------------------------------------------------

private enum class ScreenerMode(val tr: String, val en: String) {
    ALL("Tümü", "All"), GAINERS("Yükselenler", "Gainers"), LOSERS("Düşenler", "Losers"), VOLUME("Hacim yüksek", "High volume"),
}

private enum class ScreenerSort(val tr: String, val en: String) {
    CHANGE("Değişim", "Change"), PRICE("Fiyat", "Price"), NAME("Ad", "Name"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenerTab(
    instruments: List<InstrumentDto>,
    tickers: Map<String, TickerDto>,
    sparks: Map<String, List<Float>>,
    en: Boolean,
    onSymbolSelected: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var classFilter by remember { mutableStateOf(ClassFilter.ALL) }
    var mode by remember { mutableStateOf(ScreenerMode.ALL) }
    var sort by remember { mutableStateOf(ScreenerSort.CHANGE) }
    val rows =
        instruments
            .filter { it.active && !it.isOptionLike() }
            .filter { classFilter.code == null || it.assetClass == classFilter.code }
            .filter { query.isBlank() || it.symbol.contains(query, true) || it.displayName.contains(query, true) }
            .map { it to tickers[it.symbol] }
            .filter { (_, t) ->
                when (mode) {
                    ScreenerMode.ALL -> true
                    ScreenerMode.GAINERS -> (t.percent() ?: 0.0) > 0
                    ScreenerMode.LOSERS -> (t.percent() ?: 0.0) < 0
                    ScreenerMode.VOLUME -> t?.volume24h?.toDoubleOrNull() != null
                }
            }
            .let { list ->
                when {
                    mode == ScreenerMode.VOLUME -> list.sortedByDescending { it.second?.volume24h?.toDoubleOrNull() ?: 0.0 }
                    sort == ScreenerSort.CHANGE ->
                        if (mode == ScreenerMode.LOSERS) list.sortedBy { it.second.percent() ?: 0.0 }
                        else list.sortedByDescending { it.second.percent() ?: Double.NEGATIVE_INFINITY }
                    sort == ScreenerSort.PRICE -> list.sortedByDescending { it.second?.price?.toDoubleOrNull() ?: 0.0 }
                    else -> list.sortedBy { it.first.symbol }
                }
            }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SectionHeader(if (en) "Screener" else "Tarayıcı", if (en) "Active ARGENT catalog and latest quotes" else "ARGENT kataloğu ve son kotasyonlar") }
        item {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth(),
                label = { Text(if (en) "Search symbol or name" else "Sembol veya ad ara") }, singleLine = true,
            )
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ClassFilter.entries.forEach { f -> Choice(if (en) f.en else f.tr, classFilter == f) { classFilter = f } }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ScreenerMode.entries.forEach { m -> Choice(if (en) m.en else m.tr, mode == m) { mode = m } }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (en) "Sort" else "Sırala", color = Muted, fontSize = 11.sp)
                ScreenerSort.entries.forEach { s -> Choice(if (en) s.en else s.tr, sort == s) { sort = s } }
            }
        }
        if (rows.isEmpty()) item {
            EmptyState(if (en) "No matching instruments" else "Eşleşen enstrüman yok", if (en) "Change filters or search text." else "Filtreleri ya da arama metnini değiştirin.")
        }
        items(rows.take(300), key = { it.first.symbol }) { (inst, t) ->
            Card(
                Modifier.fillMaxWidth().clickable { onSymbolSelected(inst.symbol) },
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(inst.symbol, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(inst.displayName, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    NativeLineChart(
                        sparks[inst.symbol].orEmpty(),
                        Modifier.width(56.dp).height(24.dp),
                        if ((t.percent() ?: 0.0) >= 0) Green else Red,
                    )
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(t?.price ?: "–", fontSize = 12.sp, maxLines = 1)
                        PercentBadge(t.percent())
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Watchlists
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun WatchlistsTab(
    api: ArgentApi,
    instruments: List<InstrumentDto>,
    tickers: Map<String, TickerDto>,
    isGuest: Boolean,
    en: Boolean,
    onMessage: (String) -> Unit,
    onSymbolSelected: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf(emptyList<WatchlistDto>()) }
    var loading by remember { mutableStateOf(!isGuest) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var addQuery by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<WatchlistDto?>(null) }

    suspend fun reload() {
        lists = api.watchlists()
        if (selectedId == null || lists.none { it.id == selectedId }) selectedId = lists.firstOrNull()?.id
    }
    LaunchedEffect(isGuest) {
        if (!isGuest) {
            runCatching { reload() }.onFailure { onMessage(userMessage(it, en)) }
            loading = false
        }
    }
    if (isGuest) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            EmptyState(
                if (en) "Sign in to save watchlists" else "İzleme listeleri için giriş yapın",
                if (en) "Personal watchlists are stored with your account." else "Kişisel izleme listeleri hesabınızla birlikte saklanır.",
            )
        }
        return
    }
    val selected = lists.firstOrNull { it.id == selectedId }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { SectionHeader(if (en) "Watchlists" else "İzleme listeleri") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newName, { newName = it }, Modifier.weight(1f), label = { Text(if (en) "New list" else "Yeni liste") }, singleLine = true)
                    Button(
                        enabled = newName.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(disabledContainerColor = Line, disabledContentColor = AppText.copy(alpha = .6f)),
                        onClick = {
                            scope.launch {
                                runCatching { api.createWatchlist(newName.trim()); newName = ""; reload() }
                                    .onFailure { onMessage(userMessage(it, en)) }
                            }
                        },
                    ) { Text(if (en) "Create" else "Oluştur", maxLines = 1, softWrap = false) }
                }
                if (newName.isBlank()) Text(if (en) "Type a list name first" else "Önce liste adı yazın", color = Muted, fontSize = 10.sp)
            }
        }
        if (loading) item { LoadingSkeleton(2) }
        if (!loading && lists.isEmpty()) item {
            EmptyState(if (en) "No watchlists yet" else "Henüz liste yok", if (en) "Create your first list above." else "İlk listenizi yukarıdan oluşturun.")
        }
        if (lists.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    lists.forEach { list ->
                        val isSelected = list.id == selectedId
                        Box(
                            Modifier.clip(RoundedCornerShape(9.dp))
                                .background(if (isSelected) Gold.copy(alpha = .18f) else Panel)
                                .combinedClickable(onClick = { selectedId = list.id }, onLongClick = { pendingDelete = list })
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Text(list.name, color = if (isSelected) Gold else Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            item { Text(if (en) "Long-press a list to delete it · swipe a row to remove it" else "Silmek için listeye uzun basın · satırı kaydırarak kaldırın", color = Muted, fontSize = 10.sp) }
        }
        if (selected != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        addQuery, { addQuery = it.uppercase() }, Modifier.fillMaxWidth(),
                        label = { Text(if (en) "Add symbol" else "Sembol ekle") }, singleLine = true,
                    )
                    if (addQuery.isNotBlank()) {
                        instruments
                            .filter { it.active && it.symbol !in selected.symbols && (it.symbol.contains(addQuery, true) || it.displayName.contains(addQuery, true)) }
                            .take(6)
                            .forEach { inst ->
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        scope.launch {
                                            runCatching { api.addWatchlistSymbol(selected.id, inst.symbol); addQuery = ""; reload() }
                                                .onFailure { onMessage(userMessage(it, en)) }
                                        }
                                    }.padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(inst.symbol, fontWeight = FontWeight.SemiBold)
                                    Text(inst.displayName, color = Muted, fontSize = 11.sp, maxLines = 1)
                                }
                            }
                    }
                }
            }
            if (selected.symbols.isEmpty()) item { EmptyState(if (en) "This list is empty" else "Bu liste boş", if (en) "Search for a symbol to add." else "Eklemek için bir sembol arayın.") }
            items(selected.symbols, key = { it }) { entry ->
                val t = tickers[entry]
                val dismissState =
                    rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value != SwipeToDismissBoxValue.Settled) {
                                scope.launch {
                                    runCatching { api.removeWatchlistSymbol(selected.id, entry); reload() }
                                        .onFailure { onMessage(userMessage(it, en)) }
                                }
                                true
                            } else {
                                false
                            }
                        },
                    )
                SwipeToDismissBox(
                    state = dismissState,
                    backgroundContent = {
                        Box(Modifier.fillMaxSize().background(RedBg).padding(16.dp), contentAlignment = Alignment.CenterEnd) {
                            Text(if (en) "Remove" else "Kaldır", color = Red, fontWeight = FontWeight.SemiBold)
                        }
                    },
                ) {
                    Row(
                        Modifier.fillMaxWidth().background(Panel).clickable { onSymbolSelected(entry) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(entry, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                        Text(t?.price ?: "–", fontSize = 12.sp)
                        PercentBadge(t.percent())
                    }
                }
            }
        }
    }
    pendingDelete?.let { list ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(if (en) "Delete list?" else "Liste silinsin mi?") },
            text = { Text(list.name) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        runCatching { api.deleteWatchlist(list.id); reload() }.onFailure { onMessage(userMessage(it, en)) }
                    }
                }) { Text(if (en) "Delete" else "Sil", color = Red) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(if (en) "Cancel" else "Vazgeç") } },
        )
    }
}
