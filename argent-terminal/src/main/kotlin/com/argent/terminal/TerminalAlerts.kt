package com.argent.terminal

import com.argent.client.core.OrderUpdateDto
import com.argent.client.core.PriceAlertDto

internal data class TerminalNotice(val title: String, val message: String)

internal class AlertWatcher {
    private var known: Map<String, String>? = null

    fun update(current: List<PriceAlertDto>): List<PriceAlertDto> {
        val previous = known
        known = current.associate { it.id to it.state }
        if (previous == null) return emptyList()
        return current.filter { it.state != "ACTIVE" && previous[it.id] == "ACTIVE" }
    }

    fun reset() {
        known = null
    }
}

internal object TerminalAlerts {
    fun priceAlertNotice(
        alert: PriceAlertDto,
        english: Boolean,
    ): TerminalNotice {
        val comparator = if (alert.direction == "ABOVE") "≥" else "≤"
        val price = alert.triggeredPrice ?: alert.threshold
        return TerminalNotice(
            title = if (english) "Price alert · ${alert.symbol}" else "Fiyat alarmı · ${alert.symbol}",
            message = "${alert.symbol} $comparator ${alert.threshold} · ${if (english) "triggered at" else "tetiklendi"} $price",
        )
    }

    fun orderNotice(
        update: OrderUpdateDto,
        english: Boolean,
    ): TerminalNotice? {
        val label =
            when (update.status.uppercase()) {
                "FILLED" -> if (english) "Order filled" else "Emir doldu"
                "PARTIALLY_FILLED" -> if (english) "Order partially filled" else "Emir kısmen doldu"
                "REJECTED" -> if (english) "Order rejected" else "Emir reddedildi"
                "CANCELLED", "CANCELED" -> if (english) "Order cancelled" else "Emir iptal edildi"
                "EXPIRED" -> if (english) "Order expired" else "Emir süresi doldu"
                else -> return null
            }
        return TerminalNotice(label, "${update.symbol} · ${update.orderId.take(8)}")
    }
}
