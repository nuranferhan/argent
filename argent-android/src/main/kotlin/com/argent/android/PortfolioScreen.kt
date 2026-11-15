package com.argent.android

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.InstrumentDto
import com.argent.client.core.PortfolioDto
import com.argent.client.core.TickerDto
import java.util.Locale

/** Eases a number towards its latest value so live figures visibly move instead of jumping. */
@Composable
internal fun rememberAnimatedDouble(target: Double): Double {
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target != to) {
            from = from + (to - from) * progress.value
            to = target
            progress.snapTo(0f)
            progress.animateTo(1f, tween(650))
        }
    }
    return from + (to - from) * progress.value
}

private fun formatAmount(value: Double, decimals: Int = 2, signed: Boolean = false): String =
    String.format(Locale.US, if (signed) "%+,.${decimals}f" else "%,.${decimals}f", value)

@Composable
private fun LiveMetricCard(
    title: String,
    value: Double?,
    unit: String,
    detail: String,
    colorBySign: Boolean = false,
) {
    val shown = rememberAnimatedDouble(value ?: 0.0)
    val tone =
        when {
            !colorBySign || value == null -> Gold
            value > 0.0 -> Green
            value < 0.0 -> Red
            else -> Gold
        }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = Muted, fontSize = 12.sp)
            Text(
                if (value == null) "—" else "${formatAmount(shown, signed = colorBySign)} $unit",
                color = tone,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(detail, color = Muted, fontSize = 11.sp)
        }
    }
}

private data class PositionRow(
    val symbol: String,
    val quote: String,
    val quantity: Double,
    val avg: Double,
    val last: Double?,
    val realized: Double,
) {
    val open: Boolean get() = quantity != 0.0
    val marketValue: Double? get() = last?.let { quantity * it }
    val unrealized: Double? get() = last?.let { quantity * (it - avg) }
    val unrealizedPct: Double? get() = if (last != null && avg > 0.0) (last - avg) / avg * 100.0 else null
}

