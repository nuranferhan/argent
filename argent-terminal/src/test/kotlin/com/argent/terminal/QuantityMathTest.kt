package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class QuantityMathTest : FunSpec({
    test("steps by lot size and never drops below one lot") {
        QuantityMath.adjust("10", "5", QuantityAction.PLUS_LOT) shouldBe "15"
        QuantityMath.adjust("3", "5", QuantityAction.MINUS_LOT) shouldBe "5"
        QuantityMath.adjust("2.5", "0.5", QuantityAction.DOUBLE) shouldBe "5"
        QuantityMath.adjust("10", "3", QuantityAction.HALF) shouldBe "3"
        QuantityMath.adjust("1", "1", QuantityAction.HALF) shouldBe "1"
    }

    test("blank or invalid input falls back to one lot, and a missing lot size to 1") {
        QuantityMath.adjust("", "5", QuantityAction.PLUS_LOT) shouldBe "5"
        QuantityMath.adjust("abc", "0.1", QuantityAction.DOUBLE) shouldBe "0.1"
        QuantityMath.adjust("4", null, QuantityAction.PLUS_LOT) shouldBe "5"
        QuantityMath.adjust("100", "1", QuantityAction.PLUS_LOT) shouldBe "101"
    }
})
