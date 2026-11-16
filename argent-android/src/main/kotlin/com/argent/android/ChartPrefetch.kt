package com.argent.android

import com.argent.client.core.ArgentApi
import com.argent.client.core.history
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Drops observations that cannot belong to the series: a price more than 2.5x away from the median is a stray
 * value from another symbol or a bad feed tick. It is a safety net; the chart data itself is kept per symbol.
 */
internal fun List<ChartTick>.withoutOutliers(): List<ChartTick> {
    if (size < 8) return this
    val sorted = map { it.p }.sorted()
    val median = sorted[sorted.size / 2]
    if (!(median > 0f)) return this
    val low = median / 2.5f
    val high = median * 2.5f
    return filter { it.p in low..high }
}

/** Server price history of one symbol as clean, time-ordered chart observations. */
internal suspend fun fetchChartTicks(api: ArgentApi, symbol: String, max: Int): List<ChartTick> =
    api.history(symbol)
        .filter { it.symbol.isBlank() || it.symbol == symbol }
        .mapNotNull { h -> h.price.toFloatOrNull()?.takeIf(Float::isFinite)?.let { ChartTick(h.timestamp, it) } }
        .filter { it.t > 0 }
        .sortedBy { it.t }
        .distinctBy { it.t }
        .takeLast(max)
        .withoutOutliers()

/** Loads the history of likely-next symbols into [ChartCache] in the background, two requests at a time. */
internal object ChartPrefetch {
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val gate = Semaphore(2)

    suspend fun history(api: ArgentApi, symbol: String, max: Int) {
        if (ChartCache.get(symbol).size >= 2) return
        if (!inFlight.add(symbol)) return
        try {
            gate.withPermit {
                val ticks = runCatching { fetchChartTicks(api, symbol, max) }.getOrNull().orEmpty()
                if (ticks.size >= 2 && ChartCache.get(symbol).size < 2) ChartCache.put(symbol, ticks)
            }
        } finally {
            inFlight.remove(symbol)
        }
    }
}
