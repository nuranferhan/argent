package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

class TerminalLayoutsTest : FunSpec({
    val wide = TerminalLayout("Wide chart", 300f, 2, showWatchlist = false, showTicket = true, candleMode = true, timeframeSeconds = 300)

    test("layouts survive a save and load round trip") {
        val parsed = TerminalLayouts.parse(TerminalLayouts.serialize(listOf(wide, TerminalLayout("Default"))))
        parsed shouldHaveSize 2
        parsed[0] shouldBe wide
        parsed[1].name shouldBe "Default"
    }

    test("names are cleaned of tabs, newlines and extra spaces, and capped") {
        TerminalLayouts.sanitizeName("  a\tb\n  c  ") shouldBe "a b c"
        TerminalLayouts.sanitizeName("x".repeat(100)).length shouldBe TerminalLayouts.MAX_NAME
    }

    test("broken lines are ignored and out-of-range values are clamped") {
        val raw = "broken line\nName\t9999\t99\t1\t1\t0\t60\n\t100\t1\t1\t1\t0\t60\nBad\tabc\t1\t1\t1\t0\t60"
        val parsed = TerminalLayouts.parse(raw)
        parsed shouldHaveSize 1
        parsed[0].dockHeightDp shouldBe 700f
        parsed[0].bottomTab shouldBe 6
    }

    test("saving under an existing name replaces it, ignoring case") {
        val updated = TerminalLayouts.upsert(listOf(wide), wide.copy(name = "wide chart", dockHeightDp = 250f))
        updated shouldHaveSize 1
        updated[0].dockHeightDp shouldBe 250f
    }

    test("the oldest layout drops when the list is full") {
        var list = emptyList<TerminalLayout>()
        (1..TerminalLayouts.MAX_LAYOUTS + 2).forEach { list = TerminalLayouts.upsert(list, TerminalLayout("L$it")) }
        list shouldHaveSize TerminalLayouts.MAX_LAYOUTS
        list.first().name shouldBe "L3"
    }

    test("removing is case-insensitive") {
        TerminalLayouts.remove(listOf(wide), "WIDE CHART") shouldHaveSize 0
    }

    test("a blank name is never saved") {
        TerminalLayouts.upsert(emptyList(), TerminalLayout("   ")) shouldHaveSize 0
    }
})
