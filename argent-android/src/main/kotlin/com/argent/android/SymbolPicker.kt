package com.argent.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.InstrumentDto
import java.util.Locale

private enum class PickerClass(val code: String?, val tr: String, val en: String) {
    ALL(null, "Tümü", "All"),
    CRYPTO("CRYPTO", "Kripto", "Crypto"),
    BIST("EQUITY", "BIST", "BIST"),
    US("US_EQUITY", "ABD", "US"),
    FUND("FUND", "Fon / ETF", "Funds / ETF"),
}

/**
 * Symbol selector for the trade page. The catalog holds about a hundred symbols, so a single row of chips is no
 * longer usable: pick a market, optionally search by ticker or name, then scroll the matching symbols.
 */
@Composable
internal fun SymbolPicker(
    instruments: List<InstrumentDto>,
    selected: String,
    en: Boolean,
    onSelect: (String) -> Unit,
) {
    val selectedClass = instruments.firstOrNull { it.symbol == selected }?.assetClass
    var category by remember { mutableStateOf(PickerClass.entries.firstOrNull { it.code != null && it.code == selectedClass } ?: PickerClass.ALL) }
    var query by remember { mutableStateOf("") }
    val visible =
        remember(instruments, category, query) {
            val needle = query.trim().lowercase(Locale.ROOT)
            instruments.filter { instrument ->
                (category.code == null || instrument.assetClass == category.code) &&
                    (
                        needle.isEmpty() ||
                            instrument.symbol.lowercase(Locale.ROOT).contains(needle) ||
                            instrument.displayName.lowercase(Locale.ROOT).contains(needle)
                    )
            }
        }
    val listState = rememberLazyListState()
    // Bring the active symbol into view when the list is (re)built, e.g. after switching the market.
    LaunchedEffect(category, query) {
        if (visible.isEmpty()) return@LaunchedEffect
        val index = visible.indexOfFirst { it.symbol == selected }
        listState.scrollToItem(if (index > 0) index else 0)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(PickerClass.entries.toList(), key = { it.name }) { option ->
                Choice(if (en) option.en else option.tr, category == option) { category = option }
            }
        }
        if (visible.isEmpty()) {
            Text(
                if (en) "No matching symbols" else "Eşleşen sembol yok",
                color = Muted,
                fontSize = 11.sp,
            )
        } else {
            LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(visible, key = { it.symbol }) { instrument ->
                    Choice(instrument.symbol, selected == instrument.symbol) { onSelect(instrument.symbol) }
                }
            }
        }
        Field(
            label = if (en) "Search symbol or name" else "Sembol veya ad ara",
            value = query,
            onValue = { query = it },
        )
    }
}
