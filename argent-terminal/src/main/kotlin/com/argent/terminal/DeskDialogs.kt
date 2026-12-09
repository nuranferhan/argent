package com.argent.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver

internal data class OrderConfirmation(
    val side: String,
    val summary: List<Pair<String, String>>,
    val findings: List<GuardFinding>,
    val run: () -> Unit,
)

internal data class PendingAction(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val run: () -> Unit,
)

@Composable
internal fun OrderConfirmDialog(
    confirmation: OrderConfirmation,
    onDismiss: () -> Unit,
) {
    val english = LocalUiLanguage.current == "en"
    val accent = if (confirmation.side == "BUY") ArgentGreen else ArgentRed
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (english) "Confirm order" else "Emri onayla", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.widthIn(min = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                confirmation.summary.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label, color = ArgentMuted, fontSize = 12.sp)
                        Text(value, color = ArgentSilver, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    }
                }
                if (confirmation.findings.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(if (english) "Check before sending" else "Göndermeden önce kontrol edin", color = ArgentGold, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    confirmation.findings.forEach { finding ->
                        Text("• ${finding.text(english)}", color = ArgentRed, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (english) "Turn this prompt off with the command: confirm off" else "Bu onayı kapatmak için komut: onay kapat",
                    color = ArgentMuted,
                    fontSize = 10.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = confirmation.run) {
                Text(
                    if (confirmation.side == "BUY") (if (english) "Send buy order" else "Alış emrini gönder") else if (english) "Send sell order" else "Satış emrini gönder",
                    color = accent,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (english) "Cancel" else "Vazgeç") } },
    )
}

@Composable
internal fun ConfirmActionDialog(
    action: PendingAction,
    onDismiss: () -> Unit,
) {
    val english = LocalUiLanguage.current == "en"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(action.title, fontWeight = FontWeight.Bold) },
        text = { Text(action.message, fontSize = 13.sp) },
        confirmButton = { TextButton(onClick = action.run) { Text(action.confirmLabel, color = ArgentRed, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (english) "Cancel" else "Vazgeç") } },
    )
}

@Composable
internal fun CommandHelpDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val english = LocalUiLanguage.current == "en"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (english) "Command line" else "Komut satırı") },
        text = {
            Column(Modifier.widthIn(min = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (english) {
                        "Open the palette with Ctrl/⌘ + K and type a command. Orders only fill the ticket; you still press the order button."
                    } else {
                        "Ctrl/⌘ + K ile paleti açıp komut yazın. Emir komutları yalnızca bileti doldurur; göndermek için emir düğmesine basarsınız."
                    },
                    color = ArgentMuted,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(4.dp))
                CommandLine.usage.forEach { (en, tr) ->
                    Text(if (english) en else tr, color = ArgentGold, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (english) "Close" else "Kapat") } },
    )
}

