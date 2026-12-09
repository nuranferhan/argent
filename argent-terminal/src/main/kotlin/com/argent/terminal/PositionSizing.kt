package com.argent.terminal

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

internal data class SizingInput(
    val equity: BigDecimal,
    val available: BigDecimal?,
    val riskPercent: BigDecimal,
    val entry: BigDecimal,
    val stop: BigDecimal,
    val target: BigDecimal?,
    val lotSize: BigDecimal?,
)

internal data class SizingPlan(
    val side: String,
    val quantity: BigDecimal,
    val riskBudget: BigDecimal,
    val actualRisk: BigDecimal,
    val riskPerUnit: BigDecimal,
    val notional: BigDecimal,
    val notionalPercentOfEquity: Double,
    val rewardRisk: Double?,
    val potentialReward: BigDecimal?,
    val cappedByCash: Boolean,
)

internal enum class SizingError {
    INVALID_INPUT,
    STOP_EQUALS_ENTRY,
    TARGET_WRONG_SIDE,
    QUANTITY_BELOW_LOT,
}

internal sealed interface SizingOutcome {
    data class Plan(val plan: SizingPlan) : SizingOutcome

    data class Failure(val error: SizingError) : SizingOutcome
}

internal object PositionSizing {
    private val hundred = BigDecimal(100)

    fun size(input: SizingInput): SizingOutcome {
        val valid =
            input.equity.signum() > 0 && input.riskPercent.signum() > 0 && input.riskPercent <= hundred &&
                input.entry.signum() > 0 && input.stop.signum() > 0
        if (!valid) return SizingOutcome.Failure(SizingError.INVALID_INPUT)
        val perUnit = (input.entry - input.stop).abs()
        if (perUnit.signum() == 0) return SizingOutcome.Failure(SizingError.STOP_EQUALS_ENTRY)
        val side = if (input.stop < input.entry) "BUY" else "SELL"
        input.target?.let { target ->
            val beyond = if (side == "BUY") target > input.entry else target < input.entry
            if (!beyond) return SizingOutcome.Failure(SizingError.TARGET_WRONG_SIDE)
        }
        val budget = input.equity.multiply(input.riskPercent).divide(hundred, MathContext.DECIMAL64)
        var quantity = floorToLot(budget.divide(perUnit, MathContext.DECIMAL64), input.lotSize)
        var capped = false
        input.available?.takeIf { side == "BUY" && it.signum() >= 0 }?.let { cash ->
            val affordable = floorToLot(cash.divide(input.entry, MathContext.DECIMAL64), input.lotSize)
            if (affordable < quantity) {
                quantity = affordable
                capped = true
            }
        }
        if (quantity.signum() <= 0) return SizingOutcome.Failure(SizingError.QUANTITY_BELOW_LOT)
        val notional = quantity.multiply(input.entry)
        val reward = input.target?.let { (it - input.entry).abs().multiply(quantity) }
        return SizingOutcome.Plan(
            SizingPlan(
                side = side,
                quantity = quantity.stripTrailingZeros(),
                riskBudget = budget.setScale(2, RoundingMode.HALF_UP),
                actualRisk = perUnit.multiply(quantity).setScale(2, RoundingMode.HALF_UP),
                riskPerUnit = perUnit.stripTrailingZeros(),
                notional = notional.setScale(2, RoundingMode.HALF_UP),
                notionalPercentOfEquity = notional.divide(input.equity, MathContext.DECIMAL64).toDouble() * 100.0,
                rewardRisk = input.target?.let { (it - input.entry).abs().divide(perUnit, MathContext.DECIMAL64).toDouble() },
                potentialReward = reward?.setScale(2, RoundingMode.HALF_UP),
                cappedByCash = capped,
            ),
        )
    }

    fun message(
        error: SizingError,
        english: Boolean,
    ): String =
        when (error) {
            SizingError.INVALID_INPUT -> if (english) "Enter positive equity, risk %, entry and stop values." else "Özkaynak, risk %, giriş ve stop değerleri pozitif olmalı."
            SizingError.STOP_EQUALS_ENTRY -> if (english) "Stop must differ from the entry price." else "Stop fiyatı giriş fiyatından farklı olmalı."
            SizingError.TARGET_WRONG_SIDE -> if (english) "Target must be on the profit side of the entry." else "Hedef, girişin kâr tarafında olmalı."
            SizingError.QUANTITY_BELOW_LOT -> if (english) "Risk budget is too small for one lot." else "Risk bütçesi tek bir lot için bile yetersiz."
        }

    private fun floorToLot(
        raw: BigDecimal,
        lot: BigDecimal?,
    ): BigDecimal =
        if (lot != null && lot.signum() > 0) {
            raw.divide(lot, 0, RoundingMode.DOWN).multiply(lot)
        } else {
            raw.setScale(8, RoundingMode.DOWN)
        }
}
