package com.argent.gateway.order

import com.argent.common.domain.Order
import com.argent.common.domain.OrderSide
import com.argent.common.domain.OrderStatus
import com.argent.common.domain.OrderType
import com.argent.common.domain.Trade
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.SqlExpressionBuilder.neq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.or
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.math.BigDecimal
import java.time.Instant

class OrderRepository(private val db: Database) {
    object Orders : Table("orders") {
        val id = varchar("id", 64)
        val clientOrderId = varchar("client_order_id", 128).nullable()
        val userId = varchar("user_id", 64)
        val symbol = varchar("symbol", 32)
        val side = varchar("side", 8)
        val type = varchar("type", 16)
        val price = varchar("price", 64).nullable()
        val quantity = varchar("quantity", 64)
        val filledQuantity = varchar("filled_quantity", 64)
        val remainingQuantity = varchar("remaining_quantity", 64)
        val status = varchar("status", 32)
        val createdAt = long("created_at")
        val updatedAt = long("updated_at")
        val sequence = long("sequence").default(0)
        val stopPrice = varchar("stop_price", 64).nullable()
        val triggered = bool("triggered").default(false)
        val trailPercent = varchar("trail_percent", 32).nullable()
        val trailingExtreme = varchar("trailing_extreme", 64).nullable()
        val orderGroupId = varchar("order_group_id", 64).nullable()
        override val primaryKey = PrimaryKey(id)
    }

    object OrderGroups : Table("order_groups") {
        val id = varchar("id", 64)
        val userId = varchar("user_id", 64)
        val symbol = varchar("symbol", 32)
        val groupType = varchar("group_type", 16)
        val state = varchar("state", 16)
        val winnerOrderId = varchar("winner_order_id", 64).nullable()
        val createdAt = long("created_at")
        val updatedAt = long("updated_at")
        override val primaryKey = PrimaryKey(id)
    }

    object Trades : Table("trades") {
        val id = varchar("id", 64)
        val symbol = varchar("symbol", 32)
        val price = varchar("price", 64)
        val quantity = varchar("quantity", 64)
        val buyOrderId = varchar("buy_order_id", 64)
        val sellOrderId = varchar("sell_order_id", 64)
        val buyUserId = varchar("buy_user_id", 64)
        val sellUserId = varchar("sell_user_id", 64)
        val makerOrderId = varchar("maker_order_id", 64)
        val takerOrderId = varchar("taker_order_id", 64)
        val executedAt = long("executed_at")
        override val primaryKey = PrimaryKey(id)
    }

