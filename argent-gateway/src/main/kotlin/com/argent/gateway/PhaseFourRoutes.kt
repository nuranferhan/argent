package com.argent.gateway



import com.argent.gateway.api.ErrorResponse
import com.argent.gateway.api.TokenResponse

import com.argent.common.domain.Instruments

import io.ktor.http.HttpStatusCode

import io.ktor.server.application.call

import io.ktor.server.auth.authenticate

import io.ktor.server.request.receive

import io.ktor.server.response.respond

import io.ktor.server.routing.delete

import io.ktor.server.routing.get

import io.ktor.server.routing.post

import io.ktor.server.routing.put

import io.ktor.server.routing.routing

import kotlinx.serialization.Serializable

import java.math.BigDecimal

import java.math.RoundingMode

import java.util.UUID

import javax.sql.DataSource



@Serializable data class WatchlistDto(val id: String, val name: String, val symbols: List<String>)

@Serializable data class WatchlistRequest(val name: String)

@Serializable data class WatchlistSymbolRequest(val symbol: String)

@Serializable data class JournalDto(val tradeId: String, val note: String, val tags: List<String>, val updatedAt: Long)

@Serializable data class JournalRequest(val note: String, val tags: List<String> = emptyList())

@Serializable data class SimulationPreferencesDto(val commissionBps: String, val slippageBps: String)

@Serializable data class SimulationPreferencesRequest(val commissionBps: String, val slippageBps: String)
@Serializable data class PaperAccountResetRequest(val password: String)
@Serializable data class AdminAppNotificationRequest(val category: String, val reference: String)
@Serializable data class PersonalPortfolioRequest(val name: String)
@Serializable data class PersonalPortfolioDto(val tenantId: String, val name: String, val active: Boolean)
@Serializable data class PersonalPortfolioSessionDto(val portfolio: PersonalPortfolioDto, val accessToken: String, val refreshToken: String, val expiresInSeconds: Long)
@Serializable data class ContestCreateRequest(
    val name: String,
    val startsAt: Long,
    val endsAt: Long,
    val description: String = "",
    val allowedMarkets: List<String> = listOf("BIST", "CRYPTO", "US_EQUITY"),
    val commissionBps: String = "0",
    val shortAllowed: Boolean = false,
    val marginAllowed: Boolean = false,
    val maxReturnPct: String = "1000",
    val privateContest: Boolean = false,
    val recurrence: String = "NONE",
)
@Serializable data class ContestDto(
    val id: String,
    val name: String,
    val startsAt: Long,
    val endsAt: Long,
    val participants: Int,
    val joined: Boolean,
    val description: String = "",
    val allowedMarkets: List<String> = emptyList(),
    val commissionBps: String = "0",
    val shortAllowed: Boolean = false,
    val marginAllowed: Boolean = false,
    val maxReturnPct: String = "1000",
    val recurrence: String = "NONE",
    val privateContest: Boolean = false,
    val inviteCode: String? = null,
    val finalized: Boolean = false,
    val status: String = "UPCOMING",
)
@Serializable data class ContestEntryDto(val rank: Int, val participant: String, val returnPercent: String, val joinedAt: Long, val isMe: Boolean = false, val level: Int = 1, val league: String = "Bronze", val badges: List<String> = emptyList(), val userId: String = "")
@Serializable data class ContestLeaderboardDto(val contest: ContestDto, val scoring: String, val entries: List<ContestEntryDto>, val finalized: Boolean = false, val stats: ContestStatsDto? = null, val updatedAt: Long = 0)
@Serializable data class NotificationPreferencesDto(
    val orderUpdates: Boolean = false,
    val priceAlerts: Boolean = false,
    val securityNotices: Boolean = false,
    val dailySummary: Boolean = false,
    val performanceReports: Boolean = false,
    val contestUpdates: Boolean = false,
    val streakReminders: Boolean = false,
    val watchlistMovements: Boolean = false,
    val productNews: Boolean = false,
    val assistantCreditRenewal: Boolean = false,
    val marketing: Boolean = false,
)

@Serializable data class PerformancePointDto(val at: Long, val pnl: String)

@Serializable data class PerformanceDto(

    val generatedAt: Long,

    val closedTrades: Int,

    val winRate: String,

    val profitFactor: String?,

    val maxDrawdown: String,

    val sharpe: String?,

    val realizedPnl: String,

    val equityCurve: List<PerformancePointDto>,

    val methodology: String,

    val benchmarks: Map<String, String>,

    val commissionBps: String = "0",

    val slippageBps: String = "0",

)

