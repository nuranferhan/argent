package com.argent.terminal

internal object ChartIndicators {
    fun ema(values: List<Float>, period: Int): List<Float> {
        if (values.isEmpty()) return emptyList()
        val multiplier = 2f / (period + 1)
        return buildList(values.size) {
            add(values.first())
            for (index in 1 until values.size) {
                add(values[index] * multiplier + last() * (1 - multiplier))
            }
        }
    }

    fun bollinger(values: List<Float>, period: Int = 20, deviations: Float = 2f): Pair<List<Float>, List<Float>> {
        val upper = MutableList(values.size) { Float.NaN }
        val lower = MutableList(values.size) { Float.NaN }
        for (index in period - 1 until values.size) {
            val start = index - period + 1
            val mean = values.subList(start, index + 1).average().toFloat()
            val variance = values.subList(start, index + 1).sumOf { ((it - mean) * (it - mean)).toDouble() } / period
            val width = kotlin.math.sqrt(variance).toFloat() * deviations
            upper[index] = mean + width
            lower[index] = mean - width
        }
        return upper to lower
    }

    fun macd(values: List<Float>): List<Float> {
        if (values.isEmpty()) return emptyList()
        val fast = ema(values, 12)
        val slow = ema(values, 26)
        val line = values.indices.map { fast[it] - slow[it] }
        val signal = ema(line, 9)
        return line.indices.map { line[it] - signal[it] }
    }

    /** Simple moving average; positions before the first full window are NaN so the plot skips them. */
    fun sma(values: List<Float>, period: Int): List<Float> {
        require(period > 0) { "period must be positive" }
        val result = MutableList(values.size) { Float.NaN }
        if (values.size < period) return result
        var windowSum = 0.0
        for (index in values.indices) {
            windowSum += values[index]
            if (index >= period) windowSum -= values[index - period]
            if (index >= period - 1) result[index] = (windowSum / period).toFloat()
        }
        return result
    }

    /** Wilder-smoothed RSI on a 0..100 scale; positions before the first full window are NaN. */
    fun rsi(values: List<Float>, period: Int = 14): List<Float> {
        require(period > 0) { "period must be positive" }
        val result = MutableList(values.size) { Float.NaN }
        if (values.size <= period) return result
        var averageGain = 0.0
        var averageLoss = 0.0
        for (index in 1..period) {
            val delta = (values[index] - values[index - 1]).toDouble()
            if (delta >= 0) averageGain += delta else averageLoss -= delta
        }
        averageGain /= period
        averageLoss /= period
        result[period] = rsiValue(averageGain, averageLoss)
        for (index in period + 1 until values.size) {
            val delta = (values[index] - values[index - 1]).toDouble()
            val gain = if (delta > 0) delta else 0.0
            val loss = if (delta < 0) -delta else 0.0
            averageGain = (averageGain * (period - 1) + gain) / period
            averageLoss = (averageLoss * (period - 1) + loss) / period
            result[index] = rsiValue(averageGain, averageLoss)
        }
        return result
    }

    private fun rsiValue(averageGain: Double, averageLoss: Double): Float =
        when {
            averageLoss == 0.0 && averageGain == 0.0 -> 50f
            averageLoss == 0.0 -> 100f
            else -> (100.0 - 100.0 / (1.0 + averageGain / averageLoss)).toFloat()
        }
}
