package com.argent.gateway

import com.argent.common.domain.Trade
import com.argent.gateway.order.OrderRepository
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

@Serializable
data class BadgeDto(
    val code: String,
    val title: String,
    val description: String,
    val icon: String,
    val earned: Boolean,
    val earnedAt: Long? = null,
    val isNew: Boolean = false,
    /** Current progress towards [target] (capped), so the app can show "38/100" on locked badges. */
    val progress: Int = 0,
    val target: Int = 1,
    /** bronze | silver | gold; drives the medal colour in the app. */
    val tier: String = "bronze",
)

@Serializable
data class ContestHistoryDto(
    val contestId: String,
    val name: String,
    val rank: Int,
    val participants: Int,
    val returnPercent: String,
    val endedAt: Long,
)

@Serializable
data class ProfileDto(
    val userId: String,
    val displayName: String,
    val email: String,
    val role: String,
    val level: Int,
    val xp: Long,
    val xpIntoLevel: Long,
    val xpForNextLevel: Long,
    val league: String,
    val nextLeague: String? = null,
    val xpToNextLeague: Long? = null,
    val streak: Int,
    val bestStreak: Int,
    val lessonsCompleted: Int,
    val lessonsTotal: Int,
    val tradesCount: Int,
    val contestsJoined: Int,
    val bestContestRank: Int? = null,
    val closedTrades: Int,
    val winRate: String,
    val realizedPnl: String,
    val contestHistory: List<ContestHistoryDto>,
    val badges: List<BadgeDto>,
    val newBadges: List<String> = emptyList(),
)

internal data class BadgeSpec(
    val code: String,
    val icon: String,
    val titleTr: String,
    val titleEn: String,
    val descTr: String,
    val descEn: String,
    val tier: String = "bronze",
)

internal data class UserStats(
    val fills: Int,
    val lessons: Int,
    val lessonsTotal: Int,
    val contestsJoined: Int,
    val bestRank: Int?,
    val top10: Int,
    val podiums: Int,
    val activityDays: Int,
    val streak: Int,
    val bestStreak: Int,
    val profitableWeek: Boolean,
    val closedTrades: Int,
    val wins: Int,
    val realizedPnl: BigDecimal,
) {
    val xp: Long
        get() = minOf(fills, 2000) * 5L + lessons * 50L + contestsJoined * 100L + top10 * 150L + podiums * 150L + activityDays * 10L
}

internal object Gamification {
    val leagues: List<Pair<String, Long>> =
        listOf("Bronze" to 0L, "Silver" to 500L, "Gold" to 1_500L, "Platinum" to 3_500L, "Diamond" to 7_000L, "Master" to 12_000L)

    fun league(xp: Long): String = leagues.last { xp >= it.second }.first

    fun nextLeague(xp: Long): Pair<String, Long>? = leagues.firstOrNull { it.second > xp }

    fun level(xp: Long): Int = kotlin.math.sqrt(xp / 100.0).toInt() + 1

    fun levelStart(level: Int): Long = 100L * (level - 1) * (level - 1)

    // Every badge has its own icon and medal tier.
    val badges: List<BadgeSpec> =
        listOf(
            BadgeSpec("FIRST_TRADE", "🚀", "İlk işlem", "First trade", "İlk işlemini gerçekleştirdin.", "You executed your first trade.", "bronze"),
            BadgeSpec("TRADES_100", "⚡", "100 işlem", "100 trades", "100 işleme ulaştın.", "You reached 100 executed trades.", "silver"),
            BadgeSpec("PROFIT_WEEK", "📈", "Kârlı hafta", "Profitable week", "Bir haftayı net kârla kapattın.", "You closed a week with net realized profit.", "silver"),
            BadgeSpec("CONTEST_JOINED", "🏁", "Yarışmacı", "Contestant", "Bir yarışmaya katıldın.", "You entered a contest.", "bronze"),
            BadgeSpec("TOP10", "🏅", "İlk 10", "Top 10 finish", "Bir yarışmada ilk 10'a girdin.", "You finished in the top 10 of a contest.", "silver"),
            BadgeSpec("PODIUM", "🏆", "Podyum", "Podium", "Bir yarışmada ilk 3'e girdin.", "You finished in the top 3 of a contest.", "gold"),
            BadgeSpec("LESSON_FIRST", "🎓", "İlk ders", "First lesson", "İlk dersini tamamladın.", "You completed your first lesson.", "bronze"),
            BadgeSpec("LESSONS_5", "📚", "5 ders", "5 lessons", "5 ders tamamladın.", "You completed 5 lessons.", "silver"),
            BadgeSpec("LESSONS_ALL", "🧠", "Tüm dersler", "All lessons", "Tüm dersleri tamamladın.", "You completed every lesson.", "gold"),
            BadgeSpec("STREAK_3", "🔥", "3 günlük seri", "3-day streak", "3 gün üst üste aktif oldun.", "You were active 3 days in a row.", "bronze"),
            BadgeSpec("STREAK_7", "🌟", "7 günlük seri", "7-day streak", "7 gün üst üste aktif oldun.", "You were active 7 days in a row.", "silver"),
            BadgeSpec("STREAK_30", "💎", "30 günlük seri", "30-day streak", "30 gün üst üste aktif oldun.", "You were active 30 days in a row.", "gold"),
        )