@Serializable data class LearningProgressRequest(val answers: Map<String, String>)

@Serializable data class LearningProgressDto(val lessonId: String, val completedAt: Long, val quizScore: Int)

@Serializable data class LearningQuestionDto(val id: String, val prompt: String, val options: List<String>, val promptTr: String = prompt, val optionsTr: List<String> = options)

@Serializable data class LearningLessonDto(val id: String, val title: String, val body: String, val questions: List<LearningQuestionDto>, val titleTr: String = title, val bodyTr: String = body)



internal fun io.ktor.server.routing.Route.registerPhaseFourRoutes(ctx: GatewayRouteContext) {

    authenticate("auth") {

        get("/api/v1/portfolios") {
            val p = call.requireArgentPrincipal()
            val portfolios = ctx.dataSource.connection.use { connection ->
                connection.prepareStatement("""
                    SELECT t.id, 'Main portfolio' AS name
                    FROM tenant_accounts a JOIN tenants t ON t.id=a.tenant_id
                    JOIN tenant_memberships m ON m.tenant_id=t.id AND m.user_id=a.user_id
                    WHERE a.user_id=? AND a.account_id=a.user_id AND m.role='OWNER' AND m.active=TRUE AND t.active=TRUE
                    UNION ALL
                    SELECT p.tenant_id, p.name FROM personal_portfolios p
                    JOIN tenants t ON t.id=p.tenant_id WHERE p.user_id=? AND t.active=TRUE
                    ORDER BY name
                """.trimIndent()).use { statement ->
                    statement.setString(1, p.userId)
                    statement.setString(2, p.userId)
                    statement.executeQuery().use { rows -> buildList {
                        while (rows.next()) add(PersonalPortfolioDto(rows.getString(1), rows.getString(2), rows.getString(1) == p.tenantId))
                    } }
                }
            }
            call.respond(portfolios)
        }

        post("/api/v1/portfolios") {
            val p = call.requireArgentPrincipal()
            val name = call.receive<PersonalPortfolioRequest>().name.trim()
            if (name.length !in 1..32) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Portfolio name must contain 1 to 32 characters."))
            val tenantId = UUID.randomUUID().toString()
            val accountId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            try {
                ctx.dataSource.connection.use { connection ->
                    connection.autoCommit = false
                    try {
                        connection.prepareStatement("SELECT id FROM users WHERE id=? AND active=TRUE FOR UPDATE").use { s ->
                            s.setString(1, p.userId)
                            if (!s.executeQuery().use { it.next() }) throw IllegalArgumentException("Active user account required.")
                        }
                        connection.prepareStatement("SELECT COUNT(*) FROM personal_portfolios WHERE user_id=?").use { s ->
                            s.setString(1, p.userId)
                            s.executeQuery().use { rows ->
                                rows.next()
                                if (rows.getInt(1) >= 4) throw IllegalArgumentException("A maximum of four additional portfolios is allowed.")
                            }
                        }
                        connection.prepareStatement("INSERT INTO tenants(id,name,active,created_at) VALUES (?,?,TRUE,?)").use { s ->
                            s.setString(1, tenantId); s.setString(2, name); s.setLong(3, now); s.executeUpdate()
                        }
                        connection.prepareStatement("INSERT INTO tenant_memberships(tenant_id,user_id,role,active,created_at) VALUES (?,?,'OWNER',TRUE,?)").use { s ->
                            s.setString(1, tenantId); s.setString(2, p.userId); s.setLong(3, now); s.executeUpdate()
                        }
                        connection.prepareStatement("INSERT INTO tenant_accounts(tenant_id,user_id,account_id,created_at) VALUES (?,?,?,?)").use { s ->
                            s.setString(1, tenantId); s.setString(2, p.userId); s.setString(3, accountId); s.setLong(4, now); s.executeUpdate()
                        }
                        connection.prepareStatement("INSERT INTO personal_portfolios(tenant_id,user_id,name,created_at) VALUES (?,?,?,?)").use { s ->
                            s.setString(1, tenantId); s.setString(2, p.userId); s.setString(3, name); s.setLong(4, now); s.executeUpdate()
                        }
                        connection.commit()
                    } catch (error: Exception) {
                        connection.rollback()
                        throw error
                    } finally { connection.autoCommit = true }
                }
                check(ctx.ledger.resetPaperAccount(accountId, STARTER_BALANCES.toMap()))
                val tokens = ctx.auth.switchTenant(p.userId, tenantId)
                call.respond(HttpStatusCode.Created, PersonalPortfolioSessionDto(
                    PersonalPortfolioDto(tenantId, name, true), tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds,
                ))
            } catch (error: Exception) {
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("DELETE FROM tenants WHERE id=? AND NOT EXISTS (SELECT 1 FROM tenant_accounts WHERE tenant_id=? AND account_id<>?)").use { s ->
                        s.setString(1, tenantId); s.setString(2, tenantId); s.setString(3, accountId); s.executeUpdate()
                    }
                }
                throw error
            }
        }

        post("/api/v1/portfolios/{tenantId}/activate") {
            val p = call.requireArgentPrincipal()
            val tenantId = call.parameters["tenantId"] ?: throw IllegalArgumentException("Portfolio ID is required.")
            val allowed = ctx.dataSource.connection.use { c -> c.prepareStatement(
                "SELECT 1 FROM tenant_accounts a WHERE a.tenant_id=? AND a.user_id=? AND (a.account_id=? OR EXISTS (SELECT 1 FROM personal_portfolios p WHERE p.tenant_id=a.tenant_id AND p.user_id=a.user_id))",
            ).use { s -> s.setString(1, tenantId); s.setString(2, p.userId); s.setString(3, p.userId); s.executeQuery().use { it.next() } } }
            if (!allowed) return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Portfolio not found."))
            val tokens = ctx.auth.switchTenant(p.userId, tenantId)
            call.respond(TokenResponse(tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds))
        }

        post("/api/v1/account/reset-paper") {
            val p = call.requireArgentPrincipal()
            val body = call.receive<PaperAccountResetRequest>()
            if (!ctx.auth.verifyPassword(p.userId, body.password)) {
                return@post call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Password confirmation failed."))
            }
            val activeContest = ctx.dataSource.connection.use { c -> c.prepareStatement("SELECT 1 FROM paper_contest_entries e JOIN paper_contests c ON c.id=e.contest_id WHERE e.account_id=? AND e.baseline_status='READY' AND c.starts_at<=? AND c.ends_at>? LIMIT 1").use { s ->
                val now = System.currentTimeMillis(); s.setString(1, p.accountId); s.setLong(2, now); s.setLong(3, now); s.executeQuery().use { it.next() }
            } }
            if (activeContest) return@post call.respond(HttpStatusCode.Conflict, ErrorResponse("Account reset is unavailable while this account is ranked in an active contest."))
            val reset = ctx.trading.withAccountLock(p.accountId) {
                ctx.orders.findActiveByUser(p.accountId).forEach { order ->
                    runCatching { ctx.trading.cancel(p.accountId, order.id, order.symbol) }
                }
                if (ctx.orders.findActiveByUser(p.accountId).isNotEmpty()) false
                else ctx.ledger.resetPaperAccount(
                    p.accountId,
                    STARTER_BALANCES.toMap(),
                )
            }
            if (!reset) {
                return@post call.respond(HttpStatusCode.Conflict, ErrorResponse("Close all positions and release every order hold before resetting."))
            }
            call.respond(mapOf("reset" to true, "startingBalances" to STARTER_BALANCES.associate { (a, v) -> a to v.toPlainString() }))
        }

        get("/api/v1/notifications/preferences") {
            val p = call.requireArgentPrincipal()
            val preferences = ctx.dataSource.connection.use { c ->
                c.prepareStatement("SELECT order_updates,price_alerts,security_notices,daily_summary,performance_reports,contest_updates,streak_reminders,watchlist_movements,product_news,assistant_credit_renewal,marketing FROM user_notification_preferences WHERE user_id=?").use { s ->
                    s.setString(1, p.userId)
                    s.executeQuery().use { r ->
                        if (r.next()) NotificationPreferencesDto(
                            r.getBoolean(1), r.getBoolean(2), r.getBoolean(3), r.getBoolean(4), r.getBoolean(5),
                            r.getBoolean(6), r.getBoolean(7), r.getBoolean(8), r.getBoolean(9), r.getBoolean(10), r.getBoolean(11),
                        ) else NotificationPreferencesDto()
                    }
                }
            }
            call.respond(preferences)
        }

        put("/api/v1/notifications/preferences") {
            val p = call.requireArgentPrincipal()
            val body = call.receive<NotificationPreferencesDto>()
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("""
                    INSERT INTO user_notification_preferences(user_id,order_updates,price_alerts,security_notices,daily_summary,performance_reports,contest_updates,streak_reminders,watchlist_movements,product_news,assistant_credit_renewal,marketing,updated_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                    ON CONFLICT(user_id) DO UPDATE SET order_updates=EXCLUDED.order_updates,price_alerts=EXCLUDED.price_alerts,security_notices=EXCLUDED.security_notices,daily_summary=EXCLUDED.daily_summary,performance_reports=EXCLUDED.performance_reports,contest_updates=EXCLUDED.contest_updates,streak_reminders=EXCLUDED.streak_reminders,watchlist_movements=EXCLUDED.watchlist_movements,product_news=EXCLUDED.product_news,assistant_credit_renewal=EXCLUDED.assistant_credit_renewal,marketing=EXCLUDED.marketing,updated_at=EXCLUDED.updated_at
                """.trimIndent()).use { s ->
                    s.setString(1, p.userId)
                    listOf(body.orderUpdates, body.priceAlerts, body.securityNotices, body.dailySummary, body.performanceReports, body.contestUpdates, body.streakReminders, body.watchlistMovements, body.productNews, body.assistantCreditRenewal, body.marketing).forEachIndexed { index, enabled -> s.setBoolean(index + 2, enabled) }
                    s.setLong(13, System.currentTimeMillis())
                    s.executeUpdate()
                }
            }
            call.respond(body)
        }

        post("/api/v1/admin/notifications") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val body = call.receive<AdminAppNotificationRequest>()
            if (body.category !in setOf("product_news", "marketing") || body.reference.isBlank() || body.reference.length > 64) {
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Use product_news or marketing and a short announcement reference."))
            }
            ctx.notificationOutbox.broadcastAppNotification(body.category, body.reference)
            call.respond(HttpStatusCode.Accepted, mapOf("queued" to true, "category" to body.category))
        }

        get("/api/v1/watchlists") {

            val p = call.requireArgentPrincipal()

            call.respond(phaseFourWatchlists(ctx.dataSource, p))

        }

        post("/api/v1/watchlists") {

            val p = call.requireArgentPrincipal()

            val name = call.receive<WatchlistRequest>().name.trim()

            if (name.isBlank() || name.length > 48) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Watchlist name must contain 1â€“48 characters."))

            val id = UUID.randomUUID().toString()

            try {

                ctx.dataSource.connection.use { c -> c.prepareStatement("INSERT INTO user_watchlists(id,user_id,name,created_at) VALUES (?,?,?,?)").use { s ->

                    s.setObject(1, UUID.fromString(id)); s.setString(2, p.userId); s.setString(3, name); s.setLong(4, System.currentTimeMillis()); s.executeUpdate()

                } }

                call.respond(HttpStatusCode.Created, phaseFourWatchlists(ctx.dataSource, p).first { it.id == id })

            } catch (_: java.sql.SQLException) { call.respond(HttpStatusCode.Conflict, ErrorResponse("A watchlist with this name already exists.")) }

        }

        delete("/api/v1/watchlists/{id}") {

            val p = call.requireArgentPrincipal(); val id = call.parameters["id"]

            val removed = ctx.dataSource.connection.use { c -> c.prepareStatement("DELETE FROM user_watchlists WHERE id=? AND user_id=?").use { s ->

                s.setObject(1, id?.let(UUID::fromString)); s.setString(2, p.userId); s.executeUpdate()

            } }

            call.respond(mapOf("deleted" to (removed == 1)))

        }

        post("/api/v1/watchlists/{id}/symbols") {

            val p = call.requireArgentPrincipal(); val id = call.parameters["id"]?.let(UUID::fromString)

            val symbol = call.receive<WatchlistSymbolRequest>().symbol.trim().uppercase()

            if (symbol.length !in 1..32 || Instruments.all.none { it.symbol == symbol && it.active }) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Unknown instrument."))

            val inserted = ctx.dataSource.connection.use { c -> c.prepareStatement("INSERT INTO user_watchlist_symbols(watchlist_id,symbol,added_at) SELECT id,?,? FROM user_watchlists WHERE id=? AND user_id=? ON CONFLICT DO NOTHING").use { s ->

                s.setString(1, symbol); s.setLong(2, System.currentTimeMillis()); s.setObject(3, id); s.setString(4, p.userId); s.executeUpdate()

            } }

            if (inserted == 0) return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Watchlist not found or symbol already present."))

            call.respond(HttpStatusCode.Created, phaseFourWatchlists(ctx.dataSource, p).first { it.id == id.toString() })

        }

        delete("/api/v1/watchlists/{id}/symbols/{symbol}") {

            val p = call.requireArgentPrincipal(); val id = call.parameters["id"]?.let(UUID::fromString)

            val symbol = call.parameters["symbol"]?.uppercase()

            val removed = ctx.dataSource.connection.use { c -> c.prepareStatement("DELETE FROM user_watchlist_symbols s USING user_watchlists w WHERE s.watchlist_id=w.id AND w.id=? AND w.user_id=? AND s.symbol=?").use { q ->

                q.setObject(1, id); q.setString(2, p.userId); q.setString(3, symbol); q.executeUpdate()

            } }

            call.respond(mapOf("deleted" to (removed == 1)))

        }

        get("/api/v1/trades/{tradeId}/journal") {

            val p = call.requireArgentPrincipal(); val tradeId = call.parameters["tradeId"] ?: return@get call.respond(HttpStatusCode.BadRequest)

            if (ctx.orders.findTrades(userId = p.accountId, limit = 500).none { it.id == tradeId }) return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Trade not found."))

            val result = ctx.dataSource.connection.use { c -> c.prepareStatement("SELECT note,tags,updated_at FROM trade_journal WHERE trade_id=? AND user_id=?").use { s ->

                s.setString(1, tradeId); s.setString(2, p.userId); s.executeQuery().use { r -> if (r.next()) JournalDto(tradeId, r.getString(1), r.getString(2).split(',').filter(String::isNotBlank), r.getLong(3)) else JournalDto(tradeId, "", emptyList(), 0) }

            } }

            call.respond(result)

        }

        put("/api/v1/trades/{tradeId}/journal") {

            val p = call.requireArgentPrincipal(); val tradeId = call.parameters["tradeId"] ?: return@put call.respond(HttpStatusCode.BadRequest)

            if (ctx.orders.findTrades(userId = p.accountId, limit = 500).none { it.id == tradeId }) return@put call.respond(HttpStatusCode.NotFound, ErrorResponse("Trade not found."))

            val body = call.receive<JournalRequest>(); val note = body.note.trim(); val tags = body.tags.map { it.trim().take(32) }.filter(String::isNotBlank).distinct().take(12)

            if (note.length > 2000) return@put call.respond(HttpStatusCode.BadRequest, ErrorResponse("Journal note is too long."))

            val updated = System.currentTimeMillis()

            ctx.dataSource.connection.use { c -> c.prepareStatement("INSERT INTO trade_journal(trade_id,user_id,note,tags,updated_at) VALUES (?,?,?,?,?) ON CONFLICT(trade_id,user_id) DO UPDATE SET note=EXCLUDED.note,tags=EXCLUDED.tags,updated_at=EXCLUDED.updated_at").use { s ->

                s.setString(1, tradeId); s.setString(2, p.userId); s.setString(3, note); s.setString(4, tags.joinToString(",")); s.setLong(5, updated); s.executeUpdate()

            } }

            call.respond(JournalDto(tradeId, note, tags, updated))

        }

        get("/api/v1/simulation/preferences") {

            val p = call.requireArgentPrincipal()

            val prefs = ctx.dataSource.connection.use { c -> c.prepareStatement("SELECT commission_bps,slippage_bps FROM user_simulation_preferences WHERE user_id=?").use { s ->

                s.setString(1,p.userId); s.executeQuery().use { r -> if (r.next()) SimulationPreferencesDto(r.getBigDecimal(1).stripTrailingZeros().toPlainString(),r.getBigDecimal(2).stripTrailingZeros().toPlainString()) else SimulationPreferencesDto("0","0") }

            } }

            call.respond(prefs)

        }

        put("/api/v1/simulation/preferences") {

            val p = call.requireArgentPrincipal(); val body = call.receive<SimulationPreferencesRequest>()

            val commission = body.commissionBps.toBigDecimalOrNull(); val slippage = body.slippageBps.toBigDecimalOrNull()

            if (commission == null || slippage == null || commission < BigDecimal.ZERO || commission > BigDecimal("1000") || slippage < BigDecimal.ZERO || slippage > BigDecimal("1000")) return@put call.respond(HttpStatusCode.BadRequest, ErrorResponse("Commission and slippage must be between 0 and 1000 basis points."))

            ctx.dataSource.connection.use { c -> c.prepareStatement("INSERT INTO user_simulation_preferences(user_id,commission_bps,slippage_bps,updated_at) VALUES (?,?,?,?) ON CONFLICT(user_id) DO UPDATE SET commission_bps=EXCLUDED.commission_bps,slippage_bps=EXCLUDED.slippage_bps,updated_at=EXCLUDED.updated_at").use { s ->

                s.setString(1,p.userId); s.setBigDecimal(2,commission); s.setBigDecimal(3,slippage); s.setLong(4,System.currentTimeMillis()); s.executeUpdate()

            } }

            call.respond(SimulationPreferencesDto(commission.stripTrailingZeros().toPlainString(),slippage.stripTrailingZeros().toPlainString()))

        }

        get("/api/v1/learning/progress") {

            val p=call.requireArgentPrincipal()

            val rows=ctx.dataSource.connection.use { c -> c.prepareStatement("SELECT lesson_id,completed_at,quiz_score FROM user_learning_progress WHERE user_id=? ORDER BY completed_at DESC").use { s -> s.setString(1,p.userId); s.executeQuery().use { r -> buildList { while(r.next()) add(LearningProgressDto(r.getString(1),r.getLong(2),r.getInt(3))) } } } }

            call.respond(rows)

        }

        get("/api/v1/learning/lessons") {

            call.respond(phaseFourLessons)

        }

        post("/api/v1/learning/{lessonId}/complete") {

            val p=call.requireArgentPrincipal(); val lesson=call.parameters["lessonId"]?.takeIf { it.matches(Regex("[a-z0-9-]{1,64}")) } ?: return@post call.respond(HttpStatusCode.BadRequest)

            val body=call.receive<LearningProgressRequest>(); val quiz=phaseFourQuizzes[lesson] ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Lesson not found."))

            if (body.answers.keys != quiz.keys) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Answer every quiz question."))

            val score = (quiz.count { (id, correct) -> body.answers[id] == correct } * 100) / quiz.size

            if (score < 70) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Quiz score must be at least 70%. Your score: $score%"))

            val time=System.currentTimeMillis()

            ctx.dataSource.connection.use { c -> c.prepareStatement("INSERT INTO user_learning_progress(user_id,lesson_id,completed_at,quiz_score) VALUES (?,?,?,?) ON CONFLICT(user_id,lesson_id) DO UPDATE SET completed_at=EXCLUDED.completed_at,quiz_score=GREATEST(user_learning_progress.quiz_score,EXCLUDED.quiz_score)").use { s -> s.setString(1,p.userId); s.setString(2,lesson); s.setLong(3,time); s.setInt(4,score); s.executeUpdate() } }

            call.respond(LearningProgressDto(lesson,time,score))

        }

        get("/api/v1/analytics/performance") {

            val p = call.requireArgentPrincipal()
            val trades = ctx.orders.findTrades(userId = p.accountId, limit = 500).sortedBy { it.executedAt }
            val (commissionBps, slippageBps) = ctx.dataSource.connection.use { connection ->
                connection.prepareStatement(
                    "SELECT commission_bps, slippage_bps FROM user_simulation_preferences WHERE user_id=?",
                ).use { statement ->
                    statement.setString(1, p.userId)
                    statement.executeQuery().use { result ->
                        if (result.next()) result.getBigDecimal(1) to result.getBigDecimal(2)
                        else BigDecimal.ZERO to BigDecimal.ZERO
                    }
                }
            }
            val adverseCostRate = commissionBps.add(slippageBps).divide(BigDecimal("10000"), 12, RoundingMode.HALF_UP)
            val realized = ArrayList<Pair<Long, BigDecimal>>()
            val inventory = mutableMapOf<String, java.util.ArrayDeque<Pair<BigDecimal, BigDecimal>>>()
            var total = BigDecimal.ZERO

            for (trade in trades) {
                val isBuy = trade.buyUserId == p.accountId
                val quantity = trade.quantityBd()
                val price = trade.priceBd()
                val lots = inventory.getOrPut(trade.symbol) { java.util.ArrayDeque() }
                if (isBuy) {
                    val feeAdjustedEntry = price.multiply(BigDecimal.ONE.add(adverseCostRate))
                    lots.addLast(quantity to feeAdjustedEntry)
                } else {
                    val feeAdjustedExit = price.multiply(BigDecimal.ONE.subtract(adverseCostRate))
                    var remaining = quantity
                    var pnl = BigDecimal.ZERO
                    while (remaining.signum() > 0 && lots.isNotEmpty()) {
                        val (held, entryCost) = lots.removeFirst()
                        val matched = held.min(remaining)
                        pnl += feeAdjustedExit.subtract(entryCost).multiply(matched)
                        remaining -= matched
                        val left = held - matched
                        if (left.signum() > 0) lots.addFirst(left to entryCost)
                    }
                    if (pnl.signum() != 0) {
                        total += pnl
                        realized += trade.executedAt to pnl
                    }
                }
            }

            // Period filter: FIFO runs over the full history, then only closes inside the window are reported.
            val periodDays = call.request.queryParameters["days"]?.toLongOrNull()?.takeIf { it in 1..3650 }
            val cutoff = periodDays?.let { System.currentTimeMillis() - it * 86_400_000L } ?: Long.MIN_VALUE
            val periodRealized = realized.filter { it.first >= cutoff }
            total = periodRealized.fold(BigDecimal.ZERO) { sum, item -> sum + item.second }
            val byDay = periodRealized.groupBy {
                java.time.Instant.ofEpochMilli(it.first).atZone(java.time.ZoneOffset.UTC).toLocalDate().toEpochDay()
            }.toSortedMap()
            var curve = BigDecimal.ZERO
            var peak = BigDecimal.ZERO
            var drawdown = BigDecimal.ZERO
            val points = byDay.map { (day, values) ->
                curve += values.fold(BigDecimal.ZERO) { sum, value -> sum + value.second }
                if (curve > peak) peak = curve
                val currentDrawdown = peak - curve
                if (currentDrawdown > drawdown) drawdown = currentDrawdown
                PerformancePointDto(
                    day * 86_400_000L,
                    curve.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString(),
                )
            }
            val closed = periodRealized.map { it.second }
            val wins = closed.count { it.signum() > 0 }
            val grossWin = closed.filter { it.signum() > 0 }.fold(BigDecimal.ZERO, BigDecimal::add)
            val grossLoss = closed.filter { it.signum() < 0 }.fold(BigDecimal.ZERO) { sum, value -> sum + value.abs() }
            val benchmarkMap = listOf("XU100" to "BIST100", "BTCUSDT" to "BTC").associate { (symbol, label) ->
                label to (runCatching { ctx.market.history(symbol) }.getOrDefault(emptyList()).let { history ->
                    if (history.size > 1 && BigDecimal(history.first().price).signum() > 0) {
                        BigDecimal(history.last().price).subtract(BigDecimal(history.first().price))
                            .divide(BigDecimal(history.first().price), 8, RoundingMode.HALF_UP)
                            .multiply(BigDecimal(100)).stripTrailingZeros().toPlainString()
                    } else "unavailable"
                })
            }
            call.respond(
                PerformanceDto(
                    generatedAt = System.currentTimeMillis(),
                    closedTrades = closed.size,
                    winRate = if (closed.isEmpty()) "0" else BigDecimal(wins * 100.0 / closed.size)
                        .setScale(2, RoundingMode.HALF_UP).toPlainString(),
                    profitFactor = if (grossLoss.signum() == 0) null else grossWin.divide(grossLoss, 4, RoundingMode.HALF_UP)
                        .stripTrailingZeros().toPlainString(),
                    maxDrawdown = drawdown.stripTrailingZeros().toPlainString(),
                    sharpe = runCatching { annualizedSharpe(ctx.assistantPortfolioHistory.dailyUsdEquity(p.accountId, System.currentTimeMillis() - 180L * 86_400_000L)) }.getOrNull(),
                    realizedPnl = total.stripTrailingZeros().toPlainString(),
                    equityCurve = points,
                    methodology = "FIFO closed-trade PnL after configured commission and adverse-slippage assumptions; excludes open positions. Drawdown is an absolute quote-currency amount. Annualized Sharpe uses daily complete USD-equity snapshots, a zero risk-free rate, and is unavailable until at least 21 daily observations exist. Benchmarks use the currently available market-history window, not the user's exact trade period.",
                    benchmarks = benchmarkMap,
                    commissionBps = commissionBps.stripTrailingZeros().toPlainString(),
                    slippageBps = slippageBps.stripTrailingZeros().toPlainString(),
                ),
            )

        }

    }

}



