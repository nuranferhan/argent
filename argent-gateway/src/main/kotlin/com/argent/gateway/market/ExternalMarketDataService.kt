package com.argent.gateway.market

import com.argent.common.domain.AssetClass
import com.argent.common.domain.Instruments
import com.argent.market.MarketDataService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

@Serializable
data class ExternalQuote(
    val symbol: String,
    val price: String,
    val change: String? = null,
    val changePercent: String? = null,
    val previousClose: String? = null,
    val timestamp: Long,
    val source: String = "argent-sim",
    val currency: String = "USD",
)

@Serializable
data class MarketNewsItem(
    val id: Long,
    val headline: String,
    val summary: String = "",
    val source: String,
    val url: String,
    val publishedAt: Long,
    val relatedSymbols: String = "",
    val imageUrl: String? = null,
    val translatedHeadline: String? = null,
)

@Serializable
data class ExternalMarketStatus(
    val provider: String = "ARGENT market service",
    val configured: Boolean = true,
    val planNote: String = "Simulation and public-source feeds",
    val bistMode: String = "SIMULATED",
    val usEquityMode: String = "SIMULATED",
)

@Serializable
data class CreatePriceAlertRequest(val symbol: String, val direction: String, val threshold: String)

@Serializable
data class PriceAlertResponse(
    val id: String,
    val symbol: String,
    val direction: String,
    val threshold: String,
    val state: String,
    val createdAt: Long,
    val triggeredAt: Long? = null,
    val triggeredPrice: String? = null,
)

fun PriceAlert.toResponse() =
    PriceAlertResponse(id, symbol, direction, threshold, state, createdAt, triggeredAt, triggeredPrice)

data class NewsFeed(val name: String, val category: String, val url: String)

interface NewsProvider {
    suspend fun fetch(): List<MarketNewsItem>
}

/** Fetches only headlines and metadata from a fixed allowlist of official public RSS/Atom feeds. */
class OfficialRssNewsProvider(
    private val feeds: List<NewsFeed> = OFFICIAL_FEEDS,
) : NewsProvider {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()

    override suspend fun fetch(): List<MarketNewsItem> = withContext(Dispatchers.IO) {
        feeds.flatMap { feed -> runCatching { fetchFeed(feed) }.onFailure { log.warn("Official news feed {} unavailable: {}", feed.name, it.message) }.getOrDefault(emptyList()) }
            .distinctBy { it.url }.sortedByDescending { it.publishedAt }.take(60)
    }

    private fun fetchFeed(feed: NewsFeed): List<MarketNewsItem> {
        val uri = URI(feed.url)
        require(uri.scheme == "https" && uri.host in ALLOWED_NEWS_HOSTS) { "News feed is outside the official-source allowlist" }
        val request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8)).header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml")
            .header("User-Agent", "ARGENT-Paper-Trading/1.0 (${System.getenv("ARGENT_CONTACT_EMAIL") ?: "support@example.invalid"})").GET().build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        check(response.statusCode() in 200..299) { "HTTP ${response.statusCode()}" }
        check(response.body().size <= MAX_FEED_BYTES) { "RSS feed exceeds the size limit" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
            isXIncludeAware = false
            isExpandEntityReferences = false
        }
        val document = factory.newDocumentBuilder().parse(ByteArrayInputStream(response.body()))
        val items = document.getElementsByTagName("item")
        val entries = if (items.length > 0) items else document.getElementsByTagName("entry")
        return buildList {
            for (index in 0 until entries.length.coerceAtMost(40)) {
                val element = entries.item(index) as? Element ?: continue
                val title = element.firstText("title")?.cleanText()?.takeIf(String::isNotBlank) ?: continue
                val link = element.firstText("link") ?: element.getElementsByTagName("link").item(0)?.let { (it as? Element)?.getAttribute("href") }
                val safeUrl = link?.trim()?.takeIf { runCatching { URI(it).let { uri -> uri.scheme == "https" && uri.host.isNotBlank() } }.getOrDefault(false) } ?: continue
                val date = element.firstText("pubDate") ?: element.firstText("published") ?: element.firstText("updated") ?: element.firstText("date")
                add(MarketNewsItem(stableNewsId(safeUrl), title, source = feed.name, url = safeUrl, publishedAt = parseDate(date), relatedSymbols = feed.category))
            }
        }
    }

    private fun Element.firstText(tag: String): String? = getElementsByTagName(tag).item(0)?.textContent?.takeIf(String::isNotBlank)

    private fun parseDate(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        return runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
            .recoverCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)
    }

    private fun String.cleanText() = replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

    private fun stableNewsId(url: String): Long =
        ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).copyOfRange(0, Long.SIZE_BYTES)).long and Long.MAX_VALUE

    private companion object {
        val log = LoggerFactory.getLogger(OfficialRssNewsProvider::class.java)
        const val MAX_FEED_BYTES = 1_500_000
        val ALLOWED_NEWS_HOSTS = setOf("www.federalreserve.gov", "www.sec.gov", "www.ecb.europa.eu", "www.tcmb.gov.tr")
        val OFFICIAL_FEEDS = listOf(
            NewsFeed("Federal Reserve", "markets", "https://www.federalreserve.gov/feeds/press_all.xml"),
            NewsFeed("U.S. SEC", "equities", "https://www.sec.gov/news/pressreleases.rss"),
            NewsFeed("European Central Bank", "markets", "https://www.ecb.europa.eu/rss/press.html"),
            NewsFeed("Türkiye Cumhuriyet Merkez Bankası", "markets", "https://www.tcmb.gov.tr/wps/wcm/connect/TR/TCMB+TR/Bottom+Menu/Diger/RSS"),
        )
    }
}

