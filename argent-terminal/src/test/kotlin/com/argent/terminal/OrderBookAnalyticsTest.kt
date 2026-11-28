package com.argent.terminal

import com.argent.client.core.DepthLevelDto
import com.argent.client.core.OrderBookDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe

class OrderBookAnalyticsTest : FunSpec({
    fun level(
        price: String,
        quantity: String,
    ) = DepthLevelDto(price, quantity, 1)

    test("bids rank highest price first with running totals") {
        val ranked = OrderBookAnalytics.ranked(listOf(level("99", "2"), level("101", "1"), level("100", "3")), descending = true)
        ranked.map { it.price } shouldBe listOf("101", "100", "99")
        ranked.map { it.cumulative } shouldBe listOf(1.0, 4.0, 6.0)
    }

    test("asks rank lowest price first and bad sizes add nothing") {
        val ranked = OrderBookAnalytics.ranked(listOf(level("102", "x"), level("101", "2")), descending = false)
        ranked.map { it.price } shouldBe listOf("101", "102")
        ranked.map { it.cumulative } shouldBe listOf(2.0, 2.0)
    }

    test("stats compute spread, mid, percent and imbalance") {
        val book =
            OrderBookDto(
                symbol = "X",
                bids = listOf(level("99", "3")),
                asks = listOf(level("101", "1")),
                bestBid = "99",
                bestAsk = "101",
            )
        val stats = OrderBookAnalytics.stats(book)
        stats.spread?.toPlainString() shouldBe "2"
        OrderBookAnalytics.formatMid(stats.mid) shouldBe "100"
        stats.spreadPercent!! shouldBe (2.0 plusOrMinus 1e-9)
        stats.bidShare!! shouldBe (0.75 plusOrMinus 1e-9)
    }

    test("empty book has no stats") {
        val stats = OrderBookAnalytics.stats(OrderBookDto("X"))
        stats.spread shouldBe null
        stats.spreadPercent shouldBe null
        stats.bidShare shouldBe null
        OrderBookAnalytics.formatPercent(null) shouldBe "—"
    }

    test("sizes are abbreviated") {
        OrderBookAnalytics.formatSize(1_500_000.0) shouldBe "1.50M"
        OrderBookAnalytics.formatSize(12_500.0) shouldBe "12.5K"
        OrderBookAnalytics.formatSize(2.5) shouldBe "2.5"
        OrderBookAnalytics.formatSize(0.0) shouldBe "0"
    }
})
