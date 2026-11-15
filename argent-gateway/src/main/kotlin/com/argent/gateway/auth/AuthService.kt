package com.argent.gateway.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.update
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.jetbrains.exposed.sql.deleteWhere
import java.time.Instant
import java.util.Date
import java.util.UUID

enum class UserRole { USER, ADMIN, MARKET_MAKER }

enum class TenantRole { OWNER, ADMIN, TRADER, VIEWER }

data class TenantMembership(val tenantId: String, val tenantName: String, val role: TenantRole)

data class TenantAccess(val role: TenantRole, val accountId: String)

data class TenantMember(val userId: String, val email: String, val displayName: String, val role: TenantRole)

data class TenantInvitation(val tenantId: String, val email: String, val role: TenantRole, val token: String, val expiresAt: Long)

data class AuthenticatedRegistration(val user: UserAccount, val tokens: AuthService.TokenPair)

data class FederatedLoginResult(val tokens: AuthService.TokenPair, val accountId: String, val created: Boolean)

data class UserAccount(
    val id: String,
    val email: String,
    val displayName: String,
    val role: UserRole,
    val createdAt: Long,
    val active: Boolean,
    val tenantId: String,
)

class AuthService(
    private val db: Database,
    private val jwtSecret: String,
    private val accessTtlMs: Long = 900_000L,
    private val refreshTtlMs: Long = 30L * 86_400_000,
    private val jwtKeyId: String = "v1",
) {
    private val algorithm = Algorithm.HMAC256(jwtSecret)
    private val lifecycle by lazy { AccountLifecycleService(db) }

    fun initSchema() = AuthSchemaInitializer(db).initSchema()

    private val credentials by lazy {
        AuthCredentialService(db, { userId, role, tenantId, deviceId -> issueTokens(userId, role, tenantId, deviceId = deviceId) }, ::defaultTenantId, ::hashToken)
    }

    fun register(
        email: String,
        password: String,
        displayName: String,
        role: UserRole = UserRole.USER,
    ): UserAccount = credentials.register(email, password, displayName, role)

    fun registerPublic(
        email: String,
        password: String,
        displayName: String,
        emailVerified: Boolean = false,
    ): AuthenticatedRegistration = credentials.registerPublic(email, password, displayName, emailVerified)

    fun loginWithGoogle(profile: GoogleProfile, deviceId: String? = null, allowCreate: Boolean = true): FederatedLoginResult = credentials.loginWithGoogle(profile, deviceId, allowCreate)

    fun login(
        email: String,
        password: String,
        deviceId: String? = null,
    ): TokenPair = credentials.login(email, password, deviceId)

    fun verifyPassword(
        userId: String,
        password: String,
    ): Boolean = credentials.verifyPassword(userId, password)

    internal fun issueAccountActionLink(email: String, purpose: AccountActionPurpose): AccountActionLink? = lifecycle.issueLink(email, purpose)

    fun verifyEmail(token: String): Boolean = lifecycle.verifyEmail(token)

    fun resetPassword(token: String, newPassword: String): Boolean = lifecycle.resetPassword(token, newPassword)

    fun deleteAccount(userId: String): Boolean = lifecycle.deleteAccount(userId)

    fun deleteAccountByToken(token: String): Boolean = lifecycle.deleteByToken(token)

    fun isEmailVerified(userId: String): Boolean = transaction(db) {
        Users.selectAll().where { Users.id eq userId }.firstOrNull()?.let { it[Users.emailVerified] && it[Users.deletedAt] == null } ?: false
    }

    fun registerNotificationToken(userId: String, deviceId: String, token: String, provider: String = "FCM"): Boolean = transaction(db) {
        require(deviceId.length in 8..128 && token.length in 20..4096 && provider == "FCM") {
            "Invalid notification device token"
        }
        val now = System.currentTimeMillis()
        val existing = DeviceNotificationTokens.selectAll()
            .where { DeviceNotificationTokens.token eq token }
            .firstOrNull()
        if (existing == null) {
            DeviceNotificationTokens.insert {
                it[id] = UUID.randomUUID().toString()
                it[DeviceNotificationTokens.userId] = userId
                it[DeviceNotificationTokens.deviceId] = deviceId
                it[DeviceNotificationTokens.provider] = provider
                it[DeviceNotificationTokens.token] = token
                it[createdAt] = now
                it[updatedAt] = now
            }
        } else {
            DeviceNotificationTokens.update({ DeviceNotificationTokens.id eq existing[DeviceNotificationTokens.id] }) {
                it[DeviceNotificationTokens.userId] = userId
                it[DeviceNotificationTokens.deviceId] = deviceId
                it[DeviceNotificationTokens.provider] = provider
                it[updatedAt] = now
            }
        }
        true
    }

    fun removeNotificationToken(userId: String, deviceId: String): Int = transaction(db) {
        DeviceNotificationTokens.deleteWhere {
            (DeviceNotificationTokens.userId eq userId) and (DeviceNotificationTokens.deviceId eq deviceId)
        }
    }

    fun registerFromInvitation(
        email: String,
        password: String,
        displayName: String,
        rawToken: String,
    ): TokenPair = credentials.registerFromInvitation(email, password, displayName, rawToken)

    fun refresh(refreshToken: String): TokenPair {
        val hash = hashToken(refreshToken)
        val (pair, reused) = transaction(db) {
            val row =
                RefreshTokens.selectAll()
                    .where { RefreshTokens.tokenHash eq hash }
                    .firstOrNull() ?: return@transaction null to false
            if (row[RefreshTokens.revoked]) {
                val family = row[RefreshTokens.familyId] ?: row[RefreshTokens.id]
                RefreshTokens.update({ RefreshTokens.familyId eq family }) { it[revoked] = true }
                return@transaction null to true
            }
            if (row[RefreshTokens.expiresAt] < Instant.now().toEpochMilli()) {
                RefreshTokens.update({ RefreshTokens.id eq row[RefreshTokens.id] }) { it[revoked] = true }
                return@transaction null to false
            }
            val revoked =
                RefreshTokens.update(
                    { (RefreshTokens.id eq row[RefreshTokens.id]) and (RefreshTokens.revoked eq false) },
                ) {
                    it[RefreshTokens.revoked] = true
                }
            if (revoked != 1) return@transaction null to false
            val user = Users.selectAll().where { Users.id eq row[RefreshTokens.userId] }.first()
            if (!user[Users.active] || user[Users.deletedAt] != null) return@transaction null to false
            val tenantId = row[RefreshTokens.tenantId] ?: defaultTenantId(user[Users.id])
            issueTokens(
                user[Users.id],
                UserRole.valueOf(user[Users.role]),
                tenantId,
                row[RefreshTokens.familyId] ?: row[RefreshTokens.id],
                row[RefreshTokens.deviceId],
            ) to false
        }
        if (reused) throw IllegalArgumentException("Refresh token reuse detected; session family revoked")
        return pair ?: throw IllegalArgumentException("Invalid or expired refresh token")
    }

    fun revokeRefreshToken(refreshToken: String): Boolean =
        transaction(db) {
            val hash = hashToken(refreshToken)
            RefreshTokens.update({ (RefreshTokens.tokenHash eq hash) and (RefreshTokens.revoked eq false) }) {
                it[RefreshTokens.revoked] = true
            } == 1
        }

    fun revokeDeviceSessions(userId: String, deviceId: String): Int = transaction(db) {
        RefreshTokens.update({
            (RefreshTokens.userId eq userId) and
                (RefreshTokens.deviceId eq deviceId) and
                (RefreshTokens.revoked eq false)
        }) { it[revoked] = true }
    }

    /** Returns true only the first time a device identifier is seen for this account. */
    fun rememberDevice(userId: String, deviceId: String): Boolean = transaction(db) {
        val now = System.currentTimeMillis()
        val known = UserDevices.selectAll().where {
            (UserDevices.userId eq userId) and (UserDevices.deviceId eq deviceId)
        }.firstOrNull()
        if (known == null) {
            UserDevices.insert {
                it[UserDevices.userId] = userId
                it[UserDevices.deviceId] = deviceId
                it[firstSeenAt] = now
                it[lastSeenAt] = now
            }
            true
        } else {
            UserDevices.update({
                (UserDevices.userId eq userId) and (UserDevices.deviceId eq deviceId)
            }) { it[lastSeenAt] = now }
            false
        }
    }

    fun getUser(userId: String): UserAccount? =
        transaction(db) {
            val row = Users.selectAll().where { Users.id eq userId }.firstOrNull() ?: return@transaction null
            val tenantId =
                Memberships.selectAll().where {
                    (Memberships.userId eq userId) and (Memberships.active eq true)
                }.firstOrNull()?.get(Memberships.tenantId) ?: return@transaction null
            UserAccount(
                id = row[Users.id],
                email = row[Users.email],
                displayName = row[Users.displayName],
                role = UserRole.valueOf(row[Users.role]),
                createdAt = row[Users.createdAt],
                active = row[Users.active],
                tenantId = tenantId,
            )
        }

    fun findByEmail(email: String): UserAccount? =
        transaction(db) {
            Users.selectAll().where { Users.email eq email.trim().lowercase() }.map {
                UserAccount(
                    id = it[Users.id],
                    email = it[Users.email],
                    displayName = it[Users.displayName],
                    role = UserRole.valueOf(it[Users.role]),
                    createdAt = it[Users.createdAt],
                    active = it[Users.active],
                    tenantId = defaultTenantId(it[Users.id]),
                )
            }.firstOrNull()
        }

    fun promoteToAdmin(email: String): Boolean =
        transaction(db) {
            Users.update({ Users.email eq email.trim().lowercase() }) {
                it[role] = UserRole.ADMIN.name
            } > 0
        }

    private val tenantMemberships by lazy { TenantMembershipService(db, ::issueTokens, ::hashToken) }

    fun memberships(userId: String): List<TenantMembership> = tenantMemberships.memberships(userId)

    fun tenantMembers(
        tenantId: String,
        actorUserId: String,
    ): List<TenantMember> =
        tenantMemberships.tenantMembers(
            tenantId,
            actorUserId,
        )

    fun updateTenantRole(
        tenantId: String,
        actorUserId: String,
        targetUserId: String,
        newRole: TenantRole,
    ) = tenantMemberships.updateTenantRole(tenantId, actorUserId, targetUserId, newRole)

    fun hasMembership(
        userId: String,
        tenantId: String,
    ): Boolean = tenantMemberships.hasMembership(userId, tenantId)

    fun tenantAccess(
        userId: String,
        tenantId: String,
    ): TenantAccess? = tenantMemberships.tenantAccess(userId, tenantId)

    fun switchTenant(
        userId: String,
        tenantId: String,
    ): TokenPair = tenantMemberships.switchTenant(userId, tenantId)

    fun deactivateMember(
        tenantId: String,
        actorUserId: String,
        targetUserId: String,
    ): String = tenantMemberships.deactivateMember(tenantId, actorUserId, targetUserId)

    fun deactivateWorkspace(
        tenantId: String,
        ownerUserId: String,
    ) = tenantMemberships.deactivateWorkspace(
        tenantId,
        ownerUserId,
    )

    fun createInvitation(
        tenantId: String,
        actorUserId: String,
        email: String,
        role: TenantRole,
    ): TenantInvitation = tenantMemberships.createInvitation(tenantId, actorUserId, email, role)

    fun acceptInvitation(
        userId: String,
        rawToken: String,
    ): TenantMembership =
        tenantMemberships.acceptInvitation(
            userId,
            rawToken,
        )

    private fun defaultTenantId(userId: String): String =
        Memberships.selectAll().where {
            (Memberships.userId eq userId) and (Memberships.active eq true)
        }.firstOrNull()?.get(Memberships.tenantId) ?: throw IllegalArgumentException("No active workspace is available for this account")

    private fun issueTokens(
        userId: String,
        role: UserRole,
        tenantId: String,
        familyId: String = UUID.randomUUID().toString(),
        deviceId: String? = null,
    ): TokenPair {
        val tenantAccessRecord = tenantAccess(userId, tenantId) ?: throw IllegalArgumentException("Tenant membership required")
        val now = System.currentTimeMillis()
        val access =
            JWT.create()
                .withKeyId(jwtKeyId)
                .withSubject(userId)
                .withClaim("userId", userId)
                .withClaim("role", role.name)
                .withClaim("tenantId", tenantId)
                .withClaim("accountId", tenantAccessRecord.accountId)
                .withClaim("tenantRole", tenantAccessRecord.role.name)
                .withIssuedAt(Date(now))
                .withExpiresAt(Date(now + accessTtlMs))
                .sign(algorithm)

        val refreshRaw = UUID.randomUUID().toString() + "." + UUID.randomUUID().toString()
        RefreshTokens.insert {
            it[id] = UUID.randomUUID().toString()
            it[RefreshTokens.userId] = userId
            it[RefreshTokens.tenantId] = tenantId
            it[tokenHash] = hashToken(refreshRaw)
            it[expiresAt] = now + refreshTtlMs
            it[revoked] = false
            it[RefreshTokens.familyId] = familyId
            it[RefreshTokens.deviceId] = deviceId
            it[createdAt] = now
        }
        return TokenPair(access, refreshRaw, accessTtlMs / 1000)
    }

    private fun hashToken(token: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        return digest.digest(token.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val PUBLIC_TENANT_ID = "argent-public-paper"
        const val PUBLIC_TENANT_NAME = "ARGENT Paper Trading"
        private const val INVITATION_TTL_MS = 7L * 24 * 60 * 60 * 1000
    }

    data class TokenPair(
        val accessToken: String,
        val refreshToken: String,
        val expiresInSeconds: Long,
    )
}
