package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private val market = TicketMarket(instrumentLoaded = true, lotSize = "1", tickSize = "0.05", marketPrice = "100.00")

private fun ticket(
    side: String = "BUY",
    type: String = "LIMIT",
    price: String = "100.00",
    stopPrice: String = "",
    trailPercent: String = "2",
    ocoPrices: List<String> = listOf("", "", "", ""),
    qty: String = "10",
) = TicketFields(side, type, price, stopPrice, trailPercent, ocoPrices, qty)

class OrderTicketValidationTest : FunSpec({
    test("a well-formed limit order is valid") {
        OrderTicketValidation.validate(ticket(), market) shouldBe null
    }

    test("nothing is valid until the instrument has loaded") {
        OrderTicketValidation.validate(ticket(), market.copy(instrumentLoaded = false)) shouldBe "Enstrüman bilgisi yükleniyor."
    }

    test("quantity must be a positive multiple of the lot size") {
        val message = "Miktar pozitif bir sayı olmalı."
        OrderTicketValidation.validate(ticket(qty = ""), market) shouldBe message
        OrderTicketValidation.validate(ticket(qty = "abc"), market) shouldBe message
        OrderTicketValidation.validate(ticket(qty = "0"), market) shouldBe message
        OrderTicketValidation.validate(ticket(qty = "-3"), market) shouldBe message
        OrderTicketValidation.validate(ticket(qty = "2.5"), market.copy(lotSize = "1")) shouldBe
            "Miktar lot adımına uygun değil (1)."
        OrderTicketValidation.validate(ticket(qty = "20"), market.copy(lotSize = "10")) shouldBe null
    }

    test("market orders need a received market price") {
        OrderTicketValidation.validate(ticket(type = "MARKET", price = ""), market) shouldBe null
        OrderTicketValidation.validate(ticket(type = "MARKET", price = ""), market.copy(marketPrice = null)) shouldBe
            "Piyasa fiyatı henüz alınmadı."
    }

    test("limit-style orders need a positive price on the tick grid") {
        listOf("LIMIT", "IOC", "FOK", "STOP_LIMIT").forEach { type ->
            val stop = if (type == "STOP_LIMIT") "99.00" else ""
            OrderTicketValidation.validate(ticket(type = type, price = "", stopPrice = stop), market) shouldBe
                "Limit fiyatı pozitif bir sayı olmalı."
            OrderTicketValidation.validate(ticket(type = type, price = "0", stopPrice = stop), market) shouldBe
                "Limit fiyatı pozitif bir sayı olmalı."
            OrderTicketValidation.validate(ticket(type = type, price = "100.03", stopPrice = stop), market) shouldBe
                "Fiyat tick adımına uygun değil (0.05)."
            OrderTicketValidation.validate(ticket(type = type, price = "100.05", stopPrice = stop), market) shouldBe null
        }
    }

    test("stop orders need a positive stop price on the tick grid") {
        OrderTicketValidation.validate(ticket(type = "STOP", price = "", stopPrice = ""), market) shouldBe
            "Stop fiyatı pozitif bir sayı olmalı."
        OrderTicketValidation.validate(ticket(type = "STOP", price = "", stopPrice = "99.02"), market) shouldBe
            "Stop fiyatı tick adımına uygun değil (0.05)."
        OrderTicketValidation.validate(ticket(type = "STOP", price = "", stopPrice = "99.00"), market) shouldBe null
    }

    test("trailing stop is sell-only with a trail between 0 and 20 percent") {
        val message = "İz süren stop yalnızca SAT pozisyonlarında, %0–20 aralığında kullanılabilir."
        OrderTicketValidation.validate(ticket(side = "SELL", type = "TRAILING_STOP", price = "", trailPercent = "2"), market) shouldBe null
        OrderTicketValidation.validate(ticket(side = "SELL", type = "TRAILING_STOP", price = "", trailPercent = "20"), market) shouldBe null
        OrderTicketValidation.validate(ticket(side = "BUY", type = "TRAILING_STOP", price = "", trailPercent = "2"), market) shouldBe message
        OrderTicketValidation.validate(ticket(side = "SELL", type = "TRAILING_STOP", price = "", trailPercent = "0"), market) shouldBe message
        OrderTicketValidation.validate(ticket(side = "SELL", type = "TRAILING_STOP", price = "", trailPercent = "20.01"), market) shouldBe message
        OrderTicketValidation.validate(ticket(side = "SELL", type = "TRAILING_STOP", price = "", trailPercent = "x"), market) shouldBe message
    }

    test("oco and bracket orders need four positive prices and bracket is sell-only") {
        val message = "SAT yönünde dört pozitif tetikleme/limit fiyatı girin."
        val prices = listOf("110", "109.5", "90", "89.5")
        OrderTicketValidation.validate(ticket(side = "SELL", type = "OCO", price = "", ocoPrices = prices), market) shouldBe null
        OrderTicketValidation.validate(ticket(side = "BUY", type = "OCO", price = "", ocoPrices = prices), market) shouldBe null
        OrderTicketValidation.validate(ticket(side = "SELL", type = "BRACKET", price = "", ocoPrices = prices), market) shouldBe null
        OrderTicketValidation.validate(ticket(side = "BUY", type = "BRACKET", price = "", ocoPrices = prices), market) shouldBe message
        OrderTicketValidation.validate(ticket(side = "SELL", type = "OCO", price = "", ocoPrices = listOf("110", "", "90", "89")), market) shouldBe message
        OrderTicketValidation.validate(ticket(side = "SELL", type = "OCO", price = "", ocoPrices = listOf("110", "0", "90", "89")), market) shouldBe message
    }

    test("missing tick and lot sizes skip the grid checks") {
        val loose = market.copy(lotSize = null, tickSize = null)
        OrderTicketValidation.validate(ticket(qty = "0.123", price = "100.0123"), loose) shouldBe null
    }

    test("notional uses the price that applies to each order type") {
        OrderTicketValidation.notional(ticket(type = "LIMIT", price = "100.5", qty = "10"), "99") shouldBe "1005.00"
        OrderTicketValidation.notional(ticket(type = "MARKET", price = "", qty = "10"), "99") shouldBe "990.00"
        OrderTicketValidation.notional(ticket(side = "SELL", type = "TRAILING_STOP", price = "", qty = "2"), "50.255") shouldBe "100.51"
        OrderTicketValidation.notional(ticket(type = "STOP", price = "", stopPrice = "80", qty = "3"), "99") shouldBe "240.00"
    }

    test("notional falls back safely on blank or unparsable input") {
        OrderTicketValidation.notional(ticket(price = "", qty = "10"), null) shouldBe "0.00"
        OrderTicketValidation.notional(ticket(price = "abc", qty = "10"), null) shouldBe "—"
        OrderTicketValidation.notional(ticket(price = "10", qty = ""), null) shouldBe "0.00"
    }
})