private fun annualizedSharpe(observations: List<Pair<Long, BigDecimal>>): String? {
    if (observations.size < 21) return null
    val returns = observations.zipWithNext { previous, current ->
        current.second.subtract(previous.second).divide(previous.second, 12, RoundingMode.HALF_UP).toDouble()
    }.filter(Double::isFinite)
    if (returns.size < 20) return null
    val mean = returns.average()
    val variance = returns.sumOf { (it - mean) * (it - mean) } / (returns.size - 1)
    val deviation = kotlin.math.sqrt(variance)
    if (!deviation.isFinite() || deviation <= 0.0) return null
    val sharpe = mean / deviation * kotlin.math.sqrt(252.0)
    return if (sharpe.isFinite()) BigDecimal(sharpe).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() else null
}

private val phaseFourLessons = listOf(
    LearningLessonDto("orders-basics", "Order types", "A limit order caps the buy price or sets the minimum sell price. A market order prioritizes execution and may fill at more than one price.", listOf(
        LearningQuestionDto("limit-purpose", "What does a limit order control?", listOf("Execution price", "Guaranteed execution", "Company earnings"), "Limit emir neyi kontrol eder?", listOf("İşlem fiyatını", "Kesin gerçekleşmeyi", "Şirket kârını")),
        LearningQuestionDto("market-tradeoff", "What is a key market-order trade-off?", listOf("It may execute at multiple prices", "It never executes", "It guarantees a chosen price"), "Piyasa emrinin temel ödünleşimi nedir?", listOf("Birden fazla fiyattan gerçekleşebilir", "Hiç gerçekleşmez", "Seçilen fiyatı garanti eder")),
    ), "Emir türleri", "Limit emir, alışta ödenecek en yüksek veya satışta kabul edilecek en düşük fiyatı sınırlar. Piyasa emri gerçekleşmeye öncelik verir ve birden fazla fiyattan dolabilir."),
    LearningLessonDto("portfolio-risk", "Portfolio risk basics", "Concentration measures how much of a portfolio depends on one position. Diversification can reduce single-position exposure, but it does not remove market risk.", listOf(
        LearningQuestionDto("concentration-meaning", "What does high concentration indicate?", listOf("A large share depends on few positions", "Returns are guaranteed", "Market risk is zero"), "Yüksek yoğunlaşma neyi gösterir?", listOf("Portföyün büyük kısmı az sayıda pozisyona bağlıdır", "Getiri garantilidir", "Piyasa riski sıfırdır")),
    ), "Portföy riskinin temelleri", "Yoğunlaşma, portföyün ne kadarının tek bir pozisyona bağlı olduğunu ölçer. Çeşitlendirme tek pozisyona bağlılığı azaltabilir; piyasa riskini ortadan kaldırmaz."),
    LearningLessonDto("paper-trading", "Paper trading and review", "Paper trading lets you practice with virtual balances. Keep a journal, include fees and slippage in reviews, and remember that simulated fills may differ from live markets.", listOf(
        LearningQuestionDto("paper-money", "What is used in paper trading?", listOf("Virtual balances", "A guaranteed real return", "Broker custody"), "Paper trading sırasında ne kullanılır?", listOf("Sanal bakiyeler", "Garantili gerçek getiri", "Aracı kurum saklaması")),
    ), "Sanal işlem ve değerlendirme", "Sanal işlem, sanal bakiyeyle pratik yapmanızı sağlar. İşlem günlüğü tutun, değerlendirmeye komisyon ve fiyat kaymasını katın; simüle dolumların gerçek piyasadan farklı olabileceğini unutmayın."),
)
private val phaseFourQuizzes = mapOf(
    "orders-basics" to mapOf("limit-purpose" to "Execution price", "market-tradeoff" to "It may execute at multiple prices"),
    "portfolio-risk" to mapOf("concentration-meaning" to "A large share depends on few positions"),
    "paper-trading" to mapOf("paper-money" to "Virtual balances"),
)



private fun phaseFourWatchlists(ds: DataSource, principal: ArgentPrincipal): List<WatchlistDto> = ds.connection.use { c ->

    c.prepareStatement("SELECT w.id::text,w.name,s.symbol FROM user_watchlists w LEFT JOIN user_watchlist_symbols s ON s.watchlist_id=w.id WHERE w.user_id=? ORDER BY w.created_at,s.added_at").use { q ->

        q.setString(1,principal.userId); q.executeQuery().use { r -> val grouped=linkedMapOf<String,Pair<String,MutableList<String>>>(); while(r.next()){ val id=r.getString(1); val pair=grouped.getOrPut(id){r.getString(2) to mutableListOf()}; r.getString(3)?.let(pair.second::add) }; grouped.map { (id,value)->WatchlistDto(id,value.first,value.second) } }

    }

}

