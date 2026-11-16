package com.argent.gateway

import com.argent.gateway.api.ErrorResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.request.receiveNullable
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private val contestLog = LoggerFactory.getLogger("ArgentContests")

@Serializable data class ContestJoinRequest(val code: String? = null)

@Serializable data class ContestReportRequest(val reason: String, val participant: String = "")

@Serializable data class ContestReportDto(val id: String, val contestId: String, val contestName: String, val target: String, val reason: String, val createdAt: Long, val status: String)

@Serializable
data class ContestStatsDto(
    val participants: Int,
    val ranked: Int,
    val flagged: Int,
    val averageReturn: String,
    val medianReturn: String,
    val bestReturn: String,
    val worstReturn: String,
    val profitableShare: String,
    val winner: String? = null,
)

private val ALL_MARKETS = listOf("BIST", "CRYPTO", "US_EQUITY")

private data class ContestRow(
    val id: String,
    val name: String,
    val startsAt: Long,
    val endsAt: Long,
    val description: String,
    val markets: String,
    val commissionBps: String,
    val shortAllowed: Boolean,
    val marginAllowed: Boolean,
    val maxReturnPct: String,
    val inviteCode: String?,
    val recurrence: String,
    val finalizedAt: Long?,
    val createdBy: String,
)

internal data class Standing(val userId: String, val accountId: String, val joinedAt: Long, val returnPct: BigDecimal, val flagged: Boolean)

private val standingsCache = ConcurrentHashMap<String, Pair<Long, List<Standing>>>()
private const val STANDINGS_TTL_MS = 15_000L

private val gamificationServices = ConcurrentHashMap<Int, GamificationService>()

internal fun GatewayRouteContext.gamification(): GamificationService =
    gamificationServices.getOrPut(System.identityHashCode(this)) { GamificationService(dataSource, orders) }

private const val CONTEST_COLUMNS =
    "c.id::text,c.name,c.starts_at,c.ends_at,c.description,c.allowed_markets,c.commission_bps::text,c.short_allowed,c.margin_allowed,c.max_return_pct::text,c.invite_code,c.recurrence,c.finalized_at,c.created_by"

private fun java.sql.ResultSet.toContestRow() =
    ContestRow(
        getString(1), getString(2), getLong(3), getLong(4), getString(5), getString(6), getString(7),
        getBoolean(8), getBoolean(9), getString(10), getString(11), getString(12),
        getLong(13).takeIf { !wasNull() }, getString(14),
    )

private fun GatewayRouteContext.loadContest(id: String): ContestRow? =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT $CONTEST_COLUMNS FROM paper_contests c WHERE c.id=?::uuid").use { s ->
            s.setString(1, id)
            s.executeQuery().use { r -> if (r.next()) r.toContestRow() else null }
        }
    }

private fun GatewayRouteContext.participantCount(id: String): Int =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT COUNT(*) FROM paper_contest_entries WHERE contest_id=?::uuid").use { s ->
            s.setString(1, id)
            s.executeQuery().use { r -> if (r.next()) r.getInt(1) else 0 }
        }
    }

private fun GatewayRouteContext.hasJoined(id: String, userId: String): Boolean =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT 1 FROM paper_contest_entries WHERE contest_id=?::uuid AND user_id=?").use { s ->
            s.setString(1, id); s.setString(2, userId)
            s.executeQuery().use { it.next() }
        }
    }

private fun ContestRow.toDto(participants: Int, joined: Boolean, now: Long, showCode: Boolean) =
    ContestDto(
        id = id,
        name = name,
        startsAt = startsAt,
        endsAt = endsAt,
        participants = participants,
        joined = joined,
        description = description,
        allowedMarkets = markets.split(',').filter { it.isNotBlank() },
        commissionBps = commissionBps.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: "0",
        shortAllowed = shortAllowed,
        marginAllowed = marginAllowed,
        maxReturnPct = maxReturnPct.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: maxReturnPct,
        recurrence = recurrence,
        privateContest = inviteCode != null,
        inviteCode = if (showCode) inviteCode else null,
        finalized = finalizedAt != null,
        status = when {
            finalizedAt != null || now >= endsAt -> "ENDED"
            now >= startsAt -> "LIVE"
            else -> "UPCOMING"
        },
    )

