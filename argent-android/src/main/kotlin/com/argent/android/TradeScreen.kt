package com.argent.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.argent.client.core.ArgentApi
import com.argent.client.core.InstrumentDto
import com.argent.client.core.OrderBookDto
import com.argent.client.core.TechnicalAnalysisDto
import com.argent.client.core.TickerDto
import com.argent.client.core.TradeDto
import com.argent.client.core.UiStrings
import com.argent.client.core.UiTextKey
import com.argent.client.core.placeOrder
import com.argent.client.core.placeOcoOrder
import com.argent.client.core.OcoOrderRequestDto
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TradePage(
    api: ArgentApi,
    instruments: List<InstrumentDto>,
    symbol: String,
    onSymbol: (String) -> Unit,
    ticker: TickerDto?,
    book: OrderBookDto,
    marketTrades: List<TradeDto>,
    analysis: TechnicalAnalysisDto?,
    prices: List<ChartTick>,
    busy: Boolean,
    isGuest: Boolean = false,
    guestAccessSection: String? = null,
    onSignIn: () -> Unit = {},
    onMessage: (String) -> Unit,
    onBusy: (Boolean) -> Unit,
    onRefresh: suspend () -> Unit,
    marketRefreshSeconds: Int,
    onDraftChange: (String, String, String, String) -> Unit,
    onPendingLimitOrderCreated: () -> Unit = {},
) {
    val language = LocalUiLanguage.current

    fun text(
        key: UiTextKey,
        vararg args: Any,
    ): String = UiStrings.formatted(key, language, *args)
    var chartExpanded by remember(symbol) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var side by remember { mutableStateOf("BUY") }
    var type by remember { mutableStateOf("LIMIT") }
    var quantity by remember { mutableStateOf("1") }
    var price by remember { mutableStateOf("") }
    var stopPrice by remember { mutableStateOf("") }
    var trailPercent by remember { mutableStateOf("2") }
    var ocoPrices by remember { mutableStateOf(listOf("", "", "", "")) }
    LaunchedEffect(symbol, side, type, quantity, price) { onDraftChange(side, type, quantity, price) }
    val instrument = instruments.firstOrNull { it.symbol == symbol }
    val sourceBadge =
        if (
            instrument?.assetClass == "CRYPTO" &&
            ticker?.source?.equals("binance", ignoreCase = true) == true
        ) {
            "BINANCE"
        } else {
            null
        }
    val quantityValue = quantity.trim().replace(',', '.').toBigDecimalOrNull()
    val priceValue = price.trim().replace(',', '.').toBigDecimalOrNull()
    val stopPriceValue = stopPrice.trim().replace(',', '.').toBigDecimalOrNull()
    val lotSize = instrument?.lotSize?.toBigDecimalOrNull()
    val tickSize = instrument?.tickSize?.toBigDecimalOrNull()
    val validation =
        when {
            instrument == null -> text(UiTextKey.INSTRUMENT_DETAILS_LOADING)
            quantityValue == null || quantityValue.signum() <= 0 -> text(UiTextKey.QUANTITY_POSITIVE)
            lotSize != null && quantityValue.remainder(lotSize).signum() != 0 ->
                text(UiTextKey.QUANTITY_LOT_STEP, instrument.lotSize)
            type == "MARKET" && ticker?.price?.toBigDecimalOrNull() == null ->
                text(UiTextKey.MARKET_PRICE_WAITING)
            type in setOf("LIMIT", "IOC", "FOK", "STOP_LIMIT") && (priceValue == null || priceValue.signum() <= 0) ->
                text(UiTextKey.PRICE_POSITIVE)
            type in setOf("STOP", "STOP_LIMIT") && (stopPriceValue == null || stopPriceValue.signum() <= 0) ->
                if (language == "en") "Stop price must be positive." else "Stop fiyatı pozitif olmalı."
            type == "TRAILING_STOP" && (side != "SELL" || trailPercent.trim().replace(',', '.').toBigDecimalOrNull()?.let { it.signum() <= 0 || it > java.math.BigDecimal("20") } != false) ->
                if (language == "en") "Trailing stop is for SELL positions; trail must be 0–20%." else "İz süren stop yalnızca SAT pozisyonlarında, %0–20 aralığında kullanılabilir."
            type in setOf("OCO", "BRACKET") && (type == "BRACKET" && side != "SELL" || ocoPrices.any { it.trim().replace(',', '.').toBigDecimalOrNull()?.signum()?.let { sign -> sign <= 0 } != false }) ->
                if (language == "en") "Choose SELL and enter four positive trigger and limit prices." else "SAT seçin ve dört pozitif tetikleme/limit fiyatı girin."
            type in setOf("LIMIT", "IOC", "FOK", "STOP_LIMIT") &&
                tickSize != null &&
                priceValue != null &&
                priceValue.remainder(tickSize).signum() != 0 ->
                text(UiTextKey.PRICE_TICK_STEP, instrument.tickSize)
            type in setOf("STOP", "STOP_LIMIT") && tickSize != null && stopPriceValue != null && stopPriceValue.remainder(tickSize).signum() != 0 ->
                if (language == "en") "Stop price must follow tick size ${instrument.tickSize}." else "Stop fiyatı tick adımına uygun olmalı (${instrument.tickSize})."
            else -> null
        }
    val notional =
        runCatching {
            val px = when (type) { "MARKET" -> ticker?.price ?: "0"; "STOP" -> stopPrice.ifBlank { "0" }; else -> price.ifBlank { "0" } }
            java.math.BigDecimal(px).multiply(java.math.BigDecimal(quantity.ifBlank { "0" }))
                .setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
        }.getOrElse { "—" }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "symbols") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                instruments.forEach {
                        instrument ->
                    Choice(instrument.symbol, symbol == instrument.symbol) {
                        onSymbol(instrument.symbol)
                        price = ""
                    }
                }
            }
        }
        item(key = "quote") {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(symbol, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(12.dp))
                        Text(ticker?.price ?: "—", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        sourceBadge?.let { Text(it, color = Muted, fontSize = 9.sp) }
                    }
                    instrument?.let {
                        Text(
                            if (language == "en") {
                                "${it.displayName} · Tick size ${it.tickSize} · Lot size ${it.lotSize}"
                            } else {
                                "${it.displayName} · tick ${it.tickSize} · lot ${it.lotSize}"
                            },
                            color = Muted,
                            fontSize = 10.sp,
                        )
                    }
                    val bidText = ticker?.bid ?: book.bestBid
                    val askText = ticker?.ask ?: book.bestAsk
                    if (bidText != null || askText != null) {
                        Text(
                            listOfNotNull(bidText?.let { "Bid $it" }, askText?.let { "Ask $it" }).joinToString("   "),
                            color = Muted,
                            fontSize = 11.sp,
                        )
                    }
                    ticker?.dailyChangePercent?.toDoubleOrNull()?.let { PercentBadge(it, Modifier.padding(top = 4.dp)) }
                    if (ticker?.source == "argent-sim") {
                        Text(if (language == "en") "Simulation · session data" else "Simülasyon · oturum verisi", color = Muted, fontSize = 9.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    // The expanded chart opens full screen (light and dark theme aware); closing it returns to this
                    // collapsed chart, which stays in place underneath.
                    TextButton(onClick = { chartExpanded = true }, contentPadding = PaddingValues(0.dp)) {
                        Text(
                            if (language == "en") "Expand chart" else "Grafiği genişlet",
                            color = Gold,
                            fontSize = 10.sp,
                        )
                    }
                    val chartTrades =
                        remember(marketTrades, symbol) {
                            marketTrades.filter { it.symbol == symbol && it.executedAt > 0 }
                                .map { ChartTrade(it.executedAt, it.quantity.toDoubleOrNull() ?: 0.0) }
                        }
                    PriceChart(
                        symbol,
                        prices,
                        chartTrades,
                        Modifier.fillMaxWidth().height(190.dp).clickable { chartExpanded = true },
                        analysis = analysis,
                        compact = true,
                    )
                    if (chartExpanded) {
                        FullScreenChartDialog(
                            symbol = symbol,
                            ticks = prices,
                            trades = chartTrades,
                            analysis = analysis,
                            onClose = { chartExpanded = false },
                        )
                    }
                }
            }
        }
        item(key = "technical") { TechnicalAnalysisCard(analysis) }
        item(key = "orderbook") { OrderBookCard(book, readOnly = isGuest) { price = it } }
        // Order entry sits directly under the order book (tap a level to fill the price) and above recent public trades.
        guestAccessSection?.let { section ->
            item(key = "guestSection") {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text(UiTextKey.SECTION_SIGN_IN_REQUIRED, section),
                            color = Gold,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text(UiTextKey.GUEST_MARKET_ACCESS),
                            color = Muted,
                            fontSize = 11.sp,
                        )
                        Button(onClick = onSignIn) { Text(text(UiTextKey.SIGN_IN)) }
                    }
                }
            }
        }
        if (isGuest && guestAccessSection == null) {
            item(key = "guestTrade") {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text(UiTextKey.PAPER_TRADING),
                            fontWeight = FontWeight.Bold,
                            color = Gold,
                        )
                        Text(
                            text(UiTextKey.GUEST_TRADE_ACCESS),
                            color = Muted,
                            fontSize = 11.sp,
                        )
                        Button(onClick = onSignIn) {
                            Text(text(UiTextKey.SIGN_IN_TO_TRADE))
                        }
                    }
                }
            }
        } else if (!isGuest) {
            item(key = "order") {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (language == "en") "ORDER" else "EMİR", fontWeight = FontWeight.Bold, color = Gold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Choice(if (language == "en") "BUY" else "AL", side == "BUY") { side = "BUY" }
                            Choice(if (language == "en") "SELL" else "SAT", side == "SELL") { side = "SELL" }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("LIMIT", "MARKET", "IOC", "FOK", "STOP", "STOP_LIMIT", "TRAILING_STOP", "OCO", "BRACKET").forEach { Choice(orderTypeLabel(it, language), type == it) { type = it; if (it == "MARKET" || it in setOf("STOP", "TRAILING_STOP", "OCO", "BRACKET")) price = ""; if (it !in setOf("STOP", "STOP_LIMIT")) stopPrice = "" } }
                        }
                        if (type in setOf("LIMIT", "IOC", "FOK", "STOP_LIMIT")) {
                            Field(
                                if (language == "en") "Price" else "Fiyat",
                                price,
                                { price = it },
                                KeyboardType.Decimal,
                            )
                        }
                        if (type in setOf("STOP", "STOP_LIMIT")) {
                            Field(if (language == "en") "Stop price" else "Stop fiyatı", stopPrice, { stopPrice = it }, KeyboardType.Decimal)
                        }
                        if (type == "TRAILING_STOP") Field(if (language == "en") "Trail %" else "İz mesafesi %", trailPercent, { trailPercent = it }, KeyboardType.Decimal)
                        if (type in setOf("OCO", "BRACKET")) {
                            listOf(if (language == "en") "Take-profit trigger" else "Kâr tetik fiyatı", if (language == "en") "Take-profit limit" else "Kâr limit fiyatı", if (language == "en") "Stop-loss trigger" else "Zarar tetik fiyatı", if (language == "en") "Stop-loss limit" else "Zarar limit fiyatı").forEachIndexed { index, label ->
                                Field(label, ocoPrices[index], { value -> ocoPrices = ocoPrices.toMutableList().also { it[index] = value } }, KeyboardType.Decimal)
                            }
                        }
                        Field(
                            if (language == "en") "Quantity" else "Miktar",
                            quantity,
                            { quantity = it },
                            KeyboardType.Decimal,
                        )
                        Text(
                            if (language == "en") "Estimated notional  $notional" else "Tahmini tutar  $notional",
                            color = Muted,
                            fontSize = 11.sp,
                        )
                        validation?.let { Text(it, color = Red, fontSize = 11.sp) }
                        Button(
                            enabled = !busy && (validation == null || isGuest),
                            onClick = {
                                if (isGuest) {
                                    onMessage(
                                        text(UiTextKey.SIGN_IN_TO_TRADE),
                                    )
                                } else {
                                    onBusy(true)
                                    scope.launch {
                                        try {
                                            val normalizedQuantity = quantity.trim().replace(',', '.')
                                            val normalizedPrice = price.trim().replace(',', '.').ifBlank { null }
                                            require(normalizedQuantity.toBigDecimal() > java.math.BigDecimal.ZERO) {
                                                text(UiTextKey.QUANTITY_POSITIVE)
                                            }
                                            val activeInstrument =
                                                requireNotNull(instrument) {
                                                    text(UiTextKey.INSTRUMENT_DETAILS_LOADING)
                                                }
                                            lotSize?.let {
                                                require(normalizedQuantity.toBigDecimal().remainder(it).signum() == 0) {
                                                    text(UiTextKey.QUANTITY_LOT_STEP, activeInstrument.lotSize)
                                                }
                                            }
                                            if (type == "MARKET") {
                                                require(ticker?.price?.toBigDecimalOrNull() != null) {
                                                    text(UiTextKey.MARKET_PRICE_WAITING)
                                                }
                                            }
                                            if (type in setOf("LIMIT", "IOC", "FOK", "STOP_LIMIT")) {
                                                require(
                                                    !normalizedPrice.isNullOrBlank() &&
                                                        normalizedPrice.toBigDecimal() > java.math.BigDecimal.ZERO,
                                                ) {
                                                    text(UiTextKey.PRICE_POSITIVE)
                                                }
                                            }
                                            if (type in setOf("LIMIT", "IOC", "FOK", "STOP_LIMIT") && tickSize != null) {
                                                require(
                                                    normalizedPrice?.toBigDecimal()?.remainder(tickSize)?.signum() == 0,
                                                ) {
                                                    text(UiTextKey.PRICE_TICK_STEP, activeInstrument.tickSize)
                                                }
                                            }
                                            val normalizedStopPrice = stopPrice.trim().replace(',', '.').ifBlank { null }
                                            if (type in setOf("STOP", "STOP_LIMIT")) {
                                                require(!normalizedStopPrice.isNullOrBlank() && normalizedStopPrice.toBigDecimal() > java.math.BigDecimal.ZERO) {
                                                    if (language == "en") "Stop price must be positive." else "Stop fiyatı pozitif olmalı."
                                                }
                                                if (tickSize != null) require(normalizedStopPrice.toBigDecimal().remainder(tickSize).signum() == 0) {
                                                    if (language == "en") "Stop price must follow tick size ${activeInstrument.tickSize}." else "Stop fiyatı tick adımına uygun olmalı (${activeInstrument.tickSize})."
                                                }
                                            }
                                            if (type in setOf("OCO", "BRACKET")) {
                                                val normalized = ocoPrices.map { it.trim().replace(',', '.') }
                                                require(normalized.all { it.toBigDecimalOrNull()?.signum() == 1 }) {
                                                    if (language == "en") "All OCO prices must be positive." else "Tüm OCO fiyatları pozitif olmalı."
                                                }
                                                val groupType = type
                                                val result = api.placeOcoOrder(OcoOrderRequestDto(symbol, side, normalizedQuantity, normalized[0], normalized[1], normalized[2], normalized[3], UUID.randomUUID().toString(), groupType))
                                                onMessage(if (language == "en") "$groupType accepted · ${result.reservedAmount} ${result.reservedAsset} reserved" else "$groupType kabul edildi · ${result.reservedAmount} ${result.reservedAsset} rezerve edildi")
                                                onRefresh()
                                            } else {
                                            val result = api.placeOrder(
                                                    symbol,
                                                    side,
                                                    type,
                                                    normalizedQuantity,
                                                    normalizedPrice,
                                                    UUID.randomUUID().toString(),
                                                    normalizedStopPrice,
                                                    trailPercent.takeIf { type == "TRAILING_STOP" }?.trim()?.replace(',', '.'),
                                                )
                                            onMessage(
                                                text(UiTextKey.ORDER_RESULT, result.status, result.filledQuantity),
                                            )
                                            if (type == "LIMIT" && result.accepted &&
                                                (result.remainingQuantity.toBigDecimalOrNull()?.signum() ?: 0) > 0
                                            ) onPendingLimitOrderCreated()
                                            onRefresh()
                                            }
                                        } catch (
                                            e: Exception,
                                        ) {
                                            onMessage(
                                                text(UiTextKey.ORDER_FAILED),
                                            )
                                        } finally {
                                            onBusy(false)
                                        }
                                    }
                                }
                            },
                            modifier =
                                Modifier.fillMaxWidth().height(
                                    48.dp,
                                ),
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = if (side == "BUY") Green else Red,
                                    contentColor = Ink,
                                ),
                        ) {
                            Text(
                                if (isGuest) {
                                    text(UiTextKey.SIGN_IN_TO_TRADE)
                                } else if (language == "en") {
                                    if (busy) {
                                        "PROCESSING…"
                                    } else if (side == "BUY") {
                                        "SUBMIT BUY ORDER"
                                    } else {
                                        "SUBMIT SELL ORDER"
                                    }
                                } else {
                                    if (busy) {
                                        "İŞLENİYOR…"
                                    } else if (side == "BUY") {
                                        "ALIŞ EMRİ GÖNDER"
                                    } else {
                                        "SATIŞ EMRİ GÖNDER"
                                    }
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text(UiTextKey.INTERNAL_PAPER_ENGINE),
                            color = Muted,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
        item(key = "publictrades") { PublicMarketTradesCard(marketTrades, instrument?.quoteAsset.orEmpty()) }
        item(key = "external") {
            ExternalMarketSection(api, onMessage, marketRefreshSeconds, isGuest, onRequireLogin = {
                onMessage(
                    text(UiTextKey.ALERTS_SIGN_IN_REQUIRED),
                )
            })
        }
    }
}
