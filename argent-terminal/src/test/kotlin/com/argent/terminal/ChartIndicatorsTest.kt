package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private fun Float.near(
    expected: Float,
    tolerance: Float = 0.01f,
) = kotlin.math.abs(this - expected) <= tolerance

class ChartIndicatorsTest : FunSpec({
    test("sma leaves the warm-up window as NaN and averages afterwards") {
        val result = ChartIndicators.sma(listOf(1f, 2f, 3f, 4f, 5f), 3)
        result.size shouldBe 5
        result[0].isNaN() shouldBe true
        result[1].isNaN() shouldBe true
        result[2] shouldBe 2f
        result[3] shouldBe 3f
        result[4] shouldBe 4f
    }

    test("sma of a series shorter than the period is entirely NaN") {
        ChartIndicators.sma(listOf(1f, 2f), 5).all { it.isNaN() } shouldBe true
        ChartIndicators.sma(emptyList(), 5) shouldBe emptyList()
    }

    test("sma rejects a non-positive period") {
        runCatching { ChartIndicators.sma(listOf(1f), 0) }.isFailure shouldBe true
    }

    test("rsi matches the classic Wilder 14-period example") {
        val closes =
            listOf(
                44.34f, 44.09f, 44.15f, 43.61f, 44.33f, 44.83f, 45.10f, 45.42f,
                45.84f, 46.08f, 45.89f, 46.03f, 45.61f, 46.28f, 46.28f,
            )
        val result = ChartIndicators.rsi(closes, 14)
        result.take(14).all { it.isNaN() } shouldBe true
        result[14].near(70.53f, 0.2f) shouldBe true
    }

    test("rsi is 100 for a strictly rising series and 0 for a strictly falling one") {
        val rising = List(30) { it.toFloat() + 1f }
        val falling = List(30) { 100f - it }
        ChartIndicators.rsi(rising).last() shouldBe 100f
        ChartIndicators.rsi(falling).last() shouldBe 0f
    }

    test("rsi is neutral for a flat series and NaN when there is too little data") {
        ChartIndicators.rsi(List(30) { 10f }).last() shouldBe 50f
        ChartIndicators.rsi(List(14) { it.toFloat() }).all { it.isNaN() } shouldBe true
    }

    test("rsi always stays within 0..100") {
        val noisy = List(200) { 100f + kotlin.math.sin(it * 0.7f) * 8f + (it % 7) }
        ChartIndicators.rsi(noisy).filter { it.isFinite() }.all { it in 0f..100f } shouldBe true
    }

    test("ema starts at the first value and tracks a constant series exactly") {
        ChartIndicators.ema(emptyList(), 12) shouldBe emptyList()
        ChartIndicators.ema(listOf(7f, 7f, 7f, 7f), 3) shouldBe listOf(7f, 7f, 7f, 7f)
        ChartIndicators.ema(listOf(10f, 20f), 3).first() shouldBe 10f
    }

    test("bollinger bands collapse on a constant series and are NaN during warm-up") {
        val (upper, lower) = ChartIndicators.bollinger(List(25) { 5f })
        upper.take(19).all { it.isNaN() } shouldBe true
        lower.take(19).all { it.isNaN() } shouldBe true
        upper.drop(19).all { it == 5f } shouldBe true
        lower.drop(19).all { it == 5f } shouldBe true
    }

    test("macd histogram is zero (within float rounding) for a constant series") {
        ChartIndicators.macd(List(40) { 3f }).all { kotlin.math.abs(it) < 1e-5f } shouldBe true
        ChartIndicators.macd(emptyList()) shouldBe emptyList()
    }
})
