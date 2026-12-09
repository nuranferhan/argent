package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class CommandLineTest : FunSpec({
    fun ok(input: String): TerminalCommand = (CommandLine.parse(input) as CommandParse.Ok).command

    fun invalid(input: String): String = (CommandLine.parse(input) as CommandParse.Invalid).message

    test("plain text is not a command") {
        CommandLine.parse("thyao") shouldBe CommandParse.NotACommand
        CommandLine.parse("") shouldBe CommandParse.NotACommand
        CommandLine.parse("ayarlar") shouldBe CommandParse.NotACommand
    }

    test("limit order with symbol and price") {
        ok("buy 10 BTCUSDT @ 65000") shouldBe
            TerminalCommand.Order("BUY", QuantitySpec.Absolute("10"), "BTCUSDT", "LIMIT", "65000", null, null)
        ok("al 0,5 btcusdt @65000.50") shouldBe
            TerminalCommand.Order("BUY", QuantitySpec.Absolute("0.5"), "BTCUSDT", "LIMIT", "65000.5", null, null)
    }

    test("market, stop, stop-limit, trailing and time-in-force types") {
        ok("sell 5 mkt") shouldBe TerminalCommand.Order("SELL", QuantitySpec.Absolute("5"), null, "MARKET", null, null, null)
        ok("sat 5 @ piyasa") shouldBe TerminalCommand.Order("SELL", QuantitySpec.Absolute("5"), null, "MARKET", null, null, null)
        ok("sell 5 stop 240") shouldBe TerminalCommand.Order("SELL", QuantitySpec.Absolute("5"), null, "STOP", null, "240", null)
        ok("sell 5 stop 240 limit 238") shouldBe
            TerminalCommand.Order("SELL", QuantitySpec.Absolute("5"), null, "STOP_LIMIT", "238", "240", null)
        ok("sat 5 iz 2") shouldBe TerminalCommand.Order("SELL", QuantitySpec.Absolute("5"), null, "TRAILING_STOP", null, null, "2")
        ok("buy 3 ioc @ 10") shouldBe TerminalCommand.Order("BUY", QuantitySpec.Absolute("3"), null, "IOC", "10", null, null)
        ok("buy 3 fok @ 10") shouldBe TerminalCommand.Order("BUY", QuantitySpec.Absolute("3"), null, "FOK", "10", null, null)
    }

    test("order without a price leaves the limit price to the ticket") {
        ok("buy 2") shouldBe TerminalCommand.Order("BUY", QuantitySpec.Absolute("2"), null, "LIMIT", null, null, null)
    }

    test("sell quantity can be a percentage or everything") {
        ok("sell 50% mkt") shouldBe TerminalCommand.Order("SELL", QuantitySpec.PercentOfPosition(50), null, "MARKET", null, null, null)
        ok("sat hepsi thyao mkt") shouldBe TerminalCommand.Order("SELL", QuantitySpec.AllOfPosition, "THYAO", "MARKET", null, null, null)
        invalid("buy 50%").isNotBlank() shouldBe true
        invalid("buy all").isNotBlank() shouldBe true
        invalid("sell 150%").isNotBlank() shouldBe true
        invalid("sell 12.5%").isNotBlank() shouldBe true
    }

    test("contradictory or incomplete orders are rejected with a message") {
        invalid("buy BTCUSDT @ 10").contains("Miktar") shouldBe true
        (CommandLine.parse("buy BTCUSDT @ 10", english = true) as CommandParse.Invalid).message.contains("Quantity") shouldBe true
        invalid("buy 1 mkt @ 10").isNotBlank() shouldBe true
        invalid("sell 1 iz 2 stop 5").isNotBlank() shouldBe true
        invalid("buy 1 ioc").isNotBlank() shouldBe true
        invalid("buy 1 2").isNotBlank() shouldBe true
        invalid("buy 1 A B").isNotBlank() shouldBe true
        invalid("buy 1 @").isNotBlank() shouldBe true
        invalid("buy 1 @ -5").isNotBlank() shouldBe true
        invalid("buy 0 @ 5").isNotBlank() shouldBe true
    }

    test("navigation, cancel and close commands") {
        ok("go thyao") shouldBe TerminalCommand.GoTo("THYAO")
        ok("git btcusdt") shouldBe TerminalCommand.GoTo("BTCUSDT")
        ok("cancel all") shouldBe TerminalCommand.CancelOrders(null)
        ok("iptal thyao") shouldBe TerminalCommand.CancelOrders("THYAO")
        invalid("cancel").isNotBlank() shouldBe true
        ok("close") shouldBe TerminalCommand.ClosePosition(null)
        ok("kapat thyao") shouldBe TerminalCommand.ClosePosition("THYAO")
        ok("close all") shouldBe TerminalCommand.CloseAll
        ok("kapat hepsi") shouldBe TerminalCommand.CloseAll
    }

    test("price alerts accept words and comparison symbols") {
        ok("alert btcusdt above 70000") shouldBe TerminalCommand.CreateAlert("BTCUSDT", "ABOVE", "70000")
        ok("alarm thyao alt 280,5") shouldBe TerminalCommand.CreateAlert("THYAO", "BELOW", "280.5")
        ok("alert btcusdt >70000") shouldBe TerminalCommand.CreateAlert("BTCUSDT", "ABOVE", "70000")
        ok("alert < 5") shouldBe TerminalCommand.CreateAlert(null, "BELOW", "5")
        invalid("alert btcusdt 70000").isNotBlank() shouldBe true
        invalid("alert btcusdt above").isNotBlank() shouldBe true
    }

    test("risk sizing command") {
        ok("risk 1% stop 64000") shouldBe TerminalCommand.RiskSize("1", "64000", null, null)
        ok("risk 0,5 stop 240 hedef 260 thyao") shouldBe TerminalCommand.RiskSize("0.5", "240", "260", "THYAO")
        invalid("risk 1%").isNotBlank() shouldBe true
        invalid("risk 150 stop 10").isNotBlank() shouldBe true
    }

    test("chart, export and switch commands") {
        ok("tf 5m") shouldBe TerminalCommand.Chart(null, 300)
        ok("tf 15s") shouldBe TerminalCommand.Chart(null, 15)
        ok("tf 1h") shouldBe TerminalCommand.Chart(null, 3600)
        ok("candles") shouldBe TerminalCommand.Chart(true, null)
        ok("cizgi") shouldBe TerminalCommand.Chart(false, null)
        invalid("tf 5").isNotBlank() shouldBe true
        ok("export orders") shouldBe TerminalCommand.Export(ExportKind.ORDERS)
        ok("export pozisyonlar") shouldBe TerminalCommand.Export(ExportKind.POSITIONS)
        invalid("export x").isNotBlank() shouldBe true
        ok("confirm off") shouldBe TerminalCommand.Confirmations(false)
        ok("onay açık") shouldBe TerminalCommand.Confirmations(true)
        ok("notify on") shouldBe TerminalCommand.Notifications(true)
        ok("guard dev 3") shouldBe TerminalCommand.Guard(GuardField.DEVIATION_PERCENT, "3")
        ok("koruma boyut 12,5") shouldBe TerminalCommand.Guard(GuardField.NOTIONAL_PERCENT, "12.5")
        ok("guard slip 1") shouldBe TerminalCommand.Guard(GuardField.SLIPPAGE_PERCENT, "1")
        invalid("guard dev").isNotBlank() shouldBe true
        ok("help") shouldBe TerminalCommand.Help
    }

    test("descriptions mention what will happen") {
        CommandLine.describe(ok("buy 10 btcusdt @ 65000"), english = true).contains("fill the ticket") shouldBe true
        CommandLine.describe(TerminalCommand.CloseAll, english = false).contains("TÜM") shouldBe true
        CommandLine.describe(TerminalCommand.Chart(null, 300), english = true) shouldBe "5m"
    }
})
