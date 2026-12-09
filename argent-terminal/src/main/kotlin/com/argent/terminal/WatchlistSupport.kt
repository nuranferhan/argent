package com.argent.terminal

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.prefs.Preferences

/** How the watchlist is ordered; favourites are still pinned to the top. */
internal enum class WatchlistSort {
    DEFAULT,
    GAINERS,
    LOSERS,
    SYMBOL,
    ;

    fun next(): WatchlistSort = values()[(ordinal + 1) % values().size]
}

/** Most recently viewed symbols, newest first. */
internal object RecentSymbols {
    const val MAX = 6

    fun push(
        recents: List<String>,
        symbol: String,
    ): List<String> {
        if (symbol.isBlank()) return recents
        return (listOf(symbol) + recents.filterNot { it.equals(symbol, ignoreCase = true) }).take(MAX)
    }

    fun parse(raw: String?): List<String> =
        raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX)

    fun serialize(recents: List<String>): String = recents.joinToString(",")
}

/** Pure helpers for the watchlist: formatting, filtering, ordering and favourites persistence. */
internal object WatchlistSupport {
    fun sortLabel(
        mode: WatchlistSort,
        english: Boolean,
    ): String =
        when (mode) {
            WatchlistSort.DEFAULT -> if (english) "Default" else "Varsayılan"
            WatchlistSort.GAINERS -> if (english) "Top gainers" else "En çok yükselen"
            WatchlistSort.LOSERS -> if (english) "Top losers" else "En çok düşen"
            WatchlistSort.SYMBOL -> "A–Z"
        }

    /** Instruments without a change value always sort last. Ties keep their original order. */
    fun <T> sort(
        items: List<T>,
        mode: WatchlistSort,
        symbolOf: (T) -> String,
        changeOf: (T) -> Double?,
    ): List<T> =
        when (mode) {
            WatchlistSort.DEFAULT -> items
            WatchlistSort.SYMBOL -> items.sortedBy { fold(symbolOf(it)) }
            WatchlistSort.GAINERS -> items.sortedByDescending { changeOf(it) ?: Double.NEGATIVE_INFINITY }
            WatchlistSort.LOSERS -> items.sortedBy { changeOf(it) ?: Double.POSITIVE_INFINITY }
        }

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

/** Small persisted terminal state (last symbol, favourites, dock height, trade guard, chart mode) stored beside the existing settings. */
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

    fun watchlistSort(): WatchlistSort =
        runCatching { WatchlistSort.valueOf(node.get("watchlistSort", WatchlistSort.DEFAULT.name)) }.getOrDefault(WatchlistSort.DEFAULT)

    fun saveWatchlistSort(mode: WatchlistSort) {
        runCatching { node.put("watchlistSort", mode.name) }
    }

    fun recentSymbols(): List<String> = runCatching { RecentSymbols.parse(node.get("recentSymbols", "")) }.getOrDefault(emptyList())

    fun saveRecentSymbols(recents: List<String>) {
        runCatching { node.put("recentSymbols", RecentSymbols.serialize(recents)) }
    }

    fun dockHeightDp(): Float = runCatching { node.getFloat("dockHeightDp", 420f) }.getOrDefault(420f).coerceIn(180f, 700f)

    fun saveDockHeightDp(value: Float) {
        runCatching { node.putFloat("dockHeightDp", value) }
    }

    fun tradeGuard(): TradeGuardSettings {
        val defaults = TradeGuardSettings()
        return runCatching {
            TradeGuardSettings(
                confirmOrders = node.getBoolean("guardConfirm", defaults.confirmOrders),
                maxDeviationPercent = node.getDouble("guardDeviation", defaults.maxDeviationPercent).coerceIn(0.01, 1000.0),
                maxNotionalPercent = node.getDouble("guardNotional", defaults.maxNotionalPercent).coerceIn(0.01, 1000.0),
                maxSlippagePercent = node.getDouble("guardSlippage", defaults.maxSlippagePercent).coerceIn(0.01, 1000.0),
            )
        }.getOrDefault(defaults)
    }

    fun saveTradeGuard(settings: TradeGuardSettings) {
        runCatching {
            node.putBoolean("guardConfirm", settings.confirmOrders)
            node.putDouble("guardDeviation", settings.maxDeviationPercent)
            node.putDouble("guardNotional", settings.maxNotionalPercent)
            node.putDouble("guardSlippage", settings.maxSlippagePercent)
        }
    }

    fun notificationsEnabled(): Boolean = runCatching { node.getBoolean("desktopNotifications", true) }.getOrDefault(true)

    fun saveNotificationsEnabled(enabled: Boolean) {
        runCatching { node.putBoolean("desktopNotifications", enabled) }
    }

    fun candleMode(): Boolean = runCatching { node.getBoolean("candleMode", false) }.getOrDefault(false)

    fun saveCandleMode(enabled: Boolean) {
        runCatching { node.putBoolean("candleMode", enabled) }
    }

    fun timeframeSeconds(): Int =
        runCatching { node.getInt("timeframeSeconds", 60) }.getOrDefault(60).takeIf { it in CandleAggregator.timeframes } ?: 60

    fun saveTimeframeSeconds(seconds: Int) {
        runCatching { node.putInt("timeframeSeconds", seconds) }
    }
}
