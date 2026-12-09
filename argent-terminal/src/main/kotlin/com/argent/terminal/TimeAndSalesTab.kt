package com.argent.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.TradeDto
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun TimeAndSalesTab(
    symbol: String,
    trades: List<TradeDto>,
) {
    val english = LocalUiLanguage.current == "en"
    var largeOnly by remember { mutableStateOf(false) }
    val rows = remember(trades) { TapeAnalytics.rows(trades) }
    val summary = remember(rows) { TapeAnalytics.summary(rows) }
    val visible = remember(rows, largeOnly) { if (largeOnly) rows.filter { it.large } else rows }
    val clock = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp)) {
            Text("TIME & SALES · $symbol", color = ArgentGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Metric(if (english) "Buy volume" else "Alış hacmi", summary.buyVolume.stripTrailingZeros().toPlainString())
            Metric(if (english) "Sell volume" else "Satış hacmi", summary.sellVolume.stripTrailingZeros().toPlainString(), negative = true)
            Metric("Delta", summary.delta.stripTrailingZeros().toPlainString(), summary.delta.signum() < 0)
            Column {
                Text("VWAP", color = ArgentMuted, fontSize = 10.sp)
                Text(
                    summary.vwap?.let { compact(it.setScale(6, java.math.RoundingMode.HALF_UP).toPlainString()) } ?: "—",
                    color = ArgentGold,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column {
                Text(if (english) "Trades/min" else "İşlem/dk", color = ArgentMuted, fontSize = 10.sp)
                Text(
                    summary.tradesPerMinute?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                    color = ArgentSilver,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                )
            }
            Spacer(Modifier.weight(1f))
            Chip(if (english) "Large prints only" else "Yalnız büyük işlemler", largeOnly, ArgentGold) { largeOnly = !largeOnly }
        }
        summary.buyShare?.let { share ->
            val buyWeight = share.toFloat().coerceIn(0.02f, 0.98f)
            Row(Modifier.fillMaxWidth().height(4.dp).padding(top = 3.dp)) {
                Box(Modifier.weight(buyWeight).fillMaxHeight().background(ArgentGreen))
                Box(Modifier.weight(1f - buyWeight).fillMaxHeight().background(ArgentRed))
            }
        }
        Spacer(Modifier.height(6.dp))
        if (visible.isEmpty()) {
            Text(
                if (rows.isEmpty()) {
                    if (english) "No public trades for this instrument yet." else "Bu enstrüman için henüz herkese açık işlem yok."
                } else {
                    if (english) "No large prints in the current window." else "Mevcut pencerede büyük işlem yok."
                },
                color = ArgentMuted,
                fontSize = 12.sp,
            )
            return@Column
        }
        Row(Modifier.fillMaxWidth().background(ArgentPanel).padding(horizontal = 4.dp, vertical = 5.dp)) {
            TapeCell(if (english) "Time" else "Zaman", 1f, ArgentMuted, start = true, small = true)
            TapeCell(if (english) "Price" else "Fiyat", 1.2f, ArgentMuted, small = true)
            TapeCell(if (english) "Qty" else "Miktar", 1f, ArgentMuted, small = true)
            TapeCell(if (english) "Side" else "Yön", 0.7f, ArgentMuted, small = true)
            Spacer(Modifier.width(18.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(visible) { row ->
                val priceColor =
                    when {
                        row.direction > 0 -> ArgentGreen
                        row.direction < 0 -> ArgentRed
                        else -> ArgentSilver
                    }
                val sideColor =
                    when (row.side) {
                        TapeSide.BUY -> ArgentGreen
                        TapeSide.SELL -> ArgentRed
                        TapeSide.UNKNOWN -> ArgentMuted
                    }
                val sideText =
                    when (row.side) {
                        TapeSide.BUY -> if (english) "BUY" else "AL"
                        TapeSide.SELL -> if (english) "SELL" else "SAT"
                        TapeSide.UNKNOWN -> "·"
                    }
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (row.large) sideColor.copy(alpha = 0.10f) else Color.Transparent)
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TapeCell(if (row.time > 0) clock.format(Date(row.time)) else "—", 1f, ArgentMuted, start = true)
                    TapeCell(compact(row.price.toPlainString()), 1.2f, priceColor, bold = row.large)
                    TapeCell(compact(row.quantity.toPlainString()), 1f, ArgentSilver, bold = row.large)
                    TapeCell(sideText, 0.7f, sideColor)
                    Text(if (row.large) "◆" else "", color = ArgentGold, fontSize = 10.sp, modifier = Modifier.width(18.dp))
                }
            }
        }
    }
}

@Composable
private fun RowScope.TapeCell(
    text: String,
    weight: Float,
    color: Color,
    start: Boolean = false,
    bold: Boolean = false,
    small: Boolean = false,
) {
    Text(
        text,
        color = color,
        fontSize = if (small) 10.sp else 12.sp,
        fontFamily = if (small) null else FontFamily.Monospace,
        fontWeight = if (bold || small) FontWeight.SemiBold else null,
        textAlign = if (start) TextAlign.Start else TextAlign.End,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.weight(weight).padding(horizontal = 4.dp),
    )
}
