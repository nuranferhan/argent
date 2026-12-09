package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class RecentSymbolsTest : FunSpec({
    test("newest symbol goes first and duplicates move to the front") {
        RecentSymbols.push(listOf("A", "B", "C"), "C") shouldBe listOf("C", "A", "B")
        RecentSymbols.push(listOf("A", "B"), "c") shouldBe listOf("c", "A", "B")
    }

    test("the list is capped") {
        var list = emptyList<String>()
        (1..RecentSymbols.MAX + 3).forEach { list = RecentSymbols.push(list, "S$it") }
        list.size shouldBe RecentSymbols.MAX
        list.first() shouldBe "S${RecentSymbols.MAX + 3}"
    }

    test("blank symbols are ignored") {
        RecentSymbols.push(listOf("A"), "  ") shouldBe listOf("A")
    }

    test("round trip through the stored text") {
        RecentSymbols.parse(RecentSymbols.serialize(listOf("X", "Y"))) shouldBe listOf("X", "Y")
        RecentSymbols.parse(null) shouldBe emptyList()
        RecentSymbols.parse("A,,A, B ") shouldBe listOf("A", "B")
    }
})
