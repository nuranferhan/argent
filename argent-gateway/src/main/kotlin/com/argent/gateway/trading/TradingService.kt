package com.argent.gateway.trading

import com.argent.common.domain.Instruments
import com.argent.common.domain.Order
import com.argent.common.domain.OrderSide
import com.argent.common.domain.OrderStatus
import com.argent.common.domain.OrderType
import com.argent.common.domain.Trade
import com.argent.engine.MatchingEngine
import com.argent.gateway.api.OrderResultResponse
import com.argent.gateway.api.OcoOrderResponse
import com.argent.gateway.api.PlaceOcoRequest
import com.argent.gateway.api.PlaceOrderRequest
import com.argent.gateway.api.TradeInfo
import com.argent.gateway.order.OrderRepository
import com.argent.ledger.LedgerService
import com.argent.market.MarketDataService
import com.argent.risk.RiskService
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap

class TradingService(
    private val engine: MatchingEngine,
    private val ledger: LedgerService,
    private val risk: RiskService,
    private val orders: OrderRepository,
    private val market: MarketDataService,
    private val meters: MeterRegistry = SimpleMeterRegistry(),
) {
    private val accountLocks = ConcurrentHashMap<String, Mutex>()
    private val log = LoggerFactory.getLogger(TradingService::class.java)
    private val submitted = meters.counter("argent_orders_submitted_total")
    private val rejected = meters.counter("argent_orders_rejected_total")
    private val trades = meters.counter("argent_trades_executed_total")
    private val conditionalLocks = ConcurrentHashMap<String, Mutex>()
    private val conditionalGroupLocks = ConcurrentHashMap<String, Mutex>()

    suspend fun <T> withAccountLock(
        accountId: String,
        action: suspend () -> T,
    ): T = accountLocks.computeIfAbsent(accountId) { Mutex() }.withLock { action() }

    suspend fun placeOrder(
        userId: String,
        req: PlaceOrderRequest,
    ): OrderResultResponse {
        val symbol = req.symbol.uppercase()
        Instruments.require(symbol)
        if (!req.clientOrderId.isNullOrBlank()) {
            val existing = orders.findByClientOrderId(userId, req.clientOrderId)
            if (existing != null) {
                val sameRequest =
                    existing.symbol == symbol &&
                        existing.side.name == req.side.uppercase() &&
                        existing.type.name == req.type.uppercase() &&
                        pricesMatch(existing.price, req.price) &&
                        pricesMatch(existing.stopPrice, req.stopPrice) &&
                        pricesMatch(existing.trailPercent, req.trailPercent) &&
                        runCatching { existing.quantityBd().compareTo(BigDecimal(req.quantity)) == 0 }.getOrDefault(false)
                require(sameRequest) { "clientOrderId is already used for a different order" }
                return OrderResultResponse(
                    orderId = existing.id,
                    status = existing.status.name,
                    filledQuantity = existing.filledQuantity,
                    remainingQuantity = existing.remainingQuantity,
                    accepted =
                        existing.status in setOf(OrderStatus.ACCEPTED, OrderStatus.PARTIALLY_FILLED, OrderStatus.FILLED) ||
                            (existing.status == OrderStatus.CANCELLED && existing.filledBd().signum() > 0),
                    reason =
                        if (existing.status == OrderStatus.PENDING) {
                            "Order outcome is pending recovery; funds remain reserved"
                        } else {
                            "idempotent replay"
                        },
                    trades = emptyList(),
                )
            }
        }

        Instruments.requireTradable(symbol)

        val requestedType = OrderType.valueOf(req.type.uppercase())
        if (requestedType == OrderType.TRAILING_STOP) require(req.stopPrice == null) { "Trailing stop derives its stop price from trailPercent" }
        val initialMarketPrice = market.lastPrice(symbol)
        val trailingPercent = req.trailPercent
        val trailingStop = if (requestedType == OrderType.TRAILING_STOP) {
            val mark = initialMarketPrice ?: throw IllegalArgumentException("Trailing stop requires a current market price")
            val pct = trailingPercent?.toBigDecimalOrNull() ?: throw IllegalArgumentException("Trailing percent is required")
            require(pct.signum() > 0 && pct <= BigDecimal("20")) { "Trailing percent must be greater than 0 and at most 20" }
            val tick = BigDecimal(Instruments.require(symbol).tickSize)
            mark.multiply(BigDecimal.ONE - pct.divide(BigDecimal("100"))).divide(tick, 0, java.math.RoundingMode.FLOOR).multiply(tick)
        } else null
        val order =
            Order(
                clientOrderId = req.clientOrderId,
                userId = userId,
                symbol = symbol,
                side = OrderSide.valueOf(req.side.uppercase()),
                type = requestedType,
                price = req.price,
                quantity = req.quantity,
                stopPrice = req.stopPrice ?: trailingStop?.toPlainString(),
                trailPercent = trailingPercent,
                trailingExtreme = if (requestedType == OrderType.TRAILING_STOP) initialMarketPrice?.toPlainString() else null,
            )

        val markPrice = market.lastPrice(symbol)
        val check = risk.checkOrder(order, markPrice)
        if (!check.allowed) {
            orders.save(order.copy(status = OrderStatus.REJECTED))
            rejected.increment()
            return OrderResultResponse(
                orderId = order.id,
                status = OrderStatus.REJECTED.name,
                filledQuantity = "0",
                remainingQuantity = order.quantity,
                accepted = false,
                reason = check.reason ?: "Risk check failed",
                trades = emptyList(),
            )
        }
        val asset = check.requiredAsset ?: error("Allowed risk check did not specify a reserve asset")
        val amount = check.requiredAmount ?: error("Allowed risk check did not specify a reserve amount")
        val held =
            try {
                ledger.hold(userId, asset, amount, order.id)
            } catch (failure: Exception) {
                runCatching { ledger.releaseRemainingHold(order.id) }
                    .onFailure(failure::addSuppressed)
                throw failure
            }
        if (!held) {
            orders.save(order.copy(status = OrderStatus.REJECTED))
            rejected.increment()
            return OrderResultResponse(
                orderId = order.id,
                status = OrderStatus.REJECTED.name,
                filledQuantity = "0",
                remainingQuantity = order.quantity,
                accepted = false,
                reason = "Insufficient available balance",
                trades = emptyList(),
            )
        }

        try {
            val conditional = order.type in setOf(OrderType.STOP, OrderType.STOP_LIMIT, OrderType.TRAILING_STOP)
            orders.save(order.copy(status = if (conditional) OrderStatus.ACCEPTED else OrderStatus.PENDING))
        } catch (failure: Exception) {
            runCatching { ledger.releaseRemainingHold(order.id) }
                .onFailure(failure::addSuppressed)
            throw failure
        }
        submitted.increment()

        if (order.type in setOf(OrderType.STOP, OrderType.STOP_LIMIT, OrderType.TRAILING_STOP)) {
            return OrderResultResponse(
                orderId = order.id,
                status = OrderStatus.ACCEPTED.name,
                filledQuantity = "0",
                remainingQuantity = order.quantity,
                accepted = true,
                reason = "Conditional order accepted; funds reserved until trigger or cancellation",
                trades = emptyList(),
            )
        }

        val result =
            try {
                val matchingOrder =
                    if (order.type == OrderType.MARKET && order.side == com.argent.common.domain.OrderSide.BUY) {
                        order.copy(
                            price =
                                risk.marketBuyLimit(
                                    markPrice ?: error("Market buy passed risk check without a mark price"),
                                ).toPlainString(),
                        )
                    } else {
                        order
                    }
                engine.submit(matchingOrder)
            } catch (e: Exception) {
                log.error("Matching outcome is pending durable event replay orderId={}", order.id, e)
                throw IllegalStateException(
                    "Order outcome is pending recovery. Its funds remain reserved; retry with the same clientOrderId after the gateway recovers.",
                    e,
                )
            }

        orders.save(result.order)
        result.trades.forEach { trade ->
            persistAndSettle(trade)
            trades.increment()
        }

        val keepHold =
            result.accepted &&
                (result.order.status == OrderStatus.ACCEPTED || result.order.status == OrderStatus.PARTIALLY_FILLED)
        if (!keepHold) {
            ledger.releaseRemainingHold(order.id)
        }
        if (!result.accepted) {
            rejected.increment()
        }

        return OrderResultResponse(
            orderId = result.order.id,
            status = result.order.status.name,
            filledQuantity = result.order.filledQuantity,
            remainingQuantity = result.order.remainingQuantity,
            accepted = result.accepted,
            reason = result.reason ?: "",
            trades = result.trades.map { it.toInfo() },
        )
    }

    suspend fun placeOco(userId: String, req: PlaceOcoRequest): OcoOrderResponse {
        val symbol = req.symbol.trim().uppercase()
        Instruments.require(symbol)
        Instruments.requireTradable(symbol)
        val side = OrderSide.valueOf(req.side.uppercase())
        val groupType = req.groupType.trim().uppercase()
        require(groupType in setOf("OCO", "BRACKET")) { "Order group type must be OCO or BRACKET" }
        if (groupType == "BRACKET") {
            require(side == OrderSide.SELL) { "Protective brackets currently require SELL legs against a long position" }
            val requestedQuantity = req.quantity.toBigDecimalOrNull()
                ?: throw IllegalArgumentException("Quantity must be positive")
            val position = ledger.getPosition(userId, symbol)
            require(position.quantityBd() >= requestedQuantity) {
                "A protective bracket requires an existing long position at least as large as its quantity"
            }
        }
        val quantity = req.quantity.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            ?: throw IllegalArgumentException("Quantity must be positive")
        val tpTrigger = req.takeProfitTrigger.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            ?: throw IllegalArgumentException("Take-profit trigger must be positive")
        val tpLimit = req.takeProfitLimit.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            ?: throw IllegalArgumentException("Take-profit limit must be positive")
        val slTrigger = req.stopLossTrigger.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            ?: throw IllegalArgumentException("Stop-loss trigger must be positive")
        val slLimit = req.stopLossLimit.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            ?: throw IllegalArgumentException("Stop-loss limit must be positive")
        require(tpTrigger.compareTo(slTrigger) != 0) { "OCO triggers must differ" }
        require(if (side == OrderSide.SELL) tpTrigger > slTrigger else tpTrigger < slTrigger) {
            "Take-profit and stop-loss triggers must be on opposite sides of the market"
        }
        val groupId = java.util.UUID.randomUUID().toString()
        val tpId = java.util.UUID.randomUUID().toString()
        val slId = java.util.UUID.randomUUID().toString()
        val legs = listOf(
            Order(id = tpId, clientOrderId = req.clientOrderId?.take(112)?.plus("-tp"), userId = userId, symbol = symbol, side = side, type = OrderType.STOP_LIMIT, price = tpLimit.toPlainString(), quantity = quantity.stripTrailingZeros().toPlainString(), stopPrice = tpTrigger.toPlainString(), orderGroupId = groupId),
            Order(id = slId, clientOrderId = req.clientOrderId?.take(112)?.plus("-sl"), userId = userId, symbol = symbol, side = side, type = OrderType.STOP_LIMIT, price = slLimit.toPlainString(), quantity = quantity.stripTrailingZeros().toPlainString(), stopPrice = slTrigger.toPlainString(), orderGroupId = groupId),
        )
        val checked = legs.map { leg -> leg to risk.checkOrder(leg, market.lastPrice(symbol)) }
        require(checked.all { it.second.allowed }) { checked.firstOrNull { !it.second.allowed }?.second?.reason ?: "Risk check failed" }
        val assets = checked.map { it.second.requiredAsset }.distinct()
        require(assets.size == 1 && assets.single() != null) { "OCO legs must reserve the same asset" }
        val asset = assets.single()!!
        val reserve = checked.map { it.second.requiredAmount ?: error("Risk check omitted reserve amount") }.maxOrNull()!!
        if (!ledger.holdGroup(userId, asset, reserve, groupId, legs.map { it.id })) {
            throw IllegalArgumentException("Insufficient available balance for OCO reservation")
        }
        try {
            orders.createOrderGroup(groupId, userId, symbol, groupType, legs.map { it.copy(status = OrderStatus.ACCEPTED) })
        } catch (failure: Exception) {
            ledger.releaseRemainingHold(groupId)
            throw failure
        }
        submitted.increment(2.0)
        return OcoOrderResponse(groupId, tpId, slId, "ACCEPTED", asset, reserve.stripTrailingZeros().toPlainString(), groupType)
    }

    suspend fun evaluateConditionalOrders(symbol: String, lastPrice: BigDecimal) {
        if (lastPrice.signum() <= 0) return
        orders.findUntriggeredConditional(symbol.uppercase()).forEach { candidate ->
            conditionalLocks.computeIfAbsent(candidate.id) { Mutex() }.withLock {
                val order = orders.findById(candidate.id) ?: return@withLock
                if (order.triggered || order.status !in setOf(OrderStatus.ACCEPTED, OrderStatus.PARTIALLY_FILLED)) return@withLock
                var currentOrder = order
                if (order.type == OrderType.TRAILING_STOP) {
                    val extreme = order.trailingExtreme?.toBigDecimalOrNull() ?: lastPrice
                    if (lastPrice > extreme) {
                        val percent = order.trailPercent?.toBigDecimalOrNull() ?: return@withLock
                        val tick = BigDecimal(Instruments.require(order.symbol).tickSize)
                        val nextStop = lastPrice.multiply(BigDecimal.ONE - percent.divide(BigDecimal("100"))).divide(tick, 0, java.math.RoundingMode.FLOOR).multiply(tick)
                        currentOrder = order.copy(stopPrice = nextStop.toPlainString(), trailingExtreme = lastPrice.toPlainString(), updatedAt = System.currentTimeMillis())
                        orders.save(currentOrder)
                    }
                }
                val stop = currentOrder.stopPrice?.toBigDecimalOrNull() ?: return@withLock
                val reached = if (currentOrder.side == OrderSide.BUY) lastPrice >= stop else lastPrice <= stop
                if (!reached) return@withLock

                processConditionalTrigger(order, currentOrder, stop)
            }
        }
    }

    private suspend fun processConditionalTrigger(
        original: Order,
        current: Order,
        stop: BigDecimal,
    ) {
        val groupId = current.orderGroupId
        val execute: suspend () -> Unit = trigger@{
            val refreshed = orders.findById(current.id) ?: return@trigger
            if (refreshed.triggered || refreshed.status !in setOf(OrderStatus.ACCEPTED, OrderStatus.PARTIALLY_FILLED)) return@trigger
            if (groupId != null) {
                val siblings = orders.ordersInGroup(groupId).filter { it.id != current.id && it.isActive() }
                if (!orders.claimOrderGroupWinner(groupId, current.id)) {
                    if (orders.orderGroupWinner(groupId) != current.id) {
                        engine.cancel(current.symbol, current.id)
                        orders.save(refreshed.copy(status = OrderStatus.CANCELLED, updatedAt = System.currentTimeMillis()))
                    }
                    return@trigger
                }
                siblings.forEach { sibling ->
                    engine.cancel(sibling.symbol, sibling.id)
                    orders.findById(sibling.id)?.let { latest ->
                        orders.save(latest.copy(status = OrderStatus.CANCELLED, updatedAt = System.currentTimeMillis()))
                    }
                }
            }

            val activated = refreshed.copy(triggered = true, status = OrderStatus.PENDING, updatedAt = System.currentTimeMillis())
            orders.save(activated)
            val executable = if (original.type in setOf(OrderType.STOP, OrderType.TRAILING_STOP)) {
                activated.copy(
                    type = OrderType.STOP,
                    price = if (original.side == OrderSide.BUY) risk.marketBuyLimit(stop).toPlainString() else null,
                )
            } else activated
            val result = try {
                engine.submit(executable)
            } catch (failure: Exception) {
                log.error("Conditional order trigger outcome pending event recovery orderId={}", original.id, failure)
                return@trigger
            }
            orders.save(result.order.copy(type = original.type, stopPrice = current.stopPrice, triggered = true, trailPercent = original.trailPercent, trailingExtreme = current.trailingExtreme))
            result.trades.forEach { trade ->
                persistAndSettle(trade)
                trades.increment()
            }
            val keepHold = result.accepted && result.order.status in setOf(OrderStatus.ACCEPTED, OrderStatus.PARTIALLY_FILLED)
            if (!keepHold) ledger.releaseRemainingHold(original.id)
        }
        if (groupId == null) execute() else conditionalGroupLocks.computeIfAbsent(groupId) { Mutex() }.withLock { execute() }
    }

    /** Retry a trigger persisted before a crash but not yet submitted to the matching event stream. */
    suspend fun recoverTriggeredConditional(order: Order) {
        require(order.type in setOf(OrderType.STOP, OrderType.STOP_LIMIT, OrderType.TRAILING_STOP) && order.triggered)
        require(order.status == OrderStatus.PENDING)
        val stop = order.stopPrice?.toBigDecimalOrNull() ?: error("Triggered conditional order has no stop price")
        val executable =
            if (order.type in setOf(OrderType.STOP, OrderType.TRAILING_STOP)) {
                order.copy(
                    type = OrderType.STOP,
                    price = if (order.side == OrderSide.BUY) risk.marketBuyLimit(stop).toPlainString() else null,
                )
            } else {
                order
            }
        val result =
            try {
                engine.submit(executable)
            } catch (failure: Exception) {
                log.error("Could not recover triggered conditional order orderId={}", order.id, failure)
                throw IllegalStateException("Triggered conditional order recovery failed; funds remain reserved", failure)
            }
        orders.save(result.order.copy(type = order.type, stopPrice = order.stopPrice, triggered = true, trailPercent = order.trailPercent, trailingExtreme = order.trailingExtreme))
        result.trades.forEach { trade ->
            persistAndSettle(trade)
            trades.increment()
        }
        val keepHold = result.accepted && result.order.status in setOf(OrderStatus.ACCEPTED, OrderStatus.PARTIALLY_FILLED)
        if (!keepHold) ledger.releaseRemainingHold(order.id)
    }

    private fun pricesMatch(
        existing: String?,
        requested: String?,
    ): Boolean {
        if (existing == null || requested == null) return existing == requested
        val existingValue = existing.toBigDecimalOrNull() ?: return false
        val requestedValue = requested.toBigDecimalOrNull() ?: return false
        return existingValue.compareTo(requestedValue) == 0
    }

    suspend fun cancel(
        userId: String,
        orderId: String,
        symbol: String,
    ): Boolean {
        val existing = orders.findById(orderId) ?: return false
        if (existing.userId != userId) return false
        return conditionalLocks.computeIfAbsent(orderId) { Mutex() }.withLock {
            val current = orders.findById(orderId) ?: return@withLock false
            if (current.userId != userId || current.symbol != symbol.uppercase()) return@withLock false
            val groupId = current.orderGroupId
            if (groupId != null) {
                return@withLock conditionalGroupLocks.computeIfAbsent(groupId) { Mutex() }.withLock {
                    var winner = orders.orderGroupWinner(groupId)
                    if (winner == null) {
                        val siblings = orders.ordersInGroup(groupId).filter { it.isActive() }
                        if (orders.cancelOrderGroup(groupId)) {
                            siblings.forEach { sibling -> engine.cancel(sibling.symbol, sibling.id) }
                            ledger.releaseRemainingHold(groupId)
                            true
                        } else {
                            winner = orders.orderGroupWinner(groupId)
                            if (winner != current.id) false else cancelSingleOrder(userId, current)
                        }
                    } else if (winner == current.id) {
                        cancelSingleOrder(userId, current)
                    } else false
                }
            }
            cancelSingleOrder(userId, current)
        }
    }

    private suspend fun cancelSingleOrder(userId: String, current: Order): Boolean {
        if (current.userId != userId || !current.isActive()) return false
        val cancelled = if (!current.triggered && current.type in setOf(OrderType.STOP, OrderType.STOP_LIMIT, OrderType.TRAILING_STOP)) {
            current.copy(status = OrderStatus.CANCELLED, updatedAt = System.currentTimeMillis())
        } else engine.cancel(current.symbol, current.id) ?: return false
        orders.save(cancelled.copy(status = OrderStatus.CANCELLED))
        ledger.releaseRemainingHold(current.orderGroupId ?: current.id)
        return true
    }

    suspend fun cancelNonTradableOrders(): Int {
        val expired = orders.findActive().filterNot { Instruments.isTradable(it.symbol) }
        var cancelled = 0
        expired.forEach { order ->
            if (cancel(order.userId, order.id, order.symbol)) cancelled++
        }
        return cancelled
    }

    fun recoverUnsettled(events: List<com.argent.common.events.TradeExecuted>) {
        // Orders whose funds hold is gone: every other trade touching them fails the same way, so they are
        // quarantined without another (slow) settlement attempt.
        val missingHoldOrders = mutableSetOf<String>()
        var skippedWithoutRetry = 0
        events.forEach { event ->
            val trade = event.trade
            if (trade.buyOrderId in missingHoldOrders || trade.sellOrderId in missingHoldOrders) {
                runCatching { orders.saveTrade(trade) }
                runCatching { ledger.quarantineTrade(trade.id, "Missing funds hold (known orphaned order)") }
                skippedWithoutRetry++
                return@forEach
            }
            log.info("Replaying settlement for trade {}", trade.id)
            try {
                persistAndSettle(trade)
            } catch (failure: com.argent.ledger.OrphanedHoldException) {
                // Old databases may contain a trade row whose matching order was
                // cancelled and whose settlement never committed. Do not let one
                // orphan prevent the gateway from serving healthy accounts.
                log.error(
                    "Skipping orphaned legacy trade during settlement recovery tradeId={} buyOrderId={} sellOrderId={}: {}",
                    trade.id,
                    trade.buyOrderId,
                    trade.sellOrderId,
                    failure.message,
                )
                failure.message?.removePrefix("Missing funds hold for order ")
                    ?.takeIf { failure.message!!.startsWith("Missing funds hold for order ") }
                    ?.let { missingHoldOrders += it.trim() }
                runCatching { ledger.quarantineTrade(trade.id, failure.message ?: "Orphaned hold") }
                    .onFailure { log.warn("Could not quarantine trade {}: {}", trade.id, it.message) }
            }
        }
        if (skippedWithoutRetry > 0) {
            log.warn("Quarantined {} further trades of already-orphaned orders without retrying", skippedWithoutRetry)
        }
    }

    fun persistAndSettle(trade: Trade) {
        orders.saveTrade(trade)
        val instrument = Instruments.require(trade.symbol)
        ledger.settleTrade(
            tradeId = trade.id,
            symbol = trade.symbol,
            buyUserId = trade.buyUserId,
            sellUserId = trade.sellUserId,
            baseAsset = instrument.baseAsset,
            quoteAsset = instrument.quoteAsset,
            quantity = trade.quantityBd(),
            price = trade.priceBd(),
            buyOrderId = trade.buyOrderId,
            sellOrderId = trade.sellOrderId,
        )
        applyMakerFill(trade)
    }

    private fun applyMakerFill(trade: Trade) {
        val maker = orders.findById(trade.makerOrderId) ?: return
        val filled = orders.filledFor(maker.id).min(maker.quantityBd())
        val remaining = (maker.quantityBd() - filled).max(BigDecimal.ZERO)
        val status = if (remaining.compareTo(BigDecimal.ZERO) == 0) OrderStatus.FILLED else OrderStatus.PARTIALLY_FILLED
        orders.save(
            maker.copy(
                filledQuantity = filled.stripTrailingZeros().toPlainString(),
                remainingQuantity = remaining.stripTrailingZeros().toPlainString(),
                status = status,
            ),
        )
        if (status == OrderStatus.FILLED) {
            ledger.releaseRemainingHold(maker.id)
        }
    }

    private fun Trade.toInfo() =
        TradeInfo(
            id = id,
            symbol = symbol,
            price = price,
            quantity = quantity,
            buyOrderId = buyOrderId,
            sellOrderId = sellOrderId,
            makerOrderId = makerOrderId,
            takerOrderId = takerOrderId,
            executedAt = executedAt,
        )
}
