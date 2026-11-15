package com.argent.gateway.assistant

import com.argent.gateway.auth.AssistantDailyUsage
import com.argent.gateway.auth.AssistantQuotas
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import java.time.LocalDate
import java.time.ZoneOffset
import com.argent.gateway.ratelimit.RedisRateLimiter

internal data class AssistantQuotaSnapshot(
    val consented: Boolean,
    val welcomeCredits: Int,
    val dailyCredits: Int,
    val remainingCredits: Int,
    val dailyTokenBudget: Long,
    val dailyTokensUsed: Long,
)

internal data class AssistantQuotaReservation(val creditType: String, val date: String)

internal class AssistantQuotaStore(
    private val db: Database,
    private val dailyTokenBudget: Long,
    private val limiter: RedisRateLimiter,
    private val policyVersion: String = "2026-11-v1",
) {
    init {
        require(dailyTokenBudget > 0)
    }

    fun initSchema() {
        transaction(db) { SchemaUtils.createMissingTablesAndColumns(AssistantQuotas, AssistantDailyUsage) }
    }

    fun snapshot(userId: String): AssistantQuotaSnapshot = transaction(db) {
        val date = today()
        val row = lockedQuota(userId, date)
        val global = AssistantDailyUsage.selectAll().where { AssistantDailyUsage.usageDate eq date }.firstOrNull()
        val used = global?.get(AssistantDailyUsage.estimatedTokens) ?: 0L
        val welcome = row[AssistantQuotas.welcomeRemaining]
        val daily = if (row[AssistantQuotas.dailyUsed] == 0) 1 else 0
        AssistantQuotaSnapshot(
            consented = row[AssistantQuotas.consentAt] != null && row[AssistantQuotas.consentPolicy] == policyVersion,
            welcomeCredits = welcome,
            dailyCredits = daily,
            remainingCredits = welcome + daily,
            dailyTokenBudget = dailyTokenBudget,
            dailyTokensUsed = used,
        )
    }

    fun setConsent(userId: String, accepted: Boolean): AssistantQuotaSnapshot = transaction(db) {
        val date = today()
        lockedQuota(userId, date)
        AssistantQuotas.update({ AssistantQuotas.userId eq userId }) {
            it[consentAt] = if (accepted) System.currentTimeMillis() else null
            it[consentPolicy] = if (accepted) policyVersion else null
        }
        snapshotInTransaction(userId, date)
    }

    /** Reserves one request credit and estimated tokens atomically in PostgreSQL. */
    fun reserve(userId: String, estimatedTokens: Long): ReserveResult {
        val result = transaction(db) {
            require(estimatedTokens > 0)
            val date = today()
            val quota = lockedQuota(userId, date)
            if (quota[AssistantQuotas.consentAt] == null || quota[AssistantQuotas.consentPolicy] != policyVersion) {
                return@transaction ReserveResult.Denied("CONSENT_REQUIRED", snapshotInTransaction(userId, date))
            }

            AssistantDailyUsage.insertIgnore {
                it[usageDate] = date
                it[AssistantDailyUsage.estimatedTokens] = 0L
            }
            lockDailyUsage(date)
            val usage = AssistantDailyUsage.selectAll().where { AssistantDailyUsage.usageDate eq date }.single()
            val currentTokens = usage[AssistantDailyUsage.estimatedTokens]
            if (currentTokens + estimatedTokens > dailyTokenBudget) {
                return@transaction ReserveResult.Denied("GLOBAL_BUDGET", snapshotInTransaction(userId, date))
            }

            val welcome = quota[AssistantQuotas.welcomeRemaining]
            val dailyUsed = quota[AssistantQuotas.dailyUsed]
            val creditType = when {
                welcome > 0 -> "WELCOME"
                dailyUsed == 0 -> "DAILY"
                else -> null
            }
            if (creditType == null) {
                return@transaction ReserveResult.Denied("NO_CREDITS", snapshotInTransaction(userId, date))
            }
            AssistantQuotas.update({ AssistantQuotas.userId eq userId }) {
                when (creditType) {
                    "WELCOME" -> it[welcomeRemaining] = welcome - 1
                    else -> it[AssistantQuotas.dailyUsed] = 1
                }
            }
            AssistantDailyUsage.update({ AssistantDailyUsage.usageDate eq date }) {
                it[AssistantDailyUsage.estimatedTokens] = currentTokens + estimatedTokens
            }
            ReserveResult.Allowed(AssistantQuotaReservation(creditType, date), snapshotInTransaction(userId, date))
        }
        if (result is ReserveResult.Allowed) {
            limiter.addDailyUsage("assistant:tokens:${result.reservation.date}", estimatedTokens, 172_800)
        }
        return result
    }

    fun refund(userId: String, reservation: AssistantQuotaReservation, estimatedTokens: Long) {
        transaction(db) {
            val row = lockQuota(userId)
                ?: return@transaction
            lockDailyUsage(reservation.date)
            val usage = AssistantDailyUsage.selectAll().where { AssistantDailyUsage.usageDate eq reservation.date }
                .singleOrNull() ?: return@transaction
            AssistantQuotas.update({ AssistantQuotas.userId eq userId }) {
                if (reservation.creditType == "WELCOME") {
                    it[welcomeRemaining] = row[AssistantQuotas.welcomeRemaining] + 1
                } else if (row[AssistantQuotas.dailyDate] == reservation.date) {
                    it[dailyUsed] = 0
                }
            }
            val newTotal = (usage[AssistantDailyUsage.estimatedTokens] - estimatedTokens).coerceAtLeast(0L)
            AssistantDailyUsage.update({ AssistantDailyUsage.usageDate eq reservation.date }) {
                it[AssistantDailyUsage.estimatedTokens] = newTotal
            }
        }
        limiter.addDailyUsage("assistant:tokens:${reservation.date}", -estimatedTokens, 172_800)
    }

    private fun lockedQuota(userId: String, date: String): ResultRow =
        run {
            AssistantQuotas.insertIgnore {
                    it[AssistantQuotas.userId] = userId
                    it[welcomeRemaining] = WELCOME_CREDITS
                    it[dailyDate] = date
                    it[dailyUsed] = 0
                    it[consentAt] = null
                    it[consentPolicy] = null
            }
            (lockQuota(userId) ?: error("Assistant quota row was not created")).let { row ->
                if (row[AssistantQuotas.dailyDate] != date) {
                    AssistantQuotas.update({ AssistantQuotas.userId eq userId }) {
                        it[dailyDate] = date
                        it[dailyUsed] = 0
                    }
                    lockQuota(userId) ?: error("Assistant quota row disappeared while locked")
                } else {
                    row
                }
            }
        }

    private fun snapshotInTransaction(userId: String, date: String): AssistantQuotaSnapshot {
        val row = AssistantQuotas.selectAll().where { AssistantQuotas.userId eq userId }.single()
        val used = AssistantDailyUsage.selectAll().where { AssistantDailyUsage.usageDate eq date }
            .firstOrNull()?.get(AssistantDailyUsage.estimatedTokens) ?: 0L
        val welcome = row[AssistantQuotas.welcomeRemaining]
        val daily = if (row[AssistantQuotas.dailyUsed] == 0) 1 else 0
        return AssistantQuotaSnapshot(
            row[AssistantQuotas.consentAt] != null && row[AssistantQuotas.consentPolicy] == policyVersion,
            welcome,
            daily,
            welcome + daily,
            dailyTokenBudget,
            used,
        )
    }

    /** A no-op UPDATE obtains PostgreSQL's row lock before a read, compatible with Exposed 0.56. */
    private fun lockQuota(userId: String) =
        run {
            AssistantQuotas.update({ AssistantQuotas.userId eq userId }) {
                it[welcomeRemaining] = AssistantQuotas.welcomeRemaining
            }
            AssistantQuotas.selectAll().where { AssistantQuotas.userId eq userId }.singleOrNull()
        }

    /** The table is seeded before this call; UPDATE serializes the global budget row. */
    private fun lockDailyUsage(date: String) {
        AssistantDailyUsage.update({ AssistantDailyUsage.usageDate eq date }) {
            it[estimatedTokens] = AssistantDailyUsage.estimatedTokens
        }
    }

    private fun today(): String = LocalDate.now(ZoneOffset.UTC).toString()

    private companion object {
        const val WELCOME_CREDITS = 5
    }
}

internal sealed interface ReserveResult {
    data class Allowed(val reservation: AssistantQuotaReservation, val snapshot: AssistantQuotaSnapshot) : ReserveResult

    data class Denied(val reason: String, val snapshot: AssistantQuotaSnapshot) : ReserveResult
}
