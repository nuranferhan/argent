package com.argent.terminal

import com.argent.client.core.TechnicalAnalysisDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class LocalTechnicalAnalysisTest : FunSpec({
    test("empty input yields an empty snapshot") {
        LocalTechnicalAnalysis.compute("X", emptyList(), null, 0).sampleCount shouldBe 0
    }

    test("short series still reports last price and sample count but no trend") {
        val a = LocalTechnicalAnalysis.compute("X", List(10) { 100f + it }, "argent-sim", 5)
        a.sampleCount shouldBe 10
        a.currentPrice shouldBe "109.00"
        a.sma20 shouldBe null
        a.trend shouldBe "INSUFFICIENT_DATA"
    }

    test("rising series of 60 points is upward with RSI 100") {
        val a = LocalTechnicalAnalysis.compute("X", List(60) { 100f + it }, null, 0)
        a.trend shouldBe "UPWARD"
        a.rsi14 shouldBe "100.0"
        a.sma20 shouldBe "149.50"
        a.sma50 shouldBe "134.50"
    }

    test("merge fills missing server fields and keeps server values") {
        val local = LocalTechnicalAnalysis.compute("X", List(60) { 100f + it }, null, 0)
        val server = TechnicalAnalysisDto(symbol = "X", sma20 = "1.00", sampleCount = 5, trend = "INSUFFICIENT_DATA")
        val merged = LocalTechnicalAnalysis.merge(server, local)
        merged.sma20 shouldBe "1.00"
        merged.sma50 shouldBe "134.50"
        merged.trend shouldBe "UPWARD"
        merged.sampleCount shouldBe 60
        LocalTechnicalAnalysis.merge(null, local) shouldBe local
    }
})
