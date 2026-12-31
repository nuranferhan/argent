package com.argent.gateway

import com.argent.common.events.DomainEvent
import com.argent.core.ArgentMatchingCore
import com.argent.engine.MatchingEngine
import com.argent.gateway.api.ErrorResponse
import com.argent.gateway.assistant.AssistantOrderDraftService
import com.argent.gateway.assistant.AssistantPortfolioHistoryStore
import com.argent.gateway.assistant.AssistantQuotaStore
import com.argent.gateway.assistant.ReadOnlyAssistantService
import com.argent.gateway.auth.AuthService
import com.argent.gateway.auth.AccountEmailSender
import com.argent.gateway.auth.GoogleIdentityService
import com.argent.gateway.auth.TenantRole
import com.argent.gateway.config.AppConfig
import com.argent.gateway.event.PostgresEventStore
import com.argent.gateway.market.CandleStore
import com.argent.gateway.market.DailyFxRatesService
import com.argent.gateway.market.ExternalMarketDataService
import com.argent.gateway.market.PriceAlertStore
import com.argent.gateway.notification.OrderNotificationOutbox
import com.argent.gateway.mm.LiquidityProvider
import com.argent.gateway.mm.MarketMakerControlStore
import com.argent.gateway.order.OrderRepository
import com.argent.gateway.ratelimit.RedisRateLimiter
import com.argent.gateway.security.ClientAddressResolver
import com.argent.gateway.security.RequestPolicy
import com.argent.gateway.security.SecurityHeaders
import com.argent.gateway.trading.BinanceTestnetExecutionService
import com.argent.gateway.trading.TradingService
import com.argent.market.BinanceSpotTestnet
import com.argent.market.EventBroker
import com.argent.market.MarketDataService
import com.argent.risk.RiskService
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.Principal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.auth.principal
import io.ktor.server.engine.embeddedServer
import io.ktor.server.metrics.micrometer.MicrometerMetrics
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.websocket.close
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.sql.Database
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import kotlin.time.Duration.Companion.seconds

private val log = LoggerFactory.getLogger("ArgentGateway")
private val json =
    Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

private class MissingAuthenticatedPrincipal : RuntimeException()
private data class ContestBaselineCandidate(val contestId: String, val userId: String, val accountId: String, val startsAt: Long)

internal fun ApplicationCall.requireArgentPrincipal(): ArgentPrincipal =
    principal<ArgentPrincipal>() ?: throw MissingAuthenticatedPrincipal()

@Serializable
internal data class WsOrderUpdate(val event: String, val orderId: String, val symbol: String, val status: String)

data class ArgentPrincipal(val userId: String, val role: String, val tenantId: String, val tenantRole: TenantRole, val accountId: String) : Principal