private fun generateInviteCode(): String {
    val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    val random = java.security.SecureRandom()
    return (1..8).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
}

internal suspend fun GatewayRouteContext.computeStandings(contestId: String, maxReturn: BigDecimal, fresh: Boolean = false): List<Standing> {
    val now = System.currentTimeMillis()
    if (!fresh) standingsCache[contestId]?.takeIf { now - it.first < STANDINGS_TTL_MS }?.let { return it.second }
    val entries =
        dataSource.connection.use { c ->
            c.prepareStatement("SELECT user_id,account_id,joined_at,baseline_usd::text FROM paper_contest_entries WHERE contest_id=?::uuid AND baseline_status='READY' ORDER BY joined_at").use { s ->
                s.setString(1, contestId)
                s.executeQuery().use { r -> buildList { while (r.next()) add(listOf(r.getString(1), r.getString(2), r.getLong(3).toString(), r.getString(4))) } }
            }
        }
    val prices = market.allLastPrices()
    val standings =
        entries.mapNotNull { row ->
            val baseline = row[3].toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
            val current = portfolioSnapshot(row[1], prices).usdValuation?.takeIf { it.complete }?.equity?.toBigDecimalOrNull()
                ?: return@mapNotNull null
            val pct = current.subtract(baseline).multiply(BigDecimal("100")).divide(baseline, 8, RoundingMode.HALF_UP)
            // Anti-cheat: returns beyond the contest limit are held back from the ranking for review.
            Standing(row[0], row[1], row[2].toLong(), pct, flagged = pct.abs() > maxReturn)
        }.sortedWith(compareBy<Standing> { it.flagged }.thenByDescending { it.returnPct })
    standingsCache[contestId] = now to standings
    return standings
}

private fun statsOf(standings: List<Standing>, names: Map<String, String>): ContestStatsDto {
    val ranked = standings.filter { !it.flagged }
    val values = ranked.map { it.returnPct }.sorted()
    fun fmt(v: BigDecimal?) = v?.setScale(4, RoundingMode.HALF_UP)?.toPlainString() ?: "0"
    val median =
        if (values.isEmpty()) null
        else if (values.size % 2 == 1) values[values.size / 2]
        else values[values.size / 2 - 1].add(values[values.size / 2]).divide(BigDecimal(2), 8, RoundingMode.HALF_UP)
    return ContestStatsDto(
        participants = standings.size,
        ranked = ranked.size,
        flagged = standings.size - ranked.size,
        averageReturn = fmt(if (values.isEmpty()) null else values.fold(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal(values.size), 8, RoundingMode.HALF_UP)),
        medianReturn = fmt(median),
        bestReturn = fmt(values.lastOrNull()),
        worstReturn = fmt(values.firstOrNull()),
        profitableShare = if (values.isEmpty()) "0" else BigDecimal(values.count { it.signum() > 0 } * 100.0 / values.size).setScale(1, RoundingMode.HALF_UP).toPlainString(),
        winner = ranked.firstOrNull()?.let { names[it.userId] },
    )
}