/** Server-side market facade. External provider calls never originate from the clients. */
class ExternalMarketDataService(
    private val market: MarketDataService? = null,
    private val newsProvider: NewsProvider = OfficialRssNewsProvider(),
    private val aiApiKey: String? = System.getenv("ARGENT_AI_API_KEY")?.takeIf(String::isNotBlank),
    private val aiBaseUrl: String = System.getenv("ARGENT_AI_BASE_URL")?.trimEnd('/') ?: "https://api.groq.com/openai/v1",
    private val aiModel: String = System.getenv("ARGENT_AI_MODEL") ?: "openai/gpt-oss-20b",
) {
    private val log = LoggerFactory.getLogger(ExternalMarketDataService::class.java)
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val translations = ConcurrentHashMap<String, String>()
    private val failedUntil = ConcurrentHashMap<String, Long>()
    @Volatile private var newsCache: Pair<Long, List<MarketNewsItem>>? = null

    fun status() = ExternalMarketStatus(
        bistMode = market?.bistFeedStatus() ?: "SIMULATED",
        usEquityMode = market?.usEquityFeedStatus() ?: "SIMULATED",
    )

    fun quote(rawSymbol: String): ExternalQuote {
        val symbol = normalizeSymbol(rawSymbol)
        require(Instruments.all.any { it.symbol == symbol && it.assetClass == AssetClass.US_EQUITY && it.active }) { "Unsupported US equity symbol: $symbol" }
        val feed = requireNotNull(market) { "Market data is not initialized" }
        require(feed.simulationEnabled("US_EQUITY")) { "US equity simulation is disabled" }
        val ticker = feed.lastTicker(symbol)?.takeIf { it.source == "argent-sim" } ?: throw IllegalStateException("No simulated quote is currently available for $symbol")
        return ExternalQuote(symbol, ticker.price, ticker.dailyChange, ticker.dailyChangePercent, timestamp = ticker.timestamp, source = "argent-sim")
    }

    private val translationScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    suspend fun news(category: String = "general", language: String = "en"): List<MarketNewsItem> {
        require(category in NEWS_CATEGORIES) { "Unsupported news category" }
        val now = System.currentTimeMillis()
        val items = newsCache?.takeIf { now - it.first < NEWS_CACHE_MS }?.second ?: newsProvider.fetch().also { newsCache = now to it }
        val filtered = (if (category == "general") items else items.filter { it.relatedSymbols == category || it.relatedSymbols == "markets" })
            .sortedByDescending { it.publishedAt }
            .take(MAX_NEWS_ITEMS)
        val target = if (language.lowercase().startsWith("tr")) "tr" else "en"
        return translateHeadlines(filtered, target)
    }

    /**
     * Returns cached translations immediately. Missing ones are translated in the background; the request waits
     * at most [FIRST_TRANSLATION_WAIT_MS] so the headlines never block the screen.
     */
    private suspend fun translateHeadlines(items: List<MarketNewsItem>, target: String): List<MarketNewsItem> {
        val now = System.currentTimeMillis()
        val missing = items.filter {
            val key = "$target|${it.url}"
            needsTranslation(it.headline, target) && !translations.containsKey(key) && (failedUntil[key] ?: 0L) < now
        }
        if (missing.isNotEmpty()) {
            val job = translationScope.launch {
                missing.chunked(8).forEach { batch ->
                    val key = batch.joinToString("|") { it.url }
                    if (!inFlight.add("$target:$key")) return@forEach
                    try {
                        val result = runCatching { translateBatch(batch.map { it.headline }, target) }
                            .onFailure { log.warn("Headline translation unavailable; originals shown: {}", it.message) }
                            .getOrNull()
                        batch.forEachIndexed { index, item ->
                            val title = result?.getOrNull(index)?.trim().orEmpty()
                            val key = "$target|${item.url}"
                            if (title.isNotBlank() && title.length <= 300 && !title.equals(item.headline, ignoreCase = true)) {
                                translations[key] = title
                            } else {
                                // Back off for a few minutes instead of caching the English text for good.
                                failedUntil[key] = System.currentTimeMillis() + TRANSLATION_RETRY_MS
                            }
                        }
                    } finally {
                        inFlight.remove("$target:$key")
                    }
                }
            }
            kotlinx.coroutines.withTimeoutOrNull(FIRST_TRANSLATION_WAIT_MS) { job.join() }
        }
        return items.map { item ->
            val translated = translations["$target|${item.url}"]?.takeIf { it.isNotBlank() && it != item.headline }
            item.copy(translatedHeadline = translated)
        }
    }

    private suspend fun translateBatch(headlines: List<String>, target: String): List<String> {
        if (!aiApiKey.isNullOrBlank()) {
            runCatching { return translateWithAi(headlines, target) }
                .onFailure { log.warn("AI headline translation failed; keeping original headlines: {}", it.message) }
        }
        // No third-party fallback: without an AI key (or when it fails) headlines stay in their original language.
        return headlines.map { "" }
    }

    private suspend fun translateWithAi(headlines: List<String>, target: String): List<String> {
        val language = if (target == "tr") "natural Turkish" else "natural English"
        val prompt = headlines.mapIndexed { index, text -> "${index + 1}. $text" }.joinToString("\n")
        val body = kotlinx.serialization.json.buildJsonObject {
            put("model", aiModel); put("temperature", 0); put("max_tokens", headlines.size * 60)
            put("messages", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject { put("role", "system"); put("content", "Translate each numbered financial news headline into $language. Preserve names, tickers and numbers. Return exactly the same numbered lines, with no extra text.") })
                add(kotlinx.serialization.json.buildJsonObject { put("role", "user"); put("content", prompt) })
            })
        }
        val request = HttpRequest.newBuilder(URI("$aiBaseUrl/chat/completions")).timeout(Duration.ofSeconds(12))
            .header("Authorization", "Bearer $aiApiKey").header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(Json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), body))).build()
        val response = withContext(Dispatchers.IO) { http.send(request, HttpResponse.BodyHandlers.ofString()) }
        check(response.statusCode() in 200..299) { "Headline translation HTTP ${response.statusCode()}" }
        val content = json.parseToJsonElement(response.body()).jsonObject["choices"]!!.jsonArray.first().jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.content
        val lines = content.lines().map { it.trim().replace(Regex("^\\s*\\d+[.)]\\s*"), "").removePrefix("- ") }.filter(String::isNotBlank)
        check(lines.size == headlines.size) { "Translation line count mismatch" }
        return lines
    }

    private fun needsTranslation(text: String, target: String): Boolean {
        if (text.none(Char::isLetter)) return false
        val turkish = looksTurkish(text)
        return if (target == "tr") !turkish else turkish
    }

    private fun looksTurkish(text: String): Boolean {
        if (text.any { it in "çğıöşüÇĞİÖŞÜ" }) return true
        val words = text.lowercase().split(Regex("[^a-zçğıöşü]+"))
        return words.count { it in TURKISH_HINTS } >= 2
    }

    private fun normalizeSymbol(value: String) = value.trim().uppercase().also { require(it.matches(Regex("[A-Z.]{1,10}"))) { "Invalid symbol" } }

    companion object {
        private val NEWS_CATEGORIES = setOf("general", "equities", "markets", "crypto", "forex", "merger")
        private const val NEWS_CACHE_MS = 180_000L
        private const val FIRST_TRANSLATION_WAIT_MS = 9_000L
        private const val TRANSLATION_RETRY_MS = 5 * 60_000L
        private const val MAX_NEWS_ITEMS = 30
        private val TURKISH_HINTS = setOf("ve", "bir", "için", "ile", "faiz", "karar", "piyasa", "piyasaları", "enflasyon", "kurul", "açıkladı", "bankası", "merkez", "oranı", "yıl", "ay", "dolar", "borsa")
    }
}
