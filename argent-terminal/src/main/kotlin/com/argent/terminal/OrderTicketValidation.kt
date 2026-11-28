package com.argent.terminal

import java.math.BigDecimal
import java.math.RoundingMode

/** Raw, still-editable order ticket fields exactly as typed by the user. */
internal data class TicketFields(
    val side: String,
    val type: String,
    val price: String,
    val stopPrice: String,
    val trailPercent: String,
    val ocoPrices: List<String>,
    val qty: String,
)

/** Instrument constraints and the latest market price the ticket is validated against. */
internal data class TicketMarket(
    val instrumentLoaded: Boolean,
    val lotSize: String?,
    val tickSize: String?,
    val marketPrice: String?,
)

/** Pure order-ticket rules, kept free of UI types so they can be unit-tested. */
internal object OrderTicketValidation {
    private val limitTypes = setOf("LIMIT", "IOC", "FOK", "STOP_LIMIT")
    private val stopTypes = setOf("STOP", "STOP_LIMIT")
    private val groupTypes = setOf("OCO", "BRACKET")
    private val maxTrailPercent = BigDecimal("20")

    /** Returns the first validation problem, or null when the ticket can be submitted. */
    fun validate(
        fields: TicketFields,
        market: TicketMarket,
    ): String? {
        val quantity = fields.qty.toBigDecimalOrNull()
        val price = fields.price.toBigDecimalOrNull()
        val stopPrice = fields.stopPrice.toBigDecimalOrNull()
        val lotSize = market.lotSize?.toBigDecimalOrNull()
        val tickSize = market.tickSize?.toBigDecimalOrNull()
        val type = fields.type
        return when {
            !market.instrumentLoaded -> "Enstrüman bilgisi yükleniyor."
            quantity == null || quantity.signum() <= 0 -> "Miktar pozitif bir sayı olmalı."
            lotSize != null && quantity.remainder(lotSize).signum() != 0 ->
                "Miktar lot adımına uygun değil (${market.lotSize})."
            type == "MARKET" && market.marketPrice == null -> "Piyasa fiyatı henüz alınmadı."
            type in limitTypes && (price == null || price.signum() <= 0) -> "Limit fiyatı pozitif bir sayı olmalı."
            type in stopTypes && (stopPrice == null || stopPrice.signum() <= 0) -> "Stop fiyatı pozitif bir sayı olmalı."
            type == "TRAILING_STOP" && !validTrail(fields) ->
                "İz süren stop yalnızca SAT pozisyonlarında, %0–20 aralığında kullanılabilir."
            type in groupTypes && !validGroup(fields) -> "SAT yönünde dört pozitif tetikleme/limit fiyatı girin."
            type in limitTypes && tickSize != null && price != null && price.remainder(tickSize).signum() != 0 ->
                "Fiyat tick adımına uygun değil (${market.tickSize})."
            type in stopTypes && tickSize != null && stopPrice != null && stopPrice.remainder(tickSize).signum() != 0 ->
                "Stop fiyatı tick adımına uygun değil (${market.tickSize})."
            else -> null
        }
    }

    /** Estimated order value as a plain string with two decimals, or an em dash when it cannot be computed. */
    fun notional(
        fields: TicketFields,
        marketPrice: String?,
    ): String =
        runCatching {
            val reference =
                when (fields.type) {
                    "MARKET", "TRAILING_STOP" -> marketPrice ?: "0"
                    "STOP" -> fields.stopPrice.ifBlank { "0" }
                    else -> fields.price.ifBlank { "0" }
                }
            BigDecimal(reference)
                .multiply(BigDecimal(fields.qty.ifBlank { "0" }))
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString()
        }.getOrElse { "—" }

    private fun validTrail(fields: TicketFields): Boolean {
        if (fields.side != "SELL") return false
        val trail = fields.trailPercent.toBigDecimalOrNull() ?: return false
        return trail.signum() > 0 && trail <= maxTrailPercent
    }

    private fun validGroup(fields: TicketFields): Boolean {
        if (fields.type == "BRACKET" && fields.side != "SELL") return false
        return fields.ocoPrices.all { value -> value.toBigDecimalOrNull()?.let { it.signum() > 0 } == true }
    }
}
