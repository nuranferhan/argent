package com.argent.terminal

import com.argent.client.core.JournalDto
import com.argent.client.core.TradeDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class JournalCsvTest : FunSpec({
    val trade = TradeDto(id = "t1", symbol = "THYAO", price = "100", quantity = "2", buyOrderId = "b", sellOrderId = "s", executedAt = 0)

    test("renders header, tags and a quoted note") {
        val csv = journalCsv(listOf(trade), mapOf("t1" to JournalDto("t1", "hello; world", listOf("a", "b"))), ';')
        val lines = csv.lines()
        lines[0] shouldBe "trade_id;executed_utc;symbol;quantity;price;tags;note"
        lines[1] shouldBe "t1;;THYAO;2;100;a | b;\"hello; world\""
    }

    test("a trade without a journal still gets a row with empty tags and note") {
        journalCsv(listOf(trade), emptyMap(), ',').lines()[1] shouldBe "t1,,THYAO,2,100,,"
    }

    test("formula-looking notes are neutralised") {
        val csv = journalCsv(listOf(trade), mapOf("t1" to JournalDto("t1", "=SUM(A1)", emptyList())), ',')
        csv.lines()[1].endsWith(",'=SUM(A1)") shouldBe true
    }
})
