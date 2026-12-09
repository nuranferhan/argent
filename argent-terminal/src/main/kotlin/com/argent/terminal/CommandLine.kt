package com.argent.terminal

import java.math.BigDecimal

internal sealed interface QuantitySpec {
    data class Absolute(val value: String) : QuantitySpec

    data class PercentOfPosition(val percent: Int) : QuantitySpec

    data object AllOfPosition : QuantitySpec
}

internal enum class ExportKind { ORDERS, TRADES, POSITIONS }

internal enum class GuardField { DEVIATION_PERCENT, NOTIONAL_PERCENT, SLIPPAGE_PERCENT }

/** Everything the terminal command line can ask the trading desk to do. Orders only ever fill the ticket. */
internal sealed interface TerminalCommand {
    data class Order(
        val side: String,
        val quantity: QuantitySpec,
        val symbol: String?,
        val type: String,
        val price: String?,
        val stopPrice: String?,
        val trailPercent: String?,
    ) : TerminalCommand

    data class GoTo(val symbol: String) : TerminalCommand

    data class CancelOrders(val symbol: String?) : TerminalCommand

    data class ClosePosition(val symbol: String?) : TerminalCommand

    data object CloseAll : TerminalCommand

    data class CreateAlert(val symbol: String?, val direction: String, val threshold: String) : TerminalCommand

    data class RiskSize(val riskPercent: String, val stop: String, val target: String?, val symbol: String?) : TerminalCommand

    data class Chart(val candles: Boolean?, val timeframeSeconds: Int?) : TerminalCommand

    data class Export(val kind: ExportKind) : TerminalCommand

    data class Confirmations(val enabled: Boolean) : TerminalCommand

    data class Notifications(val enabled: Boolean) : TerminalCommand

    data class Guard(val field: GuardField, val value: String) : TerminalCommand

    data object Help : TerminalCommand
}

internal sealed interface CommandParse {
    data class Ok(val command: TerminalCommand) : CommandParse

    data class Invalid(val message: String) : CommandParse

    data object NotACommand : CommandParse
}

/** Pure parser for the Bloomberg-style command line that lives in the command palette. */
internal object CommandLine {
    private val buyVerbs = setOf("buy", "b", "al", "alis", "alış")
    private val sellVerbs = setOf("sell", "s", "sat", "satis", "satış")
    private val goVerbs = setOf("go", "goto", "git", "sembol")
    private val cancelVerbs = setOf("cancel", "iptal")
    private val closeVerbs = setOf("close", "kapat")
    private val alertVerbs = setOf("alert", "alarm")
    private val exportVerbs = setOf("export", "disa", "dışa")
    private val helpVerbs = setOf("help", "yardim", "yardım", "?")
    private val allWords = setOf("all", "hepsi", "tumu", "tümü", "tum", "tüm")
    private val marketWords = setOf("mkt", "market", "piyasa")
    private val aboveWords = setOf("above", "over", "up", "ust", "üst", "ustu", "üstü", ">", ">=")
    private val belowWords = setOf("below", "under", "down", "alt", "alti", "altı", "<", "<=")
    private val onWords = setOf("on", "ac", "aç", "acik", "açık", "1")
    private val offWords = setOf("off", "kapali", "kapalı", "0")
    private val symbolPattern = Regex("^[a-z0-9][a-z0-9._-]{0,19}$")
    private val numberPattern = Regex("^(\\d+([.,]\\d+)?|[.,]\\d+)$")

    private val keywords =
        buyVerbs + sellVerbs + goVerbs + cancelVerbs + closeVerbs + alertVerbs + exportVerbs + helpVerbs +
            allWords + marketWords + aboveWords + belowWords + onWords + offWords +
            setOf("stop", "limit", "trail", "iz", "ioc", "fok", "target", "hedef", "risk", "tf", "candle", "candles", "mum", "line", "cizgi", "çizgi")

