package com.argent.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.PositionDto
import com.argent.client.core.TickerDto
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver
import java.math.BigDecimal

@Composable
internal fun PositionsTab(
    positions: List<PositionDto>,
    tickers: Map<String, TickerDto>,
    quoteBySymbol: Map<String, String>,
    openOrderCount: Int,
    selectedSymbol: String,
    onSelect: (String) -> Unit,
    onCommand: (TerminalCommand) -> Unit,
) {
    val english = LocalUiLanguage.current == "en"
    val rows = PositionAnalytics.rows(positions, tickers, quoteBySymbol::get)
    val totals = PositionAnalytics.totals(rows)
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            totals.forEach { total ->
                Metric(
                    "${total.quoteAsset} · ${if (english) "Market value" else "Piyasa değeri"}${if (total.complete) "" else "*"}",
                    PositionAnalytics.format(total.marketValue),
                )
                Metric(
                    "${total.quoteAsset} · ${if (english) "Unrealized P&L" else "Açık K/Z"}",
                    "${PositionAnalytics.format(total.unrealized)} (${PositionAnalytics.formatPercent(total.unrealizedPercent)})",
                    total.unrealized.signum() < 0,
                )
                Metric(
                    "${total.quoteAsset} · ${if (english) "Realized P&L" else "Gerçekleşen K/Z"}",
                    PositionAnalytics.format(total.realized),
                    total.realized.signum() < 0,
                )
            }
            Spacer(Modifier.weight(1f))
            Chip(if (english) "CSV" else "CSV", false, ArgentGold) { onCommand(TerminalCommand.Export(ExportKind.POSITIONS)) }
            Chip(
                if (english) "Cancel all orders ($openOrderCount)" else "Tüm emirleri iptal ($openOrderCount)",
                false,
                ArgentGold,
            ) { onCommand(TerminalCommand.CancelOrders(null)) }
            Chip(if (english) "Close all" else "Tümünü kapat", false, ArgentRed) { onCommand(TerminalCommand.CloseAll) }
        }
        Spacer(Modifier.height(6.dp))
        if (rows.isEmpty()) {
            Text(
                if (english) "No open positions." else "Açık pozisyon yok.",
                color = ArgentMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            return@Column
        }
        Row(Modifier.fillMaxWidth().background(ArgentPanel).padding(horizontal = 4.dp, vertical = 5.dp)) {
            HeaderCell(if (english) "Symbol" else "Sembol", 1.3f, start = true)
            HeaderCell(if (english) "Qty" else "Miktar", 1f)
            HeaderCell(if (english) "Avg" else "Ort.", 1f)
            HeaderCell(if (english) "Mark" else "Son", 1f)
            HeaderCell(if (english) "Value" else "Değer", 1.2f)
            HeaderCell(if (english) "P&L" else "K/Z", 1.1f)
            HeaderCell("K/Z %", 0.9f)
            HeaderCell(if (english) "Realized" else "Gerç.", 1f)
            HeaderCell(if (english) "Weight" else "Ağırlık", 0.8f)
            Spacer(Modifier.width(76.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(rows, key = { it.symbol }) { row ->
                val pnlColor = colorFor(row.unrealized)
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (row.symbol == selectedSymbol) ArgentPanel else Color.Transparent)
                        .clickable { onSelect(row.symbol) }
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cell(row.symbol + if (row.isLong) "" else " ▼", 1.3f, ArgentSilver, bold = true, start = true)
                    Cell(compact(row.quantity.toPlainString()), 1f)
                    Cell(compact(row.averageEntry.toPlainString()), 1f)
                    Cell(row.mark?.let { compact(it.toPlainString()) } ?: "—", 1f)
                    Cell(PositionAnalytics.format(row.marketValue), 1.2f)
                    Cell(PositionAnalytics.format(row.unrealized), 1.1f, pnlColor, bold = true)
                    Cell(PositionAnalytics.formatPercent(row.unrealizedPercent), 0.9f, pnlColor)
                    Cell(PositionAnalytics.format(row.realized), 1f, colorFor(row.realized))
                    Cell(row.weightPercent?.let { String.format(java.util.Locale.US, "%.1f%%", it) } ?: "—", 0.8f, ArgentMuted)
                    Chip(if (english) "Close" else "Kapat", false, ArgentRed) { onCommand(TerminalCommand.ClosePosition(row.symbol)) }
                }
            }
        }
    }
}

@Composable
private fun colorFor(value: BigDecimal?): Color =
    when {
        value == null || value.signum() == 0 -> ArgentSilver
        value.signum() > 0 -> ArgentGreen
        else -> ArgentRed
    }

@Composable
private fun RowScope.HeaderCell(
    text: String,
    weight: Float,
    start: Boolean = false,
) {
    Text(
        text,
        color = ArgentMuted,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = if (start) TextAlign.Start else TextAlign.End,
        maxLines = 1,
        modifier = Modifier.weight(weight).padding(horizontal = 4.dp),
    )
}

@Composable
private fun RowScope.Cell(
    text: String,
    weight: Float,
    color: Color = ArgentSilver,
    bold: Boolean = false,
    start: Boolean = false,
) {
    Text(
        text,
        color = color,
        fontSize = 12.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = if (bold) FontWeight.SemiBold else null,
        textAlign = if (start) TextAlign.Start else TextAlign.End,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.weight(weight).padding(horizontal = 4.dp),
    )
}
