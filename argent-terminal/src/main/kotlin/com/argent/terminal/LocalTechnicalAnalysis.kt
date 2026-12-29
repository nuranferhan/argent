package com.argent.terminal

import com.argent.client.core.TechnicalAnalysisDto
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.sqrt

/**
 * Indicators computed from the price observations the terminal already holds. Used when the gateway
 * analysis is missing or has fewer samples, so the panel never sits on "waiting for data".
 */
internal object LocalTechnicalAnalysis {
    fun compute(
        symbol: String,
        prices: List<Float>,
        source: String?,
        timestamp: Long,
        scale: Int = 2,
    ): TechnicalAnalysisDto {
        val v = prices.filter { it.isFinite() }.map { it.toDouble() }
        if (v.isEmpty()) return TechnicalAnalysisDto(symbol = symbol)
        val current = v.last()
        val sma20 = sma(v, 20)
        val sma50 = sma(v, 50)
        val macdLine =
            if (v.size >= 26) v.indices.drop(25).mapNotNull { i -> ema(v.take(i + 1), 12)!! - ema(v.take(i + 1), 26)!! } else emptyList()
        val boll =
            if (v.size >= 20) {
                val w = v.takeLast(20)
                val mean = w.average()
                val dev = sqrt(w.sumOf { (it - mean) * (it - mean) } / 20)
                mean + 2 * dev to mean - 2 * dev
            } else {
                null
            }
        val trend =
            when {
                sma20 == null || sma50 == null -> "INSUFFICIENT_DATA"
                current > sma20 && sma20 > sma50 -> "UPWARD"
                current < sma20 && sma20 < sma50 -> "DOWNWARD"
                else -> "MIXED"
            }
        val recent = v.takeLast(30)
        val change =
            if (v.size >= 21 && v[v.size - 21] != 0.0) (current - v[v.size - 21]) / v[v.size - 21] * 100 else null
        return TechnicalAnalysisDto(
            symbol = symbol,
            currentPrice = fmt(current, scale),
            sma20 = sma20?.let { fmt(it, scale) },
            sma50 = sma50?.let { fmt(it, scale) },
            ema12 = ema(v, 12)?.let { fmt(it, scale) },
            ema26 = ema(v, 26)?.let { fmt(it, scale) },
            macd = macdLine.lastOrNull()?.let { fmt(it, scale) },
            macdSignal = ema(macdLine, 9)?.let { fmt(it, scale) },
            bollingerUpper20 = boll?.first?.let { fmt(it, scale) },
            bollingerLower20 = boll?.second?.let { fmt(it, scale) },
            rsi14 = rsi(v)?.let { BigDecimal(it).setScale(1, RoundingMode.HALF_UP).toPlainString() },
            change20Pct = change?.let { BigDecimal(it).setScale(2, RoundingMode.HALF_UP).toPlainString() },
            support30 = fmt(recent.min(), scale),
            resistance30 = fmt(recent.max(), scale),
            sampleCount = v.size,
            trend = trend,
            source = source,
            timestamp = timestamp,
        )
    }

    /** Prefers gateway values; fills every missing field (and the sample count) from the local calculation. */
    fun merge(
        server: TechnicalAnalysisDto?,
        local: TechnicalAnalysisDto,
    ): TechnicalAnalysisDto {
        if (server == null || server.sampleCount == 0) return local
        return server.copy(
            currentPrice = server.currentPrice ?: local.currentPrice,
            sma20 = server.sma20 ?: local.sma20,
            sma50 = server.sma50 ?: local.sma50,
            ema12 = server.ema12 ?: local.ema12,
            ema26 = server.ema26 ?: local.ema26,
            macd = server.macd ?: local.macd,
            macdSignal = server.macdSignal ?: local.macdSignal,
            bollingerUpper20 = server.bollingerUpper20 ?: local.bollingerUpper20,
            bollingerLower20 = server.bollingerLower20 ?: local.bollingerLower20,
            rsi14 = server.rsi14 ?: local.rsi14,
            change20Pct = server.change20Pct ?: local.change20Pct,
            support30 = server.support30 ?: local.support30,
            resistance30 = server.resistance30 ?: local.resistance30,
            trend = if (server.trend == "INSUFFICIENT_DATA") local.trend else server.trend,
            sampleCount = maxOf(server.sampleCount, local.sampleCount),
        )
    }

    private fun fmt(value: Double, scale: Int): String =
        BigDecimal(value).setScale(scale, RoundingMode.HALF_UP).toPlainString()

    private fun sma(v: List<Double>, period: Int): Double? = if (v.size < period) null else v.takeLast(period).average()

    private fun ema(v: List<Double>, period: Int): Double? {
        if (v.size < period) return null
        val k = 2.0 / (period + 1)
        return v.drop(period).fold(v.take(period).average()) { prev, p -> (p - prev) * k + prev }
    }

    private fun rsi(v: List<Double>): Double? {
        if (v.size < 15) return null
        val w = v.takeLast(15)
        var gains = 0.0
        var losses = 0.0
        for (i in 1 until w.size) {
            val d = w[i] - w[i - 1]
            if (d > 0) gains += d else losses -= d
        }
        if (losses == 0.0) return if (gains == 0.0) 50.0 else 100.0
        return 100 - 100 / (1 + gains / losses)
    }
}