    /** Current progress and target for a badge, from the same numbers [eligible] uses. */
    fun progress(code: String, stats: UserStats): Pair<Int, Int> =
        when (code) {
            "FIRST_TRADE" -> stats.fills to 1
            "TRADES_100" -> stats.fills to 100
            "PROFIT_WEEK" -> (if (stats.profitableWeek) 1 else 0) to 1
            "CONTEST_JOINED" -> stats.contestsJoined to 1
            "TOP10" -> stats.top10 to 1
            "PODIUM" -> stats.podiums to 1
            "LESSON_FIRST" -> stats.lessons to 1
            "LESSONS_5" -> stats.lessons to 5
            "LESSONS_ALL" -> stats.lessons to maxOf(stats.lessonsTotal, 1)
            "STREAK_3" -> stats.bestStreak to 3
            "STREAK_7" -> stats.bestStreak to 7
            "STREAK_30" -> stats.bestStreak to 30
            else -> 0 to 1
        }.let { (value, target) -> value.coerceIn(0, target) to target }

    fun eligible(stats: UserStats): Set<String> =
        buildSet {
            if (stats.fills >= 1) add("FIRST_TRADE")
            if (stats.fills >= 100) add("TRADES_100")
            if (stats.profitableWeek) add("PROFIT_WEEK")
            if (stats.contestsJoined >= 1) add("CONTEST_JOINED")
            if (stats.top10 >= 1) add("TOP10")
            if (stats.podiums >= 1) add("PODIUM")
            if (stats.lessons >= 1) add("LESSON_FIRST")
            if (stats.lessons >= 5) add("LESSONS_5")
            if (stats.lessonsTotal > 0 && stats.lessons >= stats.lessonsTotal) add("LESSONS_ALL")
            if (stats.bestStreak >= 3) add("STREAK_3")
            if (stats.bestStreak >= 7) add("STREAK_7")
            if (stats.bestStreak >= 30) add("STREAK_30")
        }
}

/** FIFO realized results per closing sell; identical cost handling to the performance report. */
internal fun fifoRealizedCloses(trades: List<Trade>, accountId: String, adverseCostRate: BigDecimal): List<Pair<Long, BigDecimal>> {
    val realized = ArrayList<Pair<Long, BigDecimal>>()
    val inventory = mutableMapOf<String, java.util.ArrayDeque<Pair<BigDecimal, BigDecimal>>>()
    for (trade in trades.sortedBy { it.executedAt }) {
        val isBuy = trade.buyUserId == accountId
        val isSell = trade.sellUserId == accountId
        if (!isBuy && !isSell) continue
        val quantity = trade.quantityBd()
        val price = trade.priceBd()
        val lots = inventory.getOrPut(trade.symbol) { java.util.ArrayDeque() }
        if (isBuy) {
            lots.addLast(quantity to price.multiply(BigDecimal.ONE.add(adverseCostRate)))
        } else {
            val exit = price.multiply(BigDecimal.ONE.subtract(adverseCostRate))
            var remaining = quantity
            var pnl = BigDecimal.ZERO
            while (remaining.signum() > 0 && lots.isNotEmpty()) {
                val (held, entry) = lots.removeFirst()
                val matched = held.min(remaining)
                pnl += exit.subtract(entry).multiply(matched)
                remaining -= matched
                val left = held - matched
                if (left.signum() > 0) lots.addFirst(left to entry)
            }
            if (pnl.signum() != 0) realized += trade.executedAt to pnl
        }
    }
    return realized
}

