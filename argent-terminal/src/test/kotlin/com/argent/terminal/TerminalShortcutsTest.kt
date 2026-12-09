package com.argent.terminal

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class TerminalShortcutsTest : FunSpec({
    test("command + number switches the bottom dock tabs") {
        val expected =
            listOf(
                ShortcutAction.TAB_PORTFOLIO,
                ShortcutAction.TAB_OPEN_ORDERS,
                ShortcutAction.TAB_TRADES,
                ShortcutAction.TAB_MARKET_ACTIVITY,
                ShortcutAction.TAB_ASSISTANT,
            )
        listOf("1", "2", "3", "4", "5").forEachIndexed { index, key ->
            TerminalShortcuts.resolve(KeyChord(key, command = true)) shouldBe expected[index]
        }
    }

    test("command + 6 and 7 open positions and time and sales") {
        TerminalShortcuts.resolve(KeyChord("6", command = true)) shouldBe ShortcutAction.TAB_POSITIONS
        TerminalShortcuts.resolve(KeyChord("7", command = true)) shouldBe ShortcutAction.TAB_TAPE
    }

    test("side, symbol, settings and help shortcuts resolve") {
        TerminalShortcuts.resolve(KeyChord("B", command = true)) shouldBe ShortcutAction.SIDE_BUY
        TerminalShortcuts.resolve(KeyChord("S", command = true, shift = true)) shouldBe ShortcutAction.SIDE_SELL
        TerminalShortcuts.resolve(KeyChord("Down", alt = true)) shouldBe ShortcutAction.NEXT_SYMBOL
        TerminalShortcuts.resolve(KeyChord("Up", alt = true)) shouldBe ShortcutAction.PREVIOUS_SYMBOL
        TerminalShortcuts.resolve(KeyChord(",", command = true)) shouldBe ShortcutAction.OPEN_SETTINGS
        TerminalShortcuts.resolve(KeyChord("F1")) shouldBe ShortcutAction.TOGGLE_HELP
        TerminalShortcuts.resolve(KeyChord("/", command = true)) shouldBe ShortcutAction.TOGGLE_HELP
        TerminalShortcuts.resolve(KeyChord("Escape")) shouldBe ShortcutAction.DISMISS
    }

    test("letter keys resolve regardless of case") {
        TerminalShortcuts.resolve(KeyChord("b", command = true)) shouldBe ShortcutAction.SIDE_BUY
    }

    test("modifiers must match exactly") {
        TerminalShortcuts.resolve(KeyChord("1")) shouldBe null
        TerminalShortcuts.resolve(KeyChord("1", command = true, shift = true)) shouldBe null
        TerminalShortcuts.resolve(KeyChord("B", command = true, alt = true)) shouldBe null
        TerminalShortcuts.resolve(KeyChord("S", command = true)) shouldBe null
        TerminalShortcuts.resolve(KeyChord("Down")) shouldBe null
    }

    test("no shortcut can submit an order") {
        listOf("Enter", "Return", "Space").forEach { key ->
            listOf(false, true).forEach { command ->
                TerminalShortcuts.resolve(KeyChord(key, command = command)) shouldBe null
                TerminalShortcuts.resolve(KeyChord(key, command = command, shift = true)) shouldBe null
            }
        }
        ShortcutAction.entries.none { it.name.contains("SUBMIT") || it.name.contains("SEND") } shouldBe true
    }

    test("every help row documents a unique key combination") {
        TerminalShortcuts.help.map { it.keys }.toSet().size shouldBe TerminalShortcuts.help.size
        TerminalShortcuts.help.all { it.turkish.isNotBlank() && it.english.isNotBlank() } shouldBe true
    }

    test("cycleSymbol wraps around in both directions") {
        val symbols = listOf("BTCUSDT", "ETHUSDT", "THYAO")
        TerminalShortcuts.cycleSymbol(symbols, "BTCUSDT", 1) shouldBe "ETHUSDT"
        TerminalShortcuts.cycleSymbol(symbols, "THYAO", 1) shouldBe "BTCUSDT"
        TerminalShortcuts.cycleSymbol(symbols, "BTCUSDT", -1) shouldBe "THYAO"
        TerminalShortcuts.cycleSymbol(symbols, "ETHUSDT", -1) shouldBe "BTCUSDT"
    }

    test("cycleSymbol handles unknown and empty lists") {
        TerminalShortcuts.cycleSymbol(listOf("A", "B"), "UNKNOWN", 1) shouldBe "A"
        TerminalShortcuts.cycleSymbol(emptyList(), "A", 1) shouldBe null
    }
})
