package com.argent.terminal

import java.math.BigDecimal
import java.math.RoundingMode

internal enum class QuantityAction { PLUS_LOT, MINUS_LOT, DOUBLE, HALF }

/** Quick quantity steps for the order ticket; pure so it can be unit-tested. */
internal object QuantityMath {
    private val two = BigDecimal(2)

    private fun decimal(raw: String?): BigDecimal? =
        raw?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { BigDecimal(it) }.getOrNull() }

    /** The result is always positive and stays a lot-size multiple where possible. */
    fun adjust(
        quantity: String,
        lotSize: String?,
        action: QuantityAction,
    ): String {
        val lot = decimal(lotSize)?.takeIf { it.signum() > 0 } ?: BigDecimal.ONE
        val current = decimal(quantity)?.takeIf { it.signum() > 0 }
        val result =
            if (current == null) {
                lot
            } else {
                when (action) {
                    QuantityAction.PLUS_LOT -> current + lot
                    QuantityAction.MINUS_LOT -> (current - lot).max(lot)
                    QuantityAction.DOUBLE -> current.multiply(two)
                    QuantityAction.HALF -> {
                        val steps = current.divide(two).divide(lot, 0, RoundingMode.DOWN)
                        steps.multiply(lot).max(lot)
                    }
                }
            }
        return result.stripTrailingZeros().toPlainString()
    }
}
