package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class LatencyBandTest : FunSpec({
    test("buckets by round-trip time") {
        LatencyBand.of(0) shouldBe LatencyBand.FAST
        LatencyBand.of(149) shouldBe LatencyBand.FAST
        LatencyBand.of(150) shouldBe LatencyBand.OK
        LatencyBand.of(499) shouldBe LatencyBand.OK
        LatencyBand.of(500) shouldBe LatencyBand.SLOW
    }
})