    fun initSchema() {
        val isPostgres = db.vendor.contains("postgres", ignoreCase = true)
        transaction(db) {
            // Preserve rows from earlier schemas before adding required maker/taker columns.
            if (isPostgres) {
                exec(
                    """
                    DO ${'$'}${'$'}
                    BEGIN
                        IF to_regclass('trades') IS NOT NULL THEN
                            ALTER TABLE trades ADD COLUMN IF NOT EXISTS maker_order_id VARCHAR(64);
                            ALTER TABLE trades ADD COLUMN IF NOT EXISTS taker_order_id VARCHAR(64);
                            UPDATE trades SET maker_order_id = 'LEGACY_UNASSIGNED' WHERE maker_order_id IS NULL;
                            UPDATE trades SET taker_order_id = 'LEGACY_UNASSIGNED' WHERE taker_order_id IS NULL;
                            ALTER TABLE trades ALTER COLUMN maker_order_id SET NOT NULL;
                            ALTER TABLE trades ALTER COLUMN taker_order_id SET NOT NULL;
                        END IF;
                    END
                    ${'$'}${'$'}
                    """.trimIndent(),
                )
            }
            SchemaUtils.createMissingTablesAndColumns(Orders, Trades, OrderGroups)
            exec(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS ux_orders_user_client
                ON orders (user_id, client_order_id)
                """.trimIndent(),
            )
        }
    }

    fun save(order: Order) =
        transaction(db) {
            val existing = Orders.selectAll().where { Orders.id eq order.id }.count() > 0
            if (existing) {
                Orders.update({ Orders.id eq order.id }) {
                    it[filledQuantity] = order.filledQuantity
                    it[remainingQuantity] = order.remainingQuantity
                    it[status] = order.status.name
                    it[updatedAt] = Instant.now().toEpochMilli()
                    it[sequence] = order.sequence
                    it[type] = order.type.name
                    it[price] = order.price
                    it[stopPrice] = order.stopPrice
                    it[triggered] = order.triggered
                    it[trailPercent] = order.trailPercent
                    it[trailingExtreme] = order.trailingExtreme
                    it[orderGroupId] = order.orderGroupId
                }
            } else {
                Orders.insert {
                    it[id] = order.id
                    it[clientOrderId] = order.clientOrderId
                    it[userId] = order.userId
                    it[symbol] = order.symbol
                    it[side] = order.side.name
                    it[type] = order.type.name
                    it[price] = order.price
                    it[quantity] = order.quantity
                    it[filledQuantity] = order.filledQuantity
                    it[remainingQuantity] = order.remainingQuantity
                    it[status] = order.status.name
                    it[createdAt] = order.createdAt
                    it[updatedAt] = order.updatedAt
                    it[sequence] = order.sequence
                    it[stopPrice] = order.stopPrice
                    it[triggered] = order.triggered
                    it[trailPercent] = order.trailPercent
                    it[trailingExtreme] = order.trailingExtreme
                    it[orderGroupId] = order.orderGroupId
                }
            }
        }

    /** Persist a recovered order snapshot without opening a transaction and doing an existence query per order. */
    fun saveAll(orders: Collection<Order>) {
        if (orders.isEmpty()) return
        transaction(db) {
            val statement =
                TransactionManager.current().connection.prepareStatement(
                    """
                    INSERT INTO orders (id, client_order_id, user_id, symbol, side, type, price, quantity,
                    filled_quantity, remaining_quantity, status, created_at, updated_at, sequence, stop_price, triggered, trail_percent, trailing_extreme, order_group_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET
                        filled_quantity = EXCLUDED.filled_quantity,
                        remaining_quantity = EXCLUDED.remaining_quantity,
                        status = EXCLUDED.status,
                        updated_at = EXCLUDED.updated_at,
                        sequence = EXCLUDED.sequence,
                        stop_price = EXCLUDED.stop_price,
                        triggered = EXCLUDED.triggered,
                        trail_percent = EXCLUDED.trail_percent,
                        trailing_extreme = EXCLUDED.trailing_extreme
                        , order_group_id = EXCLUDED.order_group_id
                    """.trimIndent(),
                    false,
                )
            try {
                var pending = 0
                orders.forEach { order ->
                    val clientOrderId = order.clientOrderId
                    val price = order.price
                    val stopPrice = order.stopPrice
                    statement.set(1, order.id)
                    if (clientOrderId == null) {
                        statement.setNull(2, Orders.clientOrderId.columnType)
                    } else {
                        statement.set(2, clientOrderId)
                    }
                    statement.set(3, order.userId)
                    statement.set(4, order.symbol)
                    statement.set(5, order.side.name)
                    statement.set(6, order.type.name)
                    if (price == null) {
                        statement.setNull(7, Orders.price.columnType)
                    } else {
                        statement.set(7, price)
                    }
                    statement.set(8, order.quantity)
                    statement.set(9, order.filledQuantity)
                    statement.set(10, order.remainingQuantity)
                    statement.set(11, order.status.name)
                    statement.set(12, order.createdAt)
                    statement.set(13, Instant.now().toEpochMilli())
                    statement.set(14, order.sequence)
                    if (stopPrice == null) statement.setNull(15, Orders.stopPrice.columnType) else statement.set(15, stopPrice)
                    statement.set(16, order.triggered)
                    order.trailPercent?.let { statement.set(17, it) }
                        ?: statement.setNull(17, Orders.trailPercent.columnType)
                    order.trailingExtreme?.let { statement.set(18, it) }
                        ?: statement.setNull(18, Orders.trailingExtreme.columnType)
                    order.orderGroupId?.let { statement.set(19, it) }
                        ?: statement.setNull(19, Orders.orderGroupId.columnType)
                    statement.addBatch()
                    pending++
                    if (pending == 1_000) {
                        statement.executeBatch()
                        pending = 0
                    }
                }
                if (pending > 0) statement.executeBatch()
            } finally {
                statement.closeIfPossible()
            }
        }
    }

    fun saveTrade(trade: Trade) =
        transaction(db) {
            val exists = Trades.selectAll().where { Trades.id eq trade.id }.count() > 0
            if (exists) return@transaction
            Trades.insert {
                it[id] = trade.id
                it[symbol] = trade.symbol
                it[price] = trade.price
                it[quantity] = trade.quantity
                it[buyOrderId] = trade.buyOrderId
                it[sellOrderId] = trade.sellOrderId
                it[buyUserId] = trade.buyUserId
                it[sellUserId] = trade.sellUserId
                it[makerOrderId] = trade.makerOrderId
                it[takerOrderId] = trade.takerOrderId
                it[executedAt] = trade.executedAt
            }
        }

    fun findById(orderId: String): Order? =
        transaction(db) {
            Orders.selectAll().where { Orders.id eq orderId }.map { rowToOrder(it) }.firstOrNull()
        }

    /** Persist the group and every leg in one DB transaction after the shared hold exists. */
    fun createOrderGroup(id: String, userId: String, symbol: String, type: String, legs: List<Order>) = transaction(db) {
        require(legs.size in 2..4 && legs.all { it.orderGroupId == id && it.userId == userId && it.symbol == symbol })
        val now = System.currentTimeMillis()
        OrderGroups.insert {
            it[OrderGroups.id] = id
            it[OrderGroups.userId] = userId
            it[OrderGroups.symbol] = symbol
            it[groupType] = type
            it[state] = "OPEN"
            it[winnerOrderId] = null
            it[createdAt] = now
            it[updatedAt] = now
        }
        legs.forEach { order ->
            Orders.insert {
                it[Orders.id] = order.id
                it[Orders.clientOrderId] = order.clientOrderId
                it[Orders.userId] = order.userId
                it[Orders.symbol] = order.symbol
                it[Orders.side] = order.side.name
                it[Orders.type] = order.type.name
                it[Orders.price] = order.price
                it[Orders.quantity] = order.quantity
                it[Orders.filledQuantity] = order.filledQuantity
                it[Orders.remainingQuantity] = order.remainingQuantity
                it[Orders.status] = order.status.name
                it[Orders.createdAt] = order.createdAt
                it[Orders.updatedAt] = now
                it[Orders.sequence] = order.sequence
                it[Orders.stopPrice] = order.stopPrice
                it[Orders.triggered] = order.triggered
                it[Orders.trailPercent] = order.trailPercent
                it[Orders.trailingExtreme] = order.trailingExtreme
                it[Orders.orderGroupId] = id
            }
        }
    }

    /** The winner and sibling terminal states commit together; recovery reconciles the engine view. */
    fun claimOrderGroupWinner(groupId: String, orderId: String): Boolean = transaction(db) {
        val member = Orders.selectAll().where { (Orders.id eq orderId) and (Orders.orderGroupId eq groupId) }.count() == 1L
        if (!member) return@transaction false
        val claimed = OrderGroups.update({ (OrderGroups.id eq groupId) and (OrderGroups.state eq "OPEN") }) {
            it[state] = "WON"
            it[winnerOrderId] = orderId
            it[updatedAt] = System.currentTimeMillis()
        } == 1
        if (claimed) {
            Orders.update({
                (Orders.orderGroupId eq groupId) and
                    (Orders.id neq orderId) and
                    (Orders.status inList listOf("PENDING", "ACCEPTED", "PARTIALLY_FILLED"))
            }) {
                it[status] = OrderStatus.CANCELLED.name
                it[updatedAt] = System.currentTimeMillis()
            }
        }
        claimed || OrderGroups.selectAll().where { OrderGroups.id eq groupId }
            .firstOrNull()?.get(OrderGroups.winnerOrderId) == orderId
    }

    fun orderGroupWinner(groupId: String): String? = transaction(db) {
        OrderGroups.selectAll().where { OrderGroups.id eq groupId }.firstOrNull()?.get(OrderGroups.winnerOrderId)
    }

    fun cancelOrderGroup(groupId: String) = transaction(db) {
        val cancelled = OrderGroups.update({ (OrderGroups.id eq groupId) and (OrderGroups.state eq "OPEN") }) {
            it[state] = "CANCELLED"
            it[updatedAt] = System.currentTimeMillis()
        } == 1
        if (cancelled) {
            Orders.update({
                (Orders.orderGroupId eq groupId) and
                    (Orders.status inList listOf("PENDING", "ACCEPTED", "PARTIALLY_FILLED"))
            }) {
                it[status] = OrderStatus.CANCELLED.name
                it[updatedAt] = System.currentTimeMillis()
            }
        }
        cancelled
    }

    /** Repair a crash between a durable winner claim and sibling cancellation. */
    fun reconcileConditionalGroups() = transaction(db) {
        val groups = OrderGroups.selectAll().toList()
        groups.forEach { group ->
            val id = group[OrderGroups.id]
            val winner = group[OrderGroups.winnerOrderId]
            val isCancelled = group[OrderGroups.state] == "CANCELLED"
            if (winner != null || isCancelled) {
                Orders.update({
                    (Orders.orderGroupId eq id) and
                        (Orders.id neq (winner ?: "")) and
                        (Orders.status inList listOf("PENDING", "ACCEPTED", "PARTIALLY_FILLED"))
                }) { it[status] = OrderStatus.CANCELLED.name; it[updatedAt] = System.currentTimeMillis() }
            }
        }
    }

    fun ordersInGroup(groupId: String): List<Order> = transaction(db) {
        Orders.selectAll().where { Orders.orderGroupId eq groupId }.map(::rowToOrder)
    }

    fun findTrade(tradeId: String): Trade? =
        transaction(db) {
            Trades.selectAll().where { Trades.id eq tradeId }.map { rowToTrade(it) }.firstOrNull()
        }

    fun filledFor(orderId: String): BigDecimal =
        transaction(db) {
            Trades.selectAll()
                .where { (Trades.buyOrderId eq orderId) or (Trades.sellOrderId eq orderId) }
                .fold(BigDecimal.ZERO) { acc, row -> acc + BigDecimal(row[Trades.quantity]) }
        }

    fun findByClientOrderId(
        userId: String,
        clientOrderId: String,
    ): Order? =
        transaction(db) {
            Orders.selectAll()
                .where { (Orders.userId eq userId) and (Orders.clientOrderId eq clientOrderId) }
                .map { rowToOrder(it) }
                .firstOrNull()
        }

    fun findActive(): List<Order> =
        transaction(db) {
            Orders.selectAll()
                .where { Orders.status inList listOf(OrderStatus.ACCEPTED.name, OrderStatus.PARTIALLY_FILLED.name) }
                .orderBy(
                    Orders.createdAt to SortOrder.ASC,
                    Orders.sequence to SortOrder.ASC,
                    Orders.id to SortOrder.ASC,
                )
                .map { rowToOrder(it) }
        }

    fun findActiveByUser(userId: String): List<Order> =
        transaction(db) {
            Orders.selectAll()
                .where {
                    (Orders.userId eq userId) and
                        (Orders.status inList listOf(OrderStatus.ACCEPTED.name, OrderStatus.PARTIALLY_FILLED.name))
                }
                .orderBy(
                    Orders.createdAt to SortOrder.ASC,
                    Orders.sequence to SortOrder.ASC,
                    Orders.id to SortOrder.ASC,
                )
                .map { rowToOrder(it) }
        }

    fun findUntriggeredConditional(symbol: String): List<Order> =
        transaction(db) {
            Orders.selectAll()
                .where {
                    (Orders.symbol eq symbol) and
                        (Orders.triggered eq false) and
                        (Orders.type inList listOf(OrderType.STOP.name, OrderType.STOP_LIMIT.name, OrderType.TRAILING_STOP.name)) and
                        (Orders.status inList listOf(OrderStatus.ACCEPTED.name, OrderStatus.PARTIALLY_FILLED.name))
                }
                .orderBy(Orders.createdAt to SortOrder.ASC, Orders.id to SortOrder.ASC)
                .map(::rowToOrder)
        }

    fun findPending(): List<Order> =
        transaction(db) {
            Orders.selectAll()
                .where { Orders.status eq OrderStatus.PENDING.name }
                .orderBy(
                    Orders.createdAt to SortOrder.ASC,
                    Orders.sequence to SortOrder.ASC,
                    Orders.id to SortOrder.ASC,
                )
                .map { rowToOrder(it) }
        }

    fun findByUser(
        userId: String,
        limit: Int = 100,
    ): List<Order> =
        transaction(db) {
            Orders.selectAll()
                .where { Orders.userId eq userId }
                .orderBy(Orders.createdAt to SortOrder.DESC)
                .limit(limit.coerceIn(1, 500))
                .map { rowToOrder(it) }
        }

    fun findTrades(
        symbol: String? = null,
        userId: String? = null,
        limit: Int = 100,
    ): List<Trade> =
        transaction(db) {
            val query =
                when {
                    symbol != null && userId != null ->
                        Trades.selectAll().where {
                            (Trades.symbol eq symbol) and ((Trades.buyUserId eq userId) or (Trades.sellUserId eq userId))
                        }
                    symbol != null -> Trades.selectAll().where { Trades.symbol eq symbol }
                    userId != null ->
                        Trades.selectAll().where {
                            (Trades.buyUserId eq userId) or (Trades.sellUserId eq userId)
                        }
                    else -> Trades.selectAll()
                }
            query.orderBy(Trades.executedAt to SortOrder.DESC)
                .limit(limit.coerceIn(1, 500))
                .map { rowToTrade(it) }
        }

    /** Settlement recovery reads persisted trades directly instead of decoding the full event journal. */
    fun findTradesForRecovery(): List<Trade> =
        transaction(db) {
            Trades.selectAll().orderBy(Trades.executedAt to SortOrder.ASC, Trades.id to SortOrder.ASC).map(::rowToTrade)
        }

    private fun rowToOrder(row: org.jetbrains.exposed.sql.ResultRow) =
        Order(
            id = row[Orders.id],
            clientOrderId = row[Orders.clientOrderId],
            userId = row[Orders.userId],
            symbol = row[Orders.symbol],
            side = OrderSide.valueOf(row[Orders.side]),
            type = OrderType.valueOf(row[Orders.type]),
            price = row[Orders.price],
            quantity = row[Orders.quantity],
            filledQuantity = row[Orders.filledQuantity],
            remainingQuantity = row[Orders.remainingQuantity],
            status = OrderStatus.valueOf(row[Orders.status]),
            createdAt = row[Orders.createdAt],
            updatedAt = row[Orders.updatedAt],
            sequence = row[Orders.sequence],
            stopPrice = row[Orders.stopPrice],
            triggered = row[Orders.triggered],
            trailPercent = row[Orders.trailPercent],
            trailingExtreme = row[Orders.trailingExtreme],
            orderGroupId = row[Orders.orderGroupId],
        )

    private fun rowToTrade(row: org.jetbrains.exposed.sql.ResultRow) =
        Trade(
            id = row[Trades.id],
            symbol = row[Trades.symbol],
            price = row[Trades.price],
            quantity = row[Trades.quantity],
            buyOrderId = row[Trades.buyOrderId],
            sellOrderId = row[Trades.sellOrderId],
            buyUserId = row[Trades.buyUserId],
            sellUserId = row[Trades.sellUserId],
            makerOrderId = row[Trades.makerOrderId],
            takerOrderId = row[Trades.takerOrderId],
            executedAt = row[Trades.executedAt],
        )
}
