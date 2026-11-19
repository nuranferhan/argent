package com.argent.gateway.mm

import com.argent.common.domain.AssetClass
import com.argent.common.domain.Instrument
import com.argent.common.domain.Instruments
import com.argent.common.domain.Order
import com.argent.engine.MatchingEngine
import com.argent.gateway.api.PlaceOrderRequest
import com.argent.gateway.order.OrderRepository
import com.argent.gateway.trading.TradingService
import com.argent.ledger.LedgerService
import com.argent.market.MarketDataService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/** Instrument classes the simulated liquidity trades (derivative contracts are left alone). */
internal val LIQUIDITY_ASSET_CLASSES = setOf(AssetClass.CRYPTO, AssetClass.EQUITY, AssetClass.US_EQUITY, AssetClass.FUND)

/**
 * Simulated order-book liquidity.
 *
 *  - The market maker ([userId]) keeps a multi-level bid/ask ladder around the live simulated price on every
 *    instrument and constantly re-quotes it, so the book is deep and moves.
 *  - The "crowd" ([crowdUserIds]) are separate bot accounts. They rest small limit orders of their own and take
 *    liquidity with small immediate-or-cancel orders, so real trades print and the tape, volume and chart move.
 *
 * Every order goes through the same [TradingService]/matching engine as human orders, so registered users trade
 * against, and see, exactly the same book. The kill switch stops and cancels the market maker and the crowd.
 */
