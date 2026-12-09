package com.argent.terminal

import com.argent.client.core.OrderDto
import com.argent.client.core.PositionDto
import com.argent.client.core.TickerDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class PositionAnalyticsTest : FunSpec({
    fun position(
        symbol: String,
        quantity: String,
        average: String,
        realized: String = "0",
    ) = PositionDto("u", symbol, quantity, average, realized)

    fun ticker(
        symbol: String,
        price: String,
    ) = TickerDto(symbol, price)

    val quotes = mapOf("THYAO" to "TRY", "ASELS" to "TRY", "BTCUSDT" to "USDT")

    test("unrealized pnl, percent and weights are computed per quote asset") {
        val rows =
            PositionAnalytics.rows(
                listOf(position("THYAO", "10", "100"), position("ASELS", "5", "200"), position("BTCUSDT", "1", "50000")),
                mapOf("THYAO" to ticker("THYAO", "110"), "ASELS" to ticker("ASELS", "180"), "BTCUSDT" to ticker("BTCUSDT", "55000")),
                quotes::get,
            )
        val thy = rows.first { it.symbol == "THYAO" }
        thy.unrealized?.toPlainString() shouldBe "100"
        thy.unrealizedPercent shouldBe 10.0
        thy.marketValue?.toPlainString() shouldBe "1100"
        thy.weightPercent!! shouldBe (1100.0 / 2000.0 * 100.0)
        rows.first { it.symbol == "ASELS" }.unrealized?.toPlainString() shouldBe "-100"
        rows.first { it.symbol == "BTCUSDT" }.weightPercent shouldBe 100.0
        rows.first().symbol shouldBe "BTCUSDT"
    }

    test("positions without a live price fall back to cost and are flagged incomplete") {
        val rows = PositionAnalytics.rows(listOf(position("THYAO", "10", "100")), emptyMap(), quotes::get)
        rows.single().mark shouldBe null
        rows.single().unrealized shouldBe null
        PositionAnalytics.totals(rows).single().complete shouldBe false
        PositionAnalytics.totals(rows).single().marketValue.toPlainString() shouldBe "1000"
    }

    test("flat and malformed positions are dropped") {
        PositionAnalytics.rows(
            listOf(position("THYAO", "0", "100"), position("ASELS", "x", "1"), position("BTCUSDT", "1", "y")),
            emptyMap(),
            quotes::get,
        ).isEmpty() shouldBe true
    }

    test("totals group by quote asset and sum realized pnl") {
        val rows =
            PositionAnalytics.rows(
                listOf(position("THYAO", "10", "100", "5"), position("ASELS", "5", "200", "7"), position("BTCUSDT", "1", "50000", "1")),
                mapOf("THYAO" to ticker("THYAO", "110"), "ASELS" to ticker("ASELS", "180"), "BTCUSDT" to ticker("BTCUSDT", "55000")),
                quotes::get,
            )
        val totals = PositionAnalytics.totals(rows)
        totals.map { it.quoteAsset } shouldBe listOf("TRY", "USDT")
        totals[0].unrealized.toPlainString() shouldBe "0"
        totals[0].realized.toPlainString() shouldBe "12"
        totals[1].unrealized.toPlainString() shouldBe "5000"
        totals[1].complete shouldBe true
    }

    test("closing a long sells and a short buys the absolute size") {
        val rows =
            PositionAnalytics.rows(
                listOf(position("THYAO", "10", "100"), position("ASELS", "-4", "200")),
                mapOf("THYAO" to ticker("THYAO", "90"), "ASELS" to ticker("ASELS", "190")),
                quotes::get,
            )
        rows.first { it.symbol == "THYAO" }.closeSide shouldBe "SELL"
        rows.first { it.symbol == "ASELS" }.closeSide shouldBe "BUY"
        rows.first { it.symbol == "ASELS" }.closeQuantity.toPlainString() shouldBe "4"
        rows.first { it.symbol == "ASELS" }.unrealized?.toPlainString() shouldBe "40"
    }

    test("formatting handles missing values") {
        PositionAnalytics.format(null) shouldBe "—"
        PositionAnalytics.formatPercent(null) shouldBe "—"
        PositionAnalytics.formatPercent(1.234) shouldBe "+1.23%"
        PositionAnalytics.formatPercent(-0.5) shouldBe "-0.50%"
    }

    test("only working orders can be cancelled, optionally per symbol") {
        fun order(
            id: String,
            symbol: String,
            status: String,
            remaining: String = "1",
        ) = OrderDto(id, null, "u", symbol, "BUY", "LIMIT", "1", "1", "0", remaining, status)

        val orders =
            listOf(
                order("1", "THYAO", "ACCEPTED"),
                order("2", "THYAO", "FILLED", "0"),
                order("3", "ASELS", "PARTIALLY_FILLED"),
                order("4", "ASELS", "ACCEPTED", "0"),
                order("5", "ASELS", "PENDING"),
            )
        OrderSelection.cancellable(orders, null).map { it.id } shouldBe listOf("1", "3")
        OrderSelection.cancellable(orders, "thyao").map { it.id } shouldBe listOf("1")
        OrderSelection.cancellable(emptyList(), null) shouldBe emptyList()
    }
})