@Composable
internal fun RiskCalculatorDialog(
    symbol: String,
    instrument: com.argent.client.core.InstrumentDto?,
    suggestedEquity: String,
    availableCash: String?,
    marketPrice: String?,
    initialRiskPercent: String = "1",
    initialStop: String = "",
    initialTarget: String = "",
    onApply: (SizingPlan, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val english = LocalUiLanguage.current == "en"
    var equity by remember { mutableStateOf(suggestedEquity) }
    var riskPercent by remember { mutableStateOf(initialRiskPercent) }
    var entry by remember { mutableStateOf(marketPrice.orEmpty()) }
    var stop by remember { mutableStateOf(initialStop) }
    var target by remember { mutableStateOf(initialTarget) }
    val outcome =
        remember(equity, riskPercent, entry, stop, target, availableCash, instrument) {
            val equityValue = equity.toBigDecimalOrNull()
            val riskValue = riskPercent.toBigDecimalOrNull()
            val entryValue = entry.toBigDecimalOrNull()
            val stopValue = stop.toBigDecimalOrNull()
            if (equityValue == null || riskValue == null || entryValue == null || stopValue == null) {
                null
            } else {
                PositionSizing.size(
                    SizingInput(
                        equity = equityValue,
                        available = availableCash?.toBigDecimalOrNull(),
                        riskPercent = riskValue,
                        entry = entryValue,
                        stop = stopValue,
                        target = target.toBigDecimalOrNull()?.takeIf { it.signum() > 0 },
                        lotSize = instrument?.lotSize?.toBigDecimalOrNull(),
                    ),
                )
            }
        }
    val plan = (outcome as? SizingOutcome.Plan)?.plan
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((if (english) "Risk calculator · " else "Risk hesaplayıcı · ") + symbol, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.widthIn(min = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                field(if (english) "Account equity" else "Hesap özkaynağı", equity, KeyboardType.Decimal) { equity = it }
                field(if (english) "Risk per trade %" else "İşlem başına risk %", riskPercent, KeyboardType.Decimal) { riskPercent = it }
                field(if (english) "Entry price" else "Giriş fiyatı", entry, KeyboardType.Decimal) { entry = it }
                field(if (english) "Stop price" else "Stop fiyatı", stop, KeyboardType.Decimal) { stop = it }
                field(if (english) "Target (optional)" else "Hedef (isteğe bağlı)", target, KeyboardType.Decimal) { target = it }
                Spacer(Modifier.height(4.dp))
                when (outcome) {
                    null -> Text(if (english) "Fill in equity, risk, entry and stop." else "Özkaynak, risk, giriş ve stop değerlerini girin.", color = ArgentMuted, fontSize = 12.sp)
                    is SizingOutcome.Failure -> Text(PositionSizing.message(outcome.error, english), color = ArgentRed, fontSize = 12.sp)
                    is SizingOutcome.Plan -> {
                        val result = outcome.plan
                        ResultRow(if (english) "Direction" else "Yön", if (result.side == "BUY") (if (english) "BUY" else "AL") else if (english) "SELL" else "SAT")
                        ResultRow(if (english) "Quantity" else "Miktar", result.quantity.toPlainString(), emphasise = true)
                        ResultRow(if (english) "Risk budget" else "Risk bütçesi", result.riskBudget.toPlainString())
                        ResultRow(if (english) "Loss at stop" else "Stop'taki zarar", result.actualRisk.toPlainString())
                        ResultRow(if (english) "Position size" else "Pozisyon büyüklüğü", "${result.notional.toPlainString()} (${String.format(java.util.Locale.US, "%.1f", result.notionalPercentOfEquity)}%)")
                        result.rewardRisk?.let { ResultRow(if (english) "Reward : risk" else "Kazanç : risk", "1 : ${String.format(java.util.Locale.US, "%.2f", it)}") }
                        result.potentialReward?.let { ResultRow(if (english) "Potential gain" else "Olası kazanç", it.toPlainString()) }
                        if (result.cappedByCash) {
                            Text(
                                if (english) "Quantity was capped by your available balance." else "Miktar kullanılabilir bakiyeyle sınırlandı.",
                                color = ArgentGold,
                                fontSize = 11.sp,
                            )
                        }
                        if (result.side == "SELL") {
                            Text(
                                if (english) "A stop above entry describes a short setup; spot trading only sells what you hold." else "Girişin üstündeki stop kısa pozisyon kurgusudur; spot işlemde yalnızca eldeki varlık satılabilir.",
                                color = ArgentMuted,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = plan != null, onClick = { plan?.let { onApply(it, entry) } }) {
                Text(if (english) "Apply to ticket" else "Bilete uygula", color = ArgentGold, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (english) "Close" else "Kapat") } },
    )
}

@Composable
private fun ResultRow(
    label: String,
    value: String,
    emphasise: Boolean = false,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = ArgentMuted, fontSize = 12.sp)
        Text(
            value,
            color = if (emphasise) ArgentGold else ArgentSilver,
            fontFamily = FontFamily.Monospace,
            fontSize = if (emphasise) 15.sp else 13.sp,
            fontWeight = if (emphasise) FontWeight.Bold else null,
        )
    }
}

internal fun suggestedEquity(
    portfolio: com.argent.client.core.PortfolioDto?,
    quoteAsset: String?,
): String {
    val valuation = portfolio?.valuations?.firstOrNull { it.quoteAsset == quoteAsset }
    val raw = valuation?.equity ?: portfolio?.equity
    return raw?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }?.setScale(2, java.math.RoundingMode.DOWN)?.toPlainString().orEmpty()
}

internal fun availableCash(
    portfolio: com.argent.client.core.PortfolioDto?,
    quoteAsset: String?,
): String? = portfolio?.balances?.firstOrNull { it.asset == quoteAsset }?.available?.takeIf { it.toBigDecimalOrNull() != null }


internal data class RiskPreset(
    val riskPercent: String = "1",
    val stop: String = "",
    val target: String = "",
)
