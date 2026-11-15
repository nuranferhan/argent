package com.argent.market

import com.argent.common.domain.AssetClass
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode

@Serializable
data class TickerUpdate(
    val symbol: String,
    val price: String,
    val bid: String? = null,
    val ask: String? = null,
    val volume24h: String? = null,
    val source: String,
    val timestamp: Long = System.currentTimeMillis(),
    val dailyChange: String? = null,
    val dailyChangePercent: String? = null,
    /** Volume for this candle/observation interval; unlike volume24h this can be used for VWAP. */
    val intervalVolume: String? = null,
)

@Serializable
data class BistReplayStatus(
    val replayId: String,
    val state: String,
    val rows: Int,
    val processed: Int,
    val error: String? = null,
)

enum class MarketFeedMode {
    SIMULATED,
    BINANCE_PUBLIC,
}

/** Server-side provider boundary; clients consume normalized ticker updates only. */
interface MarketDataProvider {
    val source: String
}

interface StreamingMarketDataProvider : MarketDataProvider {
    suspend fun collect(symbols: List<String>, publish: suspend (TickerUpdate) -> Unit)
}

interface SnapshotMarketDataProvider : MarketDataProvider {
    suspend fun fetch(symbols: List<String>): List<TickerUpdate>
}

internal data class BistHistoricalRow(
    val timestamp: Long,
    val symbol: String,
    val price: String,
    val volume24h: String? = null,
)

/** Deterministic, instrument-aware sandbox price process; never a source of executable market prices. */
internal class StochasticPriceGenerator(
    private val instrument: com.argent.common.domain.Instrument,
    seed: Long,
) {
    private val priceRandom = java.util.Random(seed)
    private val volatility = if (instrument.assetClass == AssetClass.CRYPTO) 0.0012 else 0.00035

    fun nextPrice(previous: BigDecimal): BigDecimal {
        val logReturn = priceRandom.nextGaussian() * volatility
        return previous.multiply(BigDecimal.valueOf(kotlin.math.exp(logReturn)))
            .max(BigDecimal(instrument.tickSize))
            .setScale(instrument.priceScale, RoundingMode.HALF_UP)
    }

}
