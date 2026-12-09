package com.argent.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.PerformancePointDto
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanelAlt
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlin.math.abs

internal data class PnlMonthSummary(
    val total: Double,
    val winningDays: Int,
    val losingDays: Int,
)

/** Calendar maths for the daily realized-PnL view; pure so it can be unit-tested. */
internal object PnlCalendar {
    private const val EPSILON = 1e-9

    /** The gateway reports a cumulative realized-PnL curve per UTC day; daily PnL is the step between points. */
    fun dailyPnl(curve: List<PerformancePointDto>): Map<LocalDate, Double> {
        var previous = 0.0
        val result = linkedMapOf<LocalDate, Double>()
        curve.sortedBy { it.at }.forEach { point ->
            val cumulative = point.pnl.toDoubleOrNull() ?: return@forEach
            val date = Instant.ofEpochMilli(point.at).atZone(ZoneOffset.UTC).toLocalDate()
            result[date] = (result[date] ?: 0.0) + (cumulative - previous)
            previous = cumulative
        }
        return result
    }

    /** Weeks start on Monday; days outside the month are null. */
    fun weeks(month: YearMonth): List<List<LocalDate?>> {
        val cells = mutableListOf<LocalDate?>()
        repeat(month.atDay(1).dayOfWeek.value - 1) { cells += null }
        for (day in 1..month.lengthOfMonth()) cells += month.atDay(day)
        while (cells.size % 7 != 0) cells += null
        return cells.chunked(7)
    }

    fun summary(
        daily: Map<LocalDate, Double>,
        month: YearMonth,
    ): PnlMonthSummary {
        val values = daily.filterKeys { YearMonth.from(it) == month }.values
        return PnlMonthSummary(
            total = values.sum(),
            winningDays = values.count { it > EPSILON },
            losingDays = values.count { it < -EPSILON },
        )
    }

    fun isFlat(value: Double?): Boolean = value == null || abs(value) < EPSILON

    fun format(value: Double): String = if (abs(value) >= 1000.0) "%.1fk".format(value / 1000.0) else "%.2f".format(value)
}

@Composable
internal fun PnlCalendarCard(
    curve: List<PerformancePointDto>,
    english: Boolean,
) {
    val daily = remember(curve) { PnlCalendar.dailyPnl(curve) }
    var month by remember(curve) {
        mutableStateOf(daily.keys.maxOrNull()?.let { YearMonth.from(it) } ?: YearMonth.now(ZoneOffset.UTC))
    }
    val locale = if (english) Locale.ENGLISH else Locale.forLanguageTag("tr")
    val summary = PnlCalendar.summary(daily, month)
    val monthValues = daily.filterKeys { YearMonth.from(it) == month }.values
    val maxAbs = monthValues.maxOfOrNull { abs(it) }?.takeIf { it > 0.0 } ?: 1.0
    PanelCard(
        if (english) "Daily PnL calendar" else "Günlük K/Z takvimi",
        if (english) {
            "Realized PnL per UTC day. Amounts are in each instrument's quote currency and are not converted."
        } else {
            "UTC gününe göre gerçekleşen K/Z. Tutarlar her enstrümanın kote para biriminde, çevrilmeden toplanır."
        },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CompactButton("◀", { month = month.minusMonths(1) }, primary = false, color = ArgentMuted)
            Text(
                "${month.month.getDisplayName(JavaTextStyle.FULL, locale)} ${month.year}",
                color = ArgentSilver,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            CompactButton("▶", { month = month.plusMonths(1) }, primary = false, color = ArgentMuted)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (1..7).forEach { index ->
                Text(
                    DayOfWeek.of(index).getDisplayName(JavaTextStyle.SHORT, locale),
                    color = ArgentMuted,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        PnlCalendar.weeks(month).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { date ->
                    val value = date?.let { daily[it] }
                    val amount = value ?: 0.0
                    val strength = 0.15f + 0.45f * (abs(amount) / maxAbs).toFloat()
                    val fill =
                        when {
                            date == null -> Color.Transparent
                            PnlCalendar.isFlat(value) -> ArgentPanelAlt
                            amount > 0.0 -> ArgentGreen.copy(alpha = strength)
                            else -> ArgentRed.copy(alpha = strength)
                        }
                    Box(Modifier.weight(1f).height(44.dp).background(fill, RoundedCornerShape(4.dp)).padding(4.dp)) {
                        if (date != null) {
                            Column {
                                Text("${date.dayOfMonth}", color = ArgentMuted, fontSize = 9.sp)
                                if (!PnlCalendar.isFlat(value)) {
                                    Text(PnlCalendar.format(amount), color = ArgentSilver, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }
        Text(
            if (english) {
                "Month: ${PnlCalendar.format(summary.total)} · ${summary.winningDays} winning / ${summary.losingDays} losing days"
            } else {
                "Ay: ${PnlCalendar.format(summary.total)} · ${summary.winningDays} kazanan / ${summary.losingDays} kaybeden gün"
            },
            color = ArgentMuted,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}