class LiquidityProvider(
    private val userId: String,
    private val trading: TradingService,
    private val engine: MatchingEngine,
    private val market: MarketDataService,
    private val orders: OrderRepository,
    private val ledger: LedgerService,
    private val scope: CoroutineScope,
    private val controlStore: MarketMakerControlStore,
    private val maxQuoteNotional: BigDecimal = System.getenv("MM_MAX_QUOTE_NOTIONAL")?.let(::BigDecimal) ?: BigDecimal("5000"),
    // Inventory cap in quote currency. The market maker starts with 50 000 shares of every equity; with the former
    // 10 000 000 default, any share priced above ~200 already exceeded the cap, so no bid was ever quoted.
    private val maxInventoryNotional: BigDecimal = System.getenv("MM_MAX_INVENTORY_NOTIONAL")?.let(::BigDecimal) ?: BigDecimal("10000000000"),
    private val maxQuoteAgeMs: Long = 10_000,
    private val crowdUserIds: List<String> = emptyList(),
) {
    private val log = LoggerFactory.getLogger(LiquidityProvider::class.java)
    private val enabled = AtomicBoolean(false)
    private val controlLock = Mutex()
    private val random = Random.Default

    @Volatile private var worker: Job? = null

    init {
        require(maxQuoteNotional.signum() > 0 && maxInventoryNotional >= maxQuoteNotional) {
            "Market-maker inventory notional cap must be at least its positive quote notional cap"
        }
    }

    val isEnabled: Boolean get() = enabled.get()
    val quoteNotionalLimit: String get() = maxQuoteNotional.stripTrailingZeros().toPlainString()
    val inventoryNotionalLimit: String get() = maxInventoryNotional.stripTrailingZeros().toPlainString()
    val quoteAgeLimitMs: Long get() = maxQuoteAgeMs

    private val allUserIds: List<String> get() = listOf(userId) + crowdUserIds

    @Synchronized
    fun start() {
        if (worker?.isActive == true) return
        enabled.set(controlStore.isEnabled())
        if (!enabled.get()) return
        launchWorker()
    }

    suspend fun resume() =
        controlLock.withLock {
            controlStore.setEnabled(true)
            enabled.set(true)
            if (worker?.isActive != true) launchWorker()
        }

    private fun launchWorker() {
        worker =
            scope.launch {
                delay(1_500)
                while (isActive) {
                    if (enabled.get()) {
                        runCatching { cycle() }.onFailure { log.debug("Liquidity cycle: {}", it.message) }
                    }
                    delay(CYCLE_MS)
                }
            }
    }

    suspend fun killSwitch(): Int =
        controlLock.withLock {
            controlStore.setEnabled(false)
            enabled.set(false)
            worker?.cancelAndJoin()
            var cancelled = 0
            allUserIds.forEach { uid ->
                orders.findActiveByUser(uid).forEach { order ->
                    if (runCatching { trading.cancel(uid, order.id, order.symbol) }.getOrDefault(false)) cancelled++
                }
            }
            val leftovers = allUserIds.sumOf { orders.findActiveByUser(it).size }
            check(
                leftovers == 0,
            ) { "Market maker stopped but $leftovers resting orders could not be cancelled" }
            cancelled
        }

    private suspend fun cycle() {
        val instruments =
            Instruments.all.filter {
                it.active && it.assetClass in LIQUIDITY_ASSET_CLASSES && Instruments.isTradable(it.symbol)
            }
        val resting = orders.findActiveByUser(userId).groupBy { it.symbol }
        instruments.forEach { instrument ->
            if (!enabled.get()) return
            runCatching { maintainLadder(instrument, resting[instrument.symbol].orEmpty()) }
                .onFailure { log.debug("MM {}: {}", instrument.symbol, it.message) }
        }
        if (crowdUserIds.isNotEmpty() && enabled.get() && instruments.isNotEmpty()) {
            runCatching { crowdStep(instruments) }.onFailure { log.debug("Crowd: {}", it.message) }
        }
    }

    /** Fresh simulated last price, or null (and the symbol's quotes are withdrawn) when the feed is missing or stale. */
    private suspend fun freshLast(
        symbol: String,
        live: List<Order>,
    ): BigDecimal? {
        val ticker = market.lastTicker(symbol)
        if (ticker == null || System.currentTimeMillis() - ticker.timestamp > maxQuoteAgeMs) {
            // Do not leave previously quoted synthetic prices resting when the feed is unavailable.
            live.forEach { trading.cancel(it.userId, it.id, symbol) }
            return null
        }
        return BigDecimal(ticker.price).takeIf { it.signum() > 0 }
    }

    private suspend fun maintainLadder(
        instrument: Instrument,
        live: List<Order>,
    ) {
        val symbol = instrument.symbol
        val last = freshLast(symbol, live) ?: return
        val tick = BigDecimal(instrument.tickSize)
        val lot = BigDecimal(instrument.lotSize)
        val minGap = last.multiply(BigDecimal("0.0003"))
        val maxDrift = last.multiply(BigDecimal("0.0100"))

        // 1. Withdraw quotes the price has run away from (too close to / through the market, or too far away),
        //    plus one random order now and then so the book visibly breathes.
        val stale =
            live.filter { order ->
                val px = order.priceBd()
                px.signum() <= 0 ||
                    (order.side.name == "BUY" && (px >= last - minGap || last - px > maxDrift)) ||
                    (order.side.name == "SELL" && (px <= last + minGap || px - last > maxDrift))
            }.toMutableList()
        val rest = live.filterNot { it in stale }
        if (rest.isNotEmpty() && random.nextDouble() < CHURN_PROBABILITY) stale.add(rest.random(random))
        stale.forEach { trading.cancel(userId, it.id, symbol) }
        val kept = live.filterNot { it in stale }

        // 2. Top the ladder up on both sides (at most a few new orders per cycle so it builds up and moves naturally).
        val strategyCap =
            when {
                instrument.assetClass != AssetClass.CRYPTO -> BigDecimal("60")
                instrument.baseAsset in LEGACY_CRYPTO_BASES -> BigDecimal("0.15")
                // Newer pairs trade from $0.1 to $600 per coin, so a coin-count cap is meaningless: size by value.
                else -> CRYPTO_TOP_QUOTE_NOTIONAL.divide(last, instrument.qtyScale + 8, RoundingMode.DOWN)
            }
        val notionalCap = maxQuoteNotional.divide(last, instrument.qtyScale + 8, RoundingMode.DOWN)
        val topQty = strategyCap.min(notionalCap)
        if (LadderMath.alignToLot(topQty, lot, instrument.qtyScale).signum() <= 0) return
        val step = last.multiply(LadderMath.LEVEL_STEP).divide(BigDecimal(2), 12, RoundingMode.HALF_UP)

        for (buy in listOf(true, false)) {
            val side = if (buy) "BUY" else "SELL"
            val sideOrders = kept.filter { it.side.name == side }
            val targets =
                LadderMath.ladder(last, buy, LEVELS, tick, instrument.priceScale)
                    .filter { target -> sideOrders.none { (it.priceBd() - target).abs() <= step } }
                    .shuffled(random)
                    .take(MAX_NEW_PER_SIDE)
            if (targets.isEmpty()) continue
            var openQty = sideOrders.fold(BigDecimal.ZERO) { acc, order -> acc + order.remainingBd() }
            for (target in targets) {
                // Deeper levels carry more size; every order gets a random fraction so the sizes look organic.
                val fraction = BigDecimal(0.25 + random.nextDouble() * 0.75).setScale(4, RoundingMode.HALF_UP)
                val qty = LadderMath.alignToLot(topQty.multiply(fraction), lot, instrument.qtyScale).max(lot)
                if (buy) {
                    val currentBase = ledger.getBalance(userId, instrument.baseAsset).totalBd()
                    val inventoryCap = maxInventoryNotional.divide(last, instrument.qtyScale + 8, RoundingMode.DOWN)
                    if (currentBase + openQty + qty > inventoryCap) continue
                } else {
                    val availableBase = ledger.getBalance(userId, instrument.baseAsset).availableBd()
                    if (availableBase < qty) continue
                }
                val result =
                    trading.placeOrder(
                        userId,
                        PlaceOrderRequest(
                            symbol,
                            side,
                            "LIMIT",
                            target.toPlainString(),
                            qty.toPlainString(),
                            "mm-${side.lowercase()}-$symbol-${System.nanoTime()}",
                        ),
                    )
                if (result.accepted) openQty += qty
            }
        }
    }

    // ---------------------------------------------------------------- crowd ("other users")

    private suspend fun crowdStep(instruments: List<Instrument>) {
        val now = System.currentTimeMillis()
        val crowdOrders = crowdUserIds.associateWith { orders.findActiveByUser(it) }
        // Crowd orders do not sit forever: after a while some are withdrawn, as a real user would.
        crowdOrders.forEach { (uid, list) ->
            list.filter { now - it.createdAt > CROWD_ORDER_TTL_MS && random.nextDouble() < 0.35 }.take(2)
                .forEach { trading.cancel(uid, it.id, it.symbol) }
        }
        repeat(TAKERS_PER_CYCLE) {
            if (random.nextDouble() < TAKE_PROBABILITY) {
                runCatching { takeLiquidity(instruments.random(random), crowdUserIds.random(random)) }
                    .onFailure { log.debug("Crowd take: {}", it.message) }
            }
        }
        if (random.nextDouble() < REST_PROBABILITY) {
            val instrument = instruments.random(random)
            val bot = crowdUserIds.random(random)
            runCatching { restPassively(instrument, bot, crowdOrders[bot].orEmpty().filter { it.symbol == instrument.symbol }) }
                .onFailure { log.debug("Crowd rest: {}", it.message) }
        }
    }

    /** A small immediate-or-cancel order priced at the best opposite level, so it trades against the book. */
    private suspend fun takeLiquidity(
        instrument: Instrument,
        bot: String,
    ) {
        val symbol = instrument.symbol
        if (freshLast(symbol, emptyList()) == null) return
        val buy = random.nextBoolean()
        val depth = engine.depth(symbol, 3)
        val level = (if (buy) depth.asks else depth.bids).firstOrNull() ?: return
        val price = BigDecimal(level.price)
        if (price.signum() <= 0) return
        val lot = BigDecimal(instrument.lotSize)
        val cap =
            maxQuoteNotional.divide(BigDecimal(3), 12, RoundingMode.HALF_UP)
                .divide(price, instrument.qtyScale + 8, RoundingMode.DOWN)
        val wanted = cap.multiply(BigDecimal(0.1 + random.nextDouble() * 0.9))
        val qty = LadderMath.alignToLot(wanted.min(BigDecimal(level.quantity)), lot, instrument.qtyScale)
        if (qty.signum() <= 0) return
        if (buy) {
            if (ledger.getBalance(bot, instrument.quoteAsset).availableBd() < price.multiply(qty)) return
        } else {
            if (ledger.getBalance(bot, instrument.baseAsset).availableBd() < qty) return
        }
        trading.placeOrder(
            bot,
            PlaceOrderRequest(
                symbol,
                if (buy) "BUY" else "SELL",
                "IOC",
                level.price,
                qty.toPlainString(),
                "bot-take-$symbol-${System.nanoTime()}",
            ),
        )
    }

    /** A small resting limit order a few ticks to a few tenths of a percent away from the market. */
    private suspend fun restPassively(
        instrument: Instrument,
        bot: String,
        mine: List<Order>,
    ) {
        val symbol = instrument.symbol
        val last = freshLast(symbol, emptyList()) ?: return
        if (mine.size >= MAX_CROWD_ORDERS_PER_SYMBOL) return
        val buy = random.nextBoolean()
        val side = if (buy) "BUY" else "SELL"
        // A bot never quotes both sides of one symbol: its own orders must not cross each other (self-trade prevention).
        if (mine.any { it.side.name != side }) return
        val tick = BigDecimal(instrument.tickSize)
        val lot = BigDecimal(instrument.lotSize)
        val offset = BigDecimal(0.0008 + random.nextDouble() * 0.0035)
        val raw = if (buy) last.multiply(BigDecimal.ONE - offset) else last.multiply(BigDecimal.ONE + offset)
        val price = LadderMath.roundToTick(raw, tick, if (buy) RoundingMode.FLOOR else RoundingMode.CEILING, instrument.priceScale)
        if (price.signum() <= 0) return
        val cap =
            maxQuoteNotional.divide(BigDecimal(4), 12, RoundingMode.HALF_UP)
                .divide(price, instrument.qtyScale + 8, RoundingMode.DOWN)
        val qty =
            LadderMath.alignToLot(cap.multiply(BigDecimal(0.15 + random.nextDouble() * 0.85)), lot, instrument.qtyScale).max(lot)
        if (buy) {
            if (ledger.getBalance(bot, instrument.quoteAsset).availableBd() < price.multiply(qty)) return
        } else {
            if (ledger.getBalance(bot, instrument.baseAsset).availableBd() < qty) return
        }
        trading.placeOrder(
            bot,
            PlaceOrderRequest(symbol, side, "LIMIT", price.toPlainString(), qty.toPlainString(), "bot-rest-$symbol-${System.nanoTime()}"),
        )
    }

    private companion object {
        const val CYCLE_MS = 1_000L
        val LEGACY_CRYPTO_BASES = setOf("BTC", "ETH", "SOL")
        val CRYPTO_TOP_QUOTE_NOTIONAL: BigDecimal = BigDecimal("2000")
        const val LEVELS = 6
        const val MAX_NEW_PER_SIDE = 3
        const val CHURN_PROBABILITY = 0.2
        const val TAKERS_PER_CYCLE = 2
        const val TAKE_PROBABILITY = 0.6
        const val REST_PROBABILITY = 0.6
        const val CROWD_ORDER_TTL_MS = 25_000L
        const val MAX_CROWD_ORDERS_PER_SYMBOL = 2
    }
}
