package com.argent.terminal

import com.argent.client.core.OrderUpdateDto
import com.argent.client.core.PriceAlertDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class TerminalAlertsTest : FunSpec({
    fun alert(
        id: String,
        state: String,
    ) = PriceAlertDto(id, "BTCUSDT", "ABOVE", "70000", state, 1L, if (state == "ACTIVE") null else 2L, if (state == "ACTIVE") null else "70010")

    test("the first poll only seeds the watcher") {
        val watcher = AlertWatcher()
        watcher.update(listOf(alert("a", "TRIGGERED"))) shouldBe emptyList()
    }

    test("only alerts that flip from active to triggered are reported once") {
        val watcher = AlertWatcher()
        watcher.update(listOf(alert("a", "ACTIVE"), alert("b", "ACTIVE")))
        watcher.update(listOf(alert("a", "TRIGGERED"), alert("b", "ACTIVE"))).map { it.id } shouldBe listOf("a")
        watcher.update(listOf(alert("a", "TRIGGERED"), alert("b", "ACTIVE"))) shouldBe emptyList()
        watcher.update(listOf(alert("b", "TRIGGERED"))).map { it.id } shouldBe listOf("b")
    }

    test("a new alert that is already triggered is not announced") {
        val watcher = AlertWatcher()
        watcher.update(emptyList())
        watcher.update(listOf(alert("c", "TRIGGERED"))) shouldBe emptyList()
    }

    test("reset forgets the previous snapshot") {
        val watcher = AlertWatcher()
        watcher.update(listOf(alert("a", "ACTIVE")))
        watcher.reset()
        watcher.update(listOf(alert("a", "TRIGGERED"))) shouldBe emptyList()
    }

    test("price alert notice carries symbol and price") {
        val notice = TerminalAlerts.priceAlertNotice(alert("a", "TRIGGERED"), english = true)
        notice.title shouldBe "Price alert · BTCUSDT"
        notice.message shouldBe "BTCUSDT ≥ 70000 · triggered at 70010"
    }

    test("only terminal order states produce a notice") {
        TerminalAlerts.orderNotice(OrderUpdateDto("e", "12345678-aaaa", "X", "FILLED"), false)?.title shouldBe "Emir doldu"
        TerminalAlerts.orderNotice(OrderUpdateDto("e", "12345678-aaaa", "X", "REJECTED"), true)?.title shouldBe "Order rejected"
        TerminalAlerts.orderNotice(OrderUpdateDto("e", "12345678-aaaa", "X", "ACCEPTED"), true) shouldBe null
        TerminalAlerts.orderNotice(OrderUpdateDto("e", "12345678-aaaa", "X", "FILLED"), true)?.message shouldBe "X · 12345678"
    }
})