internal fun Route.registerContestRoutes(ctx: GatewayRouteContext) {
    authenticate("auth") {
        get("/api/v1/community/contests") {
            val p = call.requireArgentPrincipal()
            val now = System.currentTimeMillis()
            val rows =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("SELECT $CONTEST_COLUMNS FROM paper_contests c WHERE c.ends_at > ? ORDER BY c.starts_at").use { s ->
                        s.setLong(1, now - 14L * 86_400_000L)
                        s.executeQuery().use { r -> buildList { while (r.next()) add(r.toContestRow()) } }
                    }
                }
            val isAdmin = p.role == "ADMIN"
            val result =
                rows.mapNotNull { row ->
                    val joined = ctx.hasJoined(row.id, p.userId)
                    if (row.inviteCode != null && !joined && !isAdmin) return@mapNotNull null
                    row.toDto(ctx.participantCount(row.id), joined, now, showCode = isAdmin)
                }
            call.respond(result)
        }

        post("/api/v1/community/contests") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val body = call.receive<ContestCreateRequest>()
            val now = System.currentTimeMillis()
            val name = body.name.trim()
            val markets = body.allowedMarkets.map { it.trim().uppercase() }.filter { it in ALL_MARKETS }.distinct()
            val commission = body.commissionBps.toBigDecimalOrNull()
            val maxReturn = body.maxReturnPct.toBigDecimalOrNull()
            val recurrence = body.recurrence.uppercase()
            when {
                name.length !in 3..80 || body.description.length > 400 ->
                    return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Use a 3–80 character name and a description of at most 400 characters."))
                body.startsAt < now + 5 * 60_000L || body.endsAt <= body.startsAt || body.endsAt - body.startsAt > 93L * 86_400_000L ->
                    return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Start at least five minutes ahead; duration must be positive and at most 93 days."))
                markets.isEmpty() -> return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Choose at least one market."))
                commission == null || commission < BigDecimal.ZERO || commission > BigDecimal("500") ->
                    return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Commission must be between 0 and 500 bps."))
                maxReturn == null || maxReturn < BigDecimal("10") || maxReturn > BigDecimal("100000") ->
                    return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Maximum return limit must be between 10 and 100000 percent."))
                recurrence !in setOf("NONE", "WEEKLY", "MONTHLY") -> return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Unsupported recurrence."))
            }
            val id = UUID.randomUUID().toString()
            val code = if (body.privateContest) generateInviteCode() else null
            ctx.dataSource.connection.use { c ->
                c.prepareStatement(
                    """
                    INSERT INTO paper_contests(id,name,starts_at,ends_at,created_by,created_at,description,allowed_markets,commission_bps,short_allowed,margin_allowed,max_return_pct,invite_code,recurrence)
                    VALUES (?::uuid,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """.trimIndent(),
                ).use { s ->
                    s.setString(1, id); s.setString(2, name); s.setLong(3, body.startsAt); s.setLong(4, body.endsAt)
                    s.setString(5, p.userId); s.setLong(6, now); s.setString(7, body.description.trim())
                    s.setString(8, markets.joinToString(",")); s.setBigDecimal(9, commission)
                    // Spot-only engine: short selling and margin are not supported.
                    s.setBoolean(10, false)
                    s.setBoolean(11, false)
                    s.setBigDecimal(12, maxReturn)
                    s.setString(13, code)
                    s.setString(14, recurrence)
                    s.executeUpdate()
                }
            }
            val created = ctx.loadContest(id)!!
            call.respond(HttpStatusCode.Created, created.toDto(0, false, now, showCode = true))
        }

        delete("/api/v1/community/contests/{id}") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@delete call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@delete call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid contest id."))
            val contest = ctx.loadContest(id.toString()) ?: return@delete call.respond(HttpStatusCode.NotFound, ErrorResponse("Contest not found."))
            if (System.currentTimeMillis() >= contest.startsAt) {
                return@delete call.respond(HttpStatusCode.Conflict, ErrorResponse("Only contests that have not started can be removed."))
            }
            ctx.dataSource.connection.use { c -> c.prepareStatement("DELETE FROM paper_contests WHERE id=?::uuid").use { s -> s.setString(1, id.toString()); s.executeUpdate() } }
            call.respond(mapOf("deleted" to true))
        }

        post("/api/v1/community/contests/join-code") {
            val p = call.requireArgentPrincipal()
            val code = call.receive<ContestJoinRequest>().code?.trim()?.uppercase().orEmpty()
            val id =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("SELECT id::text FROM paper_contests WHERE invite_code=?").use { s ->
                        s.setString(1, code)
                        s.executeQuery().use { r -> if (r.next()) r.getString(1) else null }
                    }
                } ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Invalid invitation code."))
            joinContest(call, ctx, p, id)
        }

        post("/api/v1/community/contests/{id}/join") {
            val p = call.requireArgentPrincipal()
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid contest id."))
            val code = runCatching { call.receiveNullable<ContestJoinRequest>()?.code }.getOrNull()
            val contest = ctx.loadContest(id.toString()) ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Contest not found."))
            if (contest.inviteCode != null && !contest.inviteCode.equals(code?.trim(), ignoreCase = true)) {
                return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("This contest requires an invitation code."))
            }
            joinContest(call, ctx, p, id.toString())
        }

        post("/api/v1/community/contests/{id}/report") {
            val p = call.requireArgentPrincipal()
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid contest id."))
            val body = call.receive<ContestReportRequest>()
            val reason = body.reason.trim()
            val target = body.participant.trim().take(80)
            if (reason.length !in 5..300) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Describe the problem in 5–300 characters."))
            ctx.loadContest(id.toString()) ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Contest not found."))
            val inserted =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("INSERT INTO contest_reports(id,contest_id,reporter_id,target_name,reason,created_at) VALUES (?::uuid,?::uuid,?,?,?,?) ON CONFLICT DO NOTHING").use { s ->
                        s.setString(1, UUID.randomUUID().toString()); s.setString(2, id.toString()); s.setString(3, p.userId)
                        s.setString(4, target); s.setString(5, reason); s.setLong(6, System.currentTimeMillis())
                        s.executeUpdate()
                    }
                }
            call.respond(HttpStatusCode.Created, mapOf("reported" to (inserted > 0).toString()))
        }

        get("/api/v1/admin/community/reports") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@get call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val rows =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("SELECT r.id::text,r.contest_id::text,c.name,r.target_name,r.reason,r.created_at,r.status FROM contest_reports r JOIN paper_contests c ON c.id=r.contest_id ORDER BY r.created_at DESC LIMIT 200").use { s ->
                        s.executeQuery().use { r -> buildList { while (r.next()) add(ContestReportDto(r.getString(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5), r.getLong(6), r.getString(7))) } }
                    }
                }
            call.respond(rows)
        }

        delete("/api/v1/admin/community/reports/{id}") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@delete call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@delete call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid report id."))
            val removed =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("DELETE FROM contest_reports WHERE id=?::uuid").use { s -> s.setString(1, id.toString()); s.executeUpdate() }
                }
            if (removed == 0) return@delete call.respond(HttpStatusCode.NotFound, ErrorResponse("Report not found."))
            call.respond(mapOf("deleted" to true))
        }

        get("/api/v1/community/contests/{id}/leaderboard") {
            val p = call.requireArgentPrincipal()
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return@get call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid contest id."))
            val contest = ctx.loadContest(id.toString()) ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Contest not found."))
            val joined = ctx.hasJoined(contest.id, p.userId)
            if (contest.inviteCode != null && !joined && p.role != "ADMIN") {
                return@get call.respond(HttpStatusCode.Forbidden, ErrorResponse("This contest requires an invitation code."))
            }
            val now = System.currentTimeMillis()
            val maxReturn = contest.maxReturnPct.toBigDecimalOrNull() ?: BigDecimal("1000")
            val standings = ctx.computeStandings(contest.id, maxReturn)
            val names = standings.associate { it.userId to (ctx.auth.getUser(it.userId)?.displayName ?: "Trader") }
            val gamification = ctx.gamification()
            val entries =
                standings.filter { !it.flagged }.mapIndexed { index, item ->
                    val (level, league, icons) = runCatching { gamification.badge(item.userId, item.accountId) }.getOrDefault(Triple(1, "Bronze", emptyList()))
                    ContestEntryDto(
                        rank = index + 1,
                        participant = names[item.userId].orEmpty(),
                        returnPercent = item.returnPct.setScale(4, RoundingMode.HALF_UP).toPlainString(),
                        joinedAt = item.joinedAt,
                        isMe = item.accountId == p.accountId,
                        level = level,
                        league = league,
                        badges = icons,
                        userId = item.userId,
                    )
                }
            val dto = contest.toDto(ctx.participantCount(contest.id), joined, now, showCode = p.role == "ADMIN")
            call.respond(
                ContestLeaderboardDto(
                    contest = dto,
                    scoring = "Percentage return from each participant's fixed contest-start USD equity snapshot; accounts with complete USD valuations only. Returns above the contest limit are held for review.",
                    entries = entries,
                    finalized = contest.finalizedAt != null,
                    stats = statsOf(standings, names),
                    updatedAt = now,
                ),
            )
        }
    }
}

