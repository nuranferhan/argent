package com.argent.gateway.auth

import org.jetbrains.exposed.sql.Table

internal object Users : Table("users") {
    val id = varchar("id", 64)
    val email = varchar("email", 255).uniqueIndex()
    val passwordHash = varchar("password_hash", 128)
    val displayName = varchar("display_name", 128)
    val role = varchar("role", 16)
    val active = bool("active")
    val emailVerified = bool("email_verified").default(true)
    val deletedAt = long("deleted_at").nullable()
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)
}

internal object RefreshTokens : Table("refresh_tokens") {
    val id = varchar("id", 64)
    val userId = varchar("user_id", 64)
    val tenantId = varchar("tenant_id", 64).nullable()
    val tokenHash = varchar("token_hash", 128)
    val expiresAt = long("expires_at")
    val revoked = bool("revoked")
    val familyId = varchar("family_id", 64).nullable()
    val deviceId = varchar("device_id", 128).nullable()
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)
}

internal object UserDevices : Table("user_devices") {
    val userId = varchar("user_id", 64)
    val deviceId = varchar("device_id", 128)
    val firstSeenAt = long("first_seen_at")
    val lastSeenAt = long("last_seen_at")
    override val primaryKey = PrimaryKey(userId, deviceId)
}

internal object AccountActionTokens : Table("account_action_tokens") {
    val id = varchar("id", 64)
    val userId = varchar("user_id", 64)
    val tokenHash = varchar("token_hash", 64).uniqueIndex()
    val purpose = varchar("purpose", 32)
    val expiresAt = long("expires_at")
    val usedAt = long("used_at").nullable()
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)
}

internal object DeviceNotificationTokens : Table("device_notification_tokens") {
    val id = varchar("id", 64)
    val userId = varchar("user_id", 64)
    val deviceId = varchar("device_id", 128)
    val provider = varchar("provider", 32)
    val token = varchar("token", 4096).uniqueIndex()
    val createdAt = long("created_at")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(id)
}

/** Explicit per-user opt-in. Every category is off until the user changes it. */
internal object UserNotificationPreferences : Table("user_notification_preferences") {
    val userId = varchar("user_id", 64)
    val orderUpdates = bool("order_updates").default(false)
    val priceAlerts = bool("price_alerts").default(false)
    val securityNotices = bool("security_notices").default(false)
    val dailySummary = bool("daily_summary").default(false)
    val performanceReports = bool("performance_reports").default(false)
    val contestUpdates = bool("contest_updates").default(false)
    val streakReminders = bool("streak_reminders").default(false)
    val watchlistMovements = bool("watchlist_movements").default(false)
    val productNews = bool("product_news").default(false)
    val assistantCreditRenewal = bool("assistant_credit_renewal").default(false)
    val marketing = bool("marketing").default(false)
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(userId)
}

internal object AssistantQuotas : Table("assistant_quotas") {
    val userId = varchar("user_id", 64)
    val welcomeRemaining = integer("welcome_remaining")
    val dailyDate = varchar("daily_date", 10)
    val dailyUsed = integer("daily_used")
    val consentAt = long("consent_at").nullable()
    val consentPolicy = varchar("consent_policy", 32).nullable()
    override val primaryKey = PrimaryKey(userId)
}

internal object AssistantDailyUsage : Table("assistant_daily_usage") {
    val usageDate = varchar("usage_date", 10)
    val estimatedTokens = long("estimated_tokens")
    override val primaryKey = PrimaryKey(usageDate)
}

internal object Tenants : Table("tenants") {
    val id = varchar("id", 64)
    val name = varchar("name", 128)
    val active = bool("active")
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)
}

internal object Memberships : Table("tenant_memberships") {
    val tenantId = varchar("tenant_id", 64)
    val userId = varchar("user_id", 64)
    val role = varchar("role", 16)
    val active = bool("active").default(true)
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(tenantId, userId)
}

internal object TenantAccounts : Table("tenant_accounts") {
    val tenantId = varchar("tenant_id", 64)
    val userId = varchar("user_id", 64)
    val accountId = varchar("account_id", 64).uniqueIndex()
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(tenantId, userId)
}

internal object PersonalPortfolios : Table("personal_portfolios") {
    val tenantId = varchar("tenant_id", 64)
    val userId = varchar("user_id", 64)
    val name = varchar("name", 32)
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(tenantId)
    init { uniqueIndex(userId, name) }
}

internal object GoogleIdentities : Table("google_identities") {
    val subject = varchar("subject", 255)
    val userId = varchar("user_id", 64).uniqueIndex()
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(subject)
}

internal object Invitations : Table("tenant_invitations") {
    val id = varchar("id", 64)
    val tenantId = varchar("tenant_id", 64)
    val email = varchar("email", 255)
    val role = varchar("role", 16)
    val tokenHash = varchar("token_hash", 64).uniqueIndex()
    val expiresAt = long("expires_at")
    val acceptedAt = long("accepted_at").nullable()
    val createdBy = varchar("created_by", 64)
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)
}
