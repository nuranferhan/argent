package com.argent.terminal

import com.argent.client.core.DepthLevelDto
import com.argent.client.core.OrderBookDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.math.BigDecimal

class PreTradeChecksTest : FunSpec({
    fun level(
        price: String,
        quantity: String,
    ) = DepthLevelDto(price, quantity, 1)

    val book =
        OrderBookDto(
            "X",
            bids = listOf(level("99", "5"), level("98", "10")),
            asks = listOf(level("101", "5"), level("102", "10"), level("110", "100")),
            bestBid = "99",
            bestAsk = "101",
        )

    fun input(
        side: String = "BUY",
        type: String = "LIMIT",
        quantity: String = "1",
        limit: String? = null,
        stop: String? = null,
        market: String? = "100",
        equity: String? = "100000",
        book: OrderBookDto? = null,
    ) = PreTradeInput(side, type, BigDecimal(quantity), limit?.let(::BigDecimal), stop?.let(::BigDecimal), market?.let(::BigDecimal), equity?.let(::BigDecimal), book)

    val settings = TradeGuardSettings()

    fun codes(input: PreTradeInput) = PreTradeChecks.evaluate(input, settings).map { it.code }

    test("a sane limit order raises nothing") {
        codes(input(limit = "101")) shouldBe emptyList()
    }

    test("a limit price far from the market is flagged in either direction") {
        codes(input(limit = "1000")) shouldBe listOf("PRICE_DEVIATION")
        codes(input(side = "SELL", limit = "10")) shouldBe listOf("PRICE_DEVIATION")
    }

    test("deviation threshold is configurable") {
        PreTradeChecks.evaluate(input(limit = "103"), settings.copy(maxDeviationPercent = 2.0)).map { it.code } shouldBe listOf("PRICE_DEVIATION")
    }

    test("a stop on the wrong side of the market would trigger at once") {
        codes(input(type = "STOP", side = "SELL", stop = "105")) shouldBe listOf("STOP_ALREADY_TRIGGERED")
        codes(input(type = "STOP", side = "BUY", stop = "95")) shouldBe listOf("STOP_ALREADY_TRIGGERED")
        codes(input(type = "STOP", side = "SELL", stop = "95")) shouldBe emptyList()
        codes(input(type = "STOP", side = "BUY", stop = "105")) shouldBe emptyList()
    }

    test("an oversized order is flagged against equity") {
        codes(input(quantity = "500", limit = "100", equity = "100000")) shouldBe listOf("LARGE_NOTIONAL")
        codes(input(quantity = "500", limit = "100", equity = null)) shouldBe emptyList()
    }

    test("market orders walk the book to estimate slippage") {
        val estimate = PreTradeChecks.slippage(book, "BUY", BigDecimal("10"))
        estimate.fillableQuantity.toPlainString() shouldBe "10"
        estimate.bestPrice?.toPlainString() shouldBe "101"
        estimate.averagePrice?.toPlainString() shouldBe "101.5"
        estimate.coveragePercent shouldBe 100.0
        val sell = PreTradeChecks.slippage(book, "SELL", BigDecimal("15"))
        sell.averagePrice?.toPlainString() shouldBe "98.33333333333333"
    }

    test("high slippage and thin books are flagged for market orders") {
        codes(input(type = "MARKET", quantity = "100", book = book, equity = null)) shouldBe listOf("HIGH_SLIPPAGE")
        codes(input(type = "MARKET", quantity = "500", book = book, equity = null)) shouldBe listOf("THIN_BOOK", "HIGH_SLIPPAGE")
        codes(input(type = "MARKET", quantity = "1", book = book, equity = null)) shouldBe emptyList()
    }

    test("an empty opposite side means no liquidity") {
        codes(input(type = "MARKET", book = OrderBookDto("X"), equity = null)) shouldBe listOf("NO_LIQUIDITY")
    }

    test("notional uses the price that applies to the order type") {
        PreTradeChecks.notional(input(limit = "50", quantity = "2"))?.toPlainString() shouldBe "100"
        PreTradeChecks.notional(input(type = "MARKET", quantity = "3"))?.toPlainString() shouldBe "300"
        PreTradeChecks.notional(input(type = "STOP", stop = "90", quantity = "2"))?.toPlainString() shouldBe "180"
    }

    test("findings render in both languages") {
        val finding = PreTradeChecks.evaluate(input(limit = "1000"), settings).single()
        finding.text(false).contains("sapıyor") shouldBe true
        finding.text(true).contains("away") shouldBe true
    }
})