    fun parse(
        input: String,
        english: Boolean = false,
    ): CommandParse {
        val tokens = tokenize(input)
        if (tokens.isEmpty()) return CommandParse.NotACommand
        val verb = tokens.first()
        val args = tokens.drop(1)
        return when {
            verb in buyVerbs -> parseOrder("BUY", args, english)
            verb in sellVerbs -> parseOrder("SELL", args, english)
            verb in goVerbs -> parseGo(args, english)
            verb in cancelVerbs -> parseCancel(args, english)
            verb in closeVerbs -> parseClose(args, english)
            verb in alertVerbs -> parseAlert(args, english)
            verb == "risk" -> parseRisk(args, english)
            verb == "tf" || verb == "zaman" -> parseTimeframe(args, english)
            verb in setOf("candle", "candles", "mum") && args.isEmpty() -> ok(TerminalCommand.Chart(candles = true, timeframeSeconds = null))
            verb in setOf("line", "cizgi", "çizgi") && args.isEmpty() -> ok(TerminalCommand.Chart(candles = false, timeframeSeconds = null))
            verb in exportVerbs -> parseExport(args, english)
            verb == "confirm" || verb == "onay" -> parseSwitch(args, english) { TerminalCommand.Confirmations(it) }
            verb == "notify" || verb == "bildirim" -> parseSwitch(args, english) { TerminalCommand.Notifications(it) }
            verb == "guard" || verb == "koruma" -> parseGuard(args, english)
            verb in helpVerbs && args.isEmpty() -> ok(TerminalCommand.Help)
            else -> CommandParse.NotACommand
        }
    }

    /** One-line, human-readable summary of what running [command] does. */
    fun describe(
        command: TerminalCommand,
        english: Boolean,
    ): String =
        when (command) {
            is TerminalCommand.Order -> {
                val side = if (command.side == "BUY") (if (english) "BUY" else "AL") else if (english) "SELL" else "SAT"
                val quantity =
                    when (val q = command.quantity) {
                        is QuantitySpec.Absolute -> q.value
                        is QuantitySpec.PercentOfPosition -> "${q.percent}%"
                        QuantitySpec.AllOfPosition -> if (english) "ALL" else "TÜMÜ"
                    }
                val detail =
                    buildList {
                        command.symbol?.let(::add)
                        add(command.type)
                        command.price?.let { add("@ $it") }
                        command.stopPrice?.let { add("stop $it") }
                        command.trailPercent?.let { add("%$it") }
                    }.joinToString(" ")
                "$side $quantity $detail · " + if (english) "fill the ticket" else "bileti doldur"
            }
            is TerminalCommand.GoTo -> (if (english) "Go to " else "Git: ") + command.symbol
            is TerminalCommand.CancelOrders ->
                if (command.symbol == null) {
                    if (english) "Cancel ALL open orders" else "TÜM açık emirleri iptal et"
                } else {
                    (if (english) "Cancel open orders: " else "Açık emirleri iptal et: ") + command.symbol
                }
            is TerminalCommand.ClosePosition ->
                (if (english) "Close position: " else "Pozisyonu kapat: ") + (command.symbol ?: if (english) "selected symbol" else "seçili sembol")
            TerminalCommand.CloseAll -> if (english) "Close ALL positions" else "TÜM pozisyonları kapat"
            is TerminalCommand.CreateAlert ->
                "${if (english) "Alert" else "Alarm"} ${command.symbol ?: if (english) "selected symbol" else "seçili sembol"} " +
                    "${if (command.direction == "ABOVE") "≥" else "≤"} ${command.threshold}"
            is TerminalCommand.RiskSize ->
                (if (english) "Size by risk: " else "Riske göre lot: ") + "%${command.riskPercent} · stop ${command.stop}" +
                    (command.target?.let { " · ${if (english) "target" else "hedef"} $it" } ?: "")
            is TerminalCommand.Chart ->
                buildList {
                    command.candles?.let { add(if (it) (if (english) "Candles" else "Mum grafik") else if (english) "Line" else "Çizgi grafik") }
                    command.timeframeSeconds?.let { add(timeframeLabel(it)) }
                }.joinToString(" · ").ifEmpty { if (english) "Chart" else "Grafik" }
            is TerminalCommand.Export -> (if (english) "Export CSV: " else "CSV dışa aktar: ") + command.kind.name.lowercase()
            is TerminalCommand.Confirmations ->
                (if (english) "Order confirmation " else "Emir onayı ") + onOff(command.enabled, english)
            is TerminalCommand.Notifications ->
                (if (english) "Desktop notifications " else "Masaüstü bildirimleri ") + onOff(command.enabled, english)
            is TerminalCommand.Guard -> "${guardLabel(command.field, english)} = ${command.value}"
            TerminalCommand.Help -> if (english) "Command line help" else "Komut satırı yardımı"
        }

    fun timeframeLabel(seconds: Int): String =
        when {
            seconds % 3600 == 0 -> "${seconds / 3600}h"
            seconds % 60 == 0 -> "${seconds / 60}m"
            else -> "${seconds}s"
        }

