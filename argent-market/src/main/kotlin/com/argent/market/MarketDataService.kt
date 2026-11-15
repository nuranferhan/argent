package com.argent.market

import com.argent.common.domain.AssetClass
import com.argent.common.domain.Instruments
import com.argent.common.domain.MarketHistoryLimits
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class MarketDataService(
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    private val feedMode: MarketFeedMode = MarketFeedMode.SIMULATED,
    bistSimulationInitiallyEnabled: Boolean = System.getenv("BIST_SIMULATION_ENABLED")?.toBooleanStrictOrNull() ?: true,
    usSimulationInitiallyEnabled: Boolean = System.getenv("US_SIMULATION_ENABLED")?.toBooleanStrictOrNull() ?: true,
    private val candleSink: ((List<MarketCandle>) -> Unit)? = null,
    private val simulationSeed: Long =
        System.getenv("MARKET_SIMULATION_SEED")?.toLongOrNull() ?: DEFAULT_SIMULATION_SEED,
) {
    private val log = LoggerFactory.getLogger(MarketDataService::class.java)
    private val binanceProvider = BinancePublicMarketDataProvider()
    private val coinGeckoProvider = CoinGeckoMarketDataProvider()
    private val bistSimulationEnabled = AtomicBoolean(bistSimulationInitiallyEnabled)
    private val usSimulationEnabled = AtomicBoolean(usSimulationInitiallyEnabled)
    private val _tickers = MutableSharedFlow<TickerUpdate>(replay = 32, extraBufferCapacity = 256)
    val tickers: SharedFlow<TickerUpdate> = _tickers
    private val lastPrices = ConcurrentHashMap<String, BigDecimal>()
    private val lastTickers = ConcurrentHashMap<String, TickerUpdate>()
    private val lastUpdatedAt = ConcurrentHashMap<String, Long>()
    private val history = ConcurrentHashMap<String, ArrayDeque<TickerUpdate>>()
    /** In-memory, session-only ring buffer for simulated ticks; never persisted as candles. */
    private val simHistory = ConcurrentHashMap<String, ArrayDeque<TickerUpdate>>()
    private val simulationReferences = ConcurrentHashMap<String, BigDecimal>()
    private val bistReplay = BistHistoricalReplayService(scope, ::publish)
    private val closedCandles = Channel<List<MarketCandle>>(capacity = 1_024)
    private val candleAggregator =
        CandleAggregator { candles ->
            if (candleSink != null && closedCandles.trySend(candles).isFailure) {
                log.error("Closed-candle queue is full; persisted history may have a gap")
            }
        }

    fun start() {
        if (candleSink != null) {
            scope.launch {
                for (batch in closedCandles) {
                    var retryMs = 1_000L
                    while (true) {
                        try {
                            candleSink.invoke(batch)
                            break
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            log.error(
                                "Could not persist {} closed market candles; retry in {}ms",
                                batch.size,
                                retryMs,
                                failure,
                            )
                            delay(retryMs)
                            retryMs = (retryMs * 2).coerceAtMost(60_000L)
                        }
                    }
                }
            }
        }
        val crypto = Instruments.all.filter { it.assetClass == AssetClass.CRYPTO && it.active }.map { it.symbol }
        if (feedMode == MarketFeedMode.BINANCE_PUBLIC && crypto.isNotEmpty()) {
            scope.launch { binanceProvider.collect(crypto) { update -> publish(update) } }
            scope.launch {
                while (true) {
                    delay(FALLBACK_POLL_MS)
                    val stale = crypto.filter { !isFresh(it) || lastTickers[it]?.source != "binance" }
                    if (stale.isNotEmpty()) {
                        runCatching { coinGeckoProvider.fetch(stale).forEach { publish(it) } }
                            .onFailure { log.warn("CoinGecko fallback unavailable: {}", it.message) }
                    }
                }
            }
        }
        scope.launch { simulateCatalogInstruments { instrument ->
            when (instrument.assetClass) {
                AssetClass.CRYPTO -> feedMode == MarketFeedMode.SIMULATED
                AssetClass.EQUITY, AssetClass.FUND, AssetClass.OPTION, AssetClass.VIOP -> bistSimulationEnabled.get()
                AssetClass.US_EQUITY -> usSimulationEnabled.get()
            }
        } }
    }

    /** New active DB instruments become paper-priced without restarting the gateway. */
    private suspend fun simulateCatalogInstruments(include: (com.argent.common.domain.Instrument) -> Boolean) {
        val prices = mutableMapOf<String, BigDecimal>()
        val generators = mutableMapOf<String, StochasticPriceGenerator>()
        while (true) {
            val instruments = Instruments.all.filter { it.active && include(it) }
            val activeSymbols = instruments.mapTo(mutableSetOf()) { it.symbol }
            prices.keys.retainAll(activeSymbols)
            generators.keys.retainAll(activeSymbols)
            for (instrument in instruments) {
                val symbol = instrument.symbol
                if (symbol !in prices) {
                    val initial =
                        instrument.referencePrice?.toBigDecimalOrNull()
                            ?: defaultReferencePrice(instrument.assetClass)
                    prices[symbol] = initial
                    simulationReferences.putIfAbsent(symbol, initial)
                    generators[symbol] = StochasticPriceGenerator(instrument, simulationSeed + symbol.hashCode())
                    publishQuote(instrument, initial, source = "argent-sim")
                    continue
                }
                if (instrument.assetClass != AssetClass.CRYPTO && bistReplay.isActive() && instrument.assetClass in setOf(AssetClass.EQUITY, AssetClass.FUND, AssetClass.OPTION, AssetClass.VIOP)) {
                    continue
                }
                // Resume the simulator from the most recent replayed/imported equity quote.
                val last = lastPrices[symbol] ?: prices.getValue(symbol)
                val generator = generators.getValue(symbol)
                val next = generator.nextPrice(last)
                prices[symbol] = next
                publishQuote(instrument, next, source = "argent-sim")
            }
            delay(500)
        }
    }

    private suspend fun publishQuote(
        instrument: com.argent.common.domain.Instrument,
        price: BigDecimal,
        volume: String? = null,
        source: String,
    ) {
        val reference = simulationReferences.putIfAbsent(instrument.symbol, price) ?: simulationReferences[instrument.symbol] ?: price
        val change = price.subtract(reference)
        val changePercent = if (reference.signum() == 0) BigDecimal.ZERO else change.multiply(BigDecimal("100")).divide(reference, 6, RoundingMode.HALF_UP)
        val halfSpread = instrument.tickSize.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: BigDecimal("0.01")
        publish(
            TickerUpdate(
                symbol = instrument.symbol,
                price = price.setScale(instrument.priceScale, RoundingMode.HALF_UP).toPlainString(),
                bid = price.subtract(halfSpread).max(BigDecimal.ZERO).setScale(instrument.priceScale, RoundingMode.HALF_UP).toPlainString(),
                ask = price.add(halfSpread).setScale(instrument.priceScale, RoundingMode.HALF_UP).toPlainString(),
                source = source,
                dailyChange = change.stripTrailingZeros().toPlainString(),
                dailyChangePercent = changePercent.stripTrailingZeros().toPlainString(),
            ),
        )
    }

    private fun defaultReferencePrice(assetClass: AssetClass): BigDecimal =
        when (assetClass) {
            AssetClass.CRYPTO -> BigDecimal("100")
            AssetClass.EQUITY, AssetClass.US_EQUITY -> BigDecimal("100")
            AssetClass.FUND -> BigDecimal("10")
            AssetClass.OPTION -> BigDecimal("1")
            AssetClass.VIOP -> BigDecimal("1000")
        }

    /** Imports only caller-supplied local CSV rows; no BIST data source or redistribution is implied. */
    fun startBistHistoricalReplay(
        csv: String,
        speed: Int,
    ): BistReplayStatus = bistReplay.start(csv, speed)

    fun bistHistoricalReplayStatus(): BistReplayStatus? = bistReplay.status()

    fun simulationStatus(): Map<String, Boolean> = mapOf("BIST" to bistSimulationEnabled.get(), "US_EQUITY" to usSimulationEnabled.get())

    fun simulationEnabled(market: String): Boolean = when (market.uppercase()) {
        "BIST" -> bistSimulationEnabled.get()
        "US_EQUITY" -> usSimulationEnabled.get()
        else -> false
    }

    fun setSimulationEnabled(market: String, enabled: Boolean) {
        when (market.uppercase()) {
            "BIST" -> {
                bistSimulationEnabled.set(enabled)
                if (!enabled) clearSimulatedQuotes(AssetClass.EQUITY, AssetClass.FUND, AssetClass.OPTION, AssetClass.VIOP)
            }
            "US_EQUITY" -> {
                usSimulationEnabled.set(enabled)
                if (!enabled) clearSimulatedQuotes(AssetClass.US_EQUITY)
            }
            else -> throw IllegalArgumentException("Only BIST and US_EQUITY simulation switches are supported")
        }
    }

    private fun clearSimulatedQuotes(vararg classes: AssetClass) {
        val symbols = Instruments.all.filter { it.assetClass in classes }.map { it.symbol }.toSet()
        symbols.forEach { symbol ->
            if (lastTickers[symbol]?.source == "argent-sim") {
                lastTickers.remove(symbol)
                lastPrices.remove(symbol)
                lastUpdatedAt.remove(symbol)
                history.remove(symbol)
                simHistory.remove(symbol)
            }
        }
    }

    private suspend fun publish(update: TickerUpdate) {
        lastPrices[update.symbol] = BigDecimal(update.price)
        lastTickers[update.symbol] = update
        lastUpdatedAt[update.symbol] = System.currentTimeMillis()
        if (update.source != "argent-sim") {
            val buf = history.computeIfAbsent(update.symbol) { ArrayDeque() }
            synchronized(buf) {
                buf.addLast(update)
                while (buf.size > MarketHistoryLimits.PRICE_POINTS) buf.removeFirst()
            }
            candleAggregator.accept(update)
        } else {
            val buf = simHistory.computeIfAbsent(update.symbol) { ArrayDeque() }
            synchronized(buf) {
                buf.addLast(update)
                while (buf.size > SIM_HISTORY_LIMIT) buf.removeFirst()
            }
        }
        _tickers.emit(update)
    }

    fun lastPrice(symbol: String): BigDecimal? = lastPrices[symbol].takeIf { isFresh(symbol) }

    fun lastTicker(symbol: String): TickerUpdate? = lastTickers[symbol].takeIf { isFresh(symbol) }

    fun simulationEnabledForSymbol(symbol: String): Boolean = when (Instruments.get(symbol)?.assetClass) {
        AssetClass.EQUITY, AssetClass.FUND, AssetClass.OPTION, AssetClass.VIOP -> bistSimulationEnabled.get()
        AssetClass.US_EQUITY -> usSimulationEnabled.get()
        else -> true
    }

    fun isSimulationOnly(symbol: String): Boolean = Instruments.get(symbol)?.assetClass in setOf(
        AssetClass.EQUITY, AssetClass.FUND, AssetClass.OPTION, AssetClass.VIOP, AssetClass.US_EQUITY,
    )

    fun seedLastPrice(
        symbol: String,
        price: BigDecimal,
    ) {
        lastPrices[symbol] = price
        lastUpdatedAt[symbol] = System.currentTimeMillis()
    }

    fun allLastPrices(): Map<String, BigDecimal> = lastPrices.filterKeys(::isFresh)

    fun cryptoFeedStatus(): String {
        val cryptoSymbols = Instruments.all.filter { it.assetClass == AssetClass.CRYPTO }.map { it.symbol }
        if (cryptoSymbols.isEmpty()) return "UNAVAILABLE"
        if (feedMode == MarketFeedMode.SIMULATED && cryptoSymbols.all { isFresh(it) && lastTickers[it]?.source == "argent-sim" }) return "SIMULATED"
        if (cryptoSymbols.all { isFresh(it) && lastTickers[it]?.source in setOf("binance", "coingecko") }) return "LIVE"
        if (cryptoSymbols.any { lastTickers[it]?.source in setOf("binance", "coingecko") }) return "STALE"
        return "UNAVAILABLE"
    }

    fun bistFeedStatus(): String {
        val equitySymbols = Instruments.all.filter { it.assetClass in setOf(AssetClass.EQUITY, AssetClass.FUND, AssetClass.OPTION, AssetClass.VIOP) }.map { it.symbol }
        if (equitySymbols.isEmpty()) return "UNAVAILABLE"
        if (!bistSimulationEnabled.get()) return "DISABLED"
        return if (equitySymbols.any { isFresh(it) && lastTickers[it]?.source == "argent-sim" }) "SIMULATED" else "CONNECTING"
    }

    fun usEquityFeedStatus(): String {
        val symbols = Instruments.all.filter { it.assetClass == AssetClass.US_EQUITY }.map { it.symbol }
        if (symbols.isEmpty()) return "UNAVAILABLE"
        if (!usSimulationEnabled.get()) return "DISABLED"
        return if (symbols.any { isFresh(it) && lastTickers[it]?.source == "argent-sim" }) "SIMULATED" else "CONNECTING"
    }

    private fun isFresh(symbol: String): Boolean {
        return (System.currentTimeMillis() - (lastUpdatedAt[symbol] ?: 0L)) <= MAX_PRICE_AGE_MS
    }

    fun history(symbol: String): List<TickerUpdate> {
        val buf = history[symbol]
        if (buf != null) {
            val copy = synchronized(buf) { buf.toList() }
            if (copy.isNotEmpty()) return copy
        }
        return simHistory(symbol)
    }

    /** Session-only simulated observations (about 5 minutes at 500 ms); reset on restart. */
    fun simHistory(symbol: String): List<TickerUpdate> {
        val buf = simHistory[symbol] ?: return emptyList()
        synchronized(buf) { return buf.toList() }
    }

    fun stop() {
        scope.cancel()
    }

    companion object {
        private const val DEFAULT_SIMULATION_SEED = 0xA26E17L
        private const val MAX_PRICE_AGE_MS = 60_000L

        private const val SIM_HISTORY_LIMIT = 600
        private const val FALLBACK_POLL_MS = 10_000L
    }
}
