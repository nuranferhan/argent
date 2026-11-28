package com.argent.terminal

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.prefs.Preferences

/** Pure helpers for the watchlist: formatting, filtering, ordering and favourites persistence. */
internal object WatchlistSupport {
    /** Signed percent text and its direction (-1, 0, 1); null when the value is missing or not a number. */
    fun changePercent(raw: String?): Pair<String, Int>? {
        val value: BigDecimal = raw?.toBigDecimalOrNull() ?: return null
        val rounded = value.setScale(2, RoundingMode.HALF_UP)
        val direction = rounded.signum()
        val text = (if (direction > 0) "+" else "") + rounded.toPlainString() + "%"
        return text to direction
    }

    /** Case- and Turkish-diacritics-insensitive form used for every search comparison. */
    fun fold(text: String): String =
        buildString(text.length) {
            for (char in text) {
                append(
                    when (char) {
                        'İ', 'ı', 'I' -> 'i'
                        'Ş', 'ş' -> 's'
                        'Ğ', 'ğ' -> 'g'
                        'Ü', 'ü' -> 'u'
                        'Ö', 'ö' -> 'o'
                        'Ç', 'ç' -> 'c'
                        else -> char.lowercaseChar()
                    },
                )
            }
        }

    /** Keeps instruments matching [query] (symbol or name) and floats favourites to the top, preserving order. */
    fun <T> visible(
        items: List<T>,
        query: String,
        favorites: Set<String>,
        symbolOf: (T) -> String,
        nameOf: (T) -> String,
        favoritesOnly: Boolean = false,
    ): List<T> {
        val needle = fold(query.trim())
        val pool = if (favoritesOnly) items.filter { symbolOf(it) in favorites } else items
        val filtered =
            if (needle.isEmpty()) {
                pool
            } else {
                pool.filter { fold(symbolOf(it)).contains(needle) || fold(nameOf(it)).contains(needle) }
            }
        val (pinned, rest) = filtered.partition { symbolOf(it) in favorites }
        return pinned + rest
    }

    fun parseFavorites(raw: String?): Set<String> =
        raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toCollection(LinkedHashSet())

    fun serializeFavorites(favorites: Set<String>): String = favorites.sorted().joinToString(",")

    fun toggle(
        favorites: Set<String>,
        symbol: String,
    ): Set<String> = if (symbol in favorites) favorites - symbol else favorites + symbol
}

/** Small persisted terminal state (last symbol, favourites, dock height) stored beside the existing settings. */
internal object TerminalPrefs {
    private val node: Preferences by lazy { Preferences.userRoot().node("com/argent/terminal") }

    fun lastSymbol(): String = runCatching { node.get("lastSymbol", "THYAO") }.getOrDefault("THYAO")

    fun saveLastSymbol(symbol: String) {
        runCatching { node.put("lastSymbol", symbol) }
    }

    fun favorites(): Set<String> =
        runCatching { WatchlistSupport.parseFavorites(node.get("favorites", "")) }.getOrDefault(emptySet())

    fun saveFavorites(favorites: Set<String>) {
        runCatching { node.put("favorites", WatchlistSupport.serializeFavorites(favorites)) }
    }

    fun dockHeightDp(): Float = runCatching { node.getFloat("dockHeightDp", 420f) }.getOrDefault(420f).coerceIn(180f, 700f)

    fun saveDockHeightDp(value: Float) {
        runCatching { node.putFloat("dockHeightDp", value) }
    }
}
