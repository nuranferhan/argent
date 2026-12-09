package com.argent.terminal

import com.argent.client.core.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.InstrumentDto
import com.argent.client.core.TickerDto
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver

@Composable
internal fun Ticket(
    symbol: String,
    instrument: InstrumentDto?,
    ticker: TickerDto?,
    side: String,
    type: String,
    price: String,
    stopPrice: String,
    trailPercent: String,
    ocoPrices: List<String>,
    qty: String,
    submitting: Boolean,
    onSide: (String) -> Unit,
    onType: (String) -> Unit,
    onPrice: (String) -> Unit,
    onStopPrice: (String) -> Unit,
    onTrailPercent: (String) -> Unit,
    onOcoPrice: (Int, String) -> Unit,
    onQty: (String) -> Unit,
    onSubmit: () -> Unit,
    onOcoSubmit: () -> Unit,
    onRiskCalculator: () -> Unit = {},
) {
    val fields = TicketFields(side, type, price, stopPrice, trailPercent, ocoPrices, qty)
    val validationMessage =
        OrderTicketValidation.validate(
            fields,
            TicketMarket(
                instrumentLoaded = instrument != null,
                lotSize = instrument?.lotSize,
                tickSize = instrument?.tickSize,
                marketPrice = ticker?.price,
            ),
        )
    val notional = OrderTicketValidation.notional(fields, ticker?.price)
    Column(
        Modifier.width(280.dp).fillMaxHeight().background(ArgentPanel).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("EMİR  $symbol", color = ArgentSilver, fontWeight = FontWeight.Bold)
        instrument?.let {
            Text("${it.displayName}  tick ${it.tickSize}  lot ${it.lotSize}", color = ArgentMuted, fontSize = 11.sp)
        }
        Row {
            Chip("AL", side == "BUY", ArgentGreen) { onSide("BUY") }
            Spacer(Modifier.width(8.dp))
            Chip("SAT", side == "SELL", ArgentRed) { onSide("SELL") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("LIMIT", "MARKET", "IOC", "FOK", "STOP", "STOP_LIMIT", "TRAILING_STOP", "OCO", "BRACKET").forEach { t ->
                Chip(t, type == t, ArgentGold) { onType(t) }
            }
        }
        if (type in setOf("LIMIT", "IOC", "FOK", "STOP_LIMIT")) field("Limit fiyatı", price, KeyboardType.Decimal, onPrice)
        if (type in setOf("STOP", "STOP_LIMIT")) field("Stop fiyatı", stopPrice, KeyboardType.Decimal, onStopPrice)
        if (type == "TRAILING_STOP") field("İz mesafesi %", trailPercent, KeyboardType.Decimal, onTrailPercent)
        if (type in setOf("OCO", "BRACKET")) listOf("Kâr tetik", "Kâr limit", "Zarar tetik", "Zarar limit").forEachIndexed { index, label ->
            field(label, ocoPrices.getOrElse(index) { "" }, KeyboardType.Decimal) { onOcoPrice(index, it) }
        }
        field("Miktar", qty, KeyboardType.Decimal, onQty)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(
                "+lot" to QuantityAction.PLUS_LOT,
                "−lot" to QuantityAction.MINUS_LOT,
                "×2" to QuantityAction.DOUBLE,
                "½" to QuantityAction.HALF,
            ).forEach { (label, action) ->
                Chip(label, false, ArgentGold) { onQty(QuantityMath.adjust(qty, instrument?.lotSize, action)) }
            }
            Chip("Risk", false, ArgentGold, onRiskCalculator)
        }
        Text("Tahmini notional  $notional", color = ArgentMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        validationMessage?.let { Text(it, color = ArgentRed, fontSize = 11.sp) }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = if (type in setOf("OCO", "BRACKET")) onOcoSubmit else onSubmit,
            enabled = !submitting && validationMessage == null,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = if (side == "BUY") ArgentGreen else ArgentRed,
                    contentColor = Color.White,
                ),
        ) {
            Text(
                if (submitting) {
                    "GÖNDERİLİYOR…"
                } else if (side == "BUY") {
                    "ALIŞ EMRİ"
                } else {
                    "SATIŞ EMRİ"
                },
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            "Limit deftere yazılır. Market/IOC kalanı iptal eder. FOK tamamen dolmazsa işlem açılmaz. Fiyata tıklayınca bilet dolar.",
            color = ArgentMuted,
            fontSize = 11.sp,
        )
    }
}
