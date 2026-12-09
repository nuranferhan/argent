package com.argent.terminal

internal data class TickPoint(val timestamp: Long, val price: Float)

internal data class Candle(
    val openTime: Long,
    val open: Float,
    val high: Float,
    val low: Float,
    val close: Float,
    val ticks: Int,
) {
    val bullish: Boolean get() = close >= open
}

internal object CandleAggregator {
    val timeframes: List<Int> = listOf(15, 60, 300, 900, 3600)

    fun aggregate(
        ticks: List<TickPoint>,
        intervalSeconds: Int,
    ): List<Candle> {
        require(intervalSeconds > 0) { "intervalSeconds must be positive" }
        val interval = intervalSeconds * 1000L
        val ordered = ticks.filter { it.timestamp > 0 && it.price.isFinite() && it.price > 0f }.sortedBy { it.timestamp }
        if (ordered.isEmpty()) return emptyList()
        val candles = ArrayList<Candle>()
        var bucket = Long.MIN_VALUE
        var open = 0f
        var high = 0f
        var low = 0f
        var close = 0f
        var count = 0
        for (tick in ordered) {
            val tickBucket = Math.floorDiv(tick.timestamp, interval) * interval
            if (tickBucket != bucket) {
                if (count > 0) candles += Candle(bucket, open, high, low, close, count)
                bucket = tickBucket
                open = tick.price
                high = tick.price
                low = tick.price
                count = 0
            }
            high = maxOf(high, tick.price)
            low = minOf(low, tick.price)
            close = tick.price
            count++
        }
        if (count > 0) candles += Candle(bucket, open, high, low, close, count)
        return candles
    }

    fun heikinAshi(candles: List<Candle>): List<Candle> {
        val result = ArrayList<Candle>(candles.size)
        for (candle in candles) {
            val close = (candle.open + candle.high + candle.low + candle.close) / 4f
            val previous = result.lastOrNull()
            val open = if (previous == null) (candle.open + candle.close) / 2f else (previous.open + previous.close) / 2f
            result += Candle(candle.openTime, open, maxOf(candle.high, open, close), minOf(candle.low, open, close), close, candle.ticks)
        }
        return result
    }

    fun closes(candles: List<Candle>): List<Float> = candles.map { it.close }

    fun truncate(
        candles: List<Candle>,
        limit: Int,
    ): List<Candle> = if (candles.size <= limit) candles else candles.subList(candles.size - limit, candles.size)
}
