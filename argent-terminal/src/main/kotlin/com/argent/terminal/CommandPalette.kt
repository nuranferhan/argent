package com.argent.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.argent.client.core.InstrumentDto
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentLine
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentPanelAlt
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver

/** One selectable row in the command palette; [id] is interpreted by the trading desk. */
internal data class PaletteEntry(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val hint: String = "",
)

/** Pure palette logic: building the entry list and ranking it against what the user typed. */
internal object CommandPaletteLogic {
    const val SYMBOL_PREFIX = "symbol:"
    const val TAB_PREFIX = "tab:"
    const val EXPLORE_PREFIX = "explore:"
    const val COMMAND_PREFIX = "cmd:"
    const val SIDE_BUY = "side:BUY"
    const val SIDE_SELL = "side:SELL"
    const val SETTINGS = "settings"
    const val HELP = "help"

    private val exploreSections = listOf("analysis", "reports", "journal", "market_tools", "learn")

    /** Higher is better; -1 means the entry does not match. A blank query matches everything with 0. */
    fun score(
        query: String,
        entry: PaletteEntry,
    ): Int {
        val needle = WatchlistSupport.fold(query.trim())
        if (needle.isEmpty()) return 0
        val title = WatchlistSupport.fold(entry.title)
        val subtitle = WatchlistSupport.fold(entry.subtitle)
        return when {
            title == needle -> 100
            title.startsWith(needle) -> 80
            title.split(' ', '-', '/', '·').any { it.startsWith(needle) } -> 60
            title.contains(needle) -> 40
            subtitle.contains(needle) -> 20
            isSubsequence(needle, title) -> 10
            else -> -1
        }
    }

    fun rank(
        query: String,
        entries: List<PaletteEntry>,
        limit: Int = 12,
    ): List<PaletteEntry> {
        if (query.isBlank()) return entries.take(limit)
        return entries
            .map { it to score(query, it) }
            .filter { it.second >= 0 }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(limit)
    }

    fun entries(
        instruments: List<InstrumentDto>,
        english: Boolean,
        guestMode: Boolean,
    ): List<PaletteEntry> =
        buildList {
            if (!guestMode) {
                add(PaletteEntry(SIDE_BUY, if (english) "Select buy side" else "Alış yönünü seç", hint = "Ctrl+B"))
                add(PaletteEntry(SIDE_SELL, if (english) "Select sell side" else "Satış yönünü seç", hint = "Ctrl+Shift+S"))
            }
            val tabs =
                if (english) {
                    listOf("Portfolio", "Open orders", "My trades", "Market activity", "ARGENT AI", "Positions", "Time & Sales")
                } else {
                    listOf("Portföy", "Açık emirler", "İşlemlerim", "Piyasa işleri", "ARGENT AI", "Pozisyonlar", "Time & Sales")
                }
            tabs.forEachIndexed { index, title ->
                add(PaletteEntry("$TAB_PREFIX$index", title, if (english) "Bottom dock" else "Alt panel", "Ctrl+${index + 1}"))
            }
            exploreSections.forEach { section ->
                add(PaletteEntry("$EXPLORE_PREFIX$section", exploreTitle(section, english), if (english) "Explore" else "Keşfet"))
            }
            add(PaletteEntry(SETTINGS, if (english) "Open settings" else "Ayarları aç", hint = "Ctrl+,"))
            add(PaletteEntry(HELP, if (english) "Keyboard shortcuts" else "Klavye kısayolları", hint = "F1"))
            instruments.filter { it.active }.forEach { instrument ->
                add(PaletteEntry("$SYMBOL_PREFIX${instrument.symbol}", instrument.symbol, instrument.displayName, instrument.assetClass))
            }
        }

    fun commandEntry(
        query: String,
        english: Boolean,
    ): PaletteEntry? {
        val parsed = CommandLine.parse(query, english) as? CommandParse.Ok ?: return null
        return PaletteEntry(
            id = COMMAND_PREFIX + query.trim(),
            title = "▶ " + CommandLine.describe(parsed.command, english),
            subtitle = if (english) "Command" else "Komut",
            hint = "Enter",
        )
    }

    fun commandError(
        query: String,
        english: Boolean,
    ): String? =
        if (query.trim().contains(' ')) {
            (CommandLine.parse(query, english) as? CommandParse.Invalid)?.message
        } else {
            null
        }

    fun exploreTitle(
        section: String,
        english: Boolean,
    ): String =
        when (section) {
            "analysis" -> if (english) "Analysis" else "Analiz"
            "reports" -> if (english) "Reports" else "Raporlar"
            "journal" -> if (english) "Trade journal" else "İşlem günlüğü"
            "learn" -> if (english) "Learn" else "Öğren"
            else -> if (english) "Screener & tools" else "Tarayıcı ve araçlar"
        }

    private fun isSubsequence(
        needle: String,
        haystack: String,
    ): Boolean {
        var next = 0
        for (char in haystack) {
            if (next < needle.length && char == needle[next]) next++
        }
        return next == needle.length
    }
}

@Composable
internal fun CommandPaletteDialog(
    entries: List<PaletteEntry>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val english = LocalUiLanguage.current == "en"
    var query by remember { mutableStateOf("") }
    var cursor by remember { mutableStateOf(0) }
    val command = remember(query, english) { CommandPaletteLogic.commandEntry(query, english) }
    val commandError = remember(query, english) { CommandPaletteLogic.commandError(query, english) }
    val results = remember(query, entries, command) { listOfNotNull(command) + CommandPaletteLogic.rank(query, entries) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(560.dp)
                .background(ArgentPanel, RoundedCornerShape(10.dp))
                .border(1.dp, ArgentLine, RoundedCornerShape(10.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    cursor = 0
                },
                singleLine = true,
                placeholder = {
                    Text(if (english) "Type a symbol or a command…" else "Sembol veya komut yazın…", fontSize = 13.sp)
                },
                colors = fieldColors(),
                modifier =
                    Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionDown -> {
                                if (results.isNotEmpty()) cursor = (cursor + 1) % results.size
                                true
                            }
                            Key.DirectionUp -> {
                                if (results.isNotEmpty()) cursor = (cursor - 1 + results.size) % results.size
                                true
                            }
                            Key.Enter, Key.NumPadEnter -> {
                                results.getOrNull(cursor)?.let { onSelect(it.id) }
                                true
                            }
                            else -> false
                        }
                    },
            )
            if (commandError != null && command == null) {
                Text(commandError, color = ArgentRed, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp))
            }
            if (results.isEmpty()) {
                Text(
                    if (english) "No matching symbol or command." else "Eşleşen sembol veya komut yok.",
                    color = ArgentMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(8.dp),
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    itemsIndexed(results) { index, entry ->
                        val selected = index == cursor
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (selected) ArgentPanelAlt else ArgentPanel, RoundedCornerShape(6.dp))
                                .clickable { onSelect(entry.id) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                entry.title,
                                color = if (selected) ArgentGold else ArgentSilver,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                entry.subtitle,
                                color = ArgentMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (entry.hint.isNotBlank()) {
                                Text(entry.hint, color = ArgentMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
            Text(
                if (english) "↑↓ navigate · Enter run · Esc close · e.g. buy 10 BTCUSDT @ 65000" else "↑↓ gezin · Enter çalıştır · Esc kapat · örn. al 10 BTCUSDT @ 65000",
                color = ArgentMuted,
                fontSize = 10.sp,
            )
        }
    }
}
