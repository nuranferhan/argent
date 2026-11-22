package com.argent.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.ExternalMarketStatusDto
import com.argent.client.core.ExternalQuoteDto
import com.argent.client.core.InstrumentDto
import com.argent.client.core.MarketNewsDto
import com.argent.client.core.PriceAlertDto
import com.argent.client.core.TickerDto
import com.argent.client.core.UiStrings
import com.argent.client.core.UiTextKey
import com.argent.client.core.createPriceAlert
import com.argent.client.core.deletePriceAlert
import com.argent.client.core.externalMarketStatus
import com.argent.client.core.instruments
import com.argent.client.core.marketNews
import com.argent.client.core.nasdaqQuote
import com.argent.client.core.priceAlerts
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** Process-wide cache so the section keeps its content (and height) when LazyColumn recycles it. */
private object ExternalMarketCache {
    var symbols by mutableStateOf(emptyList<String>())
    var provider by mutableStateOf<ExternalMarketStatusDto?>(null)
    var quotes by mutableStateOf(emptyMap<String, ExternalQuoteDto>())
    var news by mutableStateOf(emptyList<MarketNewsDto>())
    var newsLanguage by mutableStateOf("")
    var alerts by mutableStateOf(emptyList<PriceAlertDto>())
    var selected by mutableStateOf("AAPL")
    var loadedOnce by mutableStateOf(false)
}

