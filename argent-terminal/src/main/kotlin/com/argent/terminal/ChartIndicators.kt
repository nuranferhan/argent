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
}
