package com.argent.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.JournalDto
import com.argent.client.core.TradeDto
import com.argent.client.core.fills
import com.argent.client.core.tradeJournal
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentLine
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** CSV of the given trades with their journal note and tags; formula-looking cells are neutralised by [CsvExport]. */
internal fun journalCsv(
    trades: List<TradeDto>,
    journals: Map<String, JournalDto>,
    delimiter: Char,
): String =
    CsvExport.render(
        listOf("trade_id", "executed_utc", "symbol", "quantity", "price", "tags", "note"),
        trades.map { trade ->
            val journal = journals[trade.id]
            listOf(
                trade.id,
                if (trade.executedAt > 0) Instant.ofEpochMilli(trade.executedAt).toString() else "",
                trade.symbol,
                trade.quantity,
                trade.price,
                journal?.tags.orEmpty().joinToString(" | "),
                journal?.note.orEmpty(),
            )
        },
        delimiter,
    )

private const val JOURNAL_TRADE_LIMIT = 60
private const val JOURNAL_PAGE = 20

/** Trade-journal overview: every recent execution with its note and tags, searchable and filterable by tag. */
@Composable
internal fun JournalView(
    api: ArgentApi,
    scope: CoroutineScope,
    onFlash: (String) -> Unit,
    english: Boolean,
) {
    var trades by remember { mutableStateOf(emptyList<TradeDto>()) }
    var journals by remember { mutableStateOf(emptyMap<String, JournalDto>()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var onlyNoted by remember { mutableStateOf(false) }
    var tagFilter by remember { mutableStateOf<String?>(null) }
    var visible by remember { mutableStateOf(JOURNAL_PAGE) }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(reload) {
        loading = true
        runCatching {
            val recent = api.fills().sortedByDescending { it.executedAt }.take(JOURNAL_TRADE_LIMIT)
            val loaded = mutableMapOf<String, JournalDto>()
            // Small batches keep the gateway's rate limiter happy.
            recent.chunked(6).forEach { batch ->
                coroutineScope {
                    batch.map { trade -> async { trade.id to runCatching { api.tradeJournal(trade.id) }.getOrNull() } }.awaitAll()
                }.forEach { (id, journal) -> if (journal != null) loaded[id] = journal }
            }
            recent to loaded
        }.onSuccess { (recent, loaded) ->
            trades = recent
            journals = loaded
            error = null
        }.onFailure { error = it.message }
        loading = false
    }

    fun hasEntry(id: String): Boolean = journals[id]?.let { it.note.isNotBlank() || it.tags.isNotEmpty() } == true

    val tagCounts =
        journals.values.flatMap { it.tags }.map { it.trim() }.filter { it.isNotEmpty() }
            .groupingBy { it.lowercase() }.eachCount().entries.sortedByDescending { it.value }.take(12)
    val filtered =
        trades.filter { trade ->
            val journal = journals[trade.id]
            (!onlyNoted || hasEntry(trade.id)) &&
                (tagFilter == null || journal?.tags?.any { it.equals(tagFilter, ignoreCase = true) } == true) &&
                (
                    query.isBlank() || trade.symbol.contains(query, true) ||
                        journal?.note?.contains(query, true) == true ||
                        journal?.tags?.any { it.contains(query, true) } == true
                )
        }
    val formatter = remember { DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault()) }

    PanelCard(
        if (english) "Trade journal" else "İşlem günlüğü",
        if (english) {
            "${trades.size} recent executions · ${trades.count { hasEntry(it.id) }} with notes. Notes and tags are saved to your account."
        } else {
            "${trades.size} son işlem · ${trades.count { hasEntry(it.id) }} notlu. Notlar ve etiketler hesabına kaydedilir."
        },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            CompactField(
                if (english) "Search symbol, note or tag" else "Sembol, not veya etiket ara",
                query,
                { query = it; visible = JOURNAL_PAGE },
                Modifier.weight(1f),
            )
            Chip(if (english) "Only with notes" else "Yalnızca notlu", onlyNoted, ArgentGold) { onlyNoted = !onlyNoted; visible = JOURNAL_PAGE }
            CompactButton(if (english) "Refresh" else "Yenile", { reload++ }, primary = false, color = ArgentMuted)
            CompactButton(
                if (english) "Copy CSV" else "CSV kopyala",
                {
                    clipboard.setText(AnnotatedString(journalCsv(filtered, journals, CsvExport.delimiterFor(if (english) "en" else "tr"))))
                    onFlash(if (english) "Journal CSV copied to clipboard." else "Günlük CSV panoya kopyalandı.")
                },
                enabled = filtered.isNotEmpty(),
                primary = false,
            )
        }
        if (tagCounts.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(if (english) "All tags" else "Tüm etiketler", tagFilter == null, ArgentGold) { tagFilter = null; visible = JOURNAL_PAGE }
                tagCounts.forEach { (tag, count) ->
                    Chip("$tag · $count", tagFilter.equals(tag, ignoreCase = true), ArgentGold) {
                        tagFilter = if (tagFilter.equals(tag, ignoreCase = true)) null else tag
                        visible = JOURNAL_PAGE
                    }
                }
            }
        }
        error?.let { Text(it, color = ArgentRed, fontSize = 11.sp) }
        if (trades.isEmpty()) {
            Text(
                if (loading) {
                    if (english) "Loading…" else "Yükleniyor…"
                } else if (english) {
                    "No executed trades yet."
                } else {
                    "Henüz gerçekleşmiş işlem yok."
                },
                color = ArgentMuted,
                fontSize = 12.sp,
            )
        } else if (filtered.isEmpty()) {
            Text(if (english) "No trade matches the filters." else "Filtrelere uyan işlem yok.", color = ArgentMuted, fontSize = 12.sp)
        }
        val shape = RoundedCornerShape(6.dp)
        filtered.take(visible).forEach { trade ->
            key(trade.id) {
                Column(
                    Modifier.fillMaxWidth().background(ArgentPanel, shape).border(1.dp, ArgentLine, shape).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val whenText = if (trade.executedAt > 0) formatter.format(Instant.ofEpochMilli(trade.executedAt)) else "—"
                    Text(
                        "${trade.symbol}  ${compact(trade.quantity)} @ ${compact(trade.price)}  ·  $whenText",
                        color = ArgentSilver,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    )
                    TerminalTradeJournalEditor(trade.id, api, scope) { message ->
                        onFlash(message)
                        reload++
                    }
                }
            }
        }
        if (filtered.size > visible) {
            CompactButton(
                if (english) "Show more" else "Daha fazla göster",
                { visible += JOURNAL_PAGE },
                primary = false,
            )
        }
    }
}
