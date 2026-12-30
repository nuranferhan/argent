package com.argent.terminal

import com.argent.client.core.HealthDto

/** Builds the health banner text and keeps one failed poll from turning the status strip red. */
internal object GatewayHealth {
    /** Banner used when the gateway is reachable but does not share per-service details. */
    const val DETAIL_UNAVAILABLE = "INFRA OK · GATEWAY OK · SERVIS DETAYI YOK"
    const val OFFLINE = "GATEWAY'E BAĞLANILAMIYOR · YENİDEN DENENİYOR"

    fun banner(h: HealthDto): String =
        if (h.status == "UP") {
            buildString {
                append("INFRA OK · ")
                append(if (h.matchingEngine) "ENGINE OK" else "ENGINE PAUSED")
                append(" · ")
                append(h.executionMode.replace('_', ' '))
                append(" · CRYPTO ")
                append(h.cryptoMarketData)
                append(" · BIST ")
                append(h.bistMarketData)
            }
        } else {
            buildString {
                append("INFRA DEGRADED")
                if (!h.postgres) append(" · DB")
                if (!h.redis) append(" · REDIS")
                if (!h.rabbit) append(" · MQ")
                if (!h.invariantOk) append(" · LEDGER")
                if (!h.matchingEngine) append(" · ENGINE PAUSED")
            }
        }
}

/** Records the last time any gateway call succeeded (prices, order book, REST reads). */
internal class ContactClock(private val now: () -> Long = System::currentTimeMillis) {
    @Volatile private var last = 0L

    fun mark() {
        last = now()
    }

    fun recent(withinMs: Long): Boolean = last != 0L && now() - last <= withinMs
}

/**
 * Turns health poll results into the banner text. Red ("offline") needs several consecutive
 * failures with no other successful gateway contact; a single timeout keeps the last banner.
 */
internal class HealthTracker(
    private val failureThreshold: Int = 3,
    private var banner: String = "…",
) {
    private var failures = 0

    val current: String get() = banner

    fun success(text: String): String {
        failures = 0
        banner = text
        return banner
    }

    /** Gateway answered, but without health details. */
    fun reachableWithoutDetails(): String {
        failures = 0
        if (!banner.startsWith("INFRA")) banner = GatewayHealth.DETAIL_UNAVAILABLE
        return banner
    }

    /** The health call failed (timeout or network). [otherContact] is true if other calls succeeded recently. */
    fun failure(otherContact: Boolean): String {
        if (otherContact) {
            failures = 0
            if (!banner.startsWith("INFRA")) banner = GatewayHealth.DETAIL_UNAVAILABLE
            return banner
        }
        failures++
        if (failures >= failureThreshold) banner = GatewayHealth.OFFLINE
        return banner
    }
}