private suspend fun joinContest(call: io.ktor.server.application.ApplicationCall, ctx: GatewayRouteContext, p: ArgentPrincipal, id: String) {
    val now = System.currentTimeMillis()
    val contest = ctx.loadContest(id) ?: return call.respond(HttpStatusCode.NotFound, ErrorResponse("Contest not found."))
    if (now >= contest.startsAt - 60_000L || now >= contest.endsAt) {
        return call.respond(HttpStatusCode.Conflict, ErrorResponse("Entries close one minute before the contest starts."))
    }
    val inserted =
        ctx.dataSource.connection.use { c ->
            c.prepareStatement("INSERT INTO paper_contest_entries(contest_id,user_id,account_id,joined_at,baseline_status) VALUES (?::uuid,?,?,?,'WAITING') ON CONFLICT DO NOTHING").use { s ->
                s.setString(1, id); s.setString(2, p.userId); s.setString(3, p.accountId); s.setLong(4, now)
                s.executeUpdate()
            }
        }
    if (inserted == 0) return call.respond(HttpStatusCode.Conflict, ErrorResponse("Entry already exists or the enrollment window closed."))
    ctx.gamification().recordActivity(p.userId)
    call.respond(HttpStatusCode.Created, mapOf("joined" to "true", "baselineStatus" to "WAITING_FOR_CONTEST_START", "joinedAt" to now.toString()))
}