@Composable
internal fun ExternalMarketSection(
    api: ArgentApi,
    onMessage: (String) -> Unit,
    refreshSeconds: Int,
    guestMode: Boolean = false,
    onRequireLogin: () -> Unit = {},
    instruments: List<InstrumentDto> = emptyList(),
    tickers: Map<String, TickerDto> = emptyMap(),
) {
    val language = LocalUiLanguage.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val cache = ExternalMarketCache
    var symbols by cache::symbols
    var provider by cache::provider
    var quotes by cache::quotes
    var alerts by cache::alerts
    var feedError by remember { mutableStateOf<String?>(null) }
    var selected by cache::selected
    var threshold by remember { mutableStateOf("") }
    var direction by remember { mutableStateOf("ABOVE") }
    val news = if (cache.newsLanguage == language) cache.news else emptyList()
    var newsLoading by remember { mutableStateOf(false) }
    val showOriginal = remember { androidx.compose.runtime.mutableStateMapOf<Long, Boolean>() }
    // US symbols come from the catalog the app already loaded (no extra request that can silently fail);
    // prices come from the live market stream first, and from the quote endpoint only as a fallback.
    val catalogSymbols = remember(instruments) { instruments.filter { it.active && it.assetClass == "US_EQUITY" }.map { it.symbol } }
    val latestCatalog by rememberUpdatedState(catalogSymbols)
    val latestTickers by rememberUpdatedState(tickers)
    val usSymbols = catalogSymbols.ifEmpty { symbols }
    LaunchedEffect(usSymbols) {
        if (selected !in usSymbols) usSymbols.firstOrNull()?.let { selected = it }
    }
    val refresh: suspend () -> Unit = {
        kotlinx.coroutines.coroutineScope {
            // Headlines are requested first and in parallel, so they no longer wait for every quote.
            val newsJob = async {
                newsLoading = cache.news.isEmpty() || cache.newsLanguage != language
                runCatching { api.marketNews(language) }
                    .onSuccess { cache.news = it; cache.newsLanguage = language }
                    .onFailure { if (feedError == null) feedError = userMessage(it) }
                newsLoading = false
            }
            provider = runCatching { api.externalMarketStatus() }.getOrNull() ?: provider
            if (provider?.configured == true) {
                symbols =
                    latestCatalog.ifEmpty {
                        runCatching {
                            api.instruments().filter { it.active && it.assetClass == "US_EQUITY" }.map { it.symbol }
                        }.getOrDefault(symbols)
                    }
                if (selected !in symbols) symbols.firstOrNull()?.let { selected = it }
                // Quote endpoint needs a signed-in user; symbols the live stream already prices are skipped.
                val missing = if (guestMode) emptyList() else symbols.filter { latestTickers[it] == null }
                if (missing.isEmpty()) {
                    feedError = null
                } else {
                    val quoteResults =
                        missing.chunked(8).flatMap { chunk -> chunk.map { s -> async { runCatching { api.nasdaqQuote(s) } } }.awaitAll() }
                    quotes = quotes + quoteResults.mapNotNull { it.getOrNull()?.let { q -> q.symbol to q } }.toMap()
                    feedError = quoteResults.firstNotNullOfOrNull { it.exceptionOrNull()?.let { e -> userMessage(e) } }
                }
            }
            if (!guestMode) alerts = runCatching { api.priceAlerts() }.getOrDefault(alerts)
            newsJob.await()
            cache.loadedOnce = true
        }
    }
    // The gateway translates headlines in the background and may answer with the original text first. In either
    // language keep asking for a short while until every visible headline that is in the wrong language carries
    // a translation, instead of freezing on the untranslated text.
    LaunchedEffect(language) {
        repeat(6) {
            delay(5_000)
            if (cache.newsLanguage == language && cache.news.take(6).any { it.needsTranslationFor(language) }) {
                runCatching { api.marketNews(language) }.onSuccess { cache.news = it; cache.newsLanguage = language }
            }
        }
    }
    // Headlines the gateway left untranslated are translated on the device (works without any server AI key).
    val localTitles = rememberLocalHeadlineTitles(news.take(6), language)
    val translationPending = headlinesPending(news.take(6), localTitles, language)
    LaunchedEffect(refreshSeconds) {
        while (true) {
            refresh()
            delay(refreshSeconds * 1_000L)
        }
    }
    val usCards =
        usSymbols.mapNotNull { s ->
            tickers[s]?.let { UsQuoteCard(s, it.price, it.dailyChangePercent, it.timestamp.takeIf { ts -> ts > 0 } ?: System.currentTimeMillis()) }
                ?: quotes[s]?.let { UsQuoteCard(s, it.price, it.changePercent, it.timestamp) }
        }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (language == "en") "US EQUITIES · NEWS · PRICE ALERTS" else "ABD HİSSELERİ · HABERLER · FİYAT ALARMLARI",
                        color = Gold,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        maxLines = 2,
                    )
                    Text(
                        if (provider?.configured == true) {
                            if (language == "en") "ARGENT simulated prices · official RSS headlines" else "ARGENT simülasyon fiyatları · resmî RSS haberleri"
                        } else {
                            if (language == "en") "Market data is unavailable" else "Piyasa verisi kullanılamıyor"
                        },
                        color = Muted,
                        fontSize = 10.sp,
                    )
                }
                Text(
                    if (language == "en") "Auto · ${refreshSeconds}s" else "Otomatik · ${refreshSeconds} sn",
                    color = Muted,
                    fontSize = 9.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (provider?.configured != true) {
                Text(
                    if (language == "en") "US quotes are simulated and can be disabled by an administrator." else "ABD kotasyonları simüledir ve yönetici tarafından kapatılabilir.",
                    color = Muted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
            } else {
                feedError?.takeIf { usCards.isEmpty() }?.let {
                    Text(
                        (if (language == "en") "Market data unavailable: " else "Piyasa verisi alınamadı: ") + it,
                        color = Red,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (usCards.isEmpty()) {
                    Text(
                        if (language == "en") "Loading US stock prices…" else "ABD hisse fiyatları yükleniyor…",
                        color = Muted,
                        fontSize = 11.sp,
                        modifier = Modifier.height(44.dp),
                    )
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    usCards.forEach { q ->
                        Card(
                            Modifier.clickable {
                                selected = q.symbol
                            },
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = if (selected == q.symbol) Gold.copy(alpha = .18f) else Ink,
                                ),
                        ) {
                            Column(Modifier.padding(8.dp)) {
                                Text(
                                    q.symbol,
                                    color = AppText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text("USD ${q.price}", color = Gold, fontSize = 11.sp)
                                val pct = q.changePercent?.toDoubleOrNull()
                                Text(
                                    "${q.changePercent ?: "—"}%",
                                    color = when {
                                        pct == null -> Muted
                                        pct > 0 -> Green
                                        pct < 0 -> Red
                                        else -> Muted
                                    },
                                    fontSize = 9.sp,
                                )
                                Text(
                                    "${if (language == "en") "Simulated" else "Simüle"} · ${java.text.SimpleDateFormat(
                                        "HH:mm",
                                        Locale.getDefault(),
                                    ).format(java.util.Date(q.timestamp))}",
                                    color = Muted,
                                    fontSize = 8.sp,
                                )
                            }
                        }
                    }
                }
                if (guestMode) {
                    TextButton(onClick = onRequireLogin) {
                        Text(
                            if (language == "en") {
                                "Sign in to manage personal price alerts"
                            } else {
                                "Kişisel fiyat alarmları için giriş yapın"
                            },
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Choice(if (language == "en") "ABOVE" else "ÜSTÜ", direction == "ABOVE") { direction = "ABOVE" }
                        Choice(if (language == "en") "BELOW" else "ALTI", direction == "BELOW") { direction = "BELOW" }
                        Field(if (language == "en") "USD threshold" else "USD eşik", threshold, {
                            threshold = it
                        }, KeyboardType.Decimal, modifier = Modifier.width(116.dp))
                        Button(enabled = threshold.toBigDecimalOrNull()?.signum() == 1, onClick = {
                            scope.launch {
                                runCatching {
                                    api.createPriceAlert(selected, direction, threshold)
                                    threshold = ""
                                    alerts = api.priceAlerts()
                                }
                                    .onSuccess {
                                        onMessage(
                                            if (language == "en") {
                                                "$selected price alert created"
                                            } else {
                                                "$selected fiyat alarmı kuruldu"
                                            },
                                        )
                                    }.onFailure {
                                        onMessage(
                                            if (language == "en") {
                                                "Could not create alert. ${userMessage(it, true)}"
                                            } else {
                                                "Alarm kurulamadı. ${userMessage(it, false)}"
                                            },
                                        )
                                    }
                            }
                        }) { Text(if (language == "en") "CREATE" else "KUR") }
                    }
                }
                if (!guestMode) {
                    alerts.forEach { alert ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${alert.symbol} ${if (alert.direction == "ABOVE") "≥" else "≤"} " +
                                    "USD ${alert.threshold} · " +
                                    if (alert.state == "ACTIVE") {
                                        UiStrings.text(UiTextKey.ALERT_ACTIVE_STATE, language)
                                    } else {
                                        UiStrings.formatted(
                                            UiTextKey.ALERT_TRIGGERED_STATE,
                                            language,
                                            alert.triggeredPrice ?: "—",
                                        )
                                    },
                                color = if (alert.state == "TRIGGERED") Green else Muted,
                                fontSize = 10.sp,
                            )
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching {
                                        api.deletePriceAlert(alert.id)
                                        alerts = api.priceAlerts()
                                    }.onFailure {
                                        onMessage(
                                            if (language == "en") "Could not delete alert" else "Alarm silinemedi",
                                        )
                                    }
                                }
                            }) { Text(if (language == "en") "Delete" else "Sil", color = Red, fontSize = 10.sp) }
                        }
                    }
                }
                Text(if (language == "en") "MARKET NEWS" else "PİYASA HABERLERİ", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                if (translationPending && news.isNotEmpty()) {
                    val failed = HeadlineTranslator.status == TranslationStatus.FAILED
                    val downloading = HeadlineTranslator.status == TranslationStatus.DOWNLOADING
                    Text(
                        when {
                            failed -> if (language == "en") "Translation model could not be downloaded. Check your internet connection; retrying…" else "Çeviri modeli indirilemedi. İnternet bağlantınızı kontrol edin; yeniden deneniyor…"
                            downloading -> if (language == "en") "Downloading the translation model (first time only, ~30 MB)…" else "Çeviri modeli indiriliyor (yalnızca ilk seferde, ~30 MB)…"
                            else -> if (language == "en") "Translating headlines…" else "Başlıklar Türkçeye çevriliyor…"
                        },
                        color = if (failed) Red else Muted,
                        fontSize = 10.sp,
                    )
                }
                if (news.isEmpty()) {
                    Text(
                        if (newsLoading) (if (language == "en") "Loading headlines…" else "Haberler yükleniyor…")
                        else (if (language == "en") "No headlines available right now." else "Şu anda haber yok."),
                        color = Muted, fontSize = 11.sp, modifier = Modifier.height(44.dp),
                    )
                }
                news.take(6).forEach { n ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            runCatching {
                                uriHandler.openUri(n.url)
                            }
                        },
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                10.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Ink),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                sourceMark(n.source),
                                Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                                color = Gold,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val translatedText = n.translatedHeadline ?: localTitles[n.id]
                            val hasTranslation = translatedText != null
                            val translated = hasTranslation && showOriginal[n.id] != true
                            Text(
                                if (translated) translatedText!! else n.headline,
                                color = AppText,
                                fontSize = 11.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${n.source} · ${java.text.SimpleDateFormat(
                                    "dd.MM HH:mm",
                                    Locale.getDefault(),
                                ).format(java.util.Date(n.publishedAt))}",
                                color = Muted,
                                fontSize = 9.sp,
                            )
                            if (hasTranslation) {
                                TextButton(onClick = { showOriginal[n.id] = showOriginal[n.id] != true }) {
                                    Text(
                                        if (translated) (if (language == "en") "Translated · show original" else "Çeviri · orijinali göster")
                                        else (if (language == "en") "Show translation" else "Çeviriyi göster"),
                                        fontSize = 9.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class UsQuoteCard(val symbol: String, val price: String, val changePercent: String?, val timestamp: Long)

private fun sourceMark(source: String): String = when {
    source.contains("SEC", ignoreCase = true) -> "SEC"
    source.contains("Federal", ignoreCase = true) -> "FED"
    source.contains("European", ignoreCase = true) -> "ECB"
    source.contains("Türkiye", ignoreCase = true) -> "TCMB"
    else -> source.take(4).uppercase()
}

/** True when a headline is written in a language other than [language] and the gateway has not translated it yet. */
internal fun MarketNewsDto.needsTranslationFor(language: String): Boolean {
    if (translatedHeadline != null) return false
    val turkish = looksTurkishText(headline)
    return if (language == "en") turkish else !turkish
}

/** The headline in the app language: the gateway's translation when there is one, otherwise the original. */
internal fun MarketNewsDto.localizedHeadline(): String = translatedHeadline?.takeIf { it.isNotBlank() } ?: headline

private val TurkishHintWords = setOf("ve", "bir", "için", "ile", "faiz", "karar", "piyasa", "piyasaları", "enflasyon", "kurul", "açıkladı", "bankası", "merkez", "oranı", "yıl", "ay", "dolar", "borsa", "kurumu", "duyuru")

internal fun looksTurkishText(text: String): Boolean {
    if (text.any { it in "çğıöşüÇĞİÖŞÜ" }) return true
    return text.lowercase().split(Regex("[^a-zçğıöşü]+")).count { it in TurkishHintWords } >= 2
}
