package com.argent.gateway.assistant

import com.argent.gateway.ratelimit.RedisRateLimiter
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jetbrains.exposed.sql.Database
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AssistantQuotaStoreTest : FunSpec({
    test("consent gates chat and welcome plus daily credits are enforced") {
        val (dataSource, limiter, store) = fixture(dailyTokenBudget = 1_000)
        try {
            val userId = "user-${UUID.randomUUID()}"
            val initial = store.snapshot(userId)
            initial.consented shouldBe false
            initial.welcomeCredits shouldBe 5
            initial.dailyCredits shouldBe 1
            initial.remainingCredits shouldBe 6

            (store.reserve(userId, 10) as ReserveResult.Denied).reason shouldBe "CONSENT_REQUIRED"
            store.setConsent(userId, true).consented shouldBe true

            repeat(5) {
                (store.reserve(userId, 10) is ReserveResult.Allowed) shouldBe true
            }
            store.snapshot(userId).remainingCredits shouldBe 1
            (store.reserve(userId, 10) is ReserveResult.Allowed) shouldBe true
            val exhausted = store.reserve(userId, 10) as ReserveResult.Denied
            exhausted.reason shouldBe "NO_CREDITS"
            exhausted.snapshot.remainingCredits shouldBe 0

            store.setConsent(userId, false).consented shouldBe false
            (store.reserve(userId, 10) as ReserveResult.Denied).reason shouldBe "CONSENT_REQUIRED"
        } finally {
            limiter.close()
            dataSource.close()
        }
    }

    test("global token budget rejects requests without consuming credits and failed requests refund") {
        val (dataSource, limiter, store) = fixture(dailyTokenBudget = 100)
        try {
            val userId = "user-${UUID.randomUUID()}"
            store.setConsent(userId, true)
            val allowed = store.reserve(userId, 60) as ReserveResult.Allowed
            val beforeDenied = store.snapshot(userId)
            val denied = store.reserve(userId, 50) as ReserveResult.Denied
            denied.reason shouldBe "GLOBAL_BUDGET"
            denied.snapshot.remainingCredits shouldBe beforeDenied.remainingCredits
            denied.snapshot.dailyTokensUsed shouldBe 60

            store.refund(userId, allowed.reservation, 60)
            val afterRefund = store.snapshot(userId)
            afterRefund.remainingCredits shouldBe 6
            afterRefund.dailyTokensUsed shouldBe 0
        } finally {
            limiter.close()
            dataSource.close()
        }
    }

    test("concurrent requests cannot spend more than the user's available credits") {
        val (dataSource, limiter, store) = fixture(dailyTokenBudget = 100_000)
        val executor = Executors.newFixedThreadPool(8)
        try {
            val userId = "user-${UUID.randomUUID()}"
            store.setConsent(userId, true)
            val start = CountDownLatch(1)
            val attempts = (1..12).map {
                executor.submit<Boolean> {
                    start.await(5, TimeUnit.SECONDS)
                    store.reserve(userId, 1) is ReserveResult.Allowed
                }
            }
            start.countDown()
            attempts.count { it.get(20, TimeUnit.SECONDS) } shouldBe 6
            store.snapshot(userId).remainingCredits shouldBe 0
        } finally {
            executor.shutdownNow()
            limiter.close()
            dataSource.close()
        }
    }
})

private fun fixture(dailyTokenBudget: Long): Triple<HikariDataSource, RedisRateLimiter, AssistantQuotaStore> {
    val suffix = UUID.randomUUID().toString().replace("-", "")
    val dataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = "jdbc:h2:mem:assistant_quota_$suffix;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000"
            maximumPoolSize = 8
            isAutoCommit = false
        },
    )
    val limiter = RedisRateLimiter("redis://127.0.0.1:1")
    val store = AssistantQuotaStore(Database.connect(dataSource), dailyTokenBudget, limiter).also { it.initSchema() }
    return Triple(dataSource, limiter, store)
}
