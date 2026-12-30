package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class GatewayHealthTest : FunSpec({
    test("a single failed poll keeps the last healthy banner") {
        val tracker = HealthTracker(banner = "INFRA OK · ENGINE OK")
        tracker.failure(otherContact = false) shouldBe "INFRA OK · ENGINE OK"
        tracker.failure(otherContact = false) shouldBe "INFRA OK · ENGINE OK"
    }

    test("offline only after consecutive failures with no other contact") {
        val tracker = HealthTracker(banner = "INFRA OK · ENGINE OK")
        repeat(2) { tracker.failure(false) }
        tracker.failure(false) shouldBe GatewayHealth.OFFLINE
        tracker.success("INFRA OK · ENGINE OK") shouldBe "INFRA OK · ENGINE OK"
    }

    test("failed health with live traffic never goes red") {
        val tracker = HealthTracker()
        repeat(10) { tracker.failure(true) shouldBe GatewayHealth.DETAIL_UNAVAILABLE }
        HealthSummary.level(GatewayHealth.DETAIL_UNAVAILABLE) shouldBe HealthLevel.OK
    }

    test("restricted health endpoint is green with a single gateway row") {
        val tracker = HealthTracker()
        tracker.reachableWithoutDetails() shouldBe GatewayHealth.DETAIL_UNAVAILABLE
        val items = HealthSummary.items(GatewayHealth.DETAIL_UNAVAILABLE, english = true)
        items.size shouldBe 1
        items.first().ok shouldBe true
    }

    test("contact clock expires") {
        var now = 1_000L
        val clock = ContactClock { now }
        clock.recent(500) shouldBe false
        clock.mark()
        now += 400
        clock.recent(500) shouldBe true
        now += 400
        clock.recent(500) shouldBe false
    }
})
