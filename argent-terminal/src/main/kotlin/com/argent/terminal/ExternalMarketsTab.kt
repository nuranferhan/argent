package com.argent.terminal

import com.argent.client.core.*

import com.argent.client.core.createPriceAlert
import com.argent.client.core.deletePriceAlert
import com.argent.client.core.externalMarketStatus
import com.argent.client.core.marketNews
import com.argent.client.core.nasdaqQuote
import com.argent.client.core.priceAlerts


import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.ExternalMarketStatusDto
import com.argent.client.core.ExternalQuoteDto
import com.argent.client.core.MarketNewsDto
import com.argent.client.core.PriceAlertDto
import com.argent.client.core.TradeDto
import com.argent.client.core.InstrumentDto
import com.argent.client.core.TickerDto
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGoldDim
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentPanelAlt
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import org.jetbrains.skia.Image as SkiaImage

private data class ExternalQuoteCard(val symbol: String, val price: String, val changePercent: String?, val timestamp: Long)

@Composable
internal fun ExternalMarketsTab(
    api: ArgentApi,
    scope: kotlinx.coroutines.CoroutineScope,
    onFlash: (String) -> Unit,
    trades: List<TradeDto>,
    refreshSeconds: Int,
    instruments: List<InstrumentDto>,
    tickers: Map<String, TickerDto>,
    guestMode: Boolean = false,
    onRequireLogin: () -> Unit = {},
) {
    val uriHandler = LocalUriHandler.current
    val language = LocalUiLanguage.current
    val symbols = remember(instruments) { instruments.filter { it.active && it.assetClass == "US_EQUITY" }.map { it.symbol } }
    var provider by remember { mutableStateOf<ExternalMarketStatusDto?>(null) }
    var quotes by remember { mutableStateOf(emptyMap<String, ExternalQuoteDto>()) }
    var news by remember { mutableStateOf(emptyList<MarketNewsDto>()) }
    var alerts by remember { mutableStateOf(emptyList<PriceAlertDto>()) }
    var feedError by remember { mutableStateOf<String?>(null) }
    var loadingExternalData by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf("AAPL") }
    var threshold by remember { mutableStateOf("") }
    var direction by remember { mutableStateOf("ABOVE") }
    val showOriginal = remember { androidx.compose.runtime.mutableStateMapOf<Long, Boolean>() }
    LaunchedEffect(symbols) {
        if (selected !in symbols) symbols.firstOrNull()?.let { selected = it }
    }
    val refresh: suspend () -> Unit = {
        loadingExternalData = true
        try {
            coroutineScope {
                feedError = null
                val newsJob = async { runCatching { api.marketNews(language) } }
                provider = runCatching { api.externalMarketStatus() }.getOrNull()
                if (provider?.configured == true) {
                    quotes = quotes.filterKeys { it in symbols }
                    val missing = if (guestMode) emptyList() else symbols.filter { tickers[it] == null && it !in quotes }
                    val results = missing.chunked(8).flatMap { batch ->
                        batch.map { stock -> async { runCatching { api.nasdaqQuote(stock) } } }.awaitAll()
                    }
                    val received = results.mapNotNull { it.getOrNull()?.let { quote -> quote.symbol to quote } }.toMap()
                    if (received.isNotEmpty()) quotes = quotes + received
                    feedError = results.firstNotNullOfOrNull { it.exceptionOrNull()?.message }
                } else {
                    feedError = if (provider == null) "Gateway veri durumu alınamadı." else null
                }
                if (!guestMode) alerts = runCatching { api.priceAlerts() }.getOrDefault(alerts)
                newsJob.await().onSuccess { news = it }.onFailure { if (feedError == null) feedError = it.message }
            }
        } finally {
            loadingExternalData = false
        }
    }
    LaunchedEffect(refreshSeconds, language) {
        while (true) {
            refresh()
            kotlinx.coroutines.delay(refreshSeconds * 1_000L)
        }
    }
    val quoteCards = symbols.mapNotNull { symbol ->
        tickers[symbol]?.let { ticker -> ExternalQuoteCard(symbol, ticker.price, ticker.dailyChangePercent, ticker.timestamp) }
            ?: quotes[symbol]?.let { quote -> ExternalQuoteCard(symbol, quote.price, quote.changePercent, quote.timestamp) }
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        if (language == "en") "US EQUITIES · SIMULATED" else "ABD HİSSELERİ · SİMÜLE",
                        color = ArgentGold,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    )
                    Text(
                        if (provider?.configured == true) {
                            if (language == "en") "ARGENT paper prices · official RSS news" else "ARGENT paper fiyatları · resmî RSS haberleri"
                        } else {
                            if (language == "en") "Market data is unavailable" else "Piyasa verisi kullanılamıyor"
                        },
                        color = ArgentMuted,
                        fontSize = 10.sp,
                    )
                }
                Text(if (language == "en") "Auto · ${refreshSeconds}s" else "Otomatik · ${refreshSeconds} sn", color = ArgentMuted, fontSize = 9.sp)
            }
            if (loadingExternalData) {
                Text(
                    if (language == "en") "Loading quotes and headlines…" else "Kotasyonlar ve haber başlıkları yükleniyor…",
                    color = ArgentMuted,
                    fontSize = 10.sp,
                )
            }
            if (provider?.configured == false) {
                Text(
                    if (language == "en") "US quotes are simulated and can be disabled by an administrator." else "ABD kotasyonları simüledir ve yönetici tarafından kapatılabilir.",
                    color = ArgentSilver,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                )
            }
            if (provider?.configured == true && feedError != null) {
                Text(
                    (if (language == "en") "Market data unavailable: " else "Piyasa verisi alınamadı: ") + feedError,
                    color = ArgentRed,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (provider?.configured == true && !loadingExternalData && quotes.isEmpty() && feedError == null) {
                Text(
                    "Kotasyon alınamadı; otomatik olarak yeniden denenecek.",
                    color = ArgentRed,
                    fontSize = 10.sp,
                )
            }
        }
        if (provider?.configured == true) {
            items(quoteCards.chunked(4)) { quoteRow ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quoteRow.forEach { card ->
                        Surface(
                            Modifier.weight(1f).clickable {
                                selected = card.symbol
                            },
                            color = if (selected == card.symbol) ArgentGoldDim else ArgentPanel,
                            shape =
                                RoundedCornerShape(
                                    7.dp,
                                ),
                        ) {
                            Column(Modifier.padding(7.dp)) {
                                Text(card.symbol, color = ArgentSilver, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "USD ${card.price}",
                                    color = ArgentGold,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text("${card.changePercent ?: "—"}%", color = ArgentMuted, fontSize = 9.sp)
                                Text(
                                    "${if (language == "en") "Simulated" else "Simüle"} · ${java.text.SimpleDateFormat(
                                        "HH:mm",
                                        Locale.getDefault(),
                                    ).format(java.util.Date(card.timestamp))}",
                                    color = ArgentMuted,
                                    fontSize = 8.sp,
                                )
                            }
                        }
                    }
                }
            }
            if (!guestMode) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("Fiyat alarmı", color = ArgentSilver, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        listOf("ABOVE" to "Üstüne çıkarsa", "BELOW" to "Altına inerse").forEach { (value, label) ->
                            TextButton(onClick = {
                                direction = value
                            }) {
                                Text(
                                    if (direction == value) "✓ $label" else label,
                                    color = if (direction == value) ArgentGold else ArgentMuted,
                                    fontSize = 9.sp,
                                )
                            }
                        }
                        OutlinedTextField(
                            threshold,
                            {
                                threshold = it
                            },
                            Modifier.width(110.dp).height(48.dp),
                            placeholder = {
                                Text("USD eşik", fontSize = 10.sp)
                            },
                            singleLine = true,
                            textStyle =
                                androidx.compose.ui.text.TextStyle(
                                    fontSize = 11.sp,
                                ),
                            colors = fieldColors(),
                        )
                        Button(onClick = {
                            scope.launch {
                                runCatching {
                                    api.createPriceAlert(selected, direction, threshold)
                                    threshold = ""
                                    alerts = api.priceAlerts()
                                }
                                    .onSuccess {
                                        onFlash(
                                            if (language == "en") "$selected price alert created" else "$selected fiyat alarmı kuruldu",
                                        )
                                    }.onFailure {
                                        onFlash(
                                            if (language == "en") "Could not create alert: ${it.message}" else "Alarm kurulamadı: ${it.message}",
                                        )
                                    }
                            }
                        }, enabled = threshold.toBigDecimalOrNull()?.signum() == 1) { Text(if (language == "en") "CREATE" else "KUR") }
                    }
                    alerts.forEach { alert ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (LocalUiLanguage.current == "en") "${alert.symbol} ${if (alert.direction == "ABOVE") "≥" else "≤"} USD ${alert.threshold} · ${if (alert.state == "ACTIVE") "waiting" else "triggered @ USD ${alert.triggeredPrice}"}" else "${alert.symbol} ${if (alert.direction == "ABOVE") "≥" else "≤"} USD ${alert.threshold} · ${if (alert.state == "ACTIVE") "bekliyor" else "tetiklendi @ USD ${alert.triggeredPrice}"}",
                                color = if (alert.state == "TRIGGERED") ArgentGreen else ArgentMuted,
                                fontSize = 10.sp,
                            )
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching {
                                        api.deletePriceAlert(alert.id)
                                        alerts = api.priceAlerts()
                                    }.onFailure {
                                        onFlash(if (language == "en") "Could not delete alert" else "Alarm silinemedi")
                                    }
                                }
                            }) { Text(if (language == "en") "Delete" else "Sil", color = ArgentRed, fontSize = 10.sp) }
                        }
                    }
                }
            }
            item { Text(if (language == "en") "MARKET NEWS" else "PİYASA HABERLERİ", color = ArgentGold, fontWeight = FontWeight.Bold, fontSize = 11.sp) }
            if (!loadingExternalData && news.isEmpty()) {
                item {
                    Text(
                        if (language == "en") "No headlines are currently available." else "Şu anda haber başlığı bulunmuyor.",
                        color = if (feedError != null) ArgentRed else ArgentMuted,
                        fontSize = 10.sp,
                    )
                }
            }
            items(news.take(8)) { item ->
                Surface(color = ArgentPanel, shape = RoundedCornerShape(7.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            runCatching {
                                uriHandler.openUri(item.url)
                            }
                        }.padding(
                            8.dp,
                        ),
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                10.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(color = ArgentPanelAlt, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                sourceMark(item.source),
                                Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                                color = ArgentGold,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val translated = language == "tr" && item.translatedHeadline != null && showOriginal[item.id] != true
                            Text(
                                if (language == "en" || showOriginal[item.id] == true) item.headline else (item.translatedHeadline ?: item.headline),
                                color = ArgentSilver,
                                fontSize = 10.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${item.source} · ${java.text.SimpleDateFormat(
                                    "dd.MM HH:mm",
                                    Locale.getDefault(),
                                ).format(java.util.Date(item.publishedAt))}",
                                color = ArgentMuted,
                                fontSize = 9.sp,
                            )
                            Text(
                                if (translated) "ÇEVİRİ · TÜRKÇE" else if (language == "tr") "ORİJİNAL BAŞLIK" else "SOURCE HEADLINE",
                                color = ArgentMuted,
                                fontSize = 8.sp,
                            )
                            if (language == "tr" && item.translatedHeadline != null) {
                                TextButton(onClick = { showOriginal[item.id] = showOriginal[item.id] != true }) {
                                    Text(if (showOriginal[item.id] == true) "Çeviriyi göster" else "Orijinali göster", fontSize = 9.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (guestMode) {
            item {
                TextButton(onClick = onRequireLogin) {
                    Text(
                        if (language == "en") "Sign in to manage personal price alerts" else "Kişisel fiyat alarmı yönetmek için giriş yapın",
                    )
                }
            }
        }
        item {
            Text(
                if (language == "en") "Public market executions · ${trades.size} records" else "Herkese açık piyasa işlemleri · ${trades.size} kayıt",
                color = ArgentGold,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        items(trades.take(10)) { trade ->
            val time =
                trade.executedAt.takeIf {
                    it > 0
                }?.let { java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(it)) } ?: "—"
            Text(
                "${trade.symbol}  ${compact(trade.quantity)} × ${compact(trade.price)}  ·  $time",
                color = ArgentMuted,
                fontSize = 10.sp,
            )
        }
    }
}

private fun sourceMark(source: String): String = when {
    source.contains("SEC", ignoreCase = true) -> "SEC"
    source.contains("Federal", ignoreCase = true) -> "FED"
    source.contains("European", ignoreCase = true) -> "ECB"
    source.contains("Türkiye", ignoreCase = true) -> "TCMB"
    else -> source.take(4).uppercase()
}
