package com.argent.terminal

import com.argent.client.core.TradeDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe

class TapeAnalyticsTest : FunSpec({
    fun trade(
        id: String,
        price: String,
        quantity: String,
        at: Long,
        buy: String = "b$id",
        sell: String = "s$id",
        taker: String = "",
    ) = TradeDto(id, "X", price, quantity, buy, sell, takerOrderId = taker, executedAt = at)

    test("the taker order decides the aggressor side") {
        TapeAnalytics.aggressor(trade("1", "10", "1", 1, taker = "b1")) shouldBe TapeSide.BUY
        TapeAnalytics.aggressor(trade("2", "10", "1", 1, taker = "s2")) shouldBe TapeSide.SELL
        TapeAnalytics.aggressor(trade("3", "10", "1", 1)) shouldBe TapeSide.UNKNOWN
    }

    test("rows come back newest first and unknown sides follow the tick rule") {
        val rows =
            TapeAnalytics.rows(
                listOf(
                    trade("1", "10", "1", 1_000),
                    trade("2", "11", "1", 2_000),
                    trade("3", "10.5", "1", 3_000),
                    trade("4", "10.5", "1", 4_000),
                ),
            )
        rows.map { it.id } shouldBe listOf("4", "3", "2", "1")
        rows.map { it.side } shouldBe listOf(TapeSide.SELL, TapeSide.SELL, TapeSide.BUY, TapeSide.UNKNOWN)
        rows.map { it.direction } shouldBe listOf(-1, -1, 1, 0)
    }

    test("invalid trades are ignored") {
        TapeAnalytics.rows(listOf(trade("1", "x", "1", 1), trade("2", "10", "0", 2), trade("3", "-1", "1", 3))).isEmpty() shouldBe true
    }

    test("large prints are highlighted once there is enough sample") {
        val small = (1..9).map { trade("$it", "10", "1", it * 1_000L) }
        val rows = TapeAnalytics.rows(small + trade("big", "10", "50", 20_000))
        rows.first().large shouldBe true
        rows.drop(1).none { it.large } shouldBe true
        TapeAnalytics.rows(listOf(trade("1", "10", "100", 1))).single().large shouldBe false
    }

    test("summary reports volumes, vwap and extremes") {
        val rows =
            TapeAnalytics.rows(
                listOf(
                    trade("1", "10", "2", 60_000, taker = "b1"),
                    trade("2", "12", "1", 120_000, taker = "s2"),
                ),
            )
        val summary = TapeAnalytics.summary(rows)
        summary.trades shouldBe 2
        summary.buyVolume.toPlainString() shouldBe "2"
        summary.sellVolume.toPlainString() shouldBe "1"
        summary.delta.toPlainString() shouldBe "1"
        summary.vwap?.stripTrailingZeros()?.toPlainString() shouldBe "10.66666666666667"
        summary.high?.toPlainString() shouldBe "12"
        summary.low?.toPlainString() shouldBe "10"
        summary.largest?.toPlainString() shouldBe "2"
        summary.tradesPerMinute shouldBe 2.0
        summary.buyShare!! shouldBe (2.0 / 3.0 plusOrMinus 1e-9)
    }

    test("an empty tape has an empty summary") {
        val summary = TapeAnalytics.summary(emptyList())
        summary.trades shouldBe 0
        summary.vwap shouldBe null
        summary.buyShare shouldBe null
    }
})
