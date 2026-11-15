package com.argent.market

import com.argent.common.domain.Instruments
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode

/** Descriptive indicators calculated from recent ticker observations, not candle data. */
@Serializable
data class TechnicalAnalysisSnapshot(
    val symbol: String,
    val currentPrice: String? = null,
    val sma20: String? = null,
    val sma50: String? = null,
    val ema12: String? = null,
    val ema26: String? = null,
    val macd: String? = null,
    val macdSignal: String? = null,
    val bollingerUpper20: String? = null,
    val bollingerLower20: String? = null,
    val vwap: String? = null,
    val rsi14: String? = null,
    val change20Pct: String? = null,
    val support30: String? = null,
    val resistance30: String? = null,
    val sampleCount: Int = 0,
    val trend: String = "INSUFFICIENT_DATA",
    val source: String? = null,
    val timestamp: Long = 0,
)

object TechnicalAnalysis {
    fun calculate(
        symbol: String,
        observations: List<TickerUpdate>,
    ): TechnicalAnalysisSnapshot {
        val instrument = Instruments.get(symbol) ?: return TechnicalAnalysisSnapshot(symbol = symbol)
        val samples =
            observations.mapNotNull { update ->
                update.price.toBigDecimalOrNull()?.let { update to it }
            }
        val latest = samples.lastOrNull() ?: return TechnicalAnalysisSnapshot(symbol = instrument.symbol)
        val values = samples.map { it.second }
        val current = latest.second
        val sma20 = average(values, 20)
        val sma50 = average(values, 50)
        val ema12 = ema(values, 12)
        val ema26 = ema(values, 26)
        val macdSeries = values.indices.mapNotNull { index ->
            val prefix = values.take(index + 1)
            val fast = ema(prefix, 12); val slow = ema(prefix, 26)
            if (fast != null && slow != null) fast.subtract(slow) else null
        }
        val macd = macdSeries.lastOrNull()
        val macdSignal = ema(macdSeries, 9)
        val bollinger = bollinger(values, 20)
        val vwap = intervalVwap(samples)
        val rsi = rsi14(values)
        val change =
            if (values.size >= 21) {
                val base = values[values.lastIndex - 20]
                if (base.signum() == 0) {
                    null
                } else {
                    current.subtract(base)
                        .multiply(HUNDRED)
                        .divide(base, 6, RoundingMode.HALF_UP)
                }
            } else {
                null
            }
        val recent = values.takeLast(30)
        val trend =
            when {
                sma20 == null || sma50 == null -> "INSUFFICIENT_DATA"
                current > sma20 && sma20 > sma50 -> "UPWARD"
                current < sma20 && sma20 < sma50 -> "DOWNWARD"
                else -> "MIXED"
            }
        return TechnicalAnalysisSnapshot(
            symbol = instrument.symbol,
            currentPrice = format(current, instrument.priceScale),
            sma20 = sma20?.let { format(it, instrument.priceScale) },
            sma50 = sma50?.let { format(it, instrument.priceScale) },
            ema12 = ema12?.let { format(it, instrument.priceScale) },
            ema26 = ema26?.let { format(it, instrument.priceScale) },
            macd = macd?.let { format(it, instrument.priceScale) },
            macdSignal = macdSignal?.let { format(it, instrument.priceScale) },
            bollingerUpper20 = bollinger?.first?.let { format(it, instrument.priceScale) },
            bollingerLower20 = bollinger?.second?.let { format(it, instrument.priceScale) },
            vwap = vwap?.let { format(it, instrument.priceScale) },
            rsi14 = rsi?.setScale(1, RoundingMode.HALF_UP)?.toPlainString(),
            change20Pct = change?.setScale(2, RoundingMode.HALF_UP)?.toPlainString(),
            support30 = recent.minOrNull()?.let { format(it, instrument.priceScale) },
            resistance30 = recent.maxOrNull()?.let { format(it, instrument.priceScale) },
            sampleCount = values.size,
            trend = trend,
            source = latest.first.source,
            timestamp = latest.first.timestamp,
        )
    }

    private fun intervalVwap(samples: List<Pair<TickerUpdate, BigDecimal>>): BigDecimal? {
        var priceVolume = BigDecimal.ZERO
        var volumeTotal = BigDecimal.ZERO
        samples.forEach { (update, price) ->
            val volume = update.intervalVolume?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return@forEach
            priceVolume += price.multiply(volume)
            volumeTotal += volume
        }
        return if (volumeTotal.signum() > 0) priceVolume.divide(volumeTotal, 12, RoundingMode.HALF_UP) else null
    }

    private fun average(
        values: List<BigDecimal>,
        period: Int,
    ): BigDecimal? {
        if (values.size < period) return null
        val window = values.takeLast(period)
        return window.fold(BigDecimal.ZERO) { sum, value -> sum.add(value) }
            .divide(BigDecimal(period), 12, RoundingMode.HALF_UP)
    }

    private fun ema(values: List<BigDecimal>, period: Int): BigDecimal? {
        if (values.size < period) return null
        val multiplier = BigDecimal("2").divide(BigDecimal(period + 1), 16, RoundingMode.HALF_UP)
        return values.drop(period).fold(values.take(period).averageBd()) { previous, price ->
            price.subtract(previous).multiply(multiplier).add(previous)
        }
    }

    private fun bollinger(values: List<BigDecimal>, period: Int): Pair<BigDecimal, BigDecimal>? {
        if (values.size < period) return null
        val window = values.takeLast(period)
        val mean = window.averageBd()
        val variance = window.fold(BigDecimal.ZERO) { acc, value -> acc + (value - mean).pow(2) }
            .divide(BigDecimal(period), 16, RoundingMode.HALF_UP)
        val deviation = variance.toDouble().let { kotlin.math.sqrt(it) }.toBigDecimal()
        val band = deviation.multiply(BigDecimal("2"))
        return (mean + band) to (mean - band)
    }

    private fun List<BigDecimal>.averageBd(): BigDecimal = fold(BigDecimal.ZERO, BigDecimal::add)
        .divide(BigDecimal(size), 16, RoundingMode.HALF_UP)

    private fun rsi14(values: List<BigDecimal>): BigDecimal? {
        if (values.size < 15) return null
        var gains = BigDecimal.ZERO
        var losses = BigDecimal.ZERO
        val window = values.takeLast(15)
        for (i in 1 until window.size) {
            val change = window[i].subtract(window[i - 1])
            if (change.signum() > 0) gains = gains.add(change)
            if (change.signum() < 0) losses = losses.add(change.abs())
        }
        if (losses.signum() == 0) return if (gains.signum() == 0) BigDecimal("50") else HUNDRED
        val relativeStrength = gains.divide(losses, 12, RoundingMode.HALF_UP)
        return HUNDRED.subtract(HUNDRED.divide(BigDecimal.ONE.add(relativeStrength), 6, RoundingMode.HALF_UP))
    }

    private fun format(
        value: BigDecimal,
        scale: Int,
    ): String = value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    private val HUNDRED = BigDecimal("100")
}
