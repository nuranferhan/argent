package com.argent.terminal

import com.argent.client.core.DepthLevelDto
import com.argent.client.core.OrderBookDto
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale

/** One displayed order-book row; [cumulative] is the resting size from the best price down to this row. */
internal data class BookLevel(
    val price: String,
    val quantity: String,
    val orderCount: Int,
    val cumulative: Double,
)

/** Headline order-book numbers shown between the bid and ask ladders. */
internal data class BookStats(
    val spread: BigDecimal?,
    val spreadPercent: Double?,
    val mid: BigDecimal?,
    val bidVolume: Double,
    val askVolume: Double,
) {
    /** Share of resting size on the bid side (0..1); null when both sides are empty. */
    val bidShare: Double?
        get() {
            val total = bidVolume + askVolume
            return if (total <= 0.0) null else bidVolume / total
        }
}

/** Pure order-book maths, kept free of UI types so it can be unit-tested. */
internal object OrderBookAnalytics {
    /** Sorts best price first (bids descending, asks ascending) and adds running totals. */
    fun ranked(
        levels: List<DepthLevelDto>,
        descending: Boolean,
    ): List<BookLevel> {
        val byPrice = compareBy<DepthLevelDto> { it.price.toBigDecimalOrNull() ?: BigDecimal.ZERO }
        val sorted = levels.sortedWith(if (descending) byPrice.reversed() else byPrice)
        var running = 0.0
        return sorted.map { level ->
            val size = level.quantity.toDoubleOrNull()
            if (size != null && size.isFinite() && size > 0.0) running += size
            BookLevel(level.price, level.quantity, level.orderCount, running)
        }
    }

    fun stats(
        book: OrderBookDto,
        depth: Int = 10,
    ): BookStats {
        val bid = book.bestBid?.toBigDecimalOrNull()
        val ask = book.bestAsk?.toBigDecimalOrNull()
        val spread = if (bid != null && ask != null) ask - bid else null
        val mid =
            if (bid != null && ask != null) {
                (bid + ask).divide(BigDecimal(2), MathContext.DECIMAL64)
                    .setScale(maxOf(bid.scale(), ask.scale()) + 1, RoundingMode.HALF_UP)
            } else {
                null
            }
        val percent =
            if (spread != null && mid != null && mid.signum() > 0) {
                spread.divide(mid, MathContext.DECIMAL64).toDouble() * 100.0
            } else {
                null
            }
        return BookStats(
            spread = spread,
            spreadPercent = percent,
            mid = mid,
            bidVolume = ranked(book.bids, descending = true).take(depth).lastOrNull()?.cumulative ?: 0.0,
            askVolume = ranked(book.asks, descending = false).take(depth).lastOrNull()?.cumulative ?: 0.0,
        )
    }

    fun formatPercent(value: Double?): String = if (value == null) "—" else String.format(Locale.US, "%.3f%%", value)

    fun formatMid(value: BigDecimal?): String = value?.stripTrailingZeros()?.toPlainString() ?: "—"

    /** Compact size such as 1.2K / 3.4M so wide quantities never overflow the ladder column. */
    fun formatSize(value: Double): String =
        when {
            !value.isFinite() -> "—"
            value >= 1_000_000_000.0 -> String.format(Locale.US, "%.2fB", value / 1_000_000_000.0)
            value >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
            value >= 10_000.0 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
            value >= 1.0 -> String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
            else -> String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.').ifEmpty { "0" }
        }
}
