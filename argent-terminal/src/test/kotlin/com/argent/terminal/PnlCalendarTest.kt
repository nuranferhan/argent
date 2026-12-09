package com.argent.terminal

import com.argent.client.core.PerformancePointDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.math.abs

class PnlCalendarTest : FunSpec({
    fun point(
        date: LocalDate,
        pnl: String,
    ) = PerformancePointDto(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), pnl)

    test("daily PnL is the step between cumulative points") {
        val daily =
            PnlCalendar.dailyPnl(
                listOf(
                    point(LocalDate.of(2026, 11, 3), "4"),
                    point(LocalDate.of(2026, 11, 2), "10"),
                    point(LocalDate.of(2026, 11, 5), "4"),
                ),
            )
        daily[LocalDate.of(2026, 11, 2)] shouldBe 10.0
        daily[LocalDate.of(2026, 11, 3)] shouldBe -6.0
        daily[LocalDate.of(2026, 11, 5)] shouldBe 0.0
    }

    test("month summary counts winning and losing days") {
        val daily =
            PnlCalendar.dailyPnl(
                listOf(
                    point(LocalDate.of(2026, 11, 2), "10"),
                    point(LocalDate.of(2026, 11, 3), "4"),
                    point(LocalDate.of(2026, 12, 1), "9"),
                ),
            )
        val november = PnlCalendar.summary(daily, YearMonth.of(2026, 11))
        november.winningDays shouldBe 1
        november.losingDays shouldBe 1
        (abs(november.total - 4.0) < 1e-9) shouldBe true
    }

    test("weeks cover the whole month in rows of seven starting on Monday") {
        val month = YearMonth.of(2026, 11)
        val weeks = PnlCalendar.weeks(month)
        weeks.all { it.size == 7 } shouldBe true
        weeks.flatten().filterNotNull() shouldHaveSize 30
        val first = LocalDate.of(2026, 11, 1)
        weeks[0][first.dayOfWeek.value - 1] shouldBe first
    }

    test("empty curve gives an empty map") {
        PnlCalendar.dailyPnl(emptyList()).isEmpty() shouldBe true
    }
})
