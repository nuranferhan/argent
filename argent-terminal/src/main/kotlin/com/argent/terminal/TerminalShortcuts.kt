package com.argent.terminal

/** Actions a keyboard shortcut can trigger. Order submission is deliberately not one of them. */
internal enum class ShortcutAction {
    TAB_PORTFOLIO,
    TAB_OPEN_ORDERS,
    TAB_TRADES,
    TAB_MARKET_ACTIVITY,
    TAB_ASSISTANT,
    TAB_POSITIONS,
    TAB_TAPE,
    SIDE_BUY,
    SIDE_SELL,
    NEXT_SYMBOL,
    PREVIOUS_SYMBOL,
    OPEN_SETTINGS,
    TOGGLE_HELP,
    OPEN_PALETTE,
    DISMISS,
}

/** A key press reduced to plain values; [command] is Ctrl on Windows/Linux and Cmd on macOS. */
internal data class KeyChord(
    val key: String,
    val command: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
)

/** One row of the shortcut help dialog. */
internal data class ShortcutHelp(val keys: String, val turkish: String, val english: String)

internal object TerminalShortcuts {
    private val bindings: Map<KeyChord, ShortcutAction> =
        mapOf(
            KeyChord("1", command = true) to ShortcutAction.TAB_PORTFOLIO,
            KeyChord("2", command = true) to ShortcutAction.TAB_OPEN_ORDERS,
            KeyChord("3", command = true) to ShortcutAction.TAB_TRADES,
            KeyChord("4", command = true) to ShortcutAction.TAB_MARKET_ACTIVITY,
            KeyChord("5", command = true) to ShortcutAction.TAB_ASSISTANT,
            KeyChord("6", command = true) to ShortcutAction.TAB_POSITIONS,
            KeyChord("7", command = true) to ShortcutAction.TAB_TAPE,
            KeyChord("B", command = true) to ShortcutAction.SIDE_BUY,
            KeyChord("S", command = true, shift = true) to ShortcutAction.SIDE_SELL,
            KeyChord("Down", alt = true) to ShortcutAction.NEXT_SYMBOL,
            KeyChord("Up", alt = true) to ShortcutAction.PREVIOUS_SYMBOL,
            KeyChord(",", command = true) to ShortcutAction.OPEN_SETTINGS,
            KeyChord("/", command = true) to ShortcutAction.TOGGLE_HELP,
            KeyChord("F1") to ShortcutAction.TOGGLE_HELP,
            KeyChord("K", command = true) to ShortcutAction.OPEN_PALETTE,
            KeyChord("Escape") to ShortcutAction.DISMISS,
        )

    val help: List<ShortcutHelp> =
        listOf(
            ShortcutHelp("Ctrl/⌘ + 1…7", "Alt paneli sekmeleri (6 Pozisyonlar, 7 Time & Sales)", "Bottom dock tabs (6 Positions, 7 Time & Sales)"),
            ShortcutHelp("Ctrl/⌘ + B", "Alış yönünü seç", "Select buy side"),
            ShortcutHelp("Ctrl/⌘ + Shift + S", "Satış yönünü seç", "Select sell side"),
            ShortcutHelp("Alt + ↓ / ↑", "Sonraki / önceki enstrüman", "Next / previous instrument"),
            ShortcutHelp("Ctrl/⌘ + ,", "Ayarları aç", "Open settings"),
            ShortcutHelp("Ctrl/⌘ + K", "Komut paleti ve komut satırı (örn. al 10 BTCUSDT @ 65000)", "Command palette and command line (e.g. buy 10 BTCUSDT @ 65000)"),
            ShortcutHelp("F1 veya Ctrl/⌘ + /", "Bu yardımı aç/kapat", "Toggle this help"),
            ShortcutHelp("Esc", "Yardımı veya Keşfet panelini kapat", "Close help or the Explore panel"),
        )

    fun resolve(chord: KeyChord): ShortcutAction? = bindings[chord.copy(key = normalize(chord.key))]

    /** Moves [step] positions through [symbols], wrapping around; null when there is nothing to switch to. */
    fun cycleSymbol(
        symbols: List<String>,
        current: String,
        step: Int,
    ): String? {
        if (symbols.isEmpty()) return null
        val index = symbols.indexOf(current)
        if (index < 0) return symbols.first()
        return symbols[Math.floorMod(index + step, symbols.size)]
    }

    private fun normalize(key: String) = if (key.length == 1) key.uppercase() else key
}
