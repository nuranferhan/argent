package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class CandleAggregatorTest : FunSpec({
    test("ticks collapse into open high low close per bucket") {
        val candles =
            CandleAggregator.aggregate(
                listOf(
                    TickPoint(1_000, 10f),
                    TickPoint(20_000, 12f),
                    TickPoint(40_000, 9f),
                    TickPoint(59_000, 11f),
                    TickPoint(61_000, 11.5f),
                    TickPoint(70_000, 11f),
                ),
                60,
            )
        candles.size shouldBe 2
        candles[0] shouldBe Candle(0, 10f, 12f, 9f, 11f, 4)
        candles[1] shouldBe Candle(60_000, 11.5f, 11.5f, 11f, 11f, 2)
        candles[0].bullish shouldBe true
        candles[1].bullish shouldBe false
    }

    test("unordered, untimed and invalid ticks are handled") {
        val candles =
            CandleAggregator.aggregate(
                listOf(TickPoint(30_000, 12f), TickPoint(0, 99f), TickPoint(10_000, 10f), TickPoint(20_000, Float.NaN), TickPoint(25_000, -1f)),
                60,
            )
        candles shouldBe listOf(Candle(0, 10f, 12f, 10f, 12f, 2))
        CandleAggregator.aggregate(emptyList(), 60) shouldBe emptyList()
        CandleAggregator.aggregate(listOf(TickPoint(0, 5f)), 60) shouldBe emptyList()
    }

    test("buckets align to the interval") {
        val candles = CandleAggregator.aggregate(listOf(TickPoint(299_999, 1f), TickPoint(300_000, 2f)), 300)
        candles.map { it.openTime } shouldBe listOf(0L, 300_000L)
    }

    test("heikin ashi smooths the series") {
        val ha = CandleAggregator.heikinAshi(listOf(Candle(0, 10f, 12f, 9f, 11f, 1), Candle(60_000, 11f, 13f, 10f, 12f, 1)))
        ha[0].close shouldBe 10.5f
        ha[0].open shouldBe 10.5f
        ha[1].open shouldBe 10.5f
        ha[1].close shouldBe 11.5f
        (ha[1].high >= ha[1].open && ha[1].high >= ha[1].close) shouldBe true
    }

    test("truncate keeps the newest candles") {
        val candles = (0 until 5).map { Candle(it * 1000L, 1f, 1f, 1f, 1f, 1) }
        CandleAggregator.truncate(candles, 2).map { it.openTime } shouldBe listOf(3000L, 4000L)
        CandleAggregator.truncate(candles, 10).size shouldBe 5
    }
})
