package com.argent.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.OrderBookDto
import com.argent.client.core.TechnicalAnalysisDto
import com.argent.client.core.TradeDto
import com.argent.client.core.UiStrings
import com.argent.client.core.UiTextKey
import java.util.Locale

@Composable
internal fun TechnicalAnalysisCard(analysis: TechnicalAnalysisDto?) {
    val language = LocalUiLanguage.current
    val observedAt =
        analysis?.timestamp?.takeIf { it > 0 }?.let {
            java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(it))
        } ?: "—"
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                UiStrings.text(UiTextKey.TECHNICAL_VIEW, language),
                color = Gold,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TechnicalValue(
                    UiStrings.text(UiTextKey.TREND, language),
                    when (analysis?.trend) {
                        "UPWARD" -> UiStrings.text(UiTextKey.UPWARD, language)
                        "DOWNWARD" -> UiStrings.text(UiTextKey.DOWNWARD, language)
                        "MIXED" -> UiStrings.text(UiTextKey.MIXED, language)
                        else -> UiStrings.text(UiTextKey.WAITING_FOR_DATA, language)
                    },
                )
                TechnicalValue("RSI 14", analysis?.rsi14 ?: "—")
                TechnicalValue("SMA 20", analysis?.sma20 ?: "—")
                TechnicalValue("SMA 50", analysis?.sma50 ?: "—")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TechnicalValue("EMA 12 / 26", "${analysis?.ema12 ?: "—"} / ${analysis?.ema26 ?: "—"}")
                TechnicalValue("MACD / signal", "${analysis?.macd ?: "—"} / ${analysis?.macdSignal ?: "—"}")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TechnicalValue("Bollinger 20", "${analysis?.bollingerLower20 ?: "—"} / ${analysis?.bollingerUpper20 ?: "—"}")
                TechnicalValue("VWAP · 1m", analysis?.vwap ?: "—")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TechnicalValue(
                    UiStrings.text(UiTextKey.TWENTY_SAMPLE_CHANGE, language),
                    analysis?.change20Pct?.let { "$it%" } ?: "—",
                )
                TechnicalValue(
                    UiStrings.text(UiTextKey.LOW_HIGH_30, language),
                    "${analysis?.support30 ?: "—"} / ${analysis?.resistance30 ?: "—"}",
                )
                TechnicalValue(
                    UiStrings.text(UiTextKey.SAMPLE_COUNT, language),
                    analysis?.sampleCount?.toString() ?: "0",
                )
            }
            Text(
                UiStrings.formatted(
                    UiTextKey.RECENT_PRICE_OBSERVATIONS,
                    language,
                    analysis?.source ?: if (language == "en") "source pending" else "kaynak bekleniyor",
                    observedAt,
                ),
                color = Muted,
                fontSize = 9.sp,
                lineHeight = 12.sp,
            )
        }
    }
}

@Composable
private fun TechnicalValue(
    label: String,
    value: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Muted, fontSize = 9.sp)
        Text(value, color = AppText, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun OrderBookCard(
    book: OrderBookDto,
    readOnly: Boolean = false,
    onPrice: (String) -> Unit,
) {
    val language = LocalUiLanguage.current
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                "${book.symbol} · ${if (language == "en") "ORDER BOOK" else "EMİR DEFTERİ"}",
                color = Gold,
                fontWeight = FontWeight.Bold,
            )
            if (readOnly) {
                Text(
                    if (language == "en") {
                        "Public market depth · read only"
                    } else {
                        "Herkese açık piyasa derinliği · salt okunur"
                    },
                    color = Muted,
                    fontSize = 10.sp,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (language == "en") "BUY" else "ALIŞ", color = Green)
                Text(if (language == "en") "SELL" else "SATIŞ", color = Red)
            }
            val bids = book.bids.take(BOOK_LEVELS)
            val asks = book.asks.take(BOOK_LEVELS)
            if (bids.isEmpty() && asks.isEmpty()) {
                Text(
                    if (language == "en") {
                        "Waiting for public order book levels."
                    } else {
                        "Herkese açık emir defteri seviyeleri bekleniyor."
                    },
                    color = Muted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            val bestBid = book.bestBid?.toDoubleOrNull()
            val bestAsk = book.bestAsk?.toDoubleOrNull()
            if (bestBid != null && bestAsk != null && bestBid > 0.0 && bestAsk >= bestBid) {
                val spread = bestAsk - bestBid
                Text(
                    (if (language == "en") "Spread " else "Fark ") + String.format(Locale.US, "%.4f", spread).trimEnd('0').trimEnd('.') +
                        String.format(Locale.US, " (%.3f%%)", spread / bestAsk * 100.0),
                    color = Muted,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                )
            }
            // Price × quantity rows. Price and quantity are separate weighted columns, so a long price can never
            // push the quantity out of view (the old single "price × qty" string was clipped on the right).
            val emptySide = if (language == "en") "No bids" else "Alış emri yok"
            val emptyAskSide = if (language == "en") "No asks" else "Satış emri yok"
            val priceHeader = if (language == "en") "Price" else "Fiyat"
            val qtyHeader = if (language == "en") "Quantity" else "Miktar"
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                BookHeader(priceHeader, qtyHeader, Modifier.weight(1f))
                BookHeader(priceHeader, qtyHeader, Modifier.weight(1f))
            }
            val rows = maxOf(bids.size, asks.size)
            (0 until rows).forEach { i ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val bid = bids.getOrNull(i)
                    val ask = asks.getOrNull(i)
                    BookCell(
                        price = bid?.price.orEmpty(),
                        quantity = bid?.quantity.orEmpty(),
                        placeholder = if (i == 0 && bids.isEmpty()) emptySide else "",
                        color = if (bid == null) Muted else Green,
                        modifier = Modifier.weight(1f),
                        onClick = if (readOnly || bid == null) null else ({ onPrice(bid.price) }),
                    )
                    BookCell(
                        price = ask?.price.orEmpty(),
                        quantity = ask?.quantity.orEmpty(),
                        placeholder = if (i == 0 && asks.isEmpty()) emptyAskSide else "",
                        color = if (ask == null) Muted else Red,
                        modifier = Modifier.weight(1f),
                        onClick = if (readOnly || ask == null) null else ({ onPrice(ask.price) }),
                    )
                }
            }
        }
    }
}