    fun guardLabel(
        field: GuardField,
        english: Boolean,
    ): String =
        when (field) {
            GuardField.DEVIATION_PERCENT -> if (english) "Max price deviation %" else "Maks. fiyat sapması %"
            GuardField.NOTIONAL_PERCENT -> if (english) "Max order size % of equity" else "Maks. emir büyüklüğü % özkaynak"
            GuardField.SLIPPAGE_PERCENT -> if (english) "Max slippage %" else "Maks. kayma %"
        }

    val usage: List<Pair<String, String>> =
        listOf(
            "buy 10 BTCUSDT @ 65000" to "al 10 THYAO @ 250,5",
            "sell 50% mkt" to "sat tümü piyasa",
            "sell 5 stop 240 limit 238" to "sat 5 iz 2",
            "close THYAO · close all" to "kapat · kapat hepsi",
            "cancel all · cancel THYAO" to "iptal hepsi · iptal THYAO",
            "alert BTCUSDT above 70000" to "alarm THYAO alt 280",
            "risk 1% stop 64000 target 70000" to "risk 0,5 stop 240",
            "tf 5m · candles · line" to "mum · çizgi · tf 1m",
            "export orders|trades|positions" to "export emirler",
            "confirm on|off · notify on|off" to "onay kapalı · bildirim açık",
            "guard dev 5 · guard size 25 · guard slip 1" to "koruma sapma 5",
        )

    private fun ok(command: TerminalCommand) = CommandParse.Ok(command)

