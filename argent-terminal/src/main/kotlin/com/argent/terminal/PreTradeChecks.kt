package com.argent.terminal

import com.argent.client.core.DepthLevelDto
import com.argent.client.core.OrderBookDto
import java.math.BigDecimal
import java.math.MathContext

internal data class TradeGuardSettings(
    val confirmOrders: Boolean = true,
    val maxDeviationPercent: Double = 5.0,
    val maxNotionalPercent: Double = 25.0,
    val maxSlippagePercent: Double = 1.0,
)

internal data class GuardFinding(
    val code: String,
    val turkish: String,
    val english: String,
) {
    fun text(english: Boolean) = if (english) this.english else turkish
}

internal data class PreTradeInput(
    val side: String,
    val type: String,
    val quantity: BigDecimal,
    val limitPrice: BigDecimal?,
    val stopPrice: BigDecimal?,
    val marketPrice: BigDecimal?,
    val equity: BigDecimal?,
    val book: OrderBookDto?,
)

internal data class SlippageEstimate(
    val averagePrice: BigDecimal?,
    val bestPrice: BigDecimal?,
    val slippagePercent: Double?,
    val fillableQuantity: BigDecimal,
    val coveragePercent: Double,
)

internal object PreTradeChecks {
    private val limitTypes = setOf("LIMIT", "IOC", "FOK", "STOP_LIMIT")
    private val stopTypes = setOf("STOP", "STOP_LIMIT")
    private val hundred = BigDecimal(100)

    fun referencePrice(input: PreTradeInput): BigDecimal? =
        when (input.type) {
            "STOP" -> input.stopPrice
            in limitTypes -> input.limitPrice
            else -> input.marketPrice
        } ?: input.marketPrice

    fun notional(input: PreTradeInput): BigDecimal? = referencePrice(input)?.multiply(input.quantity)

    fun slippage(
        book: OrderBookDto,
        side: String,
        quantity: BigDecimal,
    ): SlippageEstimate {
        val levels =
            (if (side == "BUY") book.asks else book.bids)
                .mapNotNull { level -> level.toPair() }
                .sortedWith(
                    if (side == "BUY") {
                        compareBy<Pair<BigDecimal, BigDecimal>> { it.first }
                    } else {
                        compareByDescending<Pair<BigDecimal, BigDecimal>> { it.first }
                    },
                )
        val best = levels.firstOrNull()?.first
        var remaining = quantity
        var cost = BigDecimal.ZERO
        var filled = BigDecimal.ZERO
        for ((price, size) in levels) {
            if (remaining.signum() <= 0) break
            val take = size.min(remaining)
            cost += price * take
            filled += take
            remaining -= take
        }
        val average = if (filled.signum() > 0) cost.divide(filled, MathContext.DECIMAL64) else null
        val percent =
            if (average != null && best != null && best.signum() > 0) {
                val diff = if (side == "BUY") average - best else best - average
                diff.divide(best, MathContext.DECIMAL64).toDouble() * 100.0
            } else {
                null
            }
        val coverage = if (quantity.signum() > 0) filled.divide(quantity, MathContext.DECIMAL64).toDouble() * 100.0 else 0.0
        return SlippageEstimate(average, best, percent, filled, coverage)
    }

    fun evaluate(
        input: PreTradeInput,
        settings: TradeGuardSettings,
    ): List<GuardFinding> =
        buildList {
            val market = input.marketPrice?.takeIf { it.signum() > 0 }
            val limit = input.limitPrice?.takeIf { it.signum() > 0 }
            if (market != null && limit != null && input.type in limitTypes) {
                val deviation = (limit - market).divide(market, MathContext.DECIMAL64).toDouble() * 100.0
                if (kotlin.math.abs(deviation) > settings.maxDeviationPercent) {
                    add(
                        GuardFinding(
                            "PRICE_DEVIATION",
                            "Limit fiyatı piyasadan ${signed(deviation)} sapıyor (eşik %${plain(settings.maxDeviationPercent)}). Fiyatı kontrol edin.",
                            "Limit price is ${signed(deviation)} away from the market (threshold ${plain(settings.maxDeviationPercent)}%). Check the price.",
                        ),
                    )
                }
            }
            val stop = input.stopPrice?.takeIf { it.signum() > 0 }
            if (market != null && stop != null && input.type in stopTypes) {
                val immediate = if (input.side == "BUY") stop <= market else stop >= market
                if (immediate) {
                    add(
                        GuardFinding(
                            "STOP_ALREADY_TRIGGERED",
                            "Stop fiyatı piyasanın yanlış tarafında; emir hemen tetiklenebilir.",
                            "The stop is on the wrong side of the market; the order may trigger immediately.",
                        ),
                    )
                }
            }
            val equity = input.equity?.takeIf { it.signum() > 0 }
            val notional = notional(input)
            if (equity != null && notional != null) {
                val share = notional.divide(equity, MathContext.DECIMAL64).toDouble() * 100.0
                if (share > settings.maxNotionalPercent) {
                    add(
                        GuardFinding(
                            "LARGE_NOTIONAL",
                            "Emir büyüklüğü özkaynağın %${plain(share)}'i (eşik %${plain(settings.maxNotionalPercent)}).",
                            "Order size is ${plain(share)}% of equity (threshold ${plain(settings.maxNotionalPercent)}%).",
                        ),
                    )
                }
            }
            val takesLiquidity = input.type == "MARKET" || ((input.type == "IOC" || input.type == "FOK") && limit != null)
            if (takesLiquidity && input.book != null) {
                val estimate = slippage(input.book, input.side, input.quantity)
                when {
                    estimate.fillableQuantity.signum() == 0 ->
                        add(
                            GuardFinding(
                                "NO_LIQUIDITY",
                                "Karşı tarafta likidite yok; emir dolmayabilir.",
                                "There is no resting liquidity on the other side; the order may not fill.",
                            ),
                        )
                    estimate.coveragePercent < 99.999 ->
                        add(
                            GuardFinding(
                                "THIN_BOOK",
                                "Defter derinliği miktarın yalnızca %${plain(estimate.coveragePercent)}'ini karşılıyor.",
                                "Book depth covers only ${plain(estimate.coveragePercent)}% of the quantity.",
                            ),
                        )
                }
                val slip = estimate.slippagePercent
                if (input.type == "MARKET" && slip != null && slip > settings.maxSlippagePercent) {
                    add(
                        GuardFinding(
                            "HIGH_SLIPPAGE",
                            "Tahmini kayma %${plain(slip)} (eşik %${plain(settings.maxSlippagePercent)}).",
                            "Estimated slippage is ${plain(slip)}% (threshold ${plain(settings.maxSlippagePercent)}%).",
                        ),
                    )
                }
            }
        }

    private fun DepthLevelDto.toPair(): Pair<BigDecimal, BigDecimal>? {
        val p = price.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return null
        val q = quantity.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return null
        return p to q
    }

    private fun plain(value: Double) = String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

    private fun signed(value: Double) = String.format(java.util.Locale.US, "%+.2f%%", value)
}