/** Markets a contest allows; an account entered in a live contest may only trade inside those markets. */
internal fun GatewayRouteContext.contestMarketViolation(accountId: String, market: String): String? {
    val now = System.currentTimeMillis()
    return dataSource.connection.use { c ->
        c.prepareStatement(
            """
            SELECT c.name,c.allowed_markets FROM paper_contest_entries e JOIN paper_contests c ON c.id=e.contest_id
            WHERE e.account_id=? AND e.baseline_status IN ('WAITING','READY') AND c.starts_at<=? AND c.ends_at>? AND c.finalized_at IS NULL
            """.trimIndent(),
        ).use { s ->
            s.setString(1, accountId); s.setLong(2, now); s.setLong(3, now)
            s.executeQuery().use { r ->
                var message: String? = null
                while (r.next() && message == null) {
                    if (market !in r.getString(2).split(',')) message = "Contest rule: ${r.getString(1)} does not allow $market instruments."
                }
                message
            }
        }
    }
}

/** Finalises ended contests: stores ranks, notifies participants and spawns the next recurring tournament. */
internal fun startContestFinalizer(scope: CoroutineScope, ctx: GatewayRouteContext) {
    scope.launch {
        while (true) {
            runCatching { finalizeDueContests(ctx) }.onFailure { contestLog.warn("Contest finalisation deferred", it) }
            delay(60_000)
        }
    }
}

