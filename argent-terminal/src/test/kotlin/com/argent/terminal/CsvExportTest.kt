package com.argent.terminal

import com.argent.client.core.OrderDto
import com.argent.client.core.TradeDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.ZoneId
import java.time.ZonedDateTime

class CsvExportTest : FunSpec({
    test("fields with delimiters, quotes and line breaks are quoted") {
        CsvExport.escape("a;b", ';') shouldBe "\"a;b\""
        CsvExport.escape("say \"hi\"", ',') shouldBe "\"say \"\"hi\"\"\""
        CsvExport.escape("two\nlines", ',') shouldBe "\"two\nlines\""
        CsvExport.escape("plain", ',') shouldBe "plain"
        CsvExport.escape("a,b", ';') shouldBe "a,b"
    }

    test("spreadsheet formula injection is neutralised but negative numbers stay numeric") {
        CsvExport.escape("=SUM(A1)", ',') shouldBe "'=SUM(A1)"
        CsvExport.escape("+1+1", ',') shouldBe "'+1+1"
        CsvExport.escape("@cmd", ',') shouldBe "'@cmd"
        CsvExport.escape("-5.25", ',') shouldBe "-5.25"
        CsvExport.escape("-cmd", ',') shouldBe "'-cmd"
    }

    test("rows use CRLF and the language picks the delimiter") {
        CsvExport.render(listOf("a", "b"), listOf(listOf("1", "2")), ';') shouldBe "a;b\r\n1;2\r\n"
        CsvExport.delimiterFor("tr") shouldBe ';'
        CsvExport.delimiterFor("en") shouldBe ','
    }

    test("orders export in chronological order with ISO timestamps") {
        val orders =
            listOf(
                OrderDto("2", null, "u", "THYAO", "SELL", "MARKET", null, "1", "1", "0", "FILLED", createdAt = 2_000),
                OrderDto("1", "c1", "u", "THYAO", "BUY", "LIMIT", "10", "1", "0", "1", "ACCEPTED", createdAt = 1_000, stopPrice = null),
            )
        val lines = CsvExport.orders(orders, ',').trim().split("\r\n")
        lines.size shouldBe 3
        lines[1].startsWith("1,c1,THYAO,BUY,LIMIT,ACCEPTED,10,") shouldBe true
        lines[1].contains("1970-01-01T00:00:01Z") shouldBe true
        lines[2].startsWith("2,,THYAO,SELL,MARKET,FILLED,,") shouldBe true
    }

    test("trades include the notional") {
        val csv = CsvExport.trades(listOf(TradeDto("t", "X", "10.5", "2", "b", "s", executedAt = 0)), ',')
        csv.trim().split("\r\n")[1] shouldBe "t,X,10.5,2,21,b,s,"
    }

    test("file names are stamped and typed") {
        val now = ZonedDateTime.of(2026, 11, 29, 2, 36, 5, 0, ZoneId.of("UTC"))
        CsvExport.fileName(ExportKind.ORDERS, now) shouldBe "argent-orders-20261129-023605.csv"
    }
})
