package com.argent.gateway.mm

import java.math.BigDecimal
import java.math.RoundingMode

/** Pure price/quantity maths for the simulated order-book liquidity (kept free of services so it is unit-testable). */
internal object LadderMath {
    /** Distance of the first level from the last price, and of each further level (fractions: 0.0006 = 6 bp). */
    val FIRST_LEVEL_OFFSET: BigDecimal = BigDecimal("0.0006")
    val LEVEL_STEP: BigDecimal = BigDecimal("0.0007")

    fun roundToTick(
        price: BigDecimal,
        tick: BigDecimal,
        mode: RoundingMode,
        scale: Int,
    ): BigDecimal = price.divide(tick, 0, mode).multiply(tick).setScale(scale, RoundingMode.HALF_UP)

    /**
     * Strictly monotone ladder around [last]: bids go down from the last price, asks go up, and neighbouring
     * levels are always at least one [tick] apart even for low-priced instruments.
     */
    fun ladder(
        last: BigDecimal,
        buy: Boolean,
        levels: Int,
        tick: BigDecimal,
        scale: Int,
    ): List<BigDecimal> {
        val out = ArrayList<BigDecimal>(levels)
        for (level in 0 until levels) {
            val offset = FIRST_LEVEL_OFFSET + LEVEL_STEP.multiply(BigDecimal(level))
            val raw = if (buy) last.multiply(BigDecimal.ONE - offset) else last.multiply(BigDecimal.ONE + offset)
            var price = roundToTick(raw, tick, if (buy) RoundingMode.FLOOR else RoundingMode.CEILING, scale)
            val previous = out.lastOrNull()
            if (previous != null) {
                price = if (buy) price.min(previous - tick) else price.max(previous + tick)
            }
            if (buy && price < tick) break
            out.add(price)
        }
        return out
    }

    /** Floors [quantity] to a multiple of [lot] with [scale] decimals. */
    fun alignToLot(
        quantity: BigDecimal,
        lot: BigDecimal,
        scale: Int,
    ): BigDecimal = quantity.divide(lot, 0, RoundingMode.DOWN).multiply(lot).setScale(scale, RoundingMode.DOWN)
}
