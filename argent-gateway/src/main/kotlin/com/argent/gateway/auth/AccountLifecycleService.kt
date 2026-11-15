package com.argent.gateway.auth

import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greaterEq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.jetbrains.exposed.sql.Database
import org.mindrot.jbcrypt.BCrypt
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.UUID

internal enum class AccountActionPurpose { VERIFY_EMAIL, RESET_PASSWORD, DELETE_ACCOUNT }

internal data class AccountActionLink(val email: String, val token: String, val expiresAt: Long)

/** Keeps financial ledger rows intact while removing direct account identifiers and sessions. */
internal class AccountLifecycleService(private val db: Database) {
    fun issueLink(email: String, purpose: AccountActionPurpose): AccountActionLink? = transaction(db) {
        val normalized = email.trim().lowercase()
        val user = Users.selectAll().where { Users.email eq normalized }.firstOrNull() ?: return@transaction null
        if (!user[Users.active] || user[Users.deletedAt] != null) return@transaction null
        if (purpose == AccountActionPurpose.VERIFY_EMAIL && user[Users.emailVerified]) return@transaction null
        if (purpose == AccountActionPurpose.RESET_PASSWORD && !user[Users.emailVerified]) return@transaction null

        val now = Instant.now().toEpochMilli()
        AccountActionTokens.update({
            (AccountActionTokens.userId eq user[Users.id]) and
                (AccountActionTokens.purpose eq purpose.name) and AccountActionTokens.usedAt.isNull()
        }) { it[usedAt] = now }
        val raw = newToken()
        val expires = now + purpose.ttlMs
        AccountActionTokens.insert {
            it[id] = UUID.randomUUID().toString()
            it[userId] = user[Users.id]
            it[tokenHash] = digest(raw)
            it[AccountActionTokens.purpose] = purpose.name
            it[expiresAt] = expires
            it[usedAt] = null
            it[createdAt] = now
        }
        AccountActionLink(normalized, raw, expires)
    }

    fun verifyEmail(rawToken: String): Boolean = consume(rawToken, AccountActionPurpose.VERIFY_EMAIL) { userId ->
        Users.update({ Users.id eq userId }) { it[emailVerified] = true }
    }

    fun resetPassword(rawToken: String, password: String): Boolean {
        require(password.length >= 12 && password.toByteArray(Charsets.UTF_8).size <= 72) {
            "Password must contain at least 12 characters and at most 72 UTF-8 bytes"
        }
        return consume(rawToken, AccountActionPurpose.RESET_PASSWORD) { userId ->
            Users.update({ Users.id eq userId }) {
                it[passwordHash] = BCrypt.hashpw(password, BCrypt.gensalt(12))
            }
            RefreshTokens.update({ RefreshTokens.userId eq userId }) { it[revoked] = true }
        }
    }

    fun deleteAccount(userId: String): Boolean = transaction(db) { anonymize(userId) }

    fun deleteByToken(rawToken: String): Boolean =
        consume(rawToken, AccountActionPurpose.DELETE_ACCOUNT) { userId -> anonymize(userId) }

    private fun consume(
        rawToken: String,
        purpose: AccountActionPurpose,
        action: (String) -> Unit,
    ): Boolean = transaction(db) {
        if (rawToken.length !in 32..128) return@transaction false
        val now = Instant.now().toEpochMilli()
        val hash = digest(rawToken)
        val row = AccountActionTokens.selectAll().where {
            (AccountActionTokens.tokenHash eq hash) and
                (AccountActionTokens.purpose eq purpose.name) and
                AccountActionTokens.usedAt.isNull() and (AccountActionTokens.expiresAt greaterEq now)
        }.firstOrNull() ?: return@transaction false
        val changed = AccountActionTokens.update({
            (AccountActionTokens.id eq row[AccountActionTokens.id]) and AccountActionTokens.usedAt.isNull()
        }) { it[usedAt] = now }
        if (changed != 1) return@transaction false
        action(row[AccountActionTokens.userId])
        true
    }

    private fun anonymize(userId: String): Boolean {
        val user = Users.selectAll().where { Users.id eq userId }.firstOrNull() ?: return false
        if (user[Users.deletedAt] != null) return false
        val now = Instant.now().toEpochMilli()
        RefreshTokens.update({ RefreshTokens.userId eq userId }) { it[revoked] = true }
        DeviceNotificationTokens.deleteWhere { DeviceNotificationTokens.userId eq userId }
        UserDevices.deleteWhere { UserDevices.userId eq userId }
        AccountActionTokens.deleteWhere { AccountActionTokens.userId eq userId }
        AssistantQuotas.deleteWhere { AssistantQuotas.userId eq userId }
        GoogleIdentities.deleteWhere { GoogleIdentities.userId eq userId }
        Memberships.update({ Memberships.userId eq userId }) { it[active] = false }
        Users.update({ Users.id eq userId }) {
            it[Users.email] = "deleted+$userId@deleted.invalid"
            it[Users.displayName] = "Deleted account"
            it[Users.passwordHash] = BCrypt.hashpw(UUID.randomUUID().toString(), BCrypt.gensalt(12))
            it[Users.emailVerified] = false
            it[Users.active] = false
            it[Users.deletedAt] = now
        }
        return true
    }

    private fun newToken(): String = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    private fun digest(value: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private val random = SecureRandom()

    private val AccountActionPurpose.ttlMs: Long
        get() = when (this) {
            AccountActionPurpose.VERIFY_EMAIL -> 24L * 60 * 60 * 1000
            AccountActionPurpose.RESET_PASSWORD -> 30L * 60 * 1000
            AccountActionPurpose.DELETE_ACCOUNT -> 24L * 60 * 60 * 1000
        }
}
