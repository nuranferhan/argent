package com.argent.android

import com.argent.client.core.ArgentApi
import com.argent.client.core.TechnicalAnalysisDto
import com.argent.client.core.technicalAnalysis
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.ConcurrentHashMap

/**
 * Last server technical analysis per symbol. Opening a symbol shows its previous values at once while the
 * fresh ones load, instead of an empty "waiting for data" card.
 */
internal object TechnicalAnalysisCache {
    private class Entry(val analysis: TechnicalAnalysisDto, val storedAt: Long)

    private val map = ConcurrentHashMap<String, Entry>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val gate = Semaphore(2)
    private const val FRESH_MS = 30_000L

    fun get(symbol: String): TechnicalAnalysisDto? = map[symbol]?.analysis

    fun put(symbol: String, analysis: TechnicalAnalysisDto) {
        // An empty answer (no samples yet) never replaces useful values that are already cached.
        if (analysis.sampleCount <= 0 && map[symbol] != null) return
        map[symbol] = Entry(analysis, System.currentTimeMillis())
    }

    /** Warms the cache for a symbol the user is likely to open next (two requests at a time, deduplicated). */
    suspend fun prefetch(api: ArgentApi, symbol: String) {
        val cached = map[symbol]
        if (cached != null && System.currentTimeMillis() - cached.storedAt < FRESH_MS) return
        if (!inFlight.add(symbol)) return
        try {
            gate.withPermit {
                runCatching { api.technicalAnalysis(symbol) }.getOrNull()?.let { put(symbol, it) }
            }
        } finally {
            inFlight.remove(symbol)
        }
    }

    /**
     * Whether [incoming] server data should replace what the card shows now. Locally calculated values are only a
     * stand-in, so any real server answer with samples wins; an empty server answer never wipes good values.
     */
    fun shouldReplace(current: TechnicalAnalysisDto?, incoming: TechnicalAnalysisDto): Boolean =
        when {
            current == null -> true
            incoming.sampleCount > 0 -> true
            else -> current.sampleCount <= 0
        }
}

/**
 * Calculates the technical indicators on the phone from the chart observations that are already loaded, so the
 * card is filled the moment a symbol is opened. The maths mirrors the gateway's TechnicalAnalysis; VWAP needs
 * traded volume, which chart observations do not carry, so it stays empty until the server answer arrives.
 */
internal object LocalTechnicalAnalysis {
    const val SOURCE = "local-chart"

    fun isLocal(analysis: TechnicalAnalysisDto?): Boolean = analysis?.source == SOURCE

    /** Number of decimals of a tick size or price text such as "0.01" -> 2. */
    fun decimalsOf(text: String?): Int? {
        val raw = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val bd = raw.toBigDecimalOrNull() ?: return null
        return bd.stripTrailingZeros().scale().coerceAtLeast(0).coerceAtMost(12)
    }

    fun compute(symbol: String, ticks: List<ChartTick>, decimals: Int): TechnicalAnalysisDto? {
        val values = ticks.map { it.p.toDouble() }.filter { it.isFinite() }
        if (values.size < 2) return null
        val current = values.last()
        val sma20 = average(values, 20)
        val sma50 = average(values, 50)
        val ema12Series = emaSeries(values, 12)
        val ema26Series = emaSeries(values, 26)
        val macdSeries =
            values.indices.mapNotNull { i ->
                val fast = ema12Series[i]
                val slow = ema26Series[i]
                if (fast != null && slow != null) fast - slow else null
            }
        val macd = macdSeries.lastOrNull()
        val macdSignal = emaSeries(macdSeries, 9).lastOrNull()
        val bands = bollinger(values, 20)
        val rsi = rsi14(values)
        val change20 =
            if (values.size >= 21) {
                val base = values[values.lastIndex - 20]
                if (base == 0.0) null else (current - base) * 100.0 / base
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
        return TechnicalAnalysisDto(
            symbol = symbol,
            currentPrice = fmt(current, decimals),
            sma20 = sma20?.let { fmt(it, decimals) },
            sma50 = sma50?.let { fmt(it, decimals) },
            ema12 = ema12Series.last()?.let { fmt(it, decimals) },
            ema26 = ema26Series.last()?.let { fmt(it, decimals) },
            macd = macd?.let { fmt(it, decimals) },
            macdSignal = macdSignal?.let { fmt(it, decimals) },
            bollingerUpper20 = bands?.first?.let { fmt(it, decimals) },
            bollingerLower20 = bands?.second?.let { fmt(it, decimals) },
            vwap = null,
            rsi14 = rsi?.let { fmt(it, 1) },
            change20Pct = change20?.let { fmt(it, 2) },
            support30 = fmt(recent.minOrNull() ?: current, decimals),
            resistance30 = fmt(recent.maxOrNull() ?: current, decimals),
            sampleCount = values.size,
            trend = trend,
            source = SOURCE,
            timestamp = ticks.lastOrNull()?.t ?: 0L,
        )
    }

    private fun average(values: List<Double>, period: Int): Double? =
        if (values.size < period) null else values.takeLast(period).average()

    /** EMA aligned with [values]: null until [period] samples exist, seeded with the first period's average. */
    private fun emaSeries(values: List<Double>, period: Int): List<Double?> {
        val out = arrayOfNulls<Double>(values.size)
        if (values.size < period) return out.toList()
        val k = 2.0 / (period + 1)
        var previous = values.take(period).average()
        out[period - 1] = previous
        for (i in period until values.size) {
            previous = (values[i] - previous) * k + previous
            out[i] = previous
        }
        return out.toList()
    }

    /** Returns (upper, lower) bands: mean +/- 2 population standard deviations. */
    private fun bollinger(values: List<Double>, period: Int): Pair<Double, Double>? {
        if (values.size < period) return null
        val window = values.takeLast(period)
        val mean = window.average()
        val deviation = Math.sqrt(window.sumOf { (it - mean) * (it - mean) } / period)
        return (mean + 2 * deviation) to (mean - 2 * deviation)
    }

    private fun rsi14(values: List<Double>): Double? {
        if (values.size < 15) return null
        val window = values.takeLast(15)
        var gains = 0.0
        var losses = 0.0
        for (i in 1 until window.size) {
            val change = window[i] - window[i - 1]
            if (change > 0) gains += change
            if (change < 0) losses += -change
        }
        if (losses == 0.0) return if (gains == 0.0) 50.0 else 100.0
        return 100.0 - 100.0 / (1.0 + gains / losses)
    }

    private fun fmt(value: Double, decimals: Int): String =
        BigDecimal(value).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
}
