package com.argent.terminal

import com.argent.client.core.BalanceDto
import com.argent.client.core.PositionDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import kotlin.math.abs

class PortfolioAllocationTest : FunSpec({
    fun position(
        symbol: String,
        quantity: String,
        avg: String = "1",
    ) = PositionDto("u", symbol, quantity, avg, "0")

    fun balance(
        asset: String,
        available: String,
        held: String = "0",
    ) = BalanceDto("u", asset, available, held)

    val quotes = mapOf("THYAO" to "TRY", "BTCUSDT" to "USDT", "XYZ" to "ABC")
    val rates = mapOf("TRY" to "0.03")

    test("values positions and cash in USD and sorts by size") {
        val result =
            PortfolioAllocation.compute(
                positions = listOf(position("THYAO", "10"), position("BTCUSDT", "0.1")),
                balances = listOf(balance("USDT", "900", "100"), balance("TRY", "500"), balance("BTC", "1")),
                quoteBySymbol = quotes,
                markBySymbol = mapOf("THYAO" to 110.0, "BTCUSDT" to 50_000.0),
                usdPerQuote = rates,
                cashLabel = "Cash",
                otherLabel = "Other",
            )
        result.slices.map { it.label } shouldBe listOf("BTCUSDT", "Cash", "THYAO")
        (abs(result.totalUsd - 6048.0) < 1e-6) shouldBe true
        (abs(result.slices.sumOf { it.percent } - 100.0) < 1e-6) shouldBe true
    }

    test("positions without a USD rate are skipped and reported") {
        val result =
            PortfolioAllocation.compute(
                positions = listOf(position("XYZ", "5"), position("BTCUSDT", "1")),
                balances = emptyList(),
                quoteBySymbol = quotes,
                markBySymbol = mapOf("BTCUSDT" to 100.0),
                usdPerQuote = rates,
                cashLabel = "Cash",
                otherLabel = "Other",
            )
        result.skipped shouldContain "XYZ"
        result.slices.map { it.label } shouldBe listOf("BTCUSDT")
    }

    test("small slices are folded into one other slice") {
        val many = (1..5).map { position("S$it", "1", "${it * 10}") }
        val result =
            PortfolioAllocation.compute(
                positions = many,
                balances = emptyList(),
                quoteBySymbol = many.associate { it.symbol to "USD" },
                markBySymbol = emptyMap(),
                usdPerQuote = emptyMap(),
                cashLabel = "Cash",
                otherLabel = "Other",
                maxSlices = 3,
            )
        result.slices.map { it.label } shouldBe listOf("S5", "S4", "Other")
    }

    test("empty portfolio gives no slices") {
        PortfolioAllocation.compute(emptyList(), emptyList(), emptyMap(), emptyMap(), emptyMap(), "Cash", "Other")
            .slices.isEmpty() shouldBe true
    }
})
