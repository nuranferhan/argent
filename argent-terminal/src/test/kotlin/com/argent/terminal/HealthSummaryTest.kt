package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

class HealthSummaryTest : FunSpec({
    test("all services up is OK") {
        HealthSummary.level("INFRA OK · ENGINE OK · INTERNAL MATCHING · CRYPTO LIVE · BIST SIMULATED") shouldBe HealthLevel.OK
    }

    test("only the message queue down is a partial problem") {
        HealthSummary.level("INFRA DEGRADED · MQ") shouldBe HealthLevel.PARTIAL
        HealthSummary.level("INFRA DEGRADED · MQ · REDIS") shouldBe HealthLevel.PARTIAL
    }

    test("database, ledger or engine problems are critical") {
        HealthSummary.level("INFRA DEGRADED · DB") shouldBe HealthLevel.CRITICAL
        HealthSummary.level("INFRA DEGRADED · MQ · LEDGER") shouldBe HealthLevel.CRITICAL
        HealthSummary.level("INFRA DEGRADED · ENGINE PAUSED") shouldBe HealthLevel.CRITICAL
        HealthSummary.level("GATEWAY'E BAĞLANILAMIYOR · YENİDEN DENENİYOR") shouldBe HealthLevel.CRITICAL
    }

    test("unknown text means still connecting") {
        HealthSummary.level("") shouldBe HealthLevel.CONNECTING
    }

    test("details mark only the failing service") {
        val items = HealthSummary.items("INFRA DEGRADED · MQ", english = false)
        items shouldHaveSize 5
        items.first { it.label == "RabbitMQ" }.ok shouldBe false
        items.first { it.label == "PostgreSQL" }.ok shouldBe true
    }
})
