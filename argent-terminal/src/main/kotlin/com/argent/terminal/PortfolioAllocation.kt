package com.argent.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.BalanceDto
import com.argent.client.core.InstrumentDto
import com.argent.client.core.PortfolioDto
import com.argent.client.core.PositionDto
import com.argent.client.core.TickerDto
import com.argent.terminal.ui.ArgentBlue
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver

internal data class AllocationSlice(
    val label: String,
    val usdValue: Double,
    val percent: Double,
)

internal data class AllocationResult(
    val slices: List<AllocationSlice>,
    val totalUsd: Double,
    val skipped: List<String>,
)

/** Splits a portfolio into USD-valued slices (open positions + cash); pure so it can be unit-tested. */
internal object PortfolioAllocation {
    fun compute(
        positions: List<PositionDto>,
        balances: List<BalanceDto>,
        quoteBySymbol: Map<String, String>,
        markBySymbol: Map<String, Double>,
        usdPerQuote: Map<String, String>,
        cashLabel: String,
        otherLabel: String,
        maxSlices: Int = 7,
    ): AllocationResult {
        fun rate(asset: String): Double? {
            val key = asset.uppercase()
            val published = usdPerQuote[asset]?.toDoubleOrNull() ?: usdPerQuote[key]?.toDoubleOrNull()
            val value = published ?: if (key == "USD" || key == "USDT") 1.0 else null
            return value?.takeIf { it.isFinite() && it > 0.0 }
        }

        val skipped = mutableListOf<String>()
        val raw = mutableListOf<Pair<String, Double>>()
        positions.forEach { position ->
            val quantity = position.quantity.toDoubleOrNull() ?: return@forEach
            if (quantity <= 0.0) return@forEach
            val mark = markBySymbol[position.symbol] ?: position.avgEntryPrice.toDoubleOrNull() ?: return@forEach
            val usdRate = quoteBySymbol[position.symbol]?.let { rate(it) }
            if (usdRate == null) {
                skipped += position.symbol
                return@forEach
            }
            val value = quantity * mark * usdRate
            if (value.isFinite() && value > 0.0) raw += position.symbol to value
        }
        // Only quote-currency balances count as cash; base-asset balances are already covered by positions.
        val quoteAssets = quoteBySymbol.values.map { it.uppercase() }.toSet()
        var cash = 0.0
        balances.forEach { balance ->
            if (balance.asset.uppercase() !in quoteAssets) return@forEach
            val amount = (balance.available.toDoubleOrNull() ?: 0.0) + (balance.held.toDoubleOrNull() ?: 0.0)
            if (amount <= 0.0) return@forEach
            val usdRate = rate(balance.asset)
            if (usdRate == null) skipped += balance.asset else cash += amount * usdRate
        }
        if (cash > 0.0) raw += cashLabel to cash

        val sorted = raw.sortedByDescending { it.second }
        val total = sorted.sumOf { it.second }
        if (total <= 0.0) return AllocationResult(emptyList(), 0.0, skipped)
        val limit = maxSlices.coerceAtLeast(2)
        val grouped =
            if (sorted.size > limit) {
                sorted.take(limit - 1) + (otherLabel to sorted.drop(limit - 1).sumOf { it.second })
            } else {
                sorted
            }
        return AllocationResult(
            slices = grouped.map { (label, value) -> AllocationSlice(label, value, value / total * 100.0) },
            totalUsd = total,
            skipped = skipped,
        )
    }
}

@Composable
private fun pieColors(): List<Color> =
    listOf(
        ArgentGold,
        ArgentGreen,
        ArgentBlue,
        ArgentRed,
        Color(0xFF9B7EDE),
        Color(0xFF3FC1C9),
        Color(0xFFE67E22),
        ArgentSilver,
    )

/** "Portfolio allocation" card: donut chart + legend, valued in USD. */
@Composable
internal fun PortfolioAllocationCard(
    portfolio: PortfolioDto,
    tickers: Map<String, TickerDto>,
    instruments: List<InstrumentDto>,
) {
    val english = LocalUiLanguage.current == "en"
    val result =
        PortfolioAllocation.compute(
            positions = portfolio.positions,
            balances = portfolio.balances,
            quoteBySymbol = instruments.associate { it.symbol to it.quoteAsset },
            markBySymbol =
                portfolio.positions.mapNotNull { position ->
                    tickers[position.symbol]?.price?.toDoubleOrNull()?.let { position.symbol to it }
                }.toMap(),
            usdPerQuote = portfolio.usdPerQuote,
            cashLabel = if (english) "Cash" else "Nakit",
            otherLabel = if (english) "Other" else "Diğer",
        )
    PanelCard(
        if (english) "Portfolio allocation" else "Portföy dağılımı",
        if (english) "Open positions and cash, valued in USD." else "Açık pozisyonlar ve nakit, USD karşılığıyla.",
    ) {
        if (result.slices.isEmpty()) {
            Text(
                if (english) "Nothing to show yet." else "Gösterilecek pozisyon veya nakit yok.",
                color = ArgentMuted,
                fontSize = 11.sp,
            )
        } else {
            val colors = pieColors()
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(120.dp)) {
                    val stroke = 22.dp.toPx()
                    val diameter = size.minDimension - stroke
                    var start = -90f
                    result.slices.forEachIndexed { index, slice ->
                        val sweep = (slice.percent / 100.0 * 360.0).toFloat()
                        drawArc(
                            color = colors[index % colors.size],
                            startAngle = start,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(stroke / 2f, stroke / 2f),
                            size = Size(diameter, diameter),
                            style = Stroke(width = stroke),
                        )
                        start += sweep
                    }
                }
                Column(Modifier.widthIn(min = 220.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    result.slices.forEachIndexed { index, slice ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(9.dp).background(colors[index % colors.size], CircleShape))
                            Text(slice.label, color = ArgentSilver, fontSize = 12.sp, modifier = Modifier.widthIn(min = 110.dp))
                            Text("%.1f%%".format(slice.percent), color = ArgentMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                    Text(
                        "${if (english) "Total" else "Toplam"} ≈ ${"%.2f".format(result.totalUsd)} USD",
                        color = ArgentMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (result.skipped.isNotEmpty()) {
            Text(
                (if (english) "Left out (no USD rate): " else "Kapsam dışı (USD kuru yok): ") + result.skipped.distinct().joinToString(", "),
                color = ArgentMuted,
                fontSize = 10.sp,
            )
        }
    }
}