fun main() {
    val config = AppConfig.load()
    val ds =
        HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = config.jdbcUrl
                username = config.dbUser
                password = config.dbPass
                maximumPoolSize = 16
                // Raw JDBC writers (gamification, contests, learning, watchlists) never call commit();
                // Exposed opens its own transactions explicitly, so the pool default must be auto-commit.
                isAutoCommit = true
            },
        )
    Flyway.configure()
        .dataSource(ds)
        .locations("classpath:db/migration")
        .baselineOnMigrate(true)
        .baselineVersion("0")
        .load()
        .migrate()
    val instrumentCatalog = InstrumentCatalogStore(ds).also { it.loadIntoCache() }
    val database = Database.connect(ds)
    val broker = EventBroker(config.rabbitUrl).also { it.start() }
    val eventStore = PostgresEventStore(database).also { it.initSchema() }
    val notificationOutbox = OrderNotificationOutbox(database, eventStore)
    val eventBus: (com.argent.common.events.DomainEvent) -> Unit = { e ->
        eventStore.append(e)
        notificationOutbox.wakeUp()
        broker.publish(e)
    }

    val core = ArgentMatchingCore(ds, eventBus)
    val ledger = core.ledger
    val auth = AuthService(database, config.jwtSecret, jwtKeyId = config.jwtKeyId).also { it.initSchema() }
    val googleIdentity = GoogleIdentityService(config.googleOAuthClientIds)
    val orders = OrderRepository(database).also { it.initSchema() }
    val engine = core.matchingEngine
    // The production candle table is provisioned by Flyway (V2__market_candles.sql).
    // Keep initSchema available for isolated H2 tests, but do not mutate production schema at startup.
    val candleStore = CandleStore(database).also { it.prune() }
    val market =
        MarketDataService(
            feedMode = config.marketFeedMode,
            bistSimulationInitiallyEnabled = config.bistSimulationEnabled,
            usSimulationInitiallyEnabled = config.usSimulationEnabled,
            candleSink = candleStore::persistClosed,
        ).also { it.start() }
    val binanceTestnet = BinanceSpotTestnet(config.binanceSpotTestnetApiKey, config.binanceSpotTestnetSecret)
    val risk = RiskService(ledger, maxPriceDeviationPct = config.maxOrderPriceDeviationPct)
    val dailyFxRates = DailyFxRatesService(liveUsdtEnabled = config.marketFeedMode == com.argent.market.MarketFeedMode.BINANCE_PUBLIC)

    suspend fun portfolioSnapshot(
        accountId: String,
        prices: Map<String, java.math.BigDecimal>,
    ) = dailyFxRates.snapshot().let { fx -> risk.portfolio(accountId, prices, fx.usdPerCurrency, fx.date) }
    val assistant = ReadOnlyAssistantService.fromEnvironment()
    val limiter = RedisRateLimiter(config.redisUrl)
    val assistantDailyTokenBudget = System.getenv("ARGENT_AI_DAILY_TOKEN_BUDGET")?.toLongOrNull() ?: 50_000L
    require(assistantDailyTokenBudget > 0) { "ARGENT_AI_DAILY_TOKEN_BUDGET must be positive" }
    val assistantQuota = AssistantQuotaStore(database, assistantDailyTokenBudget, limiter).also { it.initSchema() }
    val assistantOrderDrafts = AssistantOrderDraftService()
    val externalMarketData = ExternalMarketDataService(market)
    val priceAlertStore = PriceAlertStore(database).also { it.initSchema() }
    val assistantPortfolioHistory = AssistantPortfolioHistoryStore(database).also { it.initSchema() }
    val prometheus = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
    val trading = TradingService(engine, ledger, risk, orders, market, prometheus)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    appScope.launch {
        val watchlistObservedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
        // This consumer is database-bound. If it ever falls behind, drop the oldest ticks instead of stalling the price
        // publisher (each tick supersedes the previous one of its symbol, and conditional orders are level-triggered).
        market.tickers.buffer(capacity = 2048, onBufferOverflow = BufferOverflow.DROP_OLDEST).collect { update ->
            val observedAt = System.currentTimeMillis()
            // Watchlist moves are measured against the day baseline: a few seconds per symbol is enough
            // and keeps the database load flat as the catalog grows.
            if (observedAt - (watchlistObservedAt[update.symbol] ?: 0L) >= 5_000L) {
                watchlistObservedAt[update.symbol] = observedAt
                runCatching {
                    notificationOutbox.observeWatchlistPrice(
                        update.symbol,
                        java.math.BigDecimal(update.price),
                        observedAt,
                    )
                }.onFailure { log.debug("Watchlist notification evaluation deferred symbol={}", update.symbol, it) }
            }
            runCatching { trading.evaluateConditionalOrders(update.symbol, java.math.BigDecimal(update.price)) }
                .onFailure { log.warn("Conditional order evaluation deferred symbol={}", update.symbol, it) }
        }
    }
    priceAlertStore.onTriggered { alert -> notificationOutbox.enqueueAppNotification(alert.userId, "price_alerts", alert.id) }
    notificationOutbox.start(appScope)
    appScope.launch {
        while (true) {
            val now = System.currentTimeMillis()
            try {
                val pendingEntries = ds.connection.use { connection ->
                    connection.prepareStatement("""
                        SELECT e.contest_id::text,e.user_id,e.account_id,c.starts_at
                        FROM paper_contest_entries e JOIN paper_contests c ON c.id=e.contest_id
                        WHERE e.baseline_status='WAITING' AND c.starts_at<=? AND c.ends_at>?
                        ORDER BY c.starts_at,e.joined_at
                    """.trimIndent()).use { statement ->
                        statement.setLong(1, now); statement.setLong(2, now)
                        statement.executeQuery().use { rows -> buildList {
                            while (rows.next()) add(ContestBaselineCandidate(rows.getString(1), rows.getString(2), rows.getString(3), rows.getLong(4)))
                        } }
                    }
                }
                if (pendingEntries.isNotEmpty()) {
                    val prices = market.allLastPrices()
                    pendingEntries.forEach { entry ->
                        val equity = runCatching {
                            portfolioSnapshot(entry.accountId, prices).usdValuation
                                ?.takeIf { it.complete }?.equity?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
                        }.getOrNull()
                        if (equity != null) {
                            val captured = ds.connection.use { connection -> connection.prepareStatement("UPDATE paper_contest_entries SET baseline_usd=?,baseline_status='READY' WHERE contest_id=?::uuid AND user_id=? AND baseline_status='WAITING'").use { statement ->
                                statement.setBigDecimal(1, equity); statement.setString(2, entry.contestId); statement.setString(3, entry.userId); statement.executeUpdate() > 0
                            } }
                            if (captured) notificationOutbox.enqueueAppNotification(entry.userId, "contest_updates", entry.contestId)
                        } else if (now > entry.startsAt + 120_000L) {
                            ds.connection.use { connection -> connection.prepareStatement("UPDATE paper_contest_entries SET baseline_status='MISSED' WHERE contest_id=?::uuid AND user_id=? AND baseline_status='WAITING'").use { statement ->
                                statement.setString(1, entry.contestId); statement.setString(2, entry.userId); statement.executeUpdate()
                            } }
                        }
                    }
                }
            } catch (error: Exception) {
                log.warn("Contest baseline snapshots deferred; rankings only include captured start values", error)
            }
            delay(5.seconds)
        }
    }
    startInstrumentMaintenance(appScope, instrumentCatalog, trading, ledger)
    val clientAddressResolver = ClientAddressResolver(config.trustedProxyCidrs)
    startCandleRetention(appScope, candleStore)
    startSocialPurge(appScope, ds)
    appScope.launch {
            while (true) {
                priceAlertStore.activeSymbols().forEach { symbol ->
                    runCatching {
                        val quote = externalMarketData.quote(symbol)
                        priceAlertStore.trigger(symbol, quote.price, quote.timestamp)
                    }.onFailure { log.debug("Price alert polling for {} deferred: {}", symbol, it.message) }
                }
                delay(60_000)
            }
    }
    val binanceTestnetExecution =
        BinanceTestnetExecutionService(
            database,
            ledger,
            binanceTestnet,
        ).also { it.initSchema() }
    if (binanceTestnet.configured) {
        appScope.launch {
            while (true) {
                delay(5.seconds)
                runCatching { binanceTestnetExecution.syncActive() }
                    .onFailure { log.warn("Binance Testnet background sync will retry", it) }
            }
        }
    }

    bootstrap(config, auth, ledger)
    recoverGatewayState(core, eventStore, orders, ledger, trading, engine)

    var liquidityProvider: LiquidityProvider? = null
    if (config.seedMarketMaker) {
        val mm = auth.findByEmail("mm@argent.local")
        if (mm != null) {
            val controlStore = MarketMakerControlStore(database).also { it.initSchema() }
            liquidityProvider =
                LiquidityProvider(
                    mm.id,
                    trading,
                    engine,
                    market,
                    orders,
                    ledger,
                    appScope,
                    controlStore,
                    crowdUserIds = (1..CROWD_BOT_COUNT).mapNotNull { auth.findByEmail(crowdBotEmail(it))?.id },
                ).also {
                    it.start()
                }
            log.info("Liquidity provider started id={}", mm.id)
        }
    }

    val routeContext =
        GatewayRouteContext(
            config = config,
            dataSource = ds,
            instrumentCatalog = instrumentCatalog,
            broker = broker,
            limiter = limiter,
            auth = auth,
            externalMarketData = externalMarketData,
            priceAlertStore = priceAlertStore,
            notificationOutbox = notificationOutbox,
            trading = trading,
            portfolioSnapshot = { accountId, prices -> portfolioSnapshot(accountId, prices) },
            market = market,
            assistant = assistant,
            assistantQuota = assistantQuota,
            assistantPortfolioHistory = assistantPortfolioHistory,
            assistantOrderDrafts = assistantOrderDrafts,
            orders = orders,
            eventStore = eventStore,
            core = core,
            engine = engine,
            ledger = ledger,
            risk = risk,
            binanceTestnet = binanceTestnet,
            binanceTestnetExecution = binanceTestnetExecution,
            liquidityProvider = liquidityProvider,
            json = json,
        )

    startContestFinalizer(appScope, routeContext)

    val server =
        embeddedServer(Netty, port = config.port, host = config.bindHost) {
            install(ContentNegotiation) { json(json) }
            install(CORS) {
                val corsSchemes = if (config.isDev) listOf("http", "https") else listOf("https")
                config.corsHosts.forEach { allowHost(it, schemes = corsSchemes) }
                allowHeader(HttpHeaders.ContentType)
                allowHeader(HttpHeaders.Authorization)
                allowHeader("Idempotency-Key")
                allowMethod(HttpMethod.Options)
                allowMethod(HttpMethod.Get)
                allowMethod(HttpMethod.Post)
                allowMethod(HttpMethod.Patch)
                allowMethod(HttpMethod.Delete)
            }
            install(SecurityHeaders) { hsts = !config.isDev }
            install(CallLogging)
            install(StatusPages) {
                exception<MissingAuthenticatedPrincipal> { call, _ ->
                    call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Authentication required"))
                }
                exception<MatchingEngine.EngineOverloadedException> { call, _ ->
                    call.response.headers.append(HttpHeaders.RetryAfter, "1")
                    call.respond(
                        HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Matching engine is busy; retry shortly"),
                    )
                }
                // Malformed JSON is the caller's mistake; answer without echoing parser internals.
                exception<BadRequestException> { call, _ ->
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("Bad request"))
                }
                exception<IllegalArgumentException> { call, cause ->
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse(cause.message ?: "Bad request"))
                }
                exception<Throwable> { call, cause ->
                    log.error("Unhandled", cause)
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Internal error"))
                }
            }
            install(WebSockets) {
                pingPeriodMillis = 15_000
                timeoutMillis = 30_000
                // Clients only send keep-alives; the Ktor default is effectively unlimited.
                maxFrameSize = 64L * 1024
            }
            install(MicrometerMetrics) { registry = prometheus }
            install(Authentication) {
                jwt("auth") {
                    verifier(JWT.require(Algorithm.HMAC256(config.jwtSecret)).build())
                    validate { cred ->
                        val userId = cred.payload.getClaim("userId").asString() ?: cred.payload.subject
                        val user = userId?.let(auth::getUser)?.takeIf { it.active }
                        val tenantId = cred.payload.getClaim("tenantId").asString() ?: user?.tenantId
                        val access =
                            if (user != null && tenantId != null) {
                                auth.tenantAccess(
                                    user.id,
                                    tenantId,
                                )
                            } else {
                                null
                            }
                        val accountId = cred.payload.getClaim("accountId").asString()
                        val tenantRole = cred.payload.getClaim("tenantRole").asString()
                        if (user != null && access != null && tenantId != null && accountId == access.accountId && tenantRole == access.role.name) {
                            ArgentPrincipal(user.id, user.role.name, tenantId, access.role, access.accountId)
                        } else {
                            null
                        }
                    }
                }
            }

            intercept(ApplicationCallPipeline.Plugins) {
                val path = RequestPolicy.normalizePath(call.request.path())
                val method = call.request.httpMethod.value
                when (
                    RequestPolicy.checkBody(
                        path,
                        method,
                        call.request.header(HttpHeaders.ContentLength),
                        call.request.header(HttpHeaders.TransferEncoding),
                    )
                ) {
                    RequestPolicy.BodyCheck.OK -> Unit
                    RequestPolicy.BodyCheck.TOO_LARGE -> {
                        call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponse("Request body too large"))
                        return@intercept finish()
                    }
                    RequestPolicy.BodyCheck.LENGTH_REQUIRED -> {
                        call.respond(HttpStatusCode.LengthRequired, ErrorResponse("Content-Length required"))
                        return@intercept finish()
                    }
                }
                val skip = path == "/" || path == "/health" || path == "/metrics"
                if (skip) return@intercept
                val remoteHost =
                    clientAddressResolver.resolve(
                        call.request.local.remoteHost,
                        call.request.header("X-Forwarded-For"),
                    )
                val (bucket, requestLimit) = RequestPolicy.rateLimitFor(path, method)
                if (!limiter.allow("$bucket:$remoteHost", requestLimit)) {
                    call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("Rate limit exceeded"))
                    finish()
                }
            }

            routing {
                get("/") {
                    call.respondText("ARGENT Multi-Asset Trading & Settlement Platform", ContentType.Text.Plain)
                }
                registerSystemRoutes(routeContext, prometheus)

                marketReadRoutes(market, engine, orders, externalMarketData, candleStore, json)
                publicAuthRoutes(
                    config = config,
                    auth = auth,
                    googleIdentity = googleIdentity,
                    emailSender = AccountEmailSender(config),
                    limiter = limiter,
                    seedPublicPaperBalance = { userId -> seedPublicPaperBalance(ledger, userId) },
                    seedBalanceForTrader = { accessToken -> seedBalanceForPublicTrader(ledger, accessToken) },
                )

                registerAccountRoutes(routeContext)
                registerPhaseFourRoutes(routeContext)
                registerContestRoutes(routeContext)
                registerSocialRoutes(routeContext)
                registerProfileRoutes(routeContext)
                registerLearningRoutes(routeContext)
                registerInstrumentAdminRoutes(routeContext)
                registerTradingAdminRoutes(routeContext)

                registerMarketSockets(market, engine, broker, config.jwtSecret, auth, clientAddressResolver, limiter, orders, json)
                registerPortfolioSocket(routeContext)
            }
        }
    Runtime.getRuntime().addShutdownHook(
        Thread {
            log.info("Shutting down")
            engine.shutdown()
            market.stop()
            broker.close()
            limiter.close()
            ds.close()
        },
    )
    server.start(wait = true)
}
