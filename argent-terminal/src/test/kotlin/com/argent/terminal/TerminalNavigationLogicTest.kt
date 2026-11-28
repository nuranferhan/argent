package com.argent.terminal

import com.argent.client.core.InstrumentDto
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class TerminalNavigationLogicTest : FunSpec({
    fun instrument(
        symbol: String,
        name: String,
        active: Boolean = true,
    ) = InstrumentDto(symbol, symbol, "TRY", "EQUITY", name, "0.01", "1", active)

    test("watchlist filter ignores case and Turkish diacritics") {
        val items = listOf(instrument("THYAO", "Türk Hava Yolları"), instrument("BTCUSDT", "Bitcoin"))
        val result = WatchlistSupport.visible(items, "turk", emptySet(), { it.symbol }, { it.displayName })
        result.map { it.symbol } shouldBe listOf("THYAO")
        WatchlistSupport.visible(items, "  ", emptySet(), { it.symbol }, { it.displayName }).size shouldBe 2
    }

    test("favourites float to the top while keeping order") {
        val items = listOf(instrument("A", "a"), instrument("B", "b"), instrument("C", "c"))
        val result = WatchlistSupport.visible(items, "", setOf("C"), { it.symbol }, { it.displayName })
        result.map { it.symbol } shouldBe listOf("C", "A", "B")
    }

    test("favourites-only keeps just starred instruments") {
        val items = listOf(instrument("A", "a"), instrument("B", "b"))
        WatchlistSupport.visible(items, "", setOf("B"), { it.symbol }, { it.displayName }, favoritesOnly = true)
            .map { it.symbol } shouldBe listOf("B")
        WatchlistSupport.visible(items, "", emptySet(), { it.symbol }, { it.displayName }, favoritesOnly = true)
            .isEmpty() shouldBe true
    }

    test("favourites round-trip through their stored form") {
        val stored = WatchlistSupport.serializeFavorites(setOf("B", "A"))
        stored shouldBe "A,B"
        WatchlistSupport.parseFavorites(stored) shouldBe setOf("A", "B")
        WatchlistSupport.parseFavorites(null).isEmpty() shouldBe true
        WatchlistSupport.toggle(setOf("A"), "A").isEmpty() shouldBe true
        WatchlistSupport.toggle(setOf("A"), "B") shouldBe setOf("A", "B")
    }

    test("daily change is signed and rounded") {
        WatchlistSupport.changePercent("1.2345") shouldBe ("+1.23%" to 1)
        WatchlistSupport.changePercent("-0.5") shouldBe ("-0.50%" to -1)
        WatchlistSupport.changePercent("0") shouldBe ("0.00%" to 0)
        WatchlistSupport.changePercent("n/a") shouldBe null
        WatchlistSupport.changePercent(null) shouldBe null
    }

    test("palette ranks exact and prefix matches first") {
        val entries =
            CommandPaletteLogic.entries(
                listOf(instrument("THYAO", "Türk Hava Yolları"), instrument("BTCUSDT", "Bitcoin")),
                english = false,
                guestMode = false,
            )
        CommandPaletteLogic.rank("thyao", entries).first().id shouldBe "symbol:THYAO"
        CommandPaletteLogic.rank("ayar", entries).first().id shouldBe CommandPaletteLogic.SETTINGS
        CommandPaletteLogic.rank("bitcoin", entries).first().id shouldBe "symbol:BTCUSDT"
        CommandPaletteLogic.rank("zzzzqqq", entries).isEmpty() shouldBe true
    }

    test("palette never offers trading sides to guests or inactive symbols") {
        val entries =
            CommandPaletteLogic.entries(
                listOf(instrument("OLD", "Delisted", active = false), instrument("NEW", "Listed")),
                english = true,
                guestMode = true,
            )
        entries.none { it.id.startsWith("side:") } shouldBe true
        entries.none { it.id == "symbol:OLD" } shouldBe true
        entries.any { it.id == "symbol:NEW" } shouldBe true
    }

    test("palette shortcut resolves and cannot submit orders") {
        TerminalShortcuts.resolve(KeyChord("K", command = true)) shouldBe ShortcutAction.OPEN_PALETTE
        TerminalShortcuts.resolve(KeyChord("k", command = true)) shouldBe ShortcutAction.OPEN_PALETTE
        TerminalShortcuts.resolve(KeyChord("K")) shouldBe null
    }

    test("crosshair maps pointer position to a sample") {
        ChartInteraction.indexAt(0f, 100f, 5) shouldBe 0
        ChartInteraction.indexAt(100f, 100f, 5) shouldBe 4
        ChartInteraction.indexAt(49f, 100f, 5) shouldBe 2
        ChartInteraction.indexAt(500f, 100f, 5) shouldBe 4
        ChartInteraction.indexAt(10f, 100f, 1) shouldBe 0
        ChartInteraction.indexAt(10f, 100f, 0) shouldBe null
        ChartInteraction.indexAt(10f, 0f, 3) shouldBe null
        ChartInteraction.xFor(2, 100f, 5) shouldBe 50f
    }

    test("connection state follows the health banner") {
        ConnectionState.from("INFRA OK · ENGINE OK") shouldBe ConnectionState.LIVE
        ConnectionState.from("INFRA DEGRADED · DB") shouldBe ConnectionState.DEGRADED
        ConnectionState.from("GATEWAY'E BAĞLANILAMIYOR · YENİDEN DENENİYOR") shouldBe ConnectionState.OFFLINE
        ConnectionState.from("…") shouldBe ConnectionState.CONNECTING
    }
})
