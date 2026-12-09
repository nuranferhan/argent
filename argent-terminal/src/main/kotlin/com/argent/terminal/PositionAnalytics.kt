package com.argent.terminal

import com.argent.client.core.OrderDto
import com.argent.client.core.PositionDto
import com.argent.client.core.TickerDto
import java.math.BigDecimal
import java.math.MathContext

internal data class PositionRow(
    val symbol: String,
    val quoteAsset: String,
    val quantity: BigDecimal,
    val averageEntry: BigDecimal,
    val mark: BigDecimal?,
    val costBasis: BigDecimal,
    val marketValue: BigDecimal?,
    val unrealized: BigDecimal?,
    val unrealizedPercent: Double?,
    val realized: BigDecimal,
    val weightPercent: Double?,
) {
    val isLong: Boolean get() = quantity.signum() > 0
    val closeSide: String get() = if (isLong) "SELL" else "BUY"
    val closeQuantity: BigDecimal get() = quantity.abs()
}

internal data class PositionTotals(
    val quoteAsset: String,
    val marketValue: BigDecimal,
    val costBasis: BigDecimal,
    val unrealized: BigDecimal,
    val realized: BigDecimal,
    val complete: Boolean,
) {
    val unrealizedPercent: Double?
        get() = if (costBasis.signum() == 0) null else unrealized.divide(costBasis, MathContext.DECIMAL64).toDouble() * 100.0
}

internal object PositionAnalytics {
    fun rows(
        positions: List<PositionDto>,
        tickers: Map<String, TickerDto>,
        quoteOf: (String) -> String?,
    ): List<PositionRow> {
        val drafts =
            positions.mapNotNull { position ->
                val quantity = position.quantity.toBigDecimalOrNull()?.takeIf { it.signum() != 0 } ?: return@mapNotNull null
                val average = position.avgEntryPrice.toBigDecimalOrNull() ?: return@mapNotNull null
                val mark = tickers[position.symbol]?.price?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
                val cost = (average * quantity).abs()
                val value = mark?.let { (it * quantity).abs() }
                val unrealized = mark?.let { (it - average) * quantity }
                Draft(
                    symbol = position.symbol,
                    quote = quoteOf(position.symbol) ?: "?",
                    quantity = quantity,
                    average = average,
                    mark = mark,
                    cost = cost,
                    value = value,
                    unrealized = unrealized,
                    realized = position.realizedPnl.toBigDecimalOrNull() ?: BigDecimal.ZERO,
                )
            }
        val grossByQuote =
            drafts.groupBy { it.quote }.mapValues { (_, items) -> items.fold(BigDecimal.ZERO) { sum, item -> sum + (item.value ?: item.cost) } }
        return drafts
            .map { draft ->
                val gross = grossByQuote[draft.quote] ?: BigDecimal.ZERO
                val weight =
                    if (gross.signum() == 0) null else ((draft.value ?: draft.cost).divide(gross, MathContext.DECIMAL64).toDouble() * 100.0)
                PositionRow(
                    symbol = draft.symbol,
                    quoteAsset = draft.quote,
                    quantity = draft.quantity,
                    averageEntry = draft.average,
                    mark = draft.mark,
                    costBasis = draft.cost,
                    marketValue = draft.value,
                    unrealized = draft.unrealized,
                    unrealizedPercent =
                        if (draft.unrealized == null || draft.cost.signum() == 0) {
                            null
                        } else {
                            draft.unrealized.divide(draft.cost, MathContext.DECIMAL64).toDouble() * 100.0
                        },
                    realized = draft.realized,
                    weightPercent = weight,
                )
            }
            .sortedWith(compareByDescending<PositionRow> { (it.marketValue ?: it.costBasis) }.thenBy { it.symbol })
    }

    fun totals(rows: List<PositionRow>): List<PositionTotals> =
        rows.groupBy { it.quoteAsset }.map { (quote, items) ->
            PositionTotals(
                quoteAsset = quote,
                marketValue = items.fold(BigDecimal.ZERO) { sum, row -> sum + (row.marketValue ?: row.costBasis) },
                costBasis = items.fold(BigDecimal.ZERO) { sum, row -> sum + row.costBasis },
                unrealized = items.fold(BigDecimal.ZERO) { sum, row -> sum + (row.unrealized ?: BigDecimal.ZERO) },
                realized = items.fold(BigDecimal.ZERO) { sum, row -> sum + row.realized },
                complete = items.all { it.mark != null },
            )
        }.sortedBy { it.quoteAsset }

    fun format(
        value: BigDecimal?,
        scale: Int = 2,
    ): String = value?.setScale(scale, java.math.RoundingMode.HALF_UP)?.toPlainString() ?: "—"

    fun formatPercent(value: Double?): String =
        if (value == null || !value.isFinite()) "—" else String.format(java.util.Locale.US, "%+.2f%%", value)

    private data class Draft(
        val symbol: String,
        val quote: String,
        val quantity: BigDecimal,
        val average: BigDecimal,
        val mark: BigDecimal?,
        val cost: BigDecimal,
        val value: BigDecimal?,
        val unrealized: BigDecimal?,
        val realized: BigDecimal,
    )
}

internal object OrderSelection {
    private val cancellableStatuses = setOf("ACCEPTED", "PARTIALLY_FILLED")

    fun cancellable(
        orders: List<OrderDto>,
        symbol: String?,
    ): List<OrderDto> =
        orders.filter { order ->
            order.status in cancellableStatuses &&
                (order.remainingQuantity.toBigDecimalOrNull()?.signum() ?: 0) > 0 &&
                (symbol == null || order.symbol.equals(symbol, ignoreCase = true))
        }
}
