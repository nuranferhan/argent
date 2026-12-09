package com.argent.terminal

import com.argent.client.core.OrderDto
import com.argent.client.core.TradeDto
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal object CsvExport {
    private val stampFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    fun delimiterFor(language: String): Char = if (language == "en") ',' else ';'

    fun render(
        header: List<String>,
        rows: List<List<String>>,
        delimiter: Char,
    ): String =
        buildString {
            append(header.joinToString(delimiter.toString()) { escape(it, delimiter) })
            append("\r\n")
            rows.forEach { row ->
                append(row.joinToString(delimiter.toString()) { escape(it, delimiter) })
                append("\r\n")
            }
        }

    fun escape(
        value: String,
        delimiter: Char,
    ): String {
        val guarded = if (isFormulaLike(value)) "'$value" else value
        val needsQuotes = guarded.any { it == delimiter || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) "\"" + guarded.replace("\"", "\"\"") + "\"" else guarded
    }

    fun orders(
        orders: List<OrderDto>,
        delimiter: Char,
    ): String =
        render(
            listOf("id", "client_order_id", "symbol", "side", "type", "status", "price", "stop_price", "quantity", "filled", "remaining", "created_utc", "updated_utc"),
            orders.sortedBy { it.createdAt }.map {
                listOf(
                    it.id, it.clientOrderId.orEmpty(), it.symbol, it.side, it.type, it.status, it.price.orEmpty(), it.stopPrice.orEmpty(),
                    it.quantity, it.filledQuantity, it.remainingQuantity, iso(it.createdAt), iso(it.updatedAt),
                )
            },
            delimiter,
        )

    fun trades(
        trades: List<TradeDto>,
        delimiter: Char,
    ): String =
        render(
            listOf("id", "symbol", "price", "quantity", "notional", "buy_order_id", "sell_order_id", "executed_utc"),
            trades.sortedBy { it.executedAt }.map {
                val notional =
                    runCatching { it.price.toBigDecimal().multiply(it.quantity.toBigDecimal()).stripTrailingZeros().toPlainString() }
                        .getOrDefault("")
                listOf(it.id, it.symbol, it.price, it.quantity, notional, it.buyOrderId, it.sellOrderId, iso(it.executedAt))
            },
            delimiter,
        )

    fun positions(
        rows: List<PositionRow>,
        delimiter: Char,
    ): String =
        render(
            listOf("symbol", "quote", "quantity", "avg_entry", "mark", "market_value", "unrealized_pnl", "unrealized_pct", "realized_pnl", "weight_pct"),
            rows.map {
                listOf(
                    it.symbol, it.quoteAsset, it.quantity.stripTrailingZeros().toPlainString(), it.averageEntry.stripTrailingZeros().toPlainString(),
                    it.mark?.stripTrailingZeros()?.toPlainString().orEmpty(), PositionAnalytics.format(it.marketValue).takeIf { v -> v != "—" }.orEmpty(),
                    PositionAnalytics.format(it.unrealized).takeIf { v -> v != "—" }.orEmpty(),
                    it.unrealizedPercent?.let { v -> String.format(java.util.Locale.US, "%.4f", v) }.orEmpty(),
                    PositionAnalytics.format(it.realized),
                    it.weightPercent?.let { v -> String.format(java.util.Locale.US, "%.4f", v) }.orEmpty(),
                )
            },
            delimiter,
        )

    fun fileName(
        kind: ExportKind,
        now: ZonedDateTime = ZonedDateTime.now(),
    ): String = "argent-${kind.name.lowercase()}-${stampFormat.format(now)}.csv"

    fun defaultDirectory(): Path = Paths.get(System.getProperty("user.home"), "ARGENT", "exports")

    fun write(
        directory: Path,
        name: String,
        content: String,
    ): Path {
        Files.createDirectories(directory)
        val target = directory.resolve(name)
        Files.write(target, ("﻿" + content).toByteArray(StandardCharsets.UTF_8))
        return target
    }

    private fun iso(epochMillis: Long): String =
        if (epochMillis <= 0) "" else DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneOffset.UTC))

    private fun isFormulaLike(value: String): Boolean {
        val first = value.firstOrNull() ?: return false
        return when (first) {
            '=', '+', '@', '\t', '\r' -> true
            '-' -> value.toBigDecimalOrNull() == null
            else -> false
        }
    }
}