    private fun tokenize(input: String): List<String> =
        input.trim().lowercase()
            .replace("@", " @ ")
            .replace(Regex("(>=|<=|>|<)"), " $1 ")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }

    private fun number(token: String?): String? {
        if (token == null || !numberPattern.matches(token)) return null
        val normalized = token.replace(',', '.').let { if (it.startsWith(".")) "0$it" else it }
        val value = normalized.toBigDecimalOrNull() ?: return null
        return if (value.signum() > 0) value.stripTrailingZeros().toPlainString() else null
    }

    private fun isSymbol(token: String) = token !in keywords && symbolPattern.matches(token) && !numberPattern.matches(token)

    private fun parseOrder(
        side: String,
        args: List<String>,
        english: Boolean,
    ): CommandParse {
        var quantity: QuantitySpec? = null
        var symbol: String? = null
        var price: String? = null
        var stop: String? = null
        var trail: String? = null
        var market = false
        var tif: String? = null
        var limitKeyword = false
        var index = 0
        fun fail(tr: String, en: String) = CommandParse.Invalid(if (english) en else tr)
        while (index < args.size) {
            val token = args[index]
            when {
                token == "@" -> {
                    val next = args.getOrNull(index + 1) ?: return fail("@ sonrasında fiyat gerekli.", "A price is required after @.")
                    if (next in marketWords) {
                        market = true
                    } else {
                        price = number(next) ?: return fail("Geçersiz fiyat: $next", "Invalid price: $next")
                    }
                    index += 2
                    continue
                }
                token in marketWords -> market = true
                token == "ioc" || token == "fok" -> tif = token.uppercase()
                token == "limit" -> {
                    price = number(args.getOrNull(index + 1)) ?: return fail("limit sonrasında fiyat gerekli.", "limit needs a price.")
                    limitKeyword = true
                    index += 2
                    continue
                }
                token == "stop" -> {
                    stop = number(args.getOrNull(index + 1)) ?: return fail("stop sonrasında fiyat gerekli.", "stop needs a price.")
                    index += 2
                    continue
                }
                token == "trail" || token == "iz" -> {
                    trail = number(args.getOrNull(index + 1)) ?: return fail("iz/trail sonrasında yüzde gerekli.", "trail needs a percentage.")
                    index += 2
                    continue
                }
                token in allWords -> {
                    if (side != "SELL") return fail("'hepsi' yalnızca satışta kullanılabilir.", "'all' is only valid for sells.")
                    quantity = QuantitySpec.AllOfPosition
                }
                token.endsWith("%") && number(token.dropLast(1)) != null -> {
                    if (side != "SELL") return fail("Yüzde miktar yalnızca satışta kullanılabilir.", "Percent quantity is only valid for sells.")
                    val percent = number(token.dropLast(1))!!.toBigDecimal()
                    if (percent > BigDecimal(100)) return fail("Yüzde 100'ü aşamaz.", "Percent cannot exceed 100.")
                    if (percent.scale() > 0) return fail("Yüzde tam sayı olmalı.", "Percent must be a whole number.")
                    quantity = QuantitySpec.PercentOfPosition(percent.toInt())
                }
                number(token) != null -> {
                    if (quantity != null) return fail("Birden fazla miktar girildi: $token", "More than one quantity: $token")
                    quantity = QuantitySpec.Absolute(number(token)!!)
                }
                isSymbol(token) -> {
                    if (symbol != null) return fail("Birden fazla sembol girildi: $token", "More than one symbol: $token")
                    symbol = token.uppercase()
                }
                else -> return fail("Anlaşılmayan ifade: $token", "Unrecognised token: $token")
            }
            index++
        }
        val resolvedQuantity = quantity ?: return fail("Miktar gerekli. Örnek: al 10 BTCUSDT @ 65000", "Quantity required. Example: buy 10 BTCUSDT @ 65000")
        val type =
            when {
                trail != null ->
                    if (price != null || stop != null || market || tif != null) {
                        return fail("Trailing stop diğer fiyat alanlarıyla birleşmez.", "Trailing stop cannot be combined with other price fields.")
                    } else {
                        "TRAILING_STOP"
                    }
                market ->
                    if (price != null || stop != null || tif != null) {
                        return fail("Piyasa emri fiyat/stop almaz.", "A market order takes no price or stop.")
                    } else {
                        "MARKET"
                    }
                tif != null ->
                    if (price == null || stop != null) return fail("$tif için limit fiyatı gerekli (@ fiyat).", "$tif needs a limit price (@ price).") else tif
                stop != null -> if (price != null) "STOP_LIMIT" else "STOP"
                limitKeyword || price != null -> "LIMIT"
                else -> "LIMIT"
            }
        return ok(TerminalCommand.Order(side, resolvedQuantity, symbol, type, price, stop, trail))
    }

    private fun parseGo(
        args: List<String>,
        english: Boolean,
    ): CommandParse {
        val symbol = args.singleOrNull()?.takeIf { symbolPattern.matches(it) }
        return if (symbol == null) {
            CommandParse.Invalid(if (english) "Usage: go SYMBOL" else "Kullanım: git SEMBOL")
        } else {
            ok(TerminalCommand.GoTo(symbol.uppercase()))
        }
    }

    private fun parseCancel(
        args: List<String>,
        english: Boolean,
    ): CommandParse {
        val arg = args.singleOrNull()
        return when {
            arg != null && arg in allWords -> ok(TerminalCommand.CancelOrders(null))
            arg != null && isSymbol(arg) -> ok(TerminalCommand.CancelOrders(arg.uppercase()))
            else -> CommandParse.Invalid(if (english) "Usage: cancel all | cancel SYMBOL" else "Kullanım: iptal hepsi | iptal SEMBOL")
        }
    }

    private fun parseClose(
        args: List<String>,
        english: Boolean,
    ): CommandParse {
        if (args.isEmpty()) return ok(TerminalCommand.ClosePosition(null))
        val arg = args.singleOrNull()
        return when {
            arg != null && arg in allWords -> ok(TerminalCommand.CloseAll)
            arg != null && isSymbol(arg) -> ok(TerminalCommand.ClosePosition(arg.uppercase()))
            else -> CommandParse.Invalid(if (english) "Usage: close [SYMBOL | all]" else "Kullanım: kapat [SEMBOL | hepsi]")
        }
    }

    private fun parseAlert(
        args: List<String>,
        english: Boolean,
    ): CommandParse {
        val usage = if (english) "Usage: alert [SYMBOL] above|below PRICE" else "Kullanım: alarm [SEMBOL] üst|alt FİYAT"
        val symbols = args.filter { isSymbol(it) }
        val direction =
            args.firstNotNullOfOrNull { token ->
                when (token) {
                    in aboveWords -> "ABOVE"
                    in belowWords -> "BELOW"
                    else -> null
                }
            } ?: return CommandParse.Invalid(usage)
        val threshold = args.firstNotNullOfOrNull { number(it) } ?: return CommandParse.Invalid(usage)
        if (symbols.size > 1) return CommandParse.Invalid(usage)
        return ok(TerminalCommand.CreateAlert(symbols.firstOrNull()?.uppercase(), direction, threshold))
    }

    private fun parseRisk(
        args: List<String>,
        english: Boolean,
    ): CommandParse {
        val usage = if (english) "Usage: risk 1% stop PRICE [target PRICE]" else "Kullanım: risk 1% stop FİYAT [hedef FİYAT]"
        var risk: String? = null
        var stop: String? = null
        var target: String? = null
        var symbol: String? = null
        var index = 0
        while (index < args.size) {
            val token = args[index]
            when {
                token == "stop" -> {
                    stop = number(args.getOrNull(index + 1)) ?: return CommandParse.Invalid(usage)
                    index += 2
                    continue
                }
                token == "target" || token == "hedef" -> {
                    target = number(args.getOrNull(index + 1)) ?: return CommandParse.Invalid(usage)
                    index += 2
                    continue
                }
                risk == null && number(token.removeSuffix("%")) != null -> risk = number(token.removeSuffix("%"))
                isSymbol(token) && symbol == null -> symbol = token.uppercase()
                else -> return CommandParse.Invalid(usage)
            }
            index++
        }
        val riskValue = risk?.toBigDecimalOrNull()
        if (riskValue == null || stop == null) return CommandParse.Invalid(usage)
        if (riskValue > BigDecimal(100)) {
            return CommandParse.Invalid(if (english) "Risk cannot exceed 100%." else "Risk %100'ü aşamaz.")
        }
        return ok(TerminalCommand.RiskSize(risk!!, stop, target, symbol))
    }

    private fun parseTimeframe(
        args: List<String>,
        english: Boolean,
    ): CommandParse {
        val raw = args.singleOrNull()
        val match = raw?.let { Regex("^(\\d+)([smh])$").matchEntire(it) }
        val seconds =
            match?.let {
                val amount = it.groupValues[1].toIntOrNull() ?: return@let null
                when (it.groupValues[2]) {
                    "s" -> amount
                    "m" -> amount * 60
                    else -> amount * 3600
                }
            }
        return if (seconds == null || seconds !in 1..86_400) {
            CommandParse.Invalid(if (english) "Usage: tf 15s | 1m | 5m | 15m | 1h" else "Kullanım: tf 15s | 1m | 5m | 15m | 1h")
        } else {
            ok(TerminalCommand.Chart(candles = null, timeframeSeconds = seconds))
        }
    }

    private fun parseExport(
        args: List<String>,
        english: Boolean,
    ): CommandParse {
        val kind =
            when (args.singleOrNull()) {
                "orders", "emirler", "emir" -> ExportKind.ORDERS
                "trades", "islemler", "işlemler", "fills" -> ExportKind.TRADES
                "positions", "pozisyonlar", "portfoy", "portföy" -> ExportKind.POSITIONS
                else -> return CommandParse.Invalid(if (english) "Usage: export orders|trades|positions" else "Kullanım: export emirler|islemler|pozisyonlar")
            }
        return ok(TerminalCommand.Export(kind))
    }

    private fun parseSwitch(
        args: List<String>,
        english: Boolean,
        build: (Boolean) -> TerminalCommand,
    ): CommandParse =
        when (args.singleOrNull()) {
            in onWords -> ok(build(true))
            in offWords, "kapat" -> ok(build(false))
            else -> CommandParse.Invalid(if (english) "Usage: on | off" else "Kullanım: aç | kapat")
        }

    private fun parseGuard(
        args: List<String>,
        english: Boolean,
    ): CommandParse {
        val usage = if (english) "Usage: guard dev|size|slip PERCENT" else "Kullanım: koruma sapma|boyut|kayma YÜZDE"
        val field =
            when (args.getOrNull(0)) {
                "dev", "deviation", "sapma" -> GuardField.DEVIATION_PERCENT
                "size", "notional", "boyut" -> GuardField.NOTIONAL_PERCENT
                "slip", "slippage", "kayma" -> GuardField.SLIPPAGE_PERCENT
                else -> return CommandParse.Invalid(usage)
            }
        val value = number(args.getOrNull(1)) ?: return CommandParse.Invalid(usage)
        if (args.size != 2) return CommandParse.Invalid(usage)
        if (value.toBigDecimal() > BigDecimal(1000)) return CommandParse.Invalid(usage)
        return ok(TerminalCommand.Guard(field, value))
    }

    private fun onOff(
        enabled: Boolean,
        english: Boolean,
    ) = if (enabled) (if (english) "ON" else "AÇIK") else if (english) "OFF" else "KAPALI"
}
