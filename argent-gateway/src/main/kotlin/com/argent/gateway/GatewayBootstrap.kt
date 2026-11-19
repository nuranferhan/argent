package com.argent.gateway

import com.argent.common.domain.AssetClass
import com.argent.common.domain.Instruments
import com.argent.gateway.auth.AuthService
import com.argent.gateway.mm.LIQUIDITY_ASSET_CLASSES
import com.argent.gateway.auth.UserRole
import com.argent.gateway.config.AppConfig
import com.argent.ledger.LedgerService
import com.auth0.jwt.JWT
import io.ktor.server.routing.get
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.security.MessageDigest

private val log = LoggerFactory.getLogger("ArgentGatewayBootstrap")

internal fun secureTokenMatches(
    expected: String?,
    authorization: String?,
): Boolean {
    if (expected.isNullOrBlank() || authorization.isNullOrBlank()) return false
    val supplied = authorization.removePrefix("Bearer ").trim().toByteArray(Charsets.UTF_8)
    return MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), supplied)
}

/**
 * Starting paper balances, identical for every account. TRY funds BIST instruments, USDT funds crypto pairs and
 * USD funds US equities/ETFs. Deposits are idempotent per (user, asset, key), so calling this on every login
 * credits each asset exactly once; accounts created before USD existed are topped up automatically.
 */
internal val STARTER_BALANCES: List<Pair<String, BigDecimal>> =
    listOf(
        "TRY" to BigDecimal("500000"),
        "USDT" to BigDecimal("25000"),
        "USD" to BigDecimal("25000"),
    )

internal fun seedBalanceForPublicTrader(
    ledger: LedgerService,
    accessToken: String,
) {
    val claims = JWT.decode(accessToken)
    if (claims.getClaim("tenantId").asString() == AuthService.PUBLIC_TENANT_ID) {
        seedPublicPaperBalance(
            ledger,
            claims.subject,
        )
    }
}

internal fun seedPublicPaperBalance(
    ledger: LedgerService,
    userId: String,
) {
    // Each asset is funded independently so one failure never leaves the account without the others.
    STARTER_BALANCES.forEach { (asset, amount) ->
        runCatching { ledger.deposit(userId, asset, amount, "public-signup-v1") }
            .onFailure { log.error("Starting {} balance could not be credited for {}", asset, userId, it) }
    }
}

internal fun bootstrap(
    config: AppConfig,
    auth: AuthService,
    ledger: LedgerService,
) {
    val email = config.bootstrapAdminEmail
    val pass = config.bootstrapAdminPassword
    if (!email.isNullOrBlank() && !pass.isNullOrBlank()) {
        val admin =
            auth.findByEmail(email) ?: auth.register(email, pass, "Admin", UserRole.ADMIN).also {
                log.info("Bootstrap ADMIN id={} email={}", it.id, it.email)
            }
        check(admin.role == UserRole.ADMIN) {
            "BOOTSTRAP_ADMIN_EMAIL belongs to a non-admin account; refusing automatic privilege escalation"
        }
        if (config.seedDemoFunds) {
            // Same starting balances as every other account.
            seedPublicPaperBalance(ledger, admin.id)
            log.warn("Starting paper balances applied to admin account id={}", admin.id)
        }
    }
    if (config.seedMarketMaker) {
        val mm = registerLiquidityAccount(auth, "mm@argent.local", config.marketMakerPassword, "Liquidity")
        if (mm != null) {
            fundLiquidityAccount(ledger, mm.id, "seed-mm", 1)
            log.warn("Development demo funds applied to market maker id={}", mm.id)
        }
        // Simulated "other users": separate accounts that rest orders and trade with the market maker and each other.
        (1..CROWD_BOT_COUNT).forEach { index ->
            val bot = registerLiquidityAccount(auth, crowdBotEmail(index), config.marketMakerPassword, "Bot $index")
            if (bot != null) fundLiquidityAccount(ledger, bot.id, "seed-bot", 10)
        }
    }
}

internal const val CROWD_BOT_COUNT = 4

internal fun crowdBotEmail(index: Int): String = "bot$index@argent.local"

private fun registerLiquidityAccount(
    auth: AuthService,
    email: String,
    password: String,
    displayName: String,
) = try {
    auth.register(email, password, displayName, UserRole.MARKET_MAKER)
} catch (_: IllegalArgumentException) {
    auth.findByEmail(email)
}

/**
 * Funds a liquidity account for EVERY simulated instrument (crypto, BIST, US equities and funds). Previously only a
 * handful of BIST/crypto assets were funded, so US equities and funds had no liquidity at all. Deposits are
 * idempotent per (account, asset, key), so this is safe on every start and tops up newly added instruments.
 * [divisor] scales the amounts down for the smaller crowd accounts.
 */
internal fun fundLiquidityAccount(
    ledger: LedgerService,
    userId: String,
    keyPrefix: String,
    divisor: Int,
) {
    val instruments = Instruments.all.filter { it.active && it.assetClass in LIQUIDITY_ASSET_CLASSES }
    val quoteAmounts = mapOf("TRY" to BigDecimal("100000000"), "USDT" to BigDecimal("5000000"), "USD" to BigDecimal("5000000"))
    val cryptoAmounts =
        mapOf(
            "BTC" to BigDecimal("50"), "ETH" to BigDecimal("400"), "SOL" to BigDecimal("5000"),
            "BNB" to BigDecimal("1500"), "XRP" to BigDecimal("800000"), "DOGE" to BigDecimal("10000000"),
            "ADA" to BigDecimal("5000000"), "AVAX" to BigDecimal("80000"), "LINK" to BigDecimal("100000"),
            "TRX" to BigDecimal("4000000"), "DOT" to BigDecimal("600000"), "LTC" to BigDecimal("15000"),
            "BCH" to BigDecimal("3000"), "TON" to BigDecimal("700000"), "XLM" to BigDecimal("6000000"),
        )
    val funding = linkedMapOf<String, BigDecimal>()
    instruments.map { it.quoteAsset }.distinct().forEach { quote ->
        funding[quote] = quoteAmounts[quote] ?: BigDecimal("1000000")
    }
    instruments.forEach { instrument ->
        funding.putIfAbsent(
            instrument.baseAsset,
            if (instrument.assetClass == AssetClass.CRYPTO) {
                cryptoAmounts[instrument.baseAsset] ?: BigDecimal("1000")
            } else {
                BigDecimal("50000")
            },
        )
    }
    funding.forEach { (asset, amount) ->
        runCatching {
            ledger.deposit(userId, asset, amount.divide(BigDecimal(divisor)), "$keyPrefix-$asset")
        }.onFailure { log.error("Liquidity funding of {} failed for {}", asset, userId, it) }
    }
}
