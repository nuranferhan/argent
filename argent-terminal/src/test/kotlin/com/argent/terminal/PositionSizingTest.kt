package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.math.BigDecimal

class PositionSizingTest : FunSpec({
    fun input(
        equity: String = "10000",
        risk: String = "1",
        entry: String = "100",
        stop: String = "95",
        target: String? = null,
        lot: String? = "1",
        available: String? = null,
    ) = SizingInput(
        BigDecimal(equity),
        available?.let(::BigDecimal),
        BigDecimal(risk),
        BigDecimal(entry),
        BigDecimal(stop),
        target?.let(::BigDecimal),
        lot?.let(::BigDecimal),
    )

    fun plan(input: SizingInput) = (PositionSizing.size(input) as SizingOutcome.Plan).plan

    test("long position sizes the quantity so the stop loses exactly the risk budget") {
        val result = plan(input())
        result.side shouldBe "BUY"
        result.quantity.toPlainString() shouldBe "20"
        result.riskBudget.toPlainString() shouldBe "100.00"
        result.actualRisk.toPlainString() shouldBe "100.00"
        result.notional.toPlainString() shouldBe "2000.00"
        result.notionalPercentOfEquity shouldBe 20.0
    }

    test("quantity is floored to the lot size") {
        plan(input(lot = "5", risk = "1.1", stop = "95")).quantity.toPlainString() shouldBe "20"
        plan(input(lot = "0.01", entry = "3", stop = "2", risk = "1")).quantity.toPlainString() shouldBe "100"
    }

    test("reward to risk uses the target distance") {
        val result = plan(input(target = "110"))
        result.rewardRisk shouldBe 2.0
        result.potentialReward?.toPlainString() shouldBe "200.00"
    }

    test("buying power caps the quantity") {
        val result = plan(input(available = "500"))
        result.quantity.toPlainString() shouldBe "5"
        result.cappedByCash shouldBe true
    }

    test("a stop above the entry describes a sell setup") {
        plan(input(entry = "100", stop = "105", target = "90")).side shouldBe "SELL"
    }

    test("invalid setups are reported") {
        (PositionSizing.size(input(stop = "100")) as SizingOutcome.Failure).error shouldBe SizingError.STOP_EQUALS_ENTRY
        (PositionSizing.size(input(equity = "0")) as SizingOutcome.Failure).error shouldBe SizingError.INVALID_INPUT
        (PositionSizing.size(input(risk = "0")) as SizingOutcome.Failure).error shouldBe SizingError.INVALID_INPUT
        (PositionSizing.size(input(risk = "101")) as SizingOutcome.Failure).error shouldBe SizingError.INVALID_INPUT
        (PositionSizing.size(input(target = "90")) as SizingOutcome.Failure).error shouldBe SizingError.TARGET_WRONG_SIDE
        (PositionSizing.size(input(equity = "100", risk = "1", stop = "50", lot = "10")) as SizingOutcome.Failure).error shouldBe
            SizingError.QUANTITY_BELOW_LOT
    }

    test("every error has a message in both languages") {
        SizingError.entries.forEach {
            PositionSizing.message(it, true).isNotBlank() shouldBe true
            PositionSizing.message(it, false).isNotBlank() shouldBe true
        }
    }
})