private suspend fun finalizeDueContests(ctx: GatewayRouteContext) {
    val now = System.currentTimeMillis()
    val due =
        ctx.dataSource.connection.use { c ->
            c.prepareStatement("SELECT $CONTEST_COLUMNS FROM paper_contests c WHERE c.ends_at<=? AND c.finalized_at IS NULL ORDER BY c.ends_at LIMIT 10").use { s ->
                s.setLong(1, now)
                s.executeQuery().use { r -> buildList { while (r.next()) add(r.toContestRow()) } }
            }
        }
    for (contest in due) {
        val standings = ctx.computeStandings(contest.id, contest.maxReturnPct.toBigDecimalOrNull() ?: BigDecimal("1000"), fresh = true)
        ctx.dataSource.connection.use { c ->
            c.autoCommit = false
            try {
                c.prepareStatement("INSERT INTO paper_contest_results(contest_id,user_id,rank,return_pct,flagged) VALUES (?::uuid,?,?,?,?) ON CONFLICT DO NOTHING").use { s ->
                    var rank = 0
                    standings.forEach { item ->
                        if (!item.flagged) rank++
                        s.setString(1, contest.id); s.setString(2, item.userId); s.setInt(3, if (item.flagged) 0 else rank)
                        s.setBigDecimal(4, item.returnPct); s.setBoolean(5, item.flagged); s.addBatch()
                    }
                    s.executeBatch()
                }
                c.prepareStatement("UPDATE paper_contests SET finalized_at=? WHERE id=?::uuid AND finalized_at IS NULL").use { s ->
                    s.setLong(1, now); s.setString(2, contest.id); s.executeUpdate()
                }
                c.commit()
            } catch (error: Exception) {
                c.rollback()
                throw error
            }
        }
        standings.forEach { item ->
            runCatching { ctx.notificationOutbox.enqueueAppNotification(item.userId, "contest_updates", "final:${contest.id.take(36)}") }
            ctx.gamification().let { runCatching { it.award(item.userId, it.stats(item.userId, item.accountId, fresh = true)) } }
        }
        if (contest.recurrence != "NONE") spawnNextRecurrence(ctx, contest, now)
    }
}

private fun spawnNextRecurrence(ctx: GatewayRouteContext, contest: ContestRow, now: Long) {
    val length = contest.endsAt - contest.startsAt
    // Enrolment for the next round opens immediately; the round starts one hour after the previous one ended.
    val start = maxOf(contest.endsAt + 3_600_000L, now + 10 * 60_000L)
    val nextName = contest.name.replace(Regex("\\s*#\\d+$"), "").let { base ->
        val number = Regex("#(\\d+)$").find(contest.name)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        "$base #${number + 1}"
    }.take(80)
    val id = UUID.randomUUID().toString()
    ctx.dataSource.connection.use { c ->
        c.prepareStatement(
            """
            INSERT INTO paper_contests(id,name,starts_at,ends_at,created_by,created_at,description,allowed_markets,commission_bps,short_allowed,margin_allowed,max_return_pct,invite_code,recurrence)
            SELECT ?::uuid,?,?,?,created_by,?,description,allowed_markets,commission_bps,short_allowed,margin_allowed,max_return_pct,NULL,recurrence FROM paper_contests WHERE id=?::uuid
            """.trimIndent(),
        ).use { s ->
            s.setString(1, id); s.setString(2, nextName); s.setLong(3, start); s.setLong(4, start + length); s.setLong(5, now); s.setString(6, contest.id)
            s.executeUpdate()
        }
        if (contest.inviteCode != null) {
            // Private recurring rounds keep working with the same code: move it to the newest round.
            c.prepareStatement("UPDATE paper_contests SET invite_code=NULL WHERE id=?::uuid").use { s -> s.setString(1, contest.id); s.executeUpdate() }
            c.prepareStatement("UPDATE paper_contests SET invite_code=? WHERE id=?::uuid").use { s -> s.setString(1, contest.inviteCode); s.setString(2, id); s.executeUpdate() }
        }
        c.prepareStatement("UPDATE paper_contests SET next_contest_id=?::uuid WHERE id=?::uuid").use { s -> s.setString(1, id); s.setString(2, contest.id); s.executeUpdate() }
    }
}

internal fun contestMarketRuleViolation(ctx: GatewayRouteContext, accountId: String, symbol: String): String? {
    val instrument = com.argent.common.domain.Instruments.all.firstOrNull { it.symbol == symbol.trim().uppercase() } ?: return null
    val market =
        when (instrument.assetClass) {
            com.argent.common.domain.AssetClass.CRYPTO -> "CRYPTO"
            com.argent.common.domain.AssetClass.US_EQUITY -> "US_EQUITY"
            else -> "BIST"
        }
    return runCatching { ctx.contestMarketViolation(accountId, market) }.getOrNull()
}