internal class GamificationService(
    private val ds: DataSource,
    private val orders: OrderRepository,
) {
    private data class Cached(val at: Long, val stats: UserStats)

    private val cache = ConcurrentHashMap<String, Cached>()

    fun today(): Long = LocalDate.now(ZoneOffset.UTC).toEpochDay()

    fun recordActivity(userId: String) {
        runCatching {
            ds.connection.use { c ->
                c.prepareStatement("INSERT INTO user_activity_days(user_id,day) VALUES (?,?) ON CONFLICT DO NOTHING").use { s ->
                    s.setString(1, userId)
                    s.setLong(2, today())
                    s.executeUpdate()
                }
            }
        }
        cache.remove(userId)
    }

    private fun adverseCostRate(userId: String): BigDecimal =
        ds.connection.use { c ->
            c.prepareStatement("SELECT commission_bps, slippage_bps FROM user_simulation_preferences WHERE user_id=?").use { s ->
                s.setString(1, userId)
                s.executeQuery().use { r ->
                    if (r.next()) r.getBigDecimal(1).add(r.getBigDecimal(2)).divide(BigDecimal("10000"), 12, RoundingMode.HALF_UP) else BigDecimal.ZERO
                }
            }
        }

    private fun count(sql: String, userId: String): Int =
        ds.connection.use { c -> c.prepareStatement(sql).use { s -> s.setString(1, userId); s.executeQuery().use { r -> if (r.next()) r.getInt(1) else 0 } } }

    fun stats(userId: String, accountId: String, fresh: Boolean = false): UserStats {
        val now = System.currentTimeMillis()
        if (!fresh) cache[userId]?.takeIf { now - it.at < 60_000L }?.let { return it.stats }
        val trades = orders.findTrades(userId = accountId, limit = 5000)
        val closes = fifoRealizedCloses(trades, accountId, adverseCostRate(userId))
        val weekly = closes.groupBy { it.first / 86_400_000L / 7L }.values
        val profitableWeek = weekly.any { w -> w.fold(BigDecimal.ZERO) { sum, item -> sum + item.second }.signum() > 0 }
        val ranks =
            ds.connection.use { c ->
                c.prepareStatement("SELECT rank FROM paper_contest_results WHERE user_id=? AND flagged=FALSE").use { s ->
                    s.setString(1, userId)
                    s.executeQuery().use { r -> buildList { while (r.next()) add(r.getInt(1)) } }
                }
            }
        val days =
            ds.connection.use { c ->
                c.prepareStatement("SELECT day FROM user_activity_days WHERE user_id=? ORDER BY day DESC").use { s ->
                    s.setString(1, userId)
                    s.executeQuery().use { r -> buildList { while (r.next()) add(r.getLong(1)) } }
                }
            }
        val today = today()
        var streak = 0
        var cursor = if (days.firstOrNull() == today) today else today - 1
        for (d in days) {
            if (d == cursor) { streak++; cursor-- } else if (d < cursor) break
        }
        var best = 0
        var run = 0
        var previous: Long? = null
        for (d in days.sortedBy { it }) {
            run = if (previous != null && d == previous + 1) run + 1 else 1
            best = maxOf(best, run)
            previous = d
        }
        ensureLessonsSeeded(ds)
        val lessonsTotal =
            ds.connection.use { c -> c.prepareStatement("SELECT COUNT(*) FROM learning_lessons WHERE active=TRUE").use { s -> s.executeQuery().use { r -> if (r.next()) r.getInt(1) else 0 } } }
        val result =
            UserStats(
                fills = trades.size,
                lessons = count("SELECT COUNT(*) FROM user_learning_progress WHERE user_id=?", userId),
                lessonsTotal = lessonsTotal,
                contestsJoined = count("SELECT COUNT(*) FROM paper_contest_entries WHERE user_id=?", userId),
                bestRank = ranks.minOrNull(),
                top10 = ranks.count { it <= 10 },
                podiums = ranks.count { it <= 3 },
                activityDays = days.size,
                streak = streak,
                bestStreak = maxOf(best, streak),
                profitableWeek = profitableWeek,
                closedTrades = closes.size,
                wins = closes.count { it.second.signum() > 0 },
                realizedPnl = closes.fold(BigDecimal.ZERO) { sum, item -> sum + item.second },
            )
        cache[userId] = Cached(now, result)
        return result
    }

    /** Persists newly eligible badges and returns the codes that were just earned. */
    fun award(userId: String, stats: UserStats): List<String> {
        val eligible = Gamification.eligible(stats)
        val owned = earned(userId).keys
        val fresh = eligible - owned
        if (fresh.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        ds.connection.use { c ->
            c.prepareStatement("INSERT INTO user_badges(user_id,badge_code,earned_at) VALUES (?,?,?) ON CONFLICT DO NOTHING").use { s ->
                fresh.forEach { code -> s.setString(1, userId); s.setString(2, code); s.setLong(3, now); s.addBatch() }
                s.executeBatch()
            }
        }
        return fresh.toList()
    }

    fun earned(userId: String): Map<String, Long> =
        ds.connection.use { c ->
            c.prepareStatement("SELECT badge_code,earned_at FROM user_badges WHERE user_id=?").use { s ->
                s.setString(1, userId)
                s.executeQuery().use { r -> buildMap { while (r.next()) put(r.getString(1), r.getLong(2)) } }
            }
        }

    fun profile(userId: String, accountId: String, displayName: String, email: String, role: String, english: Boolean): ProfileDto {
        recordActivity(userId)
        val stats = stats(userId, accountId, fresh = true)
        val fresh = award(userId, stats)
        val owned = earned(userId)
        val xp = stats.xp
        val level = Gamification.level(xp)
        val start = Gamification.levelStart(level)
        val next = Gamification.levelStart(level + 1)
        val nextLeague = Gamification.nextLeague(xp)
        val history =
            ds.connection.use { c ->
                c.prepareStatement(
                    """
                    SELECT c.id::text,c.name,r.rank,r.return_pct::text,c.ends_at,
                           (SELECT COUNT(*) FROM paper_contest_results x WHERE x.contest_id=c.id)
                    FROM paper_contest_results r JOIN paper_contests c ON c.id=r.contest_id
                    WHERE r.user_id=? AND r.flagged=FALSE ORDER BY c.ends_at DESC LIMIT 10
                    """.trimIndent(),
                ).use { s ->
                    s.setString(1, userId)
                    s.executeQuery().use { r ->
                        buildList { while (r.next()) add(ContestHistoryDto(r.getString(1), r.getString(2), r.getInt(3), r.getInt(6), r.getString(4), r.getLong(5))) }
                    }
                }
            }
        return ProfileDto(
            userId = userId,
            displayName = displayName,
            email = email,
            role = role,
            level = level,
            xp = xp,
            xpIntoLevel = xp - start,
            xpForNextLevel = next - start,
            league = Gamification.league(xp),
            nextLeague = nextLeague?.first,
            xpToNextLeague = nextLeague?.let { it.second - xp },
            streak = stats.streak,
            bestStreak = stats.bestStreak,
            lessonsCompleted = stats.lessons,
            lessonsTotal = stats.lessonsTotal,
            tradesCount = stats.fills,
            contestsJoined = stats.contestsJoined,
            bestContestRank = stats.bestRank,
            closedTrades = stats.closedTrades,
            winRate = if (stats.closedTrades == 0) "0" else BigDecimal(stats.wins * 100.0 / stats.closedTrades).setScale(1, RoundingMode.HALF_UP).toPlainString(),
            realizedPnl = stats.realizedPnl.setScale(2, RoundingMode.HALF_UP).toPlainString(),
            contestHistory = history,
            badges = Gamification.badges.map { spec ->
                val (progressValue, progressTarget) = Gamification.progress(spec.code, stats)
                BadgeDto(
                    code = spec.code,
                    title = if (english) spec.titleEn else spec.titleTr,
                    description = if (english) spec.descEn else spec.descTr,
                    icon = spec.icon,
                    earned = spec.code in owned,
                    earnedAt = owned[spec.code],
                    isNew = spec.code in fresh,
                    progress = if (spec.code in owned) progressTarget else progressValue,
                    target = progressTarget,
                    tier = spec.tier,
                )
            },
            newBadges = fresh.mapNotNull { code -> Gamification.badges.firstOrNull { it.code == code }?.let { if (english) it.titleEn else it.titleTr } },
        )
    }

    /** Light-weight view used by leaderboards. */
    fun badge(userId: String, accountId: String): Triple<Int, String, List<String>> {
        val stats = stats(userId, accountId)
        val icons = earned(userId).keys.mapNotNull { code -> Gamification.badges.firstOrNull { it.code == code }?.icon }.distinct().take(3)
        return Triple(Gamification.level(stats.xp), Gamification.league(stats.xp), icons)
    }
}
