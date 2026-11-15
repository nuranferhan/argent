package com.argent.client.core

data class DcaSimulationResult(
    val purchases: Int,
    val invested: Double,
    val units: Double,
    val endingValue: Double,
    val dcaReturnPercent: Double,
    val lumpSumReturnPercent: Double,
)

/** Historical, read-only DCA illustration using evenly spaced available observations. */
fun simulateDca(prices: List<String>, budget: Double, installment: Double): DcaSimulationResult? {
    if (!budget.isFinite() || !installment.isFinite() || budget <= 0.0 || installment <= 0.0) return null
    val series = prices.mapNotNull { it.toDoubleOrNull()?.takeIf { price -> price.isFinite() && price > 0.0 } }
    if (series.size < 2) return null
    val requested = (budget / installment).toInt().coerceAtLeast(1)
    val purchases = requested.coerceAtMost(series.size)
    val invested = installment * purchases
    val units = (0 until purchases).sumOf { index ->
        val sampleIndex = if (purchases == 1) 0 else index * (series.lastIndex) / (purchases - 1)
        installment / series[sampleIndex]
    }
    val endingValue = units * series.last()
    val lumpUnits = invested / series.first()
    val lumpEndingValue = lumpUnits * series.last()
    return DcaSimulationResult(
        purchases = purchases,
        invested = invested,
        units = units,
        endingValue = endingValue,
        dcaReturnPercent = (endingValue / invested - 1.0) * 100.0,
        lumpSumReturnPercent = (lumpEndingValue / invested - 1.0) * 100.0,
    )
}