private const val BOOK_LEVELS = 8

@Composable
private fun BookHeader(
    priceLabel: String,
    quantityLabel: String,
    modifier: Modifier,
) {
    Row(modifier.padding(horizontal = 4.dp)) {
        Text(priceLabel, color = Muted, fontSize = 9.sp, maxLines = 1, modifier = Modifier.weight(1.15f))
        Text(quantityLabel, color = Muted, fontSize = 9.sp, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

/** One order book level: price on the left, quantity right-aligned, each in its own column. */
@Composable
private fun BookCell(
    price: String,
    quantity: String,
    placeholder: String,
    color: Color,
    modifier: Modifier,
    onClick: (() -> Unit)?,
) {
    val click = if (onClick != null) Modifier.clickable { onClick() } else Modifier
    if (price.isEmpty()) {
        Box(modifier.height(24.dp)) {
            if (placeholder.isNotEmpty()) {
                Text(placeholder, color = Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 4.dp))
            }
        }
        return
    }
    Row(modifier.height(24.dp).then(click).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            price,
            color = color,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1.15f),
        )
        Text(
            formatBookQuantity(quantity),
            color = AppText,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.End,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Compact quantity: 1.25M / 12.5K for big sizes, otherwise at most 4 decimals without trailing zeros. */
private fun formatBookQuantity(raw: String): String {
    val value = raw.trim().toBigDecimalOrNull() ?: return raw
    val d = value.toDouble()
    return when {
        d >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", d / 1_000_000.0)
        d >= 10_000.0 -> String.format(Locale.US, "%.1fK", d / 1_000.0)
        else ->
            value.setScale(if (d >= 100.0) 2 else 4, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString()
    }
}

@Composable
internal fun PublicMarketTradesCard(
    trades: List<TradeDto>,
    quoteAsset: String,
) {
    val language = LocalUiLanguage.current
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (language == "en") "RECENT MARKET TRADES" else "SON PİYASA İŞLEMLERİ",
                color = Gold,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (language == "en") {
                    "Public executions · not your personal trade history"
                } else {
                    "Herkese açık gerçekleşmeler · kişisel işlem geçmişiniz değildir"
                },
                color = Muted,
                fontSize = 10.sp,
            )
            if (trades.isEmpty()) {
                Text(
                    if (language == "en") {
                        "No recent public executions."
                    } else {
                        "Yakın zamanda herkese açık gerçekleşen işlem yok."
                    },
                    color = Muted,
                    fontSize = 11.sp,
                )
            }
            trades.take(8).forEach { trade ->
                val price =
                    trade.price
                        .toBigDecimalOrNull()
                        ?.setScale(6, java.math.RoundingMode.HALF_UP)
                        ?.stripTrailingZeros()
                        ?.toPlainString() ?: trade.price
                val quantity =
                    trade.quantity
                        .toBigDecimalOrNull()
                        ?.setScale(6, java.math.RoundingMode.HALF_UP)
                        ?.stripTrailingZeros()
                        ?.toPlainString() ?: trade.quantity
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(trade.symbol, color = AppText, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
                    Text(
                        "$quantity × $price${if (quoteAsset.isBlank()) "" else " $quoteAsset"}",
                        color = Muted,
                        fontSize = 11.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                }
            }
        }
    }
}
