package com.argent.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.ContestCreateRequestDto
import com.argent.client.core.ContestDto
import com.argent.client.core.createContest
import kotlinx.coroutines.launch

private const val DAY_MS = 86_400_000L
private const val HOUR_MS = 3_600_000L

/** Owner/admin-only form for opening a new contest. Reached from the "+" button on the Community page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreateContestSheet(api: ArgentApi, en: Boolean, onDismiss: () -> Unit, onCreated: (ContestDto) -> Unit, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var startDays by remember { mutableStateOf("0") }
    var startHours by remember { mutableStateOf("1") }
    var durationDays by remember { mutableStateOf("7") }
    var commission by remember { mutableStateOf("0") }
    var maxReturn by remember { mutableStateOf("1000") }
    var privateContest by remember { mutableStateOf(false) }
    var recurrence by remember { mutableStateOf("NONE") }
    var markets by remember { mutableStateOf(setOf("BIST", "CRYPTO", "US_EQUITY")) }
    var busy by remember { mutableStateOf(false) }

    val startsAt = System.currentTimeMillis() + 10 * 60_000L + (startDays.toLongOrNull() ?: 0L) * DAY_MS + (startHours.toLongOrNull() ?: 0L) * HOUR_MS
    val endsAt = startsAt + (durationDays.toLongOrNull() ?: 7L).coerceAtLeast(1L) * DAY_MS

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(if (en) "NEW CONTEST" else "YENİ YARIŞMA", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(if (en) "Quick presets" else "Hazır türler", color = Muted, fontSize = 11.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice(if (en) "Weekly" else "Haftalık", recurrence == "WEEKLY") { recurrence = "WEEKLY"; durationDays = "7" }
                Choice(if (en) "Monthly" else "Aylık", recurrence == "MONTHLY") { recurrence = "MONTHLY"; durationDays = "30" }
                Choice(if (en) "Crypto" else "Kripto", markets == setOf("CRYPTO")) { markets = setOf("CRYPTO") }
                Choice("BIST", markets == setOf("BIST")) { markets = setOf("BIST") }
            }
            OutlinedTextField(name, { name = it.take(80) }, label = { Text(if (en) "Name" else "Ad") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(description, { description = it.take(400) }, label = { Text(if (en) "Description / rules" else "Açıklama / kurallar") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(startDays, { startDays = it.filter(Char::isDigit).take(3) }, label = { Text(if (en) "Starts in (days)" else "Başlangıç (gün)") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(startHours, { startHours = it.filter(Char::isDigit).take(3) }, label = { Text(if (en) "+ hours" else "+ saat") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(durationDays, { durationDays = it.filter(Char::isDigit).take(2) }, label = { Text(if (en) "Days" else "Süre (gün)") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Text("${fmt(startsAt, if (en) "en" else "tr")} → ${fmt(endsAt, if (en) "en" else "tr")}", color = Muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(commission, { commission = it.filter { c -> c.isDigit() || c == '.' }.take(6) }, label = { Text(if (en) "Fee (bps)" else "Komisyon (bps)") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(maxReturn, { maxReturn = it.filter { c -> c.isDigit() || c == '.' }.take(8) }, label = { Text(if (en) "Max return %" else "Maks. getiri %") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Text(if (en) "Allowed markets" else "İzinli piyasalar", color = Muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("BIST", "CRYPTO", "US_EQUITY").forEach { m ->
                    FilterChip(selected = m in markets, onClick = { markets = if (m in markets) markets - m else markets + m }, label = { Text(m, fontSize = 11.sp) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("NONE" to (if (en) "One-off" else "Tek sefer"), "WEEKLY" to (if (en) "Weekly" else "Haftalık"), "MONTHLY" to (if (en) "Monthly" else "Aylık")).forEach { (v, l) ->
                    FilterChip(selected = recurrence == v, onClick = { recurrence = v }, label = { Text(l, fontSize = 11.sp) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Switch(checked = privateContest, onCheckedChange = { privateContest = it })
                Text(if (en) "Private (invite code)" else "Özel (davet kodu)", fontSize = 13.sp)
            }
            Text(
                if (en) "Spot trading only: short selling and margin are not available. Entries close one minute before the start."
                else "Yalnızca spot işlem: açığa satış ve marjin yok. Kayıt başlangıçtan 1 dakika önce kapanır.",
                color = Muted, fontSize = 11.sp,
            )
            Button(
                enabled = !busy && name.trim().length >= 3 && markets.isNotEmpty(),
                onClick = {
                    scope.launch {
                        busy = true
                        runCatching {
                            api.createContest(ContestCreateRequestDto(name.trim(), startsAt, endsAt, description.trim(), markets.toList(), commission.ifBlank { "0" }, false, false, maxReturn.ifBlank { "1000" }, privateContest, recurrence))
                        }.onSuccess {
                            onMessage((if (en) "Contest created" else "Yarışma oluşturuldu") + (it.inviteCode?.let { c -> (if (en) " · code " else " · kod ") + c } ?: ""))
                            onCreated(it)
                        }.onFailure { onMessage(userMessage(it, en)) }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) (if (en) "Creating…" else "Oluşturuluyor…") else (if (en) "Create contest" else "Yarışmayı oluştur")) }
        }
    }
}
