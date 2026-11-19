package com.argent.market

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class BinancePublicMarketDataProvider : StreamingMarketDataProvider {
    override val source = "binance"
    private val log = LoggerFactory.getLogger(javaClass)
    private val client = HttpClient(CIO) { install(WebSockets) }
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun collect(symbols: List<String>, publish: suspend (TickerUpdate) -> Unit) {
        val streams = symbols.joinToString("/") { "${it.lowercase()}@ticker" }
        val url = "wss://stream.binance.com:9443/stream?streams=$streams"
        var retryDelayMs = 1_000L
        while (true) {
            try {
                client.webSocket(url) {
                    for (frame in incoming) {
                        if (frame !is Frame.Text) continue
                        val row = runCatching {
                            json.parseToJsonElement(frame.readText()).jsonObject["data"]?.jsonObject
                        }.getOrNull() ?: continue
                        val symbol = row["s"]?.jsonPrimitive?.contentOrNull ?: continue
                        val price = row["c"]?.jsonPrimitive?.contentOrNull ?: continue
                        publish(
                            TickerUpdate(
                                symbol,
                                price,
                                row["b"]?.jsonPrimitive?.contentOrNull,
                                row["a"]?.jsonPrimitive?.contentOrNull,
                                source = source,
                                dailyChange = row["p"]?.jsonPrimitive?.contentOrNull,
                                dailyChangePercent = row["P"]?.jsonPrimitive?.contentOrNull,
                            ),
                        )
                    }
                }
                retryDelayMs = 1_000L
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                log.warn("Binance public stream unavailable; retry in {}ms", retryDelayMs)
            }
            delay(retryDelayMs)
            retryDelayMs = (retryDelayMs * 2).coerceAtMost(30_000L)
        }
    }
}

/** Public, server-side snapshot fallback. Its in-memory cache limits upstream requests. */
class CoinGeckoMarketDataProvider : SnapshotMarketDataProvider {
    override val source = "coingecko"
    private val http = java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var cache: Pair<Long, Map<String, Pair<String, String?>>>? = null

    override suspend fun fetch(symbols: List<String>): List<TickerUpdate> {
        val ids = mapOf(
            "BTCUSDT" to "bitcoin", "ETHUSDT" to "ethereum", "SOLUSDT" to "solana",
            "BNBUSDT" to "binancecoin", "XRPUSDT" to "ripple", "DOGEUSDT" to "dogecoin", "ADAUSDT" to "cardano",
            "AVAXUSDT" to "avalanche-2", "LINKUSDT" to "chainlink", "TRXUSDT" to "tron", "DOTUSDT" to "polkadot",
            "LTCUSDT" to "litecoin", "BCHUSDT" to "bitcoin-cash", "TONUSDT" to "the-open-network",
            "XLMUSDT" to "stellar",
        )
        val supported = ids.filterKeys { it in symbols }
        val values = fetchPrices(supported.values.toSet())
        return supported.mapNotNull { (symbol, id) ->
            values[id]?.let {
                TickerUpdate(symbol = symbol, price = it.first, source = source, dailyChangePercent = it.second)
            }
        }
    }

    private suspend fun fetchPrices(ids: Set<String>): Map<String, Pair<String, String?>> {
        val now = System.currentTimeMillis()
        cache?.takeIf { now - it.first < CACHE_MS && it.second.keys.containsAll(ids) }?.let { return it.second }
        if (ids.isEmpty()) return emptyMap()
        val uri = URI("https://api.coingecko.com/api/v3/simple/price?ids=${ids.sorted().joinToString(",")}&vs_currencies=usd&include_24hr_change=true")
        val request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8)).header("Accept", "application/json").GET().build()
        val response = withContext(Dispatchers.IO) { http.send(request, HttpResponse.BodyHandlers.ofString()) }
        check(response.statusCode() in 200..299) { "CoinGecko HTTP ${response.statusCode()}" }
        val values = json.parseToJsonElement(response.body()).jsonObject.mapNotNull { (id, row) ->
            val value = row.jsonObject["usd"]?.jsonPrimitive?.contentOrNull
            val change = row.jsonObject["usd_24h_change"]?.jsonPrimitive?.contentOrNull
            if (value?.toBigDecimalOrNull()?.signum() == 1) id to (value to change) else null
        }.toMap()
        cache = now to values
        return values
    }

    private companion object { const val CACHE_MS = 30_000L }
}
