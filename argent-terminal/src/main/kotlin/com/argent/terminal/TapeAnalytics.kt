package com.argent.terminal

import com.argent.client.core.TradeDto
import java.math.BigDecimal
import java.math.MathContext

internal enum class TapeSide { BUY, SELL, UNKNOWN }

internal data class TapeRow(
    val id: String,
    val time: Long,
    val price: BigDecimal,
    val quantity: BigDecimal,
    val side: TapeSide,
    val direction: Int,
    val large: Boolean,
)

internal data class TapeSummary(
    val trades: Int,
    val buyVolume: BigDecimal,
    val sellVolume: BigDecimal,
    val vwap: BigDecimal?,
    val high: BigDecimal?,
    val low: BigDecimal?,
    val largest: BigDecimal?,
    val tradesPerMinute: Double?,
) {
    val delta: BigDecimal get() = buyVolume - sellVolume

    val buyShare: Double?
        get() {
            val total = buyVolume + sellVolume
            return if (total.signum() == 0) null else buyVolume.divide(total, MathContext.DECIMAL64).toDouble()
        }
}

internal object TapeAnalytics {
    private const val LARGE_MIN_SAMPLE = 8

    fun aggressor(trade: TradeDto): TapeSide =
        when {
            trade.takerOrderId.isNotEmpty() && trade.takerOrderId == trade.buyOrderId -> TapeSide.BUY
            trade.takerOrderId.isNotEmpty() && trade.takerOrderId == trade.sellOrderId -> TapeSide.SELL
            else -> TapeSide.UNKNOWN
        }

    fun rows(
        trades: List<TradeDto>,
        largeMultiplier: Double = 3.0,
    ): List<TapeRow> {
        val parsed =
            trades.mapNotNull { trade ->
                val price = trade.price.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
                val quantity = trade.quantity.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
                Triple(trade, price, quantity)
            }.sortedWith(compareBy({ it.first.executedAt }, { it.first.id }))
        val average =
            if (parsed.size >= LARGE_MIN_SAMPLE) {
                parsed.fold(BigDecimal.ZERO) { sum, item -> sum + item.third }.divide(BigDecimal(parsed.size), MathContext.DECIMAL64)
            } else {
                null
            }
        var previousPrice: BigDecimal? = null
        var previousDirection = 0
        var previousSide = TapeSide.UNKNOWN
        val result = ArrayList<TapeRow>(parsed.size)
        for ((trade, price, quantity) in parsed) {
            val direction = previousPrice?.let { price.compareTo(it) } ?: 0
            val tickDirection = if (direction != 0) direction else previousDirection
            val explicit = aggressor(trade)
            val side =
                when {
                    explicit != TapeSide.UNKNOWN -> explicit
                    tickDirection > 0 -> TapeSide.BUY
                    tickDirection < 0 -> TapeSide.SELL
                    else -> previousSide
                }
            val large = average != null && quantity >= average.multiply(BigDecimal.valueOf(largeMultiplier))
            result += TapeRow(trade.id, trade.executedAt, price, quantity, side, tickDirection, large)
            previousPrice = price
            previousDirection = tickDirection
            previousSide = side
        }
        return result.asReversed().toList()
    }

    fun summary(rows: List<TapeRow>): TapeSummary {
        if (rows.isEmpty()) return TapeSummary(0, BigDecimal.ZERO, BigDecimal.ZERO, null, null, null, null, null)
        val buy = rows.filter { it.side == TapeSide.BUY }.fold(BigDecimal.ZERO) { sum, row -> sum + row.quantity }
        val sell = rows.filter { it.side == TapeSide.SELL }.fold(BigDecimal.ZERO) { sum, row -> sum + row.quantity }
        val volume = rows.fold(BigDecimal.ZERO) { sum, row -> sum + row.quantity }
        val value = rows.fold(BigDecimal.ZERO) { sum, row -> sum + row.price * row.quantity }
        val newest = rows.maxOf { it.time }
        val oldest = rows.minOf { it.time }
        val spanMinutes = (newest - oldest) / 60_000.0
        return TapeSummary(
            trades = rows.size,
            buyVolume = buy,
            sellVolume = sell,
            vwap = value.divide(volume, MathContext.DECIMAL64),
            high = rows.maxOf { it.price },
            low = rows.minOf { it.price },
            largest = rows.maxOf { it.quantity },
            tradesPerMinute = if (oldest > 0 && spanMinutes > 0.0) rows.size / spanMinutes else null,
        )
    }
}
