package com.argent.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.argent.client.core.ArgentApi
import com.argent.client.core.ChartLimits
import com.argent.client.core.HealthDto
import com.argent.client.core.InstrumentDto
import com.argent.client.core.MeResponse
import com.argent.client.core.saveNotificationPreferences
import com.argent.client.core.OrderBookDto
import com.argent.client.core.OrderDto
import com.argent.client.core.PortfolioDto
import com.argent.client.core.TechnicalAnalysisDto
import com.argent.client.core.TickerDto
import com.argent.client.core.TradeDto
import com.argent.client.core.requestAccountDeletion
import com.argent.client.core.unregisterNotificationToken
import com.argent.client.core.fills
import com.argent.client.core.health
import com.argent.client.core.history
import com.argent.client.core.instruments
import com.argent.client.core.me
import com.argent.client.core.orderBook
import com.argent.client.core.orderBookFlow
import com.argent.client.core.orderUpdatesFlow
import com.argent.client.core.orders
import com.argent.client.core.portfolio
import com.argent.client.core.profile
import com.argent.client.core.publicTrades
import com.argent.client.core.technicalAnalysis
import com.argent.client.core.ticker
import com.argent.client.core.tickerFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat

// ---- VİOP kontratları geçici olarak gizli ----
// Simüle VİOP kontratı (örn. XU030-202612) vadeli/tarihli göründüğü için şimdilik uygulamada listelenmiyor,
// kayan fiyat bandında ve piyasa araçlarında da çıkmıyor. Tekrar göstermek için SHOW_VIOP değerini true yap.
private const val SHOW_VIOP = false
private val viopSymbolPattern = Regex("^[A-Z0-9]+-\\d{6}$")

// ---- AAPL opsiyon kontratları (AAPL-20261218-C-350, AAPL-20261218-P-330) geçici olarak gizli ----
// Tekrar göstermek için SHOW_OPTIONS değerini true yap.
private const val SHOW_OPTIONS = false
private val optionSymbolPattern = Regex(".*-\\d{8}-[CP]-.*")

/** Symbols that scroll in the top marquee when the catalog is large; the rest stays reachable via search and lists. */
private val FEATURED_TICKER_SYMBOLS = setOf(
    "BTCUSDT", "ETHUSDT", "SOLUSDT", "BNBUSDT", "XRPUSDT", "DOGEUSDT",
    "THYAO", "GARAN", "ASELS", "AKBNK", "BIMAS", "KCHOL", "TUPRS", "EREGL",
    "AAPL", "MSFT", "NVDA", "AMZN", "GOOGL", "META", "TSLA", "NFLX", "AMD", "JPM", "KO", "DIS",
    "SPY", "QQQ", "GLD", "TLT",
)

