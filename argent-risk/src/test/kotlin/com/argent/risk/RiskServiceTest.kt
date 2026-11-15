package com.argent.risk

import com.argent.common.domain.Order
import com.argent.common.domain.OrderSide
import com.argent.common.domain.OrderType
import com.argent.common.domain.AssetClass
import com.argent.common.domain.Instrument
import com.argent.common.domain.Instruments
import com.argent.ledger.LedgerService
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.math.BigDecimal

class RiskServiceTest : FunSpec({

    fun risk(): Pair<RiskService, LedgerService> {
        Instruments.installCatalog(
            listOf(
                Instrument("THYAO", "THYAO", "TRY", AssetClass.EQUITY, 0, 2, "0.01", "1", "Turkish Airlines"),
                Instrument("BTCUSDT", "BTC", "USDT", AssetClass.CRYPTO, 8, 2, "0.01", "0.00000001", "Bitcoin / Tether"),
            )
        )
        val ds = HikariDataSource(HikariConfig().apply {
            jdbcUrl = "jdbc:h2:mem:risk_${System.nanoTime()};MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
            maximumPoolSize = 4
            isAutoCommit = false
        })
        val ledger = LedgerService(ds).also { it.initSchema() }
        return RiskService(ledger) to ledger
    }

    test("buy is rejected without cash") {
        val (risk, _) = risk()
        val result = risk.checkOrder(
            Order(userId = "u", symbol = "THYAO", side = OrderSide.BUY, type = OrderType.LIMIT, price = "100", quantity = "10"),
            BigDecimal("100")
        )
        result.allowed shouldBe false
    }

    test("odd lot is rejected") {
        val (risk, ledger) = risk()
        ledger.deposit("u", "TRY", BigDecimal("10000"), "d")
        val result = risk.checkOrder(
            Order(userId = "u", symbol = "THYAO", side = OrderSide.BUY, type = OrderType.LIMIT, price = "100", quantity = "1.5"),
            BigDecimal("100")
        )
        result.allowed shouldBe false
    }

    test("buy is allowed when cash covers notional") {
        val (risk, ledger) = risk()
        ledger.deposit("u", "TRY", BigDecimal("10000"), "d")
        val result = risk.checkOrder(
            Order(userId = "u", symbol = "THYAO", side = OrderSide.BUY, type = OrderType.LIMIT, price = "100", quantity = "10"),
            BigDecimal("100")
        )
        result.allowed shouldBe true
        result.requiredAsset shouldBe "TRY"
        result.requiredAmount shouldBe BigDecimal("1000")
    }

    test("market buy pads notional") {
        val (risk, ledger) = risk()
        ledger.deposit("u", "USDT", BigDecimal("1000"), "d")
        val result = risk.checkOrder(
            Order(userId = "u", symbol = "BTCUSDT", side = OrderSide.BUY, type = OrderType.MARKET, quantity = "0.01"),
            BigDecimal("65000")
        )
        result.allowed shouldBe true
        result.requiredAmount shouldBe BigDecimal("65000").multiply(BigDecimal("0.01")).multiply(BigDecimal("1.05"))
    }

    test("buy stop reserves the protected stop notional plus market buffer") {
        val (risk, ledger) = risk()
        ledger.deposit("u", "TRY", BigDecimal("10000"), "stop-cash")
        val result = risk.checkOrder(
            Order(
                userId = "u",
                symbol = "THYAO",
                side = OrderSide.BUY,
                type = OrderType.STOP,
                quantity = "10",
                stopPrice = "100",
            ),
            BigDecimal("99"),
        )
        result.allowed shouldBe true
        result.requiredAsset shouldBe "TRY"
        result.requiredAmount shouldBe BigDecimal("1050.00")
    }

    test("conditional orders require positive tick-aligned stop prices") {
        val (risk, ledger) = risk()
        ledger.deposit("u", "TRY", BigDecimal("10000"), "stop-limit-cash")
        val missing = risk.checkOrder(
            Order(userId = "u", symbol = "THYAO", side = OrderSide.BUY, type = OrderType.STOP_LIMIT, price = "100", quantity = "10"),
            BigDecimal("100"),
        )
        val badTick = risk.checkOrder(
            Order(userId = "u", symbol = "THYAO", side = OrderSide.BUY, type = OrderType.STOP_LIMIT, price = "100", quantity = "10", stopPrice = "100.005"),
            BigDecimal("100"),
        )
        missing.allowed shouldBe false
        badTick.allowed shouldBe false
    }

    test("trailing stop reserves the owned asset and rejects invalid side or distance") {
        val (risk, ledger) = risk()
        ledger.deposit("seller", "THYAO", BigDecimal("10"), "shares")
        val valid = risk.checkOrder(
            Order(
                userId = "seller",
                symbol = "THYAO",
                side = OrderSide.SELL,
                type = OrderType.TRAILING_STOP,
                quantity = "5",
                stopPrice = "98",
                trailPercent = "2",
            ),
            BigDecimal("100"),
        )
        val invalidBuy = risk.checkOrder(
            Order(userId = "seller", symbol = "THYAO", side = OrderSide.BUY, type = OrderType.TRAILING_STOP, quantity = "1", stopPrice = "98", trailPercent = "2"),
            BigDecimal("100"),
        )
        val invalidDistance = risk.checkOrder(
            Order(userId = "seller", symbol = "THYAO", side = OrderSide.SELL, type = OrderType.TRAILING_STOP, quantity = "1", stopPrice = "98", trailPercent = "21"),
            BigDecimal("100"),
        )
        valid.allowed shouldBe true
        valid.requiredAsset shouldBe "THYAO"
        valid.requiredAmount shouldBe BigDecimal("5")
        invalidBuy.allowed shouldBe false
        invalidDistance.allowed shouldBe false
    }

    test("concentration risk score is 100 for a single name") {
        val (risk, ledger) = risk()
        ledger.deposit("u", "TRY", BigDecimal("100000"), "d")
        ledger.deposit("c", "THYAO", BigDecimal("10"), "s")
        ledger.hold("u", "TRY", BigDecimal("3100"), "b")
        ledger.hold("c", "THYAO", BigDecimal("10"), "s1")
        ledger.settleTrade("t", "THYAO", "u", "c", "THYAO", "TRY", BigDecimal("10"), BigDecimal("310"), "b", "s1")
        val snap = risk.portfolio("u", mapOf("THYAO" to BigDecimal("310")))
        snap.riskScore shouldBe 100
    }

    test("USD portfolio view uses supplied reference conversion and marks missing currencies partial") {
        val (risk, ledger) = risk()
        ledger.deposit("u", "TRY", BigDecimal("10000"), "try-cash")
        val converted = risk.portfolio("u", emptyMap(), mapOf("USD" to BigDecimal.ONE, "TRY" to BigDecimal("0.02")), "2026-10-30")
        converted.usdValuation?.equity shouldBe "200"
        converted.usdValuation?.complete shouldBe true
        converted.usdValuation?.rateDate shouldBe "2026-10-30"

        val partial = risk.portfolio("u", emptyMap(), mapOf("USD" to BigDecimal.ONE), "unavailable")
        partial.usdValuation?.complete shouldBe false
    }
})
