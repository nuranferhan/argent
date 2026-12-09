package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class WatchlistSortTest : FunSpec({
    val changes = mapOf("AAA" to 2.0, "BBB" to -3.0, "CCC" to null, "DDD" to 5.0)
    val symbols = listOf("CCC", "AAA", "DDD", "BBB")

    fun sorted(mode: WatchlistSort) = WatchlistSupport.sort(symbols, mode, { it }, { changes[it] })

    test("default keeps the original order") {
        sorted(WatchlistSort.DEFAULT) shouldBe symbols
    }

    test("gainers first, missing values last") {
        sorted(WatchlistSort.GAINERS) shouldBe listOf("DDD", "AAA", "BBB", "CCC")
    }

    test("losers first, missing values last") {
        sorted(WatchlistSort.LOSERS) shouldBe listOf("BBB", "AAA", "DDD", "CCC")
    }

    test("symbol order ignores case and Turkish diacritics") {
        WatchlistSupport.sort(listOf("şeker", "Zeta", "alfa"), WatchlistSort.SYMBOL, { it }, { null }) shouldBe listOf("alfa", "şeker", "Zeta")
    }

    test("next cycles through every mode and wraps around") {
        var mode = WatchlistSort.DEFAULT
        val seen = mutableListOf<WatchlistSort>()
        repeat(WatchlistSort.values().size) {
            seen += mode
            mode = mode.next()
        }
        seen.distinct().size shouldBe WatchlistSort.values().size
        mode shouldBe WatchlistSort.DEFAULT
    }
})
