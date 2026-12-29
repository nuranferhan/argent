package com.argent.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.ChartLimits
import com.argent.client.core.InstrumentDto
import com.argent.client.core.MeResponse
import com.argent.client.core.OrderBookDto
import com.argent.client.core.OrderDto
import com.argent.client.core.PortfolioDto
import com.argent.client.core.TechnicalAnalysisDto
import com.argent.client.core.TickerDto
import com.argent.client.core.TradeDto
import com.argent.client.core.fills
import com.argent.client.core.healthProbe
import com.argent.client.core.history
import com.argent.client.core.instruments
import com.argent.client.core.orderBookFlow
import com.argent.client.core.orderUpdatesFlow
import com.argent.client.core.orders
import com.argent.client.core.me
import com.argent.client.core.placeOrder
import com.argent.client.core.placeOcoOrder
import com.argent.client.core.OcoOrderRequestDto
import com.argent.client.core.portfolio
import com.argent.client.core.publicTrades
import com.argent.client.core.technicalAnalysis
import com.argent.client.core.cancel
import com.argent.client.core.createPriceAlert
import com.argent.client.core.priceAlerts
import com.argent.client.core.ticker
import com.argent.client.core.tickerFlow
import com.argent.terminal.ui.ArgentBg
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentRed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

@Composable
internal fun TradingDesk(
    api: ArgentApi,
    me: MeResponse,
    onLogout: () -> Unit,
    onMeChanged: (MeResponse) -> Unit,
    darkTheme: Boolean,
    fontScale: Float,
    refreshSeconds: Int,
    marketRefreshSeconds: Int,
    guestMode: Boolean = false,
    onSettingsPreview: (Boolean, Float) -> Unit,
    onLanguagePreview: (String) -> Unit,
    onSettingsCancel: () -> Unit,
    onSettingsSave: (Boolean, Float, Int, Int, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var instruments by remember { mutableStateOf(listOf<InstrumentDto>()) }
    var symbol by remember { mutableStateOf(TerminalPrefs.lastSymbol()) }
    var book by remember { mutableStateOf(OrderBookDto(symbol)) }
    var technicalAnalysis by remember { mutableStateOf<TechnicalAnalysisDto?>(null) }
    val tickers = remember { mutableStateMapOf<String, TickerDto>() }
    val chart = remember { mutableStateListOf<Float>() }
    var portfolio by remember { mutableStateOf<PortfolioDto?>(null) }
    var orders by remember { mutableStateOf(listOf<OrderDto>()) }
    var fills by remember { mutableStateOf(listOf<TradeDto>()) }
    var blotter by remember { mutableStateOf(listOf<TradeDto>()) }
    var tab by remember { mutableStateOf(0) }
    var bottomDockHeight by remember { mutableStateOf(TerminalPrefs.dockHeightDp().dp) }
    var showWatchlist by remember { mutableStateOf(TerminalLayouts.panelVisible("showWatchlist")) }
    var showTicket by remember { mutableStateOf(TerminalLayouts.panelVisible("showTicket")) }
    var favorites by remember { mutableStateOf(TerminalPrefs.favorites()) }
    var paletteOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var exploreSection by remember { mutableStateOf<String?>(null) }
    val assistantViewModel = remember { com.argent.client.core.AssistantViewModel() }
    var expandedChart by remember { mutableStateOf(false) }
    var side by remember { mutableStateOf("BUY") }
    var type by remember { mutableStateOf("LIMIT") }
    var price by remember { mutableStateOf("") }
    var stopPrice by remember { mutableStateOf("") }
    var trailPercent by remember { mutableStateOf("2") }
    var ocoPrices by remember { mutableStateOf(listOf("", "", "", "")) }
    var qty by remember { mutableStateOf("10") }
    var flash by remember { mutableStateOf<String?>(null) }
    var health by remember { mutableStateOf("…") }
    var latencyMs by remember { mutableStateOf<Long?>(null) }
    val contact = remember { ContactClock() }
    var recents by remember { mutableStateOf(TerminalPrefs.recentSymbols()) }
    var orderSubmitting by remember { mutableStateOf(false) }
    var orderRequestFingerprint by remember { mutableStateOf<String?>(null) }
    var orderRequestId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var helpOpen by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val loginRequiredMessage = guestLoginMessage()
    val english = LocalUiLanguage.current == "en"
    val ticks = remember { mutableStateListOf<TickPoint>() }
    var candleMode by remember { mutableStateOf(TerminalPrefs.candleMode()) }
    var timeframeSeconds by remember { mutableStateOf(TerminalPrefs.timeframeSeconds()) }
    var tradeGuard by remember { mutableStateOf(TerminalPrefs.tradeGuard()) }
    var notificationsOn by remember { mutableStateOf(TerminalPrefs.notificationsEnabled()) }
    var confirmation by remember { mutableStateOf<OrderConfirmation?>(null) }
    var pendingAction by remember { mutableStateOf<PendingAction?>(null) }
    var riskPreset by remember { mutableStateOf<RiskPreset?>(null) }
    var commandHelpOpen by remember { mutableStateOf(false) }
    val alertWatcher = remember { AlertWatcher() }
    val notificationsState = rememberUpdatedState(notificationsOn)
    val languageState = rememberUpdatedState(english)
    val quoteBySymbol = remember(instruments) { instruments.associate { it.symbol to it.quoteAsset } }

    fun notifyUser(notice: TerminalNotice) {
        flash = "${notice.title} · ${notice.message}"
        if (notificationsState.value) TerminalNotifier.notify(notice)
    }

    fun addTick(
        timestamp: Long,
        value: Float,
    ) {
        val last = ticks.lastOrNull()
        if (last != null && last.timestamp == timestamp && last.price == value) return
        ticks.add(TickPoint(timestamp, value))
        while (ticks.size > ChartLimits.HISTORY_POINTS) ticks.removeAt(0)
    }

    fun submitOrder() {
        val fingerprint = listOf(symbol, side, type, price, stopPrice, trailPercent, qty).joinToString("|")
        if (fingerprint != orderRequestFingerprint) {
            orderRequestFingerprint = fingerprint
            orderRequestId = UUID.randomUUID().toString()
        }
        val idempotencyKey = orderRequestId
        orderSubmitting = true
        scope.launch {
            try {
                val result =
                    api.placeOrder(
                        symbol,
                        side,
                        type,
                        qty,
                        price.ifBlank { null },
                        idempotencyKey,
                        stopPrice.ifBlank { null },
                        trailPercent.takeIf { type == "TRAILING_STOP" },
                    )
                flash = "${result.status}  filled=${result.filledQuantity}  ${result.reason}".trim()
                portfolio = api.portfolio()
                orders = api.orders()
                orderRequestFingerprint = null
                orderRequestId = UUID.randomUUID().toString()
            } catch (error: Exception) {
                flash = error.message ?: "Emir gönderilemedi; aynı emir anahtarıyla yeniden deneyebilirsin."
            } finally {
                orderSubmitting = false
            }
        }
    }

    fun submitGroupOrder() {
        val fingerprint = listOf(symbol, side, type, qty, ocoPrices.joinToString()).joinToString("|")
        if (fingerprint != orderRequestFingerprint) {
            orderRequestFingerprint = fingerprint
            orderRequestId = UUID.randomUUID().toString()
        }
        orderSubmitting = true
        scope.launch {
            try {
                val groupType = type
                val result =
                    api.placeOcoOrder(
                        OcoOrderRequestDto(symbol, side, qty, ocoPrices[0], ocoPrices[1], ocoPrices[2], ocoPrices[3], orderRequestId, groupType),
                    )
                flash = "$groupType ${result.status} · ${result.reservedAmount} ${result.reservedAsset} rezerve edildi"
                orders = api.orders()
                portfolio = api.portfolio()
                orderRequestFingerprint = null
            } catch (error: Exception) {
                flash = error.message ?: "OCO emri gönderilemedi."
            } finally {
                orderSubmitting = false
            }
        }
    }

    fun requestOrder(group: Boolean) {
        val send = { if (group) submitGroupOrder() else submitOrder() }
        val quantity = qty.toBigDecimalOrNull()
        if (!tradeGuard.confirmOrders || quantity == null) {
            send()
            return
        }
        val instrument = instruments.firstOrNull { it.symbol == symbol }
        val equity = suggestedEquity(portfolio, instrument?.quoteAsset).toBigDecimalOrNull()
        val input =
            PreTradeInput(
                side = side,
                type = type,
                quantity = quantity,
                limitPrice = price.toBigDecimalOrNull(),
                stopPrice = stopPrice.toBigDecimalOrNull(),
                marketPrice = tickers[symbol]?.price?.toBigDecimalOrNull(),
                equity = equity,
                book = book.takeIf { it.symbol == symbol },
            )
        val findings = if (group) emptyList() else PreTradeChecks.evaluate(input, tradeGuard)
        val fields = TicketFields(side, type, price, stopPrice, trailPercent, ocoPrices, qty)
        val quote = instrument?.quoteAsset.orEmpty()
        val summary =
            buildList {
                add((if (english) "Instrument" else "Enstrüman") to symbol)
                add((if (english) "Side" else "Yön") to if (side == "BUY") (if (english) "BUY" else "AL") else if (english) "SELL" else "SAT")
                add((if (english) "Type" else "Tür") to type)
                add((if (english) "Quantity" else "Miktar") to qty)
                when {
                    group -> add((if (english) "Levels" else "Seviyeler") to ocoPrices.joinToString(" / "))
                    type == "MARKET" -> add((if (english) "Price" else "Fiyat") to (if (english) "Market" else "Piyasa"))
                    type == "TRAILING_STOP" -> add((if (english) "Trail" else "İz mesafesi") to "%$trailPercent")
                    else -> {
                        if (price.isNotBlank()) add((if (english) "Limit price" else "Limit fiyatı") to price)
                        if (stopPrice.isNotBlank()) add((if (english) "Stop price" else "Stop fiyatı") to stopPrice)
                    }
                }
                add((if (english) "Estimated value" else "Tahmini tutar") to "${OrderTicketValidation.notional(fields, tickers[symbol]?.price)} $quote".trim())
                if (!group && equity != null) {
                    PreTradeChecks.notional(input)?.let { value ->
                        add(
                            (if (english) "Share of equity" else "Özkaynağa oranı") to
                                String.format(java.util.Locale.US, "%.2f%%", value.divide(equity, java.math.MathContext.DECIMAL64).toDouble() * 100.0),
                        )
                    }
                }
                if (!group && type == "MARKET" && input.book != null) {
                    val estimate = PreTradeChecks.slippage(input.book, side, quantity)
                    estimate.averagePrice?.let { average ->
                        add(
                            (if (english) "Est. average fill" else "Tahmini ort. dolum") to
                                "${average.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()}" +
                                (estimate.slippagePercent?.let { String.format(java.util.Locale.US, " (%.3f%%)", it) } ?: ""),
                        )
                    }
                }
            }
        confirmation = OrderConfirmation(side, summary, findings) {
            confirmation = null
            send()
        }
    }

    fun resolveSymbol(raw: String): String? = instruments.firstOrNull { it.symbol.equals(raw, ignoreCase = true) }?.symbol

    fun requireAccount(): Boolean {
        if (guestMode) flash = loginRequiredMessage
        return !guestMode
    }

    fun prepareOrder(command: TerminalCommand.Order) {
        if (!requireAccount()) return
        val target =
            if (command.symbol == null) {
                symbol
            } else {
                resolveSymbol(command.symbol) ?: run {
                    flash = if (english) "Unknown symbol: ${command.symbol}" else "Bilinmeyen sembol: ${command.symbol}"
                    return
                }
            }
        val instrument = instruments.firstOrNull { it.symbol == target }
        val resolvedQuantity =
            when (val spec = command.quantity) {
                is QuantitySpec.Absolute -> spec.value
                else -> {
                    val held = portfolio?.positions?.firstOrNull { it.symbol == target }?.quantity?.toBigDecimalOrNull()
                    if (held == null || held.signum() <= 0) {
                        flash = if (english) "No position in $target to sell." else "$target için satılacak pozisyon yok."
                        return
                    }
                    val raw = if (spec is QuantitySpec.PercentOfPosition) held.multiply(BigDecimal(spec.percent)).divide(BigDecimal(100)) else held
                    val lot = instrument?.lotSize?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
                    val stepped = if (lot != null) raw.divide(lot, 0, RoundingMode.DOWN).multiply(lot) else raw
                    if (stepped.signum() <= 0) {
                        flash = if (english) "Quantity is below one lot." else "Miktar tek bir lotun altında."
                        return
                    }
                    stepped.stripTrailingZeros().toPlainString()
                }
            }
        val symbolChanged = target != symbol
        symbol = target
        side = command.side
        type = command.type
        qty = resolvedQuantity
        stopPrice = command.stopPrice.orEmpty()
        command.trailPercent?.let { trailPercent = it }
        price =
            command.price
                ?: if (type == "MARKET" || type == "STOP" || type == "TRAILING_STOP" || symbolChanged) {
                    ""
                } else if (side == "BUY") {
                    book.bestAsk ?: book.bestBid ?: ""
                } else {
                    book.bestBid ?: book.bestAsk ?: ""
                }
        flash =
            if (english) {
                "Ticket filled: ${command.side} $resolvedQuantity $target ${command.type}. Press the order button to send."
            } else {
                "Bilet dolduruldu: ${if (command.side == "BUY") "AL" else "SAT"} $resolvedQuantity $target ${command.type}. Göndermek için emir düğmesine basın."
            }
    }

    fun closePositions(rows: List<PositionRow>) {
        scope.launch {
            var sent = 0
            var failed = 0
            rows.forEach { row ->
                runCatching {
                    api.placeOrder(row.symbol, row.closeSide, "MARKET", row.closeQuantity.stripTrailingZeros().toPlainString(), null, UUID.randomUUID().toString())
                }.onSuccess { sent++ }.onFailure {
                    failed++
                    flash = it.message ?: row.symbol
                }
            }
            runCatching { portfolio = api.portfolio() }
            runCatching { orders = api.orders() }
            flash =
                if (english) "Close orders sent: $sent${if (failed > 0) ", failed: $failed" else ""}"
                else "Kapatma emirleri gönderildi: $sent${if (failed > 0) ", hatalı: $failed" else ""}"
        }
    }

    fun requestClose(targets: List<String>?) {
        if (!requireAccount()) return
        val rows = PositionAnalytics.rows(portfolio?.positions.orEmpty(), tickers, quoteBySymbol::get)
        val selected = if (targets == null) rows else rows.filter { row -> targets.any { it.equals(row.symbol, ignoreCase = true) } }
        if (selected.isEmpty()) {
            flash = if (english) "No open position to close." else "Kapatılacak açık pozisyon yok."
            return
        }
        val listing = selected.joinToString(", ") { "${it.symbol} ${compact(it.closeQuantity.toPlainString())}" }
        pendingAction =
            PendingAction(
                title = if (english) "Close ${selected.size} position(s)?" else "${selected.size} pozisyon kapatılsın mı?",
                message =
                    if (english) "Market orders will be sent immediately: $listing" else "Piyasa emirleri hemen gönderilecek: $listing",
                confirmLabel = if (english) "Close" else "Kapat",
            ) {
                pendingAction = null
                closePositions(selected)
            }
    }

    fun requestCancel(target: String?) {
        if (!requireAccount()) return
        val working = OrderSelection.cancellable(orders, target)
        if (working.isEmpty()) {
            flash = if (english) "No cancellable open orders." else "İptal edilebilir açık emir yok."
            return
        }
        pendingAction =
            PendingAction(
                title = if (english) "Cancel ${working.size} order(s)?" else "${working.size} emir iptal edilsin mi?",
                message = if (english) "Scope: ${target ?: "all symbols"}" else "Kapsam: ${target ?: "tüm semboller"}",
                confirmLabel = if (english) "Cancel orders" else "Emirleri iptal et",
            ) {
                pendingAction = null
                scope.launch {
                    var failed = 0
                    working.forEach { order -> runCatching { api.cancel(order.id, order.symbol) }.onFailure { failed++ } }
                    runCatching { orders = api.orders() }
                    runCatching { portfolio = api.portfolio() }
                    flash =
                        if (english) "Cancelled ${working.size - failed} of ${working.size} orders."
                        else "${working.size} emirden ${working.size - failed} tanesi iptal edildi."
                }
            }
    }

    fun exportCsv(kind: ExportKind) {
        if (!requireAccount()) return
        val delimiter = CsvExport.delimiterFor(if (english) "en" else "tr")
        val content =
            when (kind) {
                ExportKind.ORDERS -> CsvExport.orders(orders, delimiter)
                ExportKind.TRADES -> CsvExport.trades(fills, delimiter)
                ExportKind.POSITIONS ->
                    CsvExport.positions(PositionAnalytics.rows(portfolio?.positions.orEmpty(), tickers, quoteBySymbol::get), delimiter)
            }
        scope.launch {
            val result =
                runCatching { withContext(Dispatchers.IO) { CsvExport.write(CsvExport.defaultDirectory(), CsvExport.fileName(kind), content) } }
            flash =
                result.fold(
                    onSuccess = { if (english) "CSV saved: $it" else "CSV kaydedildi: $it" },
                    onFailure = { if (english) "Could not save CSV: ${it.message}" else "CSV kaydedilemedi: ${it.message}" },
                )
        }
    }

    fun executeCommand(command: TerminalCommand) {
        when (command) {
            is TerminalCommand.Order -> prepareOrder(command)
            is TerminalCommand.GoTo ->
                resolveSymbol(command.symbol)?.let {
                    symbol = it
                    price = ""
                } ?: run { flash = if (english) "Unknown symbol: ${command.symbol}" else "Bilinmeyen sembol: ${command.symbol}" }
            is TerminalCommand.CancelOrders -> requestCancel(command.symbol)
            is TerminalCommand.ClosePosition -> requestClose(listOf(command.symbol ?: symbol))
            TerminalCommand.CloseAll -> requestClose(null)
            is TerminalCommand.CreateAlert -> {
                if (!requireAccount()) return
                val target = command.symbol?.let { resolveSymbol(it) } ?: symbol
                scope.launch {
                    runCatching { api.createPriceAlert(target, command.direction, command.threshold) }
                        .onSuccess {
                            flash =
                                if (english) "$target price alert created (${command.threshold})" else "$target fiyat alarmı kuruldu (${command.threshold})"
                        }
                        .onFailure { flash = if (english) "Could not create alert: ${it.message}" else "Alarm kurulamadı: ${it.message}" }
                }
            }
            is TerminalCommand.RiskSize -> {
                if (!requireAccount()) return
                command.symbol?.let { requested -> resolveSymbol(requested)?.let { symbol = it } }
                riskPreset = RiskPreset(command.riskPercent, command.stop, command.target.orEmpty())
            }
            is TerminalCommand.Chart -> {
                command.candles?.let {
                    candleMode = it
                    TerminalPrefs.saveCandleMode(it)
                }
                command.timeframeSeconds?.let { seconds ->
                    if (seconds in CandleAggregator.timeframes) {
                        timeframeSeconds = seconds
                        candleMode = true
                        TerminalPrefs.saveTimeframeSeconds(seconds)
                        TerminalPrefs.saveCandleMode(true)
                    } else {
                        flash =
                            (if (english) "Supported timeframes: " else "Desteklenen zaman dilimleri: ") +
                            CandleAggregator.timeframes.joinToString(" ") { CommandLine.timeframeLabel(it) }
                    }
                }
            }
            is TerminalCommand.Export -> exportCsv(command.kind)
            is TerminalCommand.Confirmations -> {
                tradeGuard = tradeGuard.copy(confirmOrders = command.enabled)
                TerminalPrefs.saveTradeGuard(tradeGuard)
                flash = CommandLine.describe(command, english)
            }
            is TerminalCommand.Notifications -> {
                notificationsOn = command.enabled
                TerminalPrefs.saveNotificationsEnabled(command.enabled)
                flash = CommandLine.describe(command, english)
            }
            is TerminalCommand.Guard -> {
                val value = command.value.toDoubleOrNull() ?: return
                tradeGuard =
                    when (command.field) {
                        GuardField.DEVIATION_PERCENT -> tradeGuard.copy(maxDeviationPercent = value)
                        GuardField.NOTIONAL_PERCENT -> tradeGuard.copy(maxNotionalPercent = value)
                        GuardField.SLIPPAGE_PERCENT -> tradeGuard.copy(maxSlippagePercent = value)
                    }
                TerminalPrefs.saveTradeGuard(tradeGuard)
                flash = CommandLine.describe(command, english)
            }
            TerminalCommand.Help -> commandHelpOpen = true
        }
    }

    fun applyShortcut(action: ShortcutAction): Boolean {
        val tabIndex =
            when (action) {
                ShortcutAction.TAB_PORTFOLIO -> 0
                ShortcutAction.TAB_OPEN_ORDERS -> 1
                ShortcutAction.TAB_TRADES -> 2
                ShortcutAction.TAB_MARKET_ACTIVITY -> 3
                ShortcutAction.TAB_ASSISTANT -> 4
                ShortcutAction.TAB_POSITIONS -> 5
                ShortcutAction.TAB_TAPE -> 6
                else -> null
            }
        if (tabIndex != null) {
            exploreSection = null
            tab = tabIndex
            return true
        }
        when (action) {
            ShortcutAction.SIDE_BUY, ShortcutAction.SIDE_SELL -> {
                if (guestMode) return false
                side = if (action == ShortcutAction.SIDE_BUY) "BUY" else "SELL"
                price = ""
            }
            ShortcutAction.NEXT_SYMBOL, ShortcutAction.PREVIOUS_SYMBOL -> {
                val step = if (action == ShortcutAction.NEXT_SYMBOL) 1 else -1
                val next = TerminalShortcuts.cycleSymbol(instruments.map { it.symbol }, symbol, step) ?: return false
                symbol = next
                price = ""
            }
            ShortcutAction.OPEN_SETTINGS -> settingsOpen = true
            ShortcutAction.TOGGLE_HELP -> helpOpen = !helpOpen
            ShortcutAction.OPEN_PALETTE -> paletteOpen = !paletteOpen
            ShortcutAction.DISMISS -> {
                if (helpOpen) {
                    helpOpen = false
                } else if (exploreSection != null) {
                    exploreSection = null
                } else {
                    return false
                }
            }
            else -> return false
        }
        return true
    }

    fun runPaletteCommand(id: String) {
        paletteOpen = false
        when {
            id.startsWith(CommandPaletteLogic.SYMBOL_PREFIX) -> {
                symbol = id.removePrefix(CommandPaletteLogic.SYMBOL_PREFIX)
                price = ""
            }
            id.startsWith(CommandPaletteLogic.TAB_PREFIX) -> {
                id.removePrefix(CommandPaletteLogic.TAB_PREFIX).toIntOrNull()?.let {
                    exploreSection = null
                    tab = it
                }
            }
            id.startsWith(CommandPaletteLogic.EXPLORE_PREFIX) ->
                exploreSection = id.removePrefix(CommandPaletteLogic.EXPLORE_PREFIX)
            id == CommandPaletteLogic.SIDE_BUY -> applyShortcut(ShortcutAction.SIDE_BUY)
            id == CommandPaletteLogic.SIDE_SELL -> applyShortcut(ShortcutAction.SIDE_SELL)
            id.startsWith(CommandPaletteLogic.COMMAND_PREFIX) ->
                (CommandLine.parse(id.removePrefix(CommandPaletteLogic.COMMAND_PREFIX), english) as? CommandParse.Ok)
                    ?.let { executeCommand(it.command) }
            id == CommandPaletteLogic.SETTINGS -> settingsOpen = true
            id == CommandPaletteLogic.HELP -> helpOpen = true
        }
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    LaunchedEffect(Unit) {
        runCatching { api.instruments() }.onSuccess { loaded ->
            instruments = loaded.filter { it.active && it.assetClass !in setOf("OPTION", "VIOP") }
            if (instruments.isNotEmpty() && instruments.none { it.symbol == symbol }) symbol = instruments.first().symbol
        }
    }
    LaunchedEffect(symbol) {
        TerminalPrefs.saveLastSymbol(symbol)
        recents = RecentSymbols.push(recents, symbol)
        TerminalPrefs.saveRecentSymbols(recents)
    }
    LaunchedEffect(bottomDockHeight) {
        delay(400)
        TerminalPrefs.saveDockHeightDp(bottomDockHeight.value)
    }
    LaunchedEffect(showWatchlist, showTicket) {
        TerminalLayouts.savePanelVisible("showWatchlist", showWatchlist)
        TerminalLayouts.savePanelVisible("showTicket", showTicket)
    }
    LaunchedEffect(symbol) {
        chart.clear()
        ticks.clear()
        launch {
            runCatching {
                api.history(symbol).also { contact.mark() }.forEach { tick ->
                    tick.price.toFloatOrNull()?.takeIf(Float::isFinite)?.let { value ->
                        chart.add(value)
                        addTick(tick.timestamp, value)
                    }
                }
            }
        }
        launch {
            api.tickerFlow().collect { t ->
                contact.mark()
                tickers[t.symbol] = t
                if (t.symbol == symbol) {
                    val value = t.price.toFloatOrNull()?.takeIf(Float::isFinite) ?: return@collect
                    chart.add(value)
                    addTick(t.timestamp, value)
                    while (chart.size > ChartLimits.HISTORY_POINTS) chart.removeAt(0)
                }
            }
        }
    }
    LaunchedEffect(symbol, refreshSeconds) {
        technicalAnalysis = null
        launch { api.orderBookFlow(symbol).collect { contact.mark(); book = it } }
        launch {
            while (true) {
                withTimeoutOrNull(15_000) {
                    runCatching { api.ticker(symbol) }.onSuccess { ticker ->
                        contact.mark()
                        tickers[symbol] = ticker
                        ticker.price.toFloatOrNull()?.takeIf(Float::isFinite)?.let { point ->
                            chart.add(point)
                            addTick(ticker.timestamp, point)
                            while (chart.size > ChartLimits.HISTORY_POINTS) chart.removeAt(0)
                        }
                    }
                }
                delay(refreshSeconds * 1_000L)
            }
        }
        // Analysis has its own loop so a slow ticker call cannot starve it; failures keep the last good value.
        launch {
            while (true) {
                withTimeoutOrNull(15_000) {
                    runCatching { api.technicalAnalysis(symbol) }.onSuccess {
                        contact.mark()
                        technicalAnalysis = it
                    }
                }
                delay(maxOf(refreshSeconds, 3) * 1_000L)
            }
        }
    }
    LaunchedEffect(book.bestBid, book.bestAsk, side, type) {
        if (type == "MARKET") return@LaunchedEffect
        if (price.isNotBlank()) return@LaunchedEffect
        price = if (side == "BUY") book.bestAsk ?: book.bestBid ?: price else book.bestBid ?: book.bestAsk ?: price
    }
    DisposableEffect(Unit) { onDispose { TerminalNotifier.dispose() } }
    LaunchedEffect(me, guestMode) {
        alertWatcher.reset()
        if (guestMode) return@LaunchedEffect
        while (true) {
            runCatching { api.priceAlerts() }.onSuccess { current ->
                alertWatcher.update(current).forEach { notifyUser(TerminalAlerts.priceAlertNotice(it, languageState.value)) }
            }
            delay(15_000)
        }
    }
    LaunchedEffect(me, refreshSeconds, guestMode) {
        launch {
            if (!guestMode) {
                api.orderUpdatesFlow().collect { update ->
                    flash =
                        listOf(
                            "Emir güncellemesi",
                            update.orderId.take(8),
                            update.status,
                            update.symbol,
                        ).joinToString(" · ")
                    TerminalAlerts.orderNotice(update, languageState.value)?.let { notice ->
                        if (notificationsState.value) TerminalNotifier.notify(notice)
                    }
                }
            }
        }
        while (true) {
            // Independent, time-boxed reads: one slow endpoint must not delay the others.
            coroutineScope {
                if (!guestMode) {
                    launch { withTimeoutOrNull(20_000) { runCatching { portfolio = api.portfolio() }.onSuccess { contact.mark() } } }
                    launch { withTimeoutOrNull(20_000) { runCatching { orders = api.orders() }.onSuccess { contact.mark() } } }
                    launch { withTimeoutOrNull(20_000) { runCatching { fills = api.fills() }.onSuccess { contact.mark() } } }
                }
                launch { withTimeoutOrNull(20_000) { runCatching { blotter = api.publicTrades(symbol) }.onSuccess { contact.mark() } } }
            }
            delay(refreshSeconds * 1_000L)
        }
    }
    // Gateway health runs on its own loop. One failed or slow poll never turns the strip red:
    // red needs several consecutive failures with no other successful gateway traffic.
    LaunchedEffect(refreshSeconds) {
        val tracker = HealthTracker(banner = health)
        while (true) {
            val startedAt = System.nanoTime()
            try {
                val h = withTimeout(10_000) { api.healthProbe() }
                if (h != null) {
                    latencyMs = (System.nanoTime() - startedAt) / 1_000_000L
                    contact.mark()
                    health = tracker.success(GatewayHealth.banner(h))
                } else {
                    contact.mark()
                    health = tracker.reachableWithoutDetails()
                }
            } catch (failure: CancellationException) {
                coroutineContext.ensureActive()
                latencyMs = null
                health = tracker.failure(contact.recent(30_000))
            } catch (_: Exception) {
                latencyMs = null
                health = tracker.failure(contact.recent(30_000))
            }
            delay(maxOf(refreshSeconds, 2) * 1_000L)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(ArgentBg)
            .onPreviewKeyEvent { event ->
                val action = event.toChord()?.let(TerminalShortcuts::resolve)
                action != null && applyShortcut(action)
            }
            .focusRequester(focusRequester)
            .focusable(),
    ) {
        ShortcutHelpDialog(helpOpen) { helpOpen = false }
        CommandHelpDialog(commandHelpOpen) { commandHelpOpen = false }
        confirmation?.let { OrderConfirmDialog(it) { confirmation = null } }
        pendingAction?.let { ConfirmActionDialog(it) { pendingAction = null } }
        riskPreset?.let { preset ->
            val instrument = instruments.firstOrNull { it.symbol == symbol }
            RiskCalculatorDialog(
                symbol = symbol,
                instrument = instrument,
                suggestedEquity = suggestedEquity(portfolio, instrument?.quoteAsset),
                availableCash = availableCash(portfolio, instrument?.quoteAsset),
                marketPrice = tickers[symbol]?.price,
                initialRiskPercent = preset.riskPercent,
                initialStop = preset.stop,
                initialTarget = preset.target,
                onApply = { plan, entry ->
                    side = plan.side
                    qty = plan.quantity.toPlainString()
                    if (type in setOf("LIMIT", "IOC", "FOK", "STOP_LIMIT")) price = entry
                    flash =
                        if (english) "Ticket sized by risk: ${plan.quantity.toPlainString()} (loss at stop ${plan.actualRisk.toPlainString()})"
                        else "Bilet riske göre dolduruldu: ${plan.quantity.toPlainString()} (stop zararı ${plan.actualRisk.toPlainString()})"
                    riskPreset = null
                },
                onDismiss = { riskPreset = null },
            )
        }
        if (paletteOpen) {
            CommandPaletteDialog(
                entries = CommandPaletteLogic.entries(instruments, LocalUiLanguage.current == "en", guestMode),
                onDismiss = {
                    paletteOpen = false
                    runCatching { focusRequester.requestFocus() }
                },
                onSelect = { runPaletteCommand(it) },
            )
        }
        TopBar(
            me, tickers, health, onLogout, api, symbol, scope, guestMode,
            onFlash = { flash = it },
            onMeChanged = onMeChanged,
            onWorkspaceClosed = onLogout,
            onSettings = { settingsOpen = true },
            onExplore = { exploreSection = it },
            onShortcuts = { helpOpen = true },
            onPalette = { paletteOpen = true },
            currentLayout = {
                TerminalLayout("", bottomDockHeight.value, tab, showWatchlist, showTicket, candleMode, timeframeSeconds)
            },
            onApplyLayout = { layout ->
                bottomDockHeight = layout.dockHeightDp.coerceIn(180f, 700f).dp
                if (layout.bottomTab != tab) exploreSection = null
                tab = layout.bottomTab.coerceIn(0, 6)
                showWatchlist = layout.showWatchlist
                showTicket = layout.showTicket
                candleMode = layout.candleMode
                TerminalPrefs.saveCandleMode(layout.candleMode)
                val frame = layout.timeframeSeconds.takeIf { it in CandleAggregator.timeframes } ?: 60
                timeframeSeconds = frame
                TerminalPrefs.saveTimeframeSeconds(frame)
            },
        )
        flash?.let {
            Text(
                it,
                color = if (it.contains("REJECTED", true) || it.contains("hata", true)) ArgentRed else ArgentGold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            if (showWatchlist) Watchlist(
                instruments = instruments,
                tickers = tickers,
                selected = symbol,
                favorites = favorites,
                recents = recents,
                onToggleFavorite = { toggled ->
                    favorites = WatchlistSupport.toggle(favorites, toggled)
                    TerminalPrefs.saveFavorites(favorites)
                },
            ) {
                symbol = it
                price = ""
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                ChartPanel(
                    symbol, tickers[symbol], chart, book, technicalAnalysis,
                    ticks = ticks,
                    candleMode = candleMode,
                    timeframeSeconds = timeframeSeconds,
                    onCandleMode = {
                        candleMode = it
                        TerminalPrefs.saveCandleMode(it)
                    },
                    onTimeframe = {
                        timeframeSeconds = it
                        TerminalPrefs.saveTimeframeSeconds(it)
                    },
                    onExpand = { expandedChart = true },
                )
                OrderBookPanel(book) { clicked -> price = clicked }
            }
            if (!guestMode && showTicket) {
                Ticket(
                    symbol = symbol,
                    instrument = instruments.firstOrNull { it.symbol == symbol },
                    ticker = tickers[symbol],
                    side = side,
                    type = type,
                    price = price,
                    stopPrice = stopPrice,
                    trailPercent = trailPercent,
                    ocoPrices = ocoPrices,
                    qty = qty,
                    submitting = orderSubmitting,
                    onSide = {
                        side = it
                        price = ""
                    },
                    onType = {
                        type = it
                        if (it == "MARKET" || it in setOf("STOP", "TRAILING_STOP")) price = ""
                        if (it !in setOf("STOP", "STOP_LIMIT")) stopPrice = ""
                    },
                    onPrice = { price = it },
                    onStopPrice = { stopPrice = it },
                    onTrailPercent = { trailPercent = it },
                    onOcoPrice = { index, value -> ocoPrices = ocoPrices.toMutableList().also { it[index] = value } },
                    onQty = { qty = it },
                    onSubmit = { requestOrder(false) },
                    onOcoSubmit = { requestOrder(true) },
                    onRiskCalculator = { riskPreset = RiskPreset() },
                )
            }
        }
        if (settingsOpen) {
            SettingsDialog(me, api, darkTheme, fontScale, refreshSeconds, marketRefreshSeconds, LocalUiLanguage.current, {
                settingsOpen = false
            }, onSettingsPreview, onLanguagePreview, onSettingsCancel, onSettingsSave, {
                scope.launch {
                    runCatching { onMeChanged(api.me()); portfolio = api.portfolio(); orders = api.orders() }
                        .onFailure { flash = it.message }
                }
            })
        }
        if (exploreSection == null) BottomDock(
            tab = tab,
            onTab = { tab = it },
            height = bottomDockHeight,
            onHeightChange = { bottomDockHeight = it },
            portfolio = portfolio,
            orders = orders,
            fills = fills,
            blotter = blotter,
            tickers = tickers,
            instruments = instruments,
            api = api,
            me = me,
            selectedSymbol = symbol,
            draftSide = side,
            draftType = type,
            draftQuantity = qty,
            draftPrice = price,
            scope = scope,
            marketRefreshSeconds = marketRefreshSeconds,
            guestMode = guestMode,
            onRequireLogin = { flash = loginRequiredMessage },
            onFlash = { flash = it },
            quoteBySymbol = quoteBySymbol,
            onSelectSymbol = {
                symbol = it
                price = ""
            },
            onCommand = { executeCommand(it) },
            assistantViewModel = assistantViewModel,
        ) else PhaseFourPanel(
            section = exploreSection!!,
            api = api,
            instruments = instruments,
            tickers = tickers,
            guestMode = guestMode,
            height = bottomDockHeight,
            onHeightChange = { bottomDockHeight = it },
            onClose = { exploreSection = null },
            onFlash = { flash = it },
            onSectionChange = { exploreSection = it },
            onSelectSymbol = { symbol = it; price = "" },
            onAskAssistant = {
                assistantViewModel.prompt.value = it
                tab = 4
                exploreSection = null
            },
        )
        if (expandedChart) {
            Dialog(onDismissRequest = { expandedChart = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                androidx.compose.material3.Surface(Modifier.fillMaxWidth().padding(20.dp), color = com.argent.terminal.ui.ArgentPanel) {
                    ChartPanel(
                        symbol, tickers[symbol], chart, book, technicalAnalysis, ticks, candleMode, timeframeSeconds,
                        onCandleMode = { candleMode = it; TerminalPrefs.saveCandleMode(it) },
                        onTimeframe = { timeframeSeconds = it; TerminalPrefs.saveTimeframeSeconds(it) },
                        expanded = true,
                        onExpand = { expandedChart = false },
                    )
                }
            }
        }
        TerminalStatusBar(
            symbol = symbol,
            health = health,
            user = if (guestMode) guestLabel() else me.displayName,
            instrumentCount = instruments.size,
            livePriceCount = tickers.size,
            latencyMs = latencyMs,
        )
    }
}