@Composable
@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
internal fun MainScreen(
    api: ArgentApi,
    initialMe: MeResponse,
    isGuest: Boolean = false,
    notificationOrderId: String? = null,
    onConsumeNotificationOrder: () -> Unit = {},
    widgetTarget: String? = null,
    onConsumeWidgetTarget: () -> Unit = {},
    isLowRam: Boolean = false,
    onMeChanged: (MeResponse) -> Unit,
    onLogout: () -> Unit,
    dark: Boolean,
    fontScale: Float,
    refreshSeconds: Int,
    marketRefreshSeconds: Int,
    onSettingsPreview: (Boolean, Float) -> Unit,
    onLanguagePreview: (String) -> Unit,
    onSettingsCancel: () -> Unit,
    onSettingsSave: (Boolean, Float, Int, Int, String) -> Unit,
    onBiometricLockChanged: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val drawerState = rememberDrawerState(initialValue = androidx.compose.material3.DrawerValue.Closed)
    val uiLanguage = LocalUiLanguage.current
    androidx.compose.runtime.SideEffect { uiLanguageSnapshot = uiLanguage }
    var me by remember { mutableStateOf(initialMe) }
    var page by remember { mutableStateOf(Page.TRADE) }
    var menuDestination by remember { mutableStateOf<MenuDestination?>(null) }
    var previousPage by remember { mutableStateOf(Page.TRADE) }
    var drawerHintVisible by remember {
        mutableStateOf(!context.getSharedPreferences("argent-ui", 0).getBoolean("drawer_hint_dismissed", false))
    }
    LaunchedEffect(page, menuDestination) {
        if (previousPage == Page.SETTINGS && (page != Page.SETTINGS || menuDestination != null)) onSettingsCancel()
        previousPage = page
    }
    var showNotificationRationale by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && !isGuest) scope.launch { runCatching { ArgentNotifications.syncToken(context, api) } }
    }
    LaunchedEffect(notificationOrderId, isGuest) {
        if (notificationOrderId != null) {
            if (!isGuest) page = Page.ORDERS
            onConsumeNotificationOrder()
        }
    }
    var instruments by remember { mutableStateOf(emptyList<InstrumentDto>()) }
    var symbol by remember { mutableStateOf("THYAO") }
    // Home-screen widget shortcuts: open a page or a symbol. Guests land on the usual sign-in prompt of that page.
    LaunchedEffect(widgetTarget) {
        val target = widgetTarget ?: return@LaunchedEffect
        when {
            target.startsWith("symbol:") -> {
                symbol = target.removePrefix("symbol:").uppercase()
                menuDestination = null
                page = Page.TRADE
            }
            target == "page:market" -> { menuDestination = null; page = Page.TRADE }
            target == "page:portfolio" -> { menuDestination = null; page = Page.PORTFOLIO }
            target == "page:orders" -> { menuDestination = null; page = Page.ORDERS }
            target == "page:assistant" -> { menuDestination = null; page = Page.ASSISTANT }
        }
        onConsumeWidgetTarget()
    }
    var ticker by remember { mutableStateOf<TickerDto?>(null) }
    var marketTickers by remember { mutableStateOf(emptyMap<String, TickerDto>()) }
    var technicalAnalysis by remember { mutableStateOf<TechnicalAnalysisDto?>(null) }
    var book by remember { mutableStateOf(OrderBookDto(symbol)) }
    var marketTrades by remember { mutableStateOf(emptyList<TradeDto>()) }
    var portfolio by remember { mutableStateOf<PortfolioDto?>(null) }
    var orders by remember { mutableStateOf(emptyList<OrderDto>()) }
    var fills by remember { mutableStateOf(emptyList<TradeDto>()) }
    var health by remember { mutableStateOf<HealthDto?>(null) }
    var gatewayReachable by remember { mutableStateOf(true) }
    var lastMarketStreamUpdate by remember { mutableStateOf(0L) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var statusSheetVisible by remember { mutableStateOf(false) }
    var statusSheetText by remember { mutableStateOf("") }
    val referencePrices = remember { mutableMapOf<String, Double>() }
    fun showMessage(text: String, isError: Boolean = false) { message = text; messageIsError = isError }
    LaunchedEffect(message) {
        if (message != null) {
            delay(4_000)
            message = null
        }
    }
    var busy by remember { mutableStateOf(false) }
    var draftSide by remember { mutableStateOf("BUY") }
    var draftType by remember { mutableStateOf("LIMIT") }
    var draftQuantity by remember { mutableStateOf("1") }
    var draftPrice by remember { mutableStateOf("") }
    val prices = remember { mutableStateListOf<ChartTick>() }
    // Which symbol the observations in [prices] belong to. Every write below is checked against it, so a late response,
    // a stale cache write or a quick symbol switch can never mix two symbols' prices into one chart.
    var pricesOwner by remember { mutableStateOf("") }
    // The symbol this composition is showing. Effects capture this immutable value instead of re-reading the state
    // (which may already point to the next symbol while an old effect is still finishing).
    val activeSymbol = symbol
    // The market stream below lives as long as this screen, so it reads the symbol being watched through this holder.
    val currentSymbol by androidx.compose.runtime.rememberUpdatedState(symbol)
    val chartMax = if (isLowRam) 150 else 600
    // Fills the technical card from the chart data that is already on the phone, so it never waits for the server.
    // Server values (when they exist) always replace these locally calculated ones.
    fun refreshLocalTechnical(sym: String) {
        if (pricesOwner != sym) return
        val current = technicalAnalysis
        if (current != null && !LocalTechnicalAnalysis.isLocal(current)) return
        val decimals =
            LocalTechnicalAnalysis.decimalsOf(instruments.firstOrNull { it.symbol == sym }?.tickSize)
                ?: LocalTechnicalAnalysis.decimalsOf(marketTickers[sym]?.price)
                ?: 2
        LocalTechnicalAnalysis.compute(sym, prices.toList(), decimals)?.let { technicalAnalysis = it }
    }
    LaunchedEffect(me.userId, isGuest) {
        if (!isGuest) {
            api.orderUpdatesFlow().collect { update ->
                val tr = uiLanguage != "en"
                showMessage(
                    "${if (tr) "Emir" else "Order"} ${statusLabel(update.status, tr)} · ${update.symbol}",
                    isError = update.status == "REJECTED",
                )
            }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    // The home-screen widget follows the symbol being watched; pushes are throttled so a busy stream does not
    // rewrite preferences and redraw the widget on every tick.
    var lastWidgetPush by remember { mutableStateOf(0L) }
    var lastWidgetSymbol by remember { mutableStateOf("") }
    // Symbols the user looked at recently; the widget lists them under the main quote.
    val recentSymbols = remember { mutableStateListOf<String>() }
    LaunchedEffect(symbol) {
        recentSymbols.remove(symbol)
        recentSymbols.add(0, symbol)
        while (recentSymbols.size > 8) recentSymbols.removeAt(recentSymbols.lastIndex)
    }
    LaunchedEffect(marketTickers, symbol) {
        val quote = marketTickers[symbol] ?: return@LaunchedEffect
        val pushedAt = System.currentTimeMillis()
        // A symbol change refreshes the widget at once; otherwise pushes stay throttled.
        if (pushedAt - lastWidgetPush >= 30_000L || lastWidgetSymbol != symbol) {
            lastWidgetPush = pushedAt
            lastWidgetSymbol = symbol
            runCatching {
                val others =
                    (recentSymbols.filter { it != symbol } + listOf("THYAO", "GARAN", "AKBNK", "BTCUSDT", "ETHUSDT"))
                        .distinct()
                        .filter { it != symbol }
                        .mapNotNull { marketTickers[it] }
                        .take(3)
                        .map { WidgetRow(it.symbol, it.price, it.dailyChangePercent?.toDoubleOrNull()) }
                val valuation = portfolio?.valuations?.let { list ->
                    list.firstOrNull { it.quoteAsset.equals("TRY", ignoreCase = true) } ?: list.firstOrNull()
                }
                val widgetPortfolio =
                    if (isGuest) {
                        null
                    } else {
                        valuation?.let { WidgetPortfolio(it.equity, it.unrealizedPnl, it.quoteAsset.uppercase()) }
                    }
                if (isGuest) ArgentHomeWidget.clearPrivate(context)
                ArgentHomeWidget.push(
                    context,
                    WidgetMarket(
                        symbol = quote.symbol,
                        price = quote.price,
                        changePercent = quote.dailyChangePercent?.toDoubleOrNull(),
                        bid = quote.bid,
                        ask = quote.ask,
                        spark = if (pricesOwner == symbol) prices.takeLast(120).map { it.p } else emptyList(),
                        rows = others,
                    ),
                    widgetPortfolio,
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        // VİOP geçici olarak gizlendi. Eski satır (VİOP dahil):
        // runCatching { instruments = api.instruments() }
        runCatching { instruments = api.instruments().filter { (SHOW_VIOP || it.assetClass != "VIOP") && (SHOW_OPTIONS || it.assetClass != "OPTION") } }
    }
    androidx.compose.runtime.DisposableEffect(activeSymbol) {
        onDispose { if (pricesOwner == activeSymbol) ChartCache.put(activeSymbol, prices.toList()) }
    }
    // Keep the cache current while the screen is alive, so the chart is already filled the next time it is shown.
    LaunchedEffect(activeSymbol) {
        while (true) {
            delay(2_000)
            if (pricesOwner == activeSymbol) ChartCache.put(activeSymbol, prices.toList())
            refreshLocalTechnical(activeSymbol)
        }
    }
    // Warm the cache of the symbols the user is most likely to open next, so their charts appear instantly.
    LaunchedEffect(activeSymbol, instruments) {
        if (instruments.isEmpty()) return@LaunchedEffect
        delay(1_200)
        val index = instruments.indexOfFirst { it.symbol == activeSymbol }
        val neighbours = if (index >= 0) listOf(index + 1, index - 1, index + 2, index - 2).mapNotNull { instruments.getOrNull(it)?.symbol } else emptyList()
        (neighbours + instruments.take(6).map { it.symbol }).distinct().filter { it != activeSymbol }.take(8).forEach { other ->
            launch { TechnicalAnalysisCache.prefetch(api, other) }
            ChartPrefetch.history(api, other, chartMax)
        }
    }
    LaunchedEffect(activeSymbol) {
        // Show the cached chart of this symbol at once, then merge the server history in one atomic update.
        Snapshot.withMutableSnapshot {
            prices.clear()
            prices.addAll(ChartCache.get(activeSymbol))
            pricesOwner = activeSymbol
        }
        refreshLocalTechnical(activeSymbol)
        ticker = marketTickers[activeSymbol]?.takeIf { it.symbol == activeSymbol }
        launch {
            runCatching {
                val history = fetchChartTicks(api, activeSymbol, chartMax)
                if (history.isNotEmpty() && isActive && pricesOwner == activeSymbol) {
                    prices.mergeHistory(history, chartMax)
                    ChartCache.put(activeSymbol, prices.toList())
                    refreshLocalTechnical(activeSymbol)
                }
            }
        }
    }
    // ONE market stream for the whole screen. It used to be restarted on every symbol change, which dropped the
    // WebSocket and made the status line flip to "Connecting"; now it only restarts if the API object changes.
    LaunchedEffect(api) {
        // The catalog holds ~100 symbols (~200 updates/s). Merge updates into state in short batches instead of one
        // map copy + recomposition per message. The watched symbol still updates immediately below.
        val pendingTickers = HashMap<String, TickerDto>()
        launch {
            while (true) {
                delay(400)
                if (pendingTickers.isNotEmpty()) {
                    marketTickers = marketTickers + pendingTickers
                    pendingTickers.clear()
                }
            }
        }
        api.tickerFlow().collect { update ->
            // VİOP geçici olarak gizlendi: bu sembollerin fiyat güncellemeleri bantta/listelerde kullanılmaz.
            if (!SHOW_VIOP && viopSymbolPattern.matches(update.symbol)) return@collect
            // Opsiyon kontratları geçici olarak gizlendi.
            if (!SHOW_OPTIONS && optionSymbolPattern.matches(update.symbol)) return@collect
            val price = update.price.toDoubleOrNull()
            val reference = referencePrices.getOrPut(update.symbol) { price ?: 0.0 }
            val enriched =
                if (update.dailyChangePercent == null && price != null && reference > 0.0) {
                    update.copy(dailyChangePercent = "%.2f".format(java.util.Locale.US, (price - reference) / reference * 100.0))
                } else {
                    update
                }
            pendingTickers[enriched.symbol] = enriched
            lastMarketStreamUpdate = System.currentTimeMillis()
            val watched = currentSymbol
            if (update.symbol == watched && pricesOwner == watched) {
                ticker = enriched
                update.price.toFloatOrNull()?.takeIf(Float::isFinite)?.let { point ->
                    prices.addLive(ChartTick(update.timestamp.takeIf { it > 0 } ?: System.currentTimeMillis(), point), chartMax)
                }
            }
        }
    }
    LaunchedEffect(activeSymbol, refreshSeconds) {
        launch { api.orderBookFlow(activeSymbol).collect { book = it } }
        while (true) {
            // Price, order book and technical analysis load side by side, so a slow analysis never delays the price.
            kotlinx.coroutines.coroutineScope {
                launch {
                    runCatching {
                        val fresh = api.ticker(activeSymbol)
                        if (isActive && fresh.symbol == activeSymbol) {
                            ticker = fresh
                            // A successful price poll is as good a sign of life as a stream message.
                            lastMarketStreamUpdate = System.currentTimeMillis()
                            fresh.price.toFloatOrNull()?.takeIf(Float::isFinite)?.let { point ->
                                if (pricesOwner == activeSymbol) prices.addLive(ChartTick(fresh.timestamp.takeIf { it > 0 } ?: System.currentTimeMillis(), point), chartMax)
                            }
                        }
                    }
                }
                launch { runCatching { val b = api.orderBook(activeSymbol); if (isActive) book = b } }
            }
            delay(refreshSeconds * 1_000L)
        }
    }
    // Technical view: show the cached / locally calculated values immediately, then refresh from the server on its
    // own schedule, so a slow analysis request never delays (or blanks) the card or the price and order book polls.
    LaunchedEffect(activeSymbol, refreshSeconds) {
        technicalAnalysis = TechnicalAnalysisCache.get(activeSymbol)
        refreshLocalTechnical(activeSymbol)
        while (true) {
            runCatching { api.technicalAnalysis(activeSymbol) }.onSuccess { fresh ->
                if (isActive && fresh.symbol == activeSymbol) {
                    TechnicalAnalysisCache.put(activeSymbol, fresh)
                    if (TechnicalAnalysisCache.shouldReplace(technicalAnalysis, fresh)) technicalAnalysis = fresh
                }
            }
            delay(maxOf(refreshSeconds, 3) * 1_000L)
        }
    }
    LaunchedEffect(activeSymbol, marketRefreshSeconds) {
        while (true) {
            runCatching { api.publicTrades(activeSymbol) }.onSuccess { if (isActive) marketTrades = it }
            delay(marketRefreshSeconds * 1_000L)
        }
    }
    // The portfolio page polls faster so equity and P/L visibly follow the market.
    LaunchedEffect(refreshSeconds, isGuest, page) {
        var healthFailures = 0
        while (true) {
            if (!isGuest) {
                runCatching { portfolio = api.portfolio() }
                runCatching { orders = api.orders() }
                runCatching { fills = api.fills() }
            }
            runCatching {
                health = api.health()
                gatewayReachable = true
                healthFailures = 0
            }
                // Only two failed checks in a row mean the gateway is really unreachable (a single slow call is not).
                .onFailure { if (++healthFailures >= 2) gatewayReachable = false }
            delay((if (page == Page.PORTFOLIO) minOf(refreshSeconds, 2) else refreshSeconds) * 1_000L)
        }
    }
    // Badges and XP are computed on the server from real fills; whenever the number of fills changes,
    // ask for the profile so newly earned badges are awarded and announced right away.
    LaunchedEffect(fills.size, isGuest) {
        if (!isGuest && fills.isNotEmpty()) {
            runCatching { api.profile(uiLanguage == "en") }.onSuccess { profile ->
                if (profile.newBadges.isNotEmpty()) {
                    showMessage((if (uiLanguage == "en") "New badge: " else "Yeni rozet: ") + profile.newBadges.joinToString())
                }
            }
        }
    }
    var logoutConfirmVisible by remember { mutableStateOf(false) }
    val performSecureLogout: () -> Unit = {
        if (isGuest) {
            onLogout()
        } else {
            scope.launch {
                runCatching {
                    api.logout()
                    onLogout()
                }.onFailure {
                    showMessage((if (uiLanguage == "en") "Sign out failed. " else "Güvenli çıkış başarısız. ") + userMessage(it, uiLanguage == "en"), true)
                }
            }
        }
    }
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ArgentDrawerContent(
                me = me,
                isGuest = isGuest,
                selectedPage = page,
                selectedMenu = menuDestination,
                onPage = { selected -> scope.launch { drawerState.close() }; menuDestination = null; page = selected },
                onWorkspace = { scope.launch { drawerState.close() }; menuDestination = MenuDestination.WORKSPACE },
                onPhaseFour = { destination -> scope.launch { drawerState.close() }; menuDestination = destination },
                onLicenses = { scope.launch { drawerState.close() }; menuDestination = MenuDestination.OPEN_SOURCE_LICENSES },
                onSignIn = { scope.launch { drawerState.close() }; onLogout() },
                onSecureLogout = {
                    scope.launch { drawerState.close() }
                    if (isGuest) performSecureLogout() else logoutConfirmVisible = true
                },
            )
        },
    ) {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier.fillMaxWidth().widthIn(max = 1_440.dp).align(Alignment.Center),
        containerColor = Ink,
        bottomBar = {
        NavigationBar(containerColor = Panel) {
            Page.entries.forEach { item ->
                NavigationBarItem(
                    selected = menuDestination == null && page == item,
                    onClick = { menuDestination = null; page = item },
                    icon = {
                        Text(
                            when (item) {
                                Page.TRADE -> "↗"
                                Page.PORTFOLIO -> "◫"
                                Page.ORDERS -> "≡"
                                Page.ASSISTANT -> "✦"
                                Page.SETTINGS -> "☷"
                            },
                            fontSize = 20.sp,
                        )
                    },
                    label = { Text(item.localizedTitle(LocalUiLanguage.current), fontSize = 10.sp) },
                )
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().background(Panel).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    androidx.compose.material3.IconButton(
                        onClick = { scope.launch { drawerState.open() } },
                        modifier = Modifier.semantics {
                            contentDescription = if (uiLanguage == "en") "Open navigation menu" else "Gezinme menüsünü aç"
                        },
                    ) {
                        Text("☰", color = Gold, fontSize = 22.sp)
                    }
                    Image(
                        painterResource(com.argent.android.R.drawable.ic_launcher_foreground),
                        contentDescription = "ARGENT",
                        modifier = Modifier.size(30.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    )
                }
            }
            if (page == Page.TRADE && menuDestination == null) {
                val optionCode = Regex(".*-\\d{8}-[CP]-.*")
                val allTickerItems =
                    marketTickers.values.filter { !it.symbol.matches(optionCode) }.sortedBy { it.symbol }
                val tickerItems =
                    if (allTickerItems.size <= 30) allTickerItems
                    else {
                        allTickerItems.filter { it.symbol in FEATURED_TICKER_SYMBOLS }.ifEmpty { allTickerItems.take(30) }
                    }
                if (tickerItems.isNotEmpty()) {
                    val tickerText = buildAnnotatedString {
                        repeat(2) {
                            tickerItems.forEach { item ->
                                append("${item.symbol} ${item.price} ")
                                val pct = item.dailyChangePercent?.toDoubleOrNull()
                                if (pct != null) {
                                    withStyle(SpanStyle(color = if (pct >= 0) Green else Red, fontWeight = FontWeight.SemiBold)) {
                                        append((if (pct >= 0) "▲ " else "▼ ") + "%.1f%%".format(kotlin.math.abs(pct)))
                                    }
                                }
                                append("     •     ")
                            }
                        }
                    }
                    androidx.compose.material3.Text(
                        tickerText,
                        modifier =
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)
                                .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 0),
                        color = AppText,
                        fontSize = 10.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            val streamStale = lastMarketStreamUpdate == 0L || now - lastMarketStreamUpdate > 40_000L
            val simulated = health?.let { it.cryptoMarketData.contains("SIMULATED") || it.bistMarketData.contains("SIMULATED") } == true
            val statusWord =
                when {
                    !gatewayReachable || health?.status != "UP" && health != null -> if (uiLanguage == "en") "No connection" else "Bağlantı yok"
                    streamStale || health == null -> if (uiLanguage == "en") "Connecting" else "Bağlanıyor"
                    simulated -> if (uiLanguage == "en") "Simulation" else "Simülasyon"
                    else -> if (uiLanguage == "en") "Live" else "Canlı"
                }
            val statusColor =
                when {
                    !gatewayReachable || health?.status != "UP" && health != null -> Red
                    streamStale || health == null -> Gold
                    else -> Green
                }
            val statusDetail =
                when {
                    !gatewayReachable -> if (uiLanguage == "en") "The gateway is unreachable. Retrying automatically." else "Gateway'e bağlanılamıyor. Otomatik olarak yeniden deneniyor."
                    streamStale -> if (uiLanguage == "en") "The market stream is offline. Reconnecting." else "Piyasa akışı kesildi. Yeniden bağlanılıyor."
                    health == null -> if (uiLanguage == "en") "Checking gateway status." else "Gateway durumu kontrol ediliyor."
                    else ->
                        health?.let {
                            "${it.status} · ${it.executionMode}\nCRYPTO ${it.cryptoMarketData}\nBIST ${it.bistMarketData}"
                        }.orEmpty()
                }
            Row(
                Modifier.fillMaxWidth().clickable { statusSheetText = statusDetail; statusSheetVisible = true }.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                Text(statusWord, color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            message?.let { text ->
                val tone = if (messageIsError || text.contains("REJECTED", true)) Red else Gold
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    color = Panel,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        Modifier.padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
                        Text(text, color = tone, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(start = 8.dp, top = 8.dp, bottom = 8.dp), maxLines = 3)
                        TextButton(onClick = { message = null }) { androidx.compose.material3.Text("×") }
                    }
                }
            }
            if (drawerHintVisible) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            if (uiLanguage == "en") "Open the menu for your workspace and more settings." else "Çalışma alanı ve diğer seçenekler için menüyü açın.",
                            color = Muted,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { scope.launch { drawerState.open() } }) {
                            androidx.compose.material3.Text(if (uiLanguage == "en") "Menu" else "Menü")
                        }
                        TextButton(onClick = {
                            drawerHintVisible = false
                            context.getSharedPreferences("argent-ui", 0).edit().putBoolean("drawer_hint_dismissed", true).apply()
                        }) {
                            androidx.compose.material3.Text("×")
                        }
                    }
                }
            }
            if (menuDestination == MenuDestination.WORKSPACE) {
                if (isGuest) {
                    GuestAccessPage(if (uiLanguage == "en") "workspace settings" else "Çalışma alanı") { onLogout() }
                } else {
                    WorkspacePage(api, me, { me = it; onMeChanged(it) }, onMessage = { showMessage(it, looksLikeError(it)) }, onLogout = onLogout, onBack = { menuDestination = null; page = Page.SETTINGS })
                }
            } else if (menuDestination in setOf(MenuDestination.EXPLORE, MenuDestination.ANALYSIS, MenuDestination.COMMUNITY, MenuDestination.LEARN, MenuDestination.MARKET_TOOLS, MenuDestination.REPORTS, MenuDestination.PROFILE, MenuDestination.ADMIN, MenuDestination.OPEN_SOURCE_LICENSES)) {
                PhaseFourScreen(
                    section = menuDestination!!,
                    api = api,
                    instruments = instruments,
                    tickers = marketTickers,
                    isGuest = isGuest,
                    onSignIn = onLogout,
                    onMessage = { showMessage(it, looksLikeError(it)) },
                    onSymbolSelected = { selected -> symbol = selected; menuDestination = null; page = Page.TRADE },
                    onOpenAssistant = { menuDestination = null; page = Page.ASSISTANT },
                    onNavigate = { destination -> menuDestination = destination },
                )
            } else when (page) {
                Page.TRADE ->
                    TradePage(
                        api, instruments, symbol, {
                            symbol = it
                        }, ticker, book, marketTrades, technicalAnalysis, if (pricesOwner == symbol) prices else emptyList<ChartTick>(), busy,
                        isGuest = isGuest,
                        onSignIn = onLogout,
                        marketRefreshSeconds = marketRefreshSeconds,
                        onMessage = { showMessage(it, looksLikeError(it)) }, onBusy = { busy = it }, onRefresh = {
                            portfolio = api.portfolio()
                            orders = api.orders()
                        },
                        onDraftChange = {
                                side,
                                type,
                                quantity,
                                price,
                            ->
                            draftSide = side
                            draftType = type
                            draftQuantity = quantity
                            draftPrice = price
                        },
                        onPendingLimitOrderCreated = {
                            if (context.getSharedPreferences(ArgentNotifications.PREFS, 0).getBoolean("enabled_orders", false) &&
                                Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                                !context.getSharedPreferences(ArgentNotifications.PREFS, 0).getBoolean("permission_asked", false)
                            ) showNotificationRationale = true
                        },
                        tickers = marketTickers,
                    )
                Page.PORTFOLIO, Page.ORDERS, Page.ASSISTANT ->
                    if (isGuest) {
                        GuestAccessPage(
                            section =
                                when (page) {
                                    Page.PORTFOLIO -> if (uiLanguage == "en") "your portfolio" else "Portföy"
                                    Page.ORDERS ->
                                        if (uiLanguage == "en") "your orders and trades" else "Emirler ve işlemler"
                                    Page.ASSISTANT -> "ARGENT AI"
                                    else -> if (uiLanguage == "en") "workspace settings" else "Çalışma alanı"
                                },
                            onLogin = onLogout,
                        )
                    } else {
                        when (page) {
                            Page.PORTFOLIO -> PortfolioPage(portfolio, marketTickers, instruments)
                            Page.ORDERS -> OrdersPage(orders, fills, api, onMessage = { showMessage(it, looksLikeError(it)) })
                            Page.ASSISTANT ->
                                AssistantScreen(
                                    api,
                                    me.userId,
                                    symbol,
                                    draftSide,
                                    draftType,
                                    draftQuantity,
                                    draftPrice,
                                )
                            else -> Unit
                        }
                    }
                Page.SETTINGS ->
                    SettingsPage(
                        me,
                        api,
                        isGuest,
                        dark,
                        fontScale,
                        refreshSeconds,
                        marketRefreshSeconds,
                        onSettingsPreview,
                        onLanguagePreview,
                        onSettingsSave,
                        onOpenWorkspace = { menuDestination = MenuDestination.WORKSPACE },
                        onBiometricLockChanged = onBiometricLockChanged,
                        onPortfolioChanged = { scope.launch { runCatching { onMeChanged(api.me()) } } },
                        onNotificationPreferencesChanged = { preferences ->
                            if (!isGuest) scope.launch { runCatching { api.saveNotificationPreferences(preferences) } }
                            val anyPushCategoryEnabled = with(preferences) {
                                orderUpdates || priceAlerts || securityNotices || dailySummary || performanceReports ||
                                    contestUpdates || streakReminders || watchlistMovements || productNews ||
                                    assistantCreditRenewal || marketing
                            }
                            if (!anyPushCategoryEnabled) {
                                scope.launch { runCatching { api.unregisterNotificationToken() } }
                            } else if (Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                showNotificationRationale = true
                            } else {
                                scope.launch { runCatching { ArgentNotifications.syncToken(context, api) } }
                            }
                        },
                        onRequestAccountDeletion = {
                            if (isGuest) {
                                showMessage(if (uiLanguage == "en") "Sign in to request account deletion." else "Hesap silme talebi için giriş yapın.")
                            } else {
                                scope.launch {
                                    runCatching { api.requestAccountDeletion(me.email) }
                                        .onSuccess { showMessage(if (uiLanguage == "en") "If the account is eligible, a confirmation link will be emailed." else "Hesap uygunsa onay bağlantısı e-posta adresine gönderilecek.") }
                                        .onFailure { showMessage((if (uiLanguage == "en") "Could not request deletion. " else "Silme talebi gönderilemedi. ") + userMessage(it, uiLanguage == "en"), true) }
                                }
                            }
                        },
                        onSecureLogout = performSecureLogout,
                    )
            }
        }
    }
    // Floating robot mascot: hidden on the assistant page itself; tapping it opens ARGENT AI.
    MascotOverlay(
        userId = me.userId,
        userName = if (isGuest) "" else me.displayName,
        hidden = page == Page.ASSISTANT && menuDestination == null,
        onOpenAssistant = { menuDestination = null; page = Page.ASSISTANT },
    )
    if (logoutConfirmVisible) {
        AlertDialog(
            onDismissRequest = { logoutConfirmVisible = false },
            title = { Text(if (uiLanguage == "en") "Sign out?" else "Çıkış yapılsın mı?") },
            text = { Text(if (uiLanguage == "en") "You will be signed out of this device. Your portfolio and orders stay on your account." else "Bu cihazdaki oturumunuz kapatılacak. Portföyünüz ve emirleriniz hesabınızda kalır.") },
            confirmButton = {
                TextButton(onClick = { logoutConfirmVisible = false; performSecureLogout() }) {
                    Text(if (uiLanguage == "en") "Sign out" else "Çıkış yap", color = Red)
                }
            },
            dismissButton = { TextButton(onClick = { logoutConfirmVisible = false }) { Text(if (uiLanguage == "en") "Cancel" else "Vazgeç") } },
        )
    }
    if (statusSheetVisible) {
        ModalBottomSheet(onDismissRequest = { statusSheetVisible = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (uiLanguage == "en") "System status" else "Sistem durumu", color = Gold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(statusSheetText, color = Muted, fontSize = 12.sp)
            }
        }
    }
    if (showNotificationRationale) {
        AlertDialog(
            onDismissRequest = { showNotificationRationale = false },
            title = { Text(if (uiLanguage == "en") "Notifications" else "Bildirimler") },
            text = { Text(if (uiLanguage == "en") "Allow the notification categories you enabled in Settings. Order notifications show status only; no price or quantity is included." else "Ayarlar'da etkinleştirdiğiniz bildirim kategorilerine izin verin. Emir bildirimleri yalnızca durumu gösterir; fiyat veya miktar içermez.") },
            confirmButton = {
                TextButton(onClick = {
                    context.getSharedPreferences(ArgentNotifications.PREFS, 0).edit().putBoolean("permission_asked", true).apply()
                    showNotificationRationale = false
                    if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else if (!isGuest) scope.launch { runCatching { ArgentNotifications.syncToken(context, api) } }
                }) { Text(if (uiLanguage == "en") "Allow" else "İzin ver") }
            },
            dismissButton = {
                TextButton(onClick = {
                    context.getSharedPreferences(ArgentNotifications.PREFS, 0).edit().putBoolean("permission_asked", true).apply()
                    showNotificationRationale = false
                }) { Text(if (uiLanguage == "en") "Not now" else "Şimdi değil") }
            },
        )
    }
    }
    }
}
