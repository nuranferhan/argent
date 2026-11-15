package com.argent.gateway.notification

import com.argent.common.domain.OrderStatus
import com.argent.common.domain.OrderType
import com.argent.common.events.DomainEvent
import com.argent.common.events.OrderCancelled
import com.argent.common.events.OrderRejected
import com.argent.common.events.TradeExecuted
import com.argent.gateway.auth.DeviceNotificationTokens
import com.argent.gateway.auth.UserNotificationPreferences
import com.argent.gateway.auth.AssistantQuotas
import com.argent.gateway.auth.Users
import com.argent.gateway.event.PostgresEventStore
import com.argent.gateway.order.OrderRepository
import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.Message
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greater
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.max
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.slf4j.LoggerFactory
import java.io.File
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.UUID
import java.time.Instant
import java.time.ZoneOffset

/** Event-journal-derived, best-effort push outbox. Matcher callbacks only wake the background poller. */
class OrderNotificationOutbox(
    private val db: org.jetbrains.exposed.sql.Database,
    private val eventStore: PostgresEventStore,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    object AppOutbox : org.jetbrains.exposed.sql.Table("app_notification_outbox") {
        val id = varchar("id", 64)
        val userId = varchar("user_id", 64)
        val category = varchar("category", 32)
        val dedupeKey = varchar("dedupe_key", 160).uniqueIndex()
        val createdAt = long("created_at")
        val deliveredAt = long("delivered_at").nullable()
        override val primaryKey = PrimaryKey(id)
    }
    @Volatile private var wakeRequested = false

    object Outbox : org.jetbrains.exposed.sql.Table("order_notification_outbox") {
        val id = varchar("id", 64)
        val eventId = varchar("event_id", 64)
        val orderId = varchar("order_id", 64)
        val userId = varchar("user_id", 64)
        val createdAt = long("created_at")
        val deliveredAt = long("delivered_at").nullable()
        override val primaryKey = PrimaryKey(id)
    }

    object Cursor : org.jetbrains.exposed.sql.Table("order_notification_cursor") {
        val id = integer("id")
        val lastSequence = long("last_sequence")
        override val primaryKey = PrimaryKey(id)
    }

    object WatchlistPriceSnapshots : org.jetbrains.exposed.sql.Table("watchlist_price_snapshots") {
        val symbol = varchar("symbol", 32)
        val price = decimal("price", 30, 12)
        val observedAt = long("observed_at")
        val snapshotDate = varchar("snapshot_date", 10)
        override val primaryKey = PrimaryKey(symbol)
    }

    object UserWatchlists : org.jetbrains.exposed.sql.Table("user_watchlists") {
        val id = uuid("id")
        val userId = varchar("user_id", 64)
        override val primaryKey = PrimaryKey(id)
    }

    object UserWatchlistSymbols : org.jetbrains.exposed.sql.Table("user_watchlist_symbols") {
        val watchlistId = uuid("watchlist_id")
        val symbol = varchar("symbol", 32)
        override val primaryKey = PrimaryKey(watchlistId, symbol)
    }

    object LearningProgress : org.jetbrains.exposed.sql.Table("user_learning_progress") {
        val userId = varchar("user_id", 64)
        val completedAt = long("completed_at")
        override val primaryKey = PrimaryKey(userId, completedAt)
    }

    private data class Pending(val id: String, val orderId: String, val userId: String, val createdAt: Long)

    fun start(scope: CoroutineScope) {
        transaction(db) { SchemaUtils.createMissingTablesAndColumns(Outbox, Cursor, AppOutbox) }
        scope.launch(Dispatchers.IO) {
            var lastDailySweep = ""
            while (isActive) {
                try {
                    val today = utcDate()
                    val hour = Instant.now().atZone(ZoneOffset.UTC).hour
                    if (hour >= 18 && today != lastDailySweep) {
                        queueDailyNotifications(today)
                        lastDailySweep = today
                    }
                    val discovered = withContext(Dispatchers.IO) { discoverJournalEvents() }
                    if (discovered > 0 || wakeRequested) wakeRequested = false
                    dispatchReady()
                } catch (error: Exception) {
                    log.warn("Order notification outbox pass failed; it will retry", error)
                }
                delay(if (wakeRequested) 250 else 1_000)
            }
        }
    }

    /** Called after the durable journal append; no database or network work runs on the matching thread. */
    fun wakeUp() {
        wakeRequested = true
    }

    private fun discoverJournalEvents(): Int = transaction(db) {
        val cursor = Cursor.selectAll().where { Cursor.id eq 1 }.firstOrNull()?.get(Cursor.lastSequence) ?: 0L
        val events = PostgresEventStore.Events
        val maxSequence = events.sequence.max()
        val journalEnd = events.select(maxSequence).singleOrNull()?.get(maxSequence) ?: cursor
        val rows =
            events.selectAll().where {
                (events.sequence greater cursor) and
                    (events.type inList listOf("TradeExecuted", "OrderCancelled", "OrderRejected"))
            }.orderBy(events.sequence to SortOrder.ASC).toList()

        rows.forEach { row ->
            val event = com.argent.common.events.EventCodec.decode(row[events.payload])
            val orderIds = when (event) {
                is TradeExecuted -> setOf(event.trade.buyOrderId, event.trade.sellOrderId)
                is OrderCancelled -> setOf(event.orderId)
                is OrderRejected -> setOf(event.orderId)
                else -> emptySet()
            }
            orderIds.forEach { orderId -> enqueueForLimitOrder(row[events.eventId], orderId, event.occurredAt) }
        }

        val hasCursor = Cursor.selectAll().where { Cursor.id eq 1 }.count() > 0
        if (hasCursor) {
            Cursor.update({ Cursor.id eq 1 }) { it[lastSequence] = journalEnd }
        } else {
            Cursor.insert { it[id] = 1; it[lastSequence] = journalEnd }
        }
        rows.size
    }

    private fun enqueueForLimitOrder(eventId: String, orderId: String, occurredAt: Long) {
        val orderTable = OrderRepository.Orders
        val order = orderTable.selectAll().where { orderTable.id eq orderId }.firstOrNull() ?: return
        if (order[orderTable.type] != OrderType.LIMIT.name) return
        val exists = Outbox.selectAll().where { (Outbox.eventId eq eventId) and (Outbox.orderId eq orderId) }.count() > 0
        if (exists) return
        Outbox.insert {
            it[id] = UUID.randomUUID().toString()
            it[Outbox.eventId] = eventId
            it[Outbox.orderId] = orderId
            it[userId] = order[orderTable.userId]
            it[createdAt] = occurredAt
        }
    }

    fun enqueueAppNotification(userId: String, category: String, reference: String) {
        require(category in setOf("price_alerts", "contest_updates", "daily_summary", "performance_reports", "streak_reminders", "watchlist_movements", "product_news", "assistant_credit_renewal", "marketing"))
        // Keep the dedupe key within its VARCHAR(160) column even for maximum user IDs.
        val safeReference = if (category == "marketing") utcDate() else reference.take(48)
        val now = System.currentTimeMillis()
        transaction(db) {
            val dedupe = "$category:$userId:$safeReference"
            AppOutbox.insertIgnore {
                it[id] = UUID.randomUUID().toString()
                it[AppOutbox.userId] = userId
                it[AppOutbox.category] = category
                it[dedupeKey] = dedupe
                it[createdAt] = now
                it[deliveredAt] = null
            }
        }
        wakeUp()
    }

    /** Admin-triggered, generic announcement categories only; no arbitrary user data is sent. */
    fun broadcastAppNotification(category: String, reference: String) {
        require(category in setOf("product_news", "marketing"))
        val users = transaction(db) {
            Users.selectAll().where { (Users.active eq true) and (Users.emailVerified eq true) }
                .map { it[Users.id] }
        }
        users.forEach { enqueueAppNotification(it, category, reference) }
    }

    /** Called from the live/simulated ticker collector; alerts only on a material move, once per day. */
    fun observeWatchlistPrice(symbol: String, rawPrice: java.math.BigDecimal, observedAt: Long) {
        if (rawPrice.signum() <= 0) return
        val normalized = symbol.trim().uppercase().take(32)
        val today = utcDate()
        transaction(db) {
            val previous = WatchlistPriceSnapshots.selectAll().where { WatchlistPriceSnapshots.symbol eq normalized }
                .firstOrNull()
            if (previous != null) {
                val previousPrice = previous[WatchlistPriceSnapshots.price]
                val previousAt = previous[WatchlistPriceSnapshots.observedAt]
                val baselineDate = previous[WatchlistPriceSnapshots.snapshotDate]
                if (baselineDate == today && observedAt >= previousAt && observedAt - previousAt <= MAX_AGE_MS && previousPrice.signum() > 0) {
                    val move = rawPrice.subtract(previousPrice).abs().multiply(java.math.BigDecimal(100))
                        .divide(previousPrice, 6, java.math.RoundingMode.HALF_UP)
                    if (move >= WATCHLIST_MOVE_THRESHOLD_PCT) {
                        val watchlistIds = UserWatchlistSymbols.selectAll()
                            .where { UserWatchlistSymbols.symbol eq normalized }.map { it[UserWatchlistSymbols.watchlistId] }
                        val optedUsers = if (watchlistIds.isEmpty()) emptyList() else UserWatchlists.selectAll()
                            .where { UserWatchlists.id inList watchlistIds }.map { it[UserWatchlists.userId] }
                            .distinct().filter { optedIn(it, "watchlist_movements") && activeVerified(it) }
                        optedUsers.forEach { enqueueAppNotification(it, "watchlist_movements", "$normalized:${utcDate()}") }
                    }
                }
            }
            val exists = previous != null
            if (previous?.get(WatchlistPriceSnapshots.snapshotDate) == today) {
                WatchlistPriceSnapshots.update({ WatchlistPriceSnapshots.symbol eq normalized }) {
                    it[WatchlistPriceSnapshots.observedAt] = observedAt
                }
            } else if (exists) {
                WatchlistPriceSnapshots.update({ WatchlistPriceSnapshots.symbol eq normalized }) {
                    it[price] = rawPrice
                    it[WatchlistPriceSnapshots.observedAt] = observedAt
                    it[WatchlistPriceSnapshots.snapshotDate] = today
                }
            } else {
                WatchlistPriceSnapshots.insert {
                    it[WatchlistPriceSnapshots.symbol] = normalized
                    it[WatchlistPriceSnapshots.price] = rawPrice
                    it[WatchlistPriceSnapshots.observedAt] = observedAt
                    it[WatchlistPriceSnapshots.snapshotDate] = today
                }
            }
        }
    }

    private fun queueDailyNotifications(today: String) {
        val users = transaction(db) { Users.selectAll().where { (Users.active eq true) and (Users.emailVerified eq true) }.map { it[Users.id] } }
        users.forEach { userId ->
            val categories = transaction(db) {
                val preferences = UserNotificationPreferences.selectAll()
                    .where { UserNotificationPreferences.userId eq userId }.firstOrNull()
                val result = mutableListOf<String>()
                if (preferences?.get(UserNotificationPreferences.dailySummary) == true) result += "daily_summary"
                if (preferences?.get(UserNotificationPreferences.performanceReports) == true) result += "performance_reports"
                if (preferences?.get(UserNotificationPreferences.streakReminders) == true) {
                    val yesterdayStart = utcStart(today) - DAY_MS
                    val completedYesterday = LearningProgress.selectAll().where {
                        (LearningProgress.userId eq userId) and
                            (LearningProgress.completedAt greater yesterdayStart) and
                            (LearningProgress.completedAt less (yesterdayStart + DAY_MS))
                    }.count() > 0
                    if (completedYesterday) result += "streak_reminders"
                }
                if (preferences?.get(UserNotificationPreferences.assistantCreditRenewal) == true) {
                    val yesterday = java.time.LocalDate.parse(today).minusDays(1).toString()
                    val oldQuota = AssistantQuotas.selectAll().where { AssistantQuotas.userId eq userId }
                        .firstOrNull()?.let { it[AssistantQuotas.dailyDate] == yesterday && it[AssistantQuotas.dailyUsed] > 0 } == true
                    if (oldQuota) result += "assistant_credit_renewal"
                }
                result
            }
            categories.forEach { enqueueAppNotification(userId, it, today) }
        }
    }

    private fun activeVerified(userId: String): Boolean = Users.selectAll().where {
        (Users.id eq userId) and (Users.active eq true) and (Users.emailVerified eq true)
    }.count() > 0

    private fun optedIn(userId: String, category: String): Boolean = transaction(db) {
        val preferences = UserNotificationPreferences.selectAll()
            .where { UserNotificationPreferences.userId eq userId }.firstOrNull() ?: return@transaction false
        when (category) {
            "price_alerts" -> preferences[UserNotificationPreferences.priceAlerts]
            "contest_updates" -> preferences[UserNotificationPreferences.contestUpdates]
            "daily_summary" -> preferences[UserNotificationPreferences.dailySummary]
            "performance_reports" -> preferences[UserNotificationPreferences.performanceReports]
            "streak_reminders" -> preferences[UserNotificationPreferences.streakReminders]
            "watchlist_movements" -> preferences[UserNotificationPreferences.watchlistMovements]
            "product_news" -> preferences[UserNotificationPreferences.productNews]
            "assistant_credit_renewal" -> preferences[UserNotificationPreferences.assistantCreditRenewal]
            "marketing" -> preferences[UserNotificationPreferences.marketing]
            else -> false
        }
    }

    private suspend fun dispatchAppReady(messaging: FirebaseMessaging) {
        val now = System.currentTimeMillis()
        val rows = transaction(db) {
            AppOutbox.update({ AppOutbox.deliveredAt.isNull() and (AppOutbox.createdAt less now - APP_MAX_AGE_MS) }) {
                it[deliveredAt] = now
            }
            AppOutbox.selectAll().where { AppOutbox.deliveredAt.isNull() }
                .map { Triple(it[AppOutbox.id], it[AppOutbox.userId], it[AppOutbox.category]) }
        }
        rows.forEach { (id, userId, category) ->
            if (!optedIn(userId, category)) {
                transaction(db) { AppOutbox.update({ AppOutbox.id eq id }) { it[deliveredAt] = now } }
                return@forEach
            }
            val tokens = transaction(db) {
                DeviceNotificationTokens.selectAll().where { DeviceNotificationTokens.userId eq userId }
                    .map { it[DeviceNotificationTokens.token] }
            }
            if (tokens.isEmpty()) return@forEach
            val delivered = tokens.all { token ->
                try {
                    messaging.sendAsync(Message.builder().setToken(token)
                        .putData("category", category)
                        .setAndroidConfig(AndroidConfig.builder().setPriority(AndroidConfig.Priority.NORMAL).build())
                        .build()).get()
                    true
                } catch (error: Exception) {
                    val firebaseError = (error.cause ?: error) as? FirebaseMessagingException
                    if (firebaseError?.messagingErrorCode == MessagingErrorCode.UNREGISTERED) {
                        transaction(db) { DeviceNotificationTokens.deleteWhere { DeviceNotificationTokens.token eq token } }
                        true
                    } else {
                        log.debug("Push delivery deferred for category {}", category, error)
                        false
                    }
                }
            }
            if (delivered) transaction(db) { AppOutbox.update({ AppOutbox.id eq id }) { it[deliveredAt] = now } }
        }
    }
    private suspend fun dispatchReady() {
        val messaging = firebaseMessaging() ?: return
        dispatchAppReady(messaging)
        val cutoff = System.currentTimeMillis() - COALESCE_WINDOW_MS
        val pending = transaction(db) {
            Outbox.selectAll().where { Outbox.deliveredAt.isNull() }
                .map { Pending(it[Outbox.id], it[Outbox.orderId], it[Outbox.userId], it[Outbox.createdAt]) }
        }
        val ready = pending.filter { it.createdAt <= cutoff && it.createdAt >= System.currentTimeMillis() - MAX_AGE_MS }
        val expired = pending.filter { it.createdAt < System.currentTimeMillis() - MAX_AGE_MS }
        expired.forEach { markDelivered(listOf(it.id)) }

        ready.groupBy { it.orderId to it.userId }.forEach { (key, entries) ->
            val optedIn = transaction(db) {
                UserNotificationPreferences.selectAll()
                    .where { UserNotificationPreferences.userId eq key.second }
                    .firstOrNull()
                    ?.get(UserNotificationPreferences.orderUpdates) == true
            }
            if (!optedIn) {
                markDelivered(entries.map(Pending::id))
                return@forEach
            }
            val order = OrderRepository(db).findById(key.first)
            if (order == null || order.type != OrderType.LIMIT) {
                markDelivered(entries.map(Pending::id))
                return@forEach
            }
            val status = order.status
            if (status !in setOf(OrderStatus.PARTIALLY_FILLED, OrderStatus.FILLED, OrderStatus.CANCELLED, OrderStatus.REJECTED)) {
                return@forEach
            }
            val tokens = transaction(db) {
                DeviceNotificationTokens.selectAll().where { DeviceNotificationTokens.userId eq key.second }
                    .map { it[DeviceNotificationTokens.token] }
            }
            if (tokens.isEmpty()) {
                return@forEach
            }
            val handled = tokens.map { token ->
                try {
                    messaging.sendAsync(
                        Message.builder()
                            .setToken(token)
                            .putData("category", "orders")
                            .putData("orderId", order.id)
                            .setAndroidConfig(AndroidConfig.builder().setPriority(AndroidConfig.Priority.HIGH).build())
                            .build(),
                    ).get()
                    true
                } catch (error: Exception) {
                    val messagingError = (error.cause ?: error) as? FirebaseMessagingException
                    if (messagingError?.messagingErrorCode == MessagingErrorCode.UNREGISTERED) {
                        transaction(db) {
                            DeviceNotificationTokens.deleteWhere { DeviceNotificationTokens.token eq token }
                        }
                        true
                    } else {
                        log.debug("Push delivery deferred for order {}", order.id, error)
                        false
                    }
                }
            }
            if (handled.all { it }) markDelivered(entries.map(Pending::id))
        }
    }

    private fun firebaseMessaging(): FirebaseMessaging? {
        val projectId = System.getenv("ARGENT_FIREBASE_PROJECT_ID")?.takeIf(String::isNotBlank) ?: return null
        val credentialPath = System.getenv("GOOGLE_APPLICATION_CREDENTIALS")?.takeIf(String::isNotBlank)
        val encodedCredentials = System.getenv("ARGENT_FIREBASE_SERVICE_ACCOUNT_JSON_B64")?.takeIf(String::isNotBlank)
        if (credentialPath == null && encodedCredentials == null) return null
        return try {
            val credentials = when {
                credentialPath != null -> {
                    val credentialFile = File(credentialPath)
                    if (!credentialFile.isFile) return null
                    credentialFile.inputStream().use(GoogleCredentials::fromStream)
                }
                else -> {
                    val credentialBytes = Base64.getDecoder().decode(encodedCredentials)
                    ByteArrayInputStream(credentialBytes).use(GoogleCredentials::fromStream)
                }
            }
            val app = FirebaseApp.getApps().firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
                ?: FirebaseApp.initializeApp(
                    FirebaseOptions.builder()
                        .setCredentials(credentials)
                        .setProjectId(projectId)
                        .build(),
                )
            FirebaseMessaging.getInstance(app)
        } catch (error: Exception) {
            log.warn("Firebase Admin push is not configured; order notifications remain queued", error)
            null
        }
    }

    private fun markDelivered(ids: List<String>) {
        if (ids.isEmpty()) return
        transaction(db) {
            ids.forEach { id -> Outbox.update({ Outbox.id eq id }) { it[deliveredAt] = System.currentTimeMillis() } }
        }
    }

    companion object {
        private val WATCHLIST_MOVE_THRESHOLD_PCT = java.math.BigDecimal("5")
        private const val DAY_MS = 24 * 60 * 60 * 1_000L
        private const val COALESCE_WINDOW_MS = 2_000L
        private const val MAX_AGE_MS = 24 * 60 * 60 * 1_000L
        private const val APP_MAX_AGE_MS = 24 * 60 * 60 * 1_000L
    }

    private fun utcDate(): String = Instant.now().atZone(ZoneOffset.UTC).toLocalDate().toString()

    private fun utcStart(date: String): Long = java.time.LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
}