@Composable
internal fun PortfolioPage(
    p: PortfolioDto?,
    tickers: Map<String, TickerDto> = emptyMap(),
    instruments: List<InstrumentDto> = emptyList(),
) {
    val english = LocalUiLanguage.current == "en"
    val localValuations = p?.valuations.orEmpty()
    val quoteOf = remember(instruments) { instruments.associate { it.symbol to it.quoteAsset.uppercase(Locale.ROOT) } }

    // USD per unit of a quote asset, as published by the gateway; stablecoins fall back to par.
    fun usdRate(quote: String): Double? =
        p?.usdPerQuote?.get(quote)?.toDoubleOrNull()
            ?: if (quote == "USD" || quote == "USDT") 1.0 else null

    val rows =
        p?.positions.orEmpty().mapNotNull { pos ->
            val quantity = pos.quantity.toDoubleOrNull() ?: return@mapNotNull null
            PositionRow(
                symbol = pos.symbol,
                quote = quoteOf[pos.symbol] ?: "",
                quantity = quantity,
                avg = pos.avgEntryPrice.toDoubleOrNull() ?: 0.0,
                last = tickers[pos.symbol]?.price?.toDoubleOrNull(),
                realized = pos.realizedPnl.toDoubleOrNull() ?: 0.0,
            )
        }
    val openRows = rows.filter { it.open }
    // Live open P/L in USD: moves with every market tick, independent of the portfolio poll interval.
    val liveUnrealizedUsd: Double? =
        openRows.mapNotNull { row ->
            val rate = usdRate(row.quote) ?: return@mapNotNull null
            row.unrealized?.let { it * rate }
        }.takeIf { it.isNotEmpty() }?.sum()

    val currencies =
        buildList {
            localValuations.mapTo(this) { it.quoteAsset.uppercase(Locale.ROOT) }
            if (p?.usdValuation != null) add("USD")
        }.distinct().sortedBy { currency ->
            when (currency) {
                "TRY" -> 0
                "USD" -> 1
                "USDT" -> 2
                else -> 3
            }
        }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            MetricCard(
                "Pozisyon yoğunlaşması",
                "${p?.riskScore ?: "—"}%",
                "En büyük açık pozisyonun aynı para birimindeki toplam pozisyonlara oranı. Tek varlıkta %100; ARGENT göstergesidir, genel risk notu değildir.",
            )
        }
        if (openRows.isNotEmpty()) {
            item(key = "live-unrealized") {
                LiveMetricCard(
                    if (english) "Live open P/L · USD" else "Canlı açık K/Z · USD",
                    liveUnrealizedUsd,
                    "USD",
                    if (english) "Updates with every market tick" else "Her piyasa fiyatı değişiminde güncellenir",
                    colorBySign = true,
                )
            }
        }
        item(key = "allocation-donut") {
            // One scale for every currency: cost basis converted to USD, only for positions that are still open.
            val slices =
                openRows.mapNotNull { row ->
                    val rate = usdRate(row.quote) ?: return@mapNotNull null
                    val value = kotlin.math.abs(row.quantity) * row.avg * rate
                    if (value > 0.0) DonutSlice(row.symbol, value) else null
                }
            DonutChart(
                title = if (english) "ALLOCATION · COST BASIS (USD)" else "DAĞILIM · MALİYET (USD)",
                slices = slices,
                centerTop = "${openRows.size}",
                centerBottom = if (english) "positions" else "pozisyon",
                otherLabel = if (english) "Other" else "Diğer",
            )
        }
        item(key = "pnl-heatmap") {
            // Realized result per symbol (closed or partly closed), converted to USD so TRY/USDT/USD cells are comparable.
            val cells =
                rows.filter { it.realized != 0.0 }.mapNotNull { row ->
                    val rate = usdRate(row.quote)
                    val value = if (rate != null) row.realized * rate else row.realized
                    HeatCell(
                        row.symbol,
                        value,
                        (if (english) "realized" else "gerçekleşen") + if (rate == null && row.quote.isNotBlank()) " · ${row.quote}" else "",
                    )
                }
            ValueHeatmap(
                if (english) "REALIZED P/L HEATMAP (USD)" else "GERÇEKLEŞEN K/Z ISI HARİTASI (USD)",
                cells,
            ) { "%+.2f".format(Locale.US, it) }
        }
        currencies.forEach { currency ->
            val local = localValuations.firstOrNull { it.quoteAsset.equals(currency, ignoreCase = true) }
            val usd = if (currency == "USD") p?.usdValuation else null
            item {
                Text(
                    if (english) "$currency VALUATION" else "$currency DEĞERLEMESİ",
                    color = Gold,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (usd != null) {
                item {
                    LiveMetricCard(
                        if (english) "Equity · USD" else "Özkaynak · USD",
                        usd.equity.toDoubleOrNull(),
                        "USD",
                        "${if (english) "Gross exposure" else "Brüt maruziyet"} ${usd.grossExposure} USD",
                    )
                }
                item {
                    LiveMetricCard(
                        if (english) "Realized PnL · USD" else "Gerçekleşen PnL · USD",
                        usd.realizedPnl.toDoubleOrNull(),
                        "USD",
                        "${if (english) "FX reference date" else "Kur referans tarihi"}: ${usd.rateDate}",
                        colorBySign = true,
                    )
                }
                item {
                    LiveMetricCard(
                        if (english) "Unrealized PnL · USD" else "Açık PnL · USD",
                        usd.unrealizedPnl.toDoubleOrNull(),
                        "USD",
                        if (usd.complete) {
                            if (english) "Valuation is complete" else "Değerleme tam"
                        } else {
                            if (english) "FX conversion is partial" else "Kur dönüşümü kısmi"
                        },
                        colorBySign = true,
                    )
                }
            } else if (local != null) {
                item {
                    LiveMetricCard(
                        if (english) "Equity · $currency" else "Özkaynak · $currency",
                        local.equity.toDoubleOrNull(),
                        currency,
                        "${if (english) "Gross exposure" else "Brüt maruziyet"} ${local.grossExposure} $currency",
                    )
                }
                item {
                    LiveMetricCard(
                        if (english) "Realized PnL · $currency" else "Gerçekleşen PnL · $currency",
                        local.realizedPnl.toDoubleOrNull(),
                        currency,
                        if (english) "Realized result" else "Gerçekleşen sonuç",
                        colorBySign = true,
                    )
                }
                item {
                    LiveMetricCard(
                        if (english) "Unrealized PnL · $currency" else "Açık PnL · $currency",
                        local.unrealizedPnl.toDoubleOrNull(),
                        currency,
                        if (local.priceComplete) {
                            if (english) "Calculated with current prices" else "Güncel fiyatlarla hesaplandı"
                        } else {
                            if (english) "Some current prices are unavailable" else "Bazı varlıklarda güncel fiyat yok; tahmin kısmi"
                        },
                        colorBySign = true,
                    )
                }
            }
        }
        if (currencies.isEmpty()) {
            item {
                MetricCard(
                    "Özkaynak",
                    p?.equity?.ifBlank { null } ?: "—",
                    "Gerçekleşen PnL ${p?.realizedPnl?.ifBlank { null } ?: "—"} · Açık PnL ${p?.unrealizedPnl?.ifBlank { null } ?: "—"}",
                )
            }
        }
        item { Text(if (english) "BALANCES" else "BAKİYELER", color = Gold, fontWeight = FontWeight.Bold) }
        items(p?.balances.orEmpty(), key = { "balance-${it.asset}" }) { b ->
            DataRow(
                b.asset,
                if (english) "${b.available} available · ${b.held} held" else "${b.available} kullanılabilir · ${b.held} blokeli",
            )
        }
        item { Text(if (english) "POSITIONS" else "POZİSYONLAR", color = Gold, fontWeight = FontWeight.Bold) }
        items(rows, key = { "position-${it.symbol}" }) { row -> PositionCard(row, english) }
    }
}

@Composable
private fun PositionCard(row: PositionRow, english: Boolean) {
    val pnl = row.unrealized
    val tone = if (pnl == null || pnl == 0.0) Muted else if (pnl > 0.0) Green else Red
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(row.symbol, fontWeight = FontWeight.SemiBold)
                if (row.open && pnl != null) {
                    Text(
                        "${formatAmount(pnl, signed = true)} ${row.quote}" +
                            (row.unrealizedPct?.let { " (${formatAmount(it, signed = true)}%)" } ?: ""),
                        color = tone,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    )
                }
            }
            Text(
                if (row.open) {
                    (if (english) "Qty" else "Adet") + " ${formatAmount(row.quantity, 6).trimEnd('0').trimEnd('.')} · " +
                        (if (english) "avg" else "ort.") + " ${formatAmount(row.avg, 4).trimEnd('0').trimEnd('.')}" +
                        (row.last?.let { " · " + (if (english) "last" else "son") + " ${formatAmount(it, 4).trimEnd('0').trimEnd('.')}" } ?: "")
                } else {
                    if (english) "Closed position" else "Kapanmış pozisyon"
                },
                color = Muted,
                fontSize = 11.sp,
            )
            if (row.open && row.marketValue != null) {
                Text(
                    (if (english) "Market value" else "Piyasa değeri") + " ${formatAmount(row.marketValue!!)} ${row.quote}",
                    color = Muted,
                    fontSize = 11.sp,
                )
            }
            Text(
                (if (english) "Realized P/L" else "Gerçekleşen K/Z") + " ${formatAmount(row.realized, signed = true)} ${row.quote}",
                color = Muted,
                fontSize = 11.sp,
            )
        }
    }
}
