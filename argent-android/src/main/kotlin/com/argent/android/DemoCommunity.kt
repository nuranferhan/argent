package com.argent.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ContestEntryDto
import com.argent.client.core.ContestLeaderboardDto
import com.argent.client.core.SocialCommentDto
import com.argent.client.core.SocialPostDto
import com.argent.client.core.SocialProfileDto
import com.argent.client.core.SocialUserDto

/**
 * Five clearly labelled EXAMPLE accounts ("Örnek hesap" / "Demo account") plus a few official ARGENT AI posts.
 * They are NOT real people and nothing here is stored on the server: the app adds them on the device so that the
 * community feed and the contest rankings are not empty before real users arrive. Everything about them is read-only
 * (no follow, like, comment, report or block) and every place that shows them carries the "Örnek hesap" label.
 * To switch the whole feature off set [DEMO_COMMUNITY_ENABLED] to false.
 */
internal const val DEMO_COMMUNITY_ENABLED = true

/** Feed id of ARGENT AI's official posts while the real admin account id is not configured. */
internal const val DEMO_ARGENT_AI_ID = "argent-ai"

internal fun demoLabel(en: Boolean): String = if (en) "Demo account" else "Örnek hesap"

internal fun isDemoUser(id: String): Boolean = id.startsWith("demo-u-")

internal fun isDemoPost(id: String): Boolean = id.startsWith("demo-p-")

internal fun isDemoComment(id: String): Boolean = id.startsWith("demo-c-")

/** Accounts that exist only on the device: they cannot be followed, reported or blocked. */
internal fun isLocalOnlyUser(id: String): Boolean = isDemoUser(id) || id == DEMO_ARGENT_AI_ID

internal fun demoNotice(en: Boolean): String =
    if (en) "This is an example post from a demo account; interactions are disabled." else "Bu, örnek bir hesabın örnek gönderisidir; etkileşim kapalıdır."

@Composable
internal fun DemoChip(en: Boolean) {
    Text(
        demoLabel(en),
        color = Muted,
        fontSize = 9.sp,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Muted.copy(alpha = .18f)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private data class DemoUser(
    val id: String,
    val name: String,
    val xp: Long,
    val joinedDaysAgo: Int,
    val badgeCodes: List<String>,
    val follows: List<String>,
    // Fixed, deliberately low contest return (in %), so new players can pass the example accounts easily.
    val fixedReturn: Double,
)

private class DemoComment(val authorId: String, val tr: String, val en: String, val agoMin: Long)

private class DemoPost(
    val id: String,
    val authorId: String, // a demo user id, or DEMO_ARGENT_AI_ID for the official account
    val tr: String,
    val en: String,
    val symbol: String?,
    val agoMin: Long,
    val likers: List<String>,
    val comments: List<DemoComment>,
)

private const val NOTE_TR = " Yatırım tavsiyesi değildir."
private const val NOTE_EN = " Not investment advice."

internal object DemoCommunity {
    private val demoUsers: List<DemoUser> =
        listOf(
            DemoUser(
                "demo-u-elif", "ElifTrader", 2100, 140,
                listOf("FIRST_TRADE", "TRADES_25", "TRADES_100", "CLOSED_1", "CLOSED_25", "WINS_10", "CONTEST_JOINED", "CONTESTS_5", "LESSON_FIRST", "LESSONS_5", "STREAK_3", "STREAK_7", "DAYS_10", "DAYS_60", "XP_1500"),
                listOf("demo-u-mert", "demo-u-zeynep", "demo-u-selin"),
                0.30,
            ),
            DemoUser(
                "demo-u-zeynep", "ZeynepFX", 1750, 120,
                listOf("FIRST_TRADE", "TRADES_25", "CLOSED_1", "CLOSED_25", "PROFIT_WEEK", "WINS_10", "CONTEST_JOINED", "CONTESTS_5", "TOP10", "LESSON_FIRST", "LESSONS_5", "STREAK_3", "STREAK_7", "DAYS_10", "DAYS_60", "XP_1500"),
                listOf("demo-u-elif", "demo-u-selin", "demo-u-can"),
                0.22,
            ),
            DemoUser(
                "demo-u-mert", "MertK", 900, 85,
                listOf("FIRST_TRADE", "TRADES_25", "CLOSED_1", "WINS_10", "CONTEST_JOINED", "CONTESTS_5", "LESSON_FIRST", "LESSONS_5", "STREAK_3", "DAYS_10"),
                listOf("demo-u-elif", "demo-u-zeynep"),
                0.15,
            ),
            DemoUser(
                "demo-u-selin", "SelinInvest", 640, 60,
                listOf("FIRST_TRADE", "TRADES_25", "CLOSED_1", "CONTEST_JOINED", "LESSON_FIRST", "LESSONS_5", "STREAK_3", "DAYS_10"),
                listOf("demo-u-zeynep", "demo-u-elif", "demo-u-mert"),
                0.08,
            ),
            DemoUser(
                "demo-u-can", "CanBulls", 320, 30,
                listOf("FIRST_TRADE", "CLOSED_1", "CONTEST_JOINED", "LESSON_FIRST", "STREAK_3"),
                listOf("demo-u-elif", "demo-u-mert"),
                0.02,
            ),
        )

    private val byId: Map<String, DemoUser> = demoUsers.associateBy { it.id }

    /** Id the official ARGENT AI posts carry: the real admin id when it is known, otherwise the local feed id. */
    private fun aiId(): String =
        ARGENT_AI_USER_ID.ifBlank { ArgentAiIdentity.ownAdminId ?: DEMO_ARGENT_AI_ID }

    private val posts: List<DemoPost> =
        listOf(
            DemoPost(
                "demo-p-1", DEMO_ARGENT_AI_ID,
                "Hafta başı hatırlatması: Simülasyonda her işlemden önce iki şeyi yaz — giriş nedenin ve çıkış planın. Hafta sonunda işlemlerine bakınca neyin işe yaradığını net görürsün." + NOTE_TR,
                "Start-of-week reminder: before every simulated trade write down two things — why you are entering and where you plan to exit. At the weekend you will see clearly what worked." + NOTE_EN,
                null, 55, listOf("demo-u-elif", "demo-u-mert", "demo-u-selin"), emptyList(),
            ),
            DemoPost(
                "demo-p-2", "demo-u-elif",
                "Bu hafta BTC'de küçük pozisyonlarla stop seviyesi denedim. Risk yönetimi dersindeki \"işlem başına varlığın %1'i\" kuralı gerçekten rahatlattı. #BTC",
                "This week I tried stop levels with small BTC positions. The \"risk 1% of equity per trade\" rule from the risk lesson really helped. #BTC",
                "BTC", 140, listOf("demo-u-zeynep", "demo-u-mert", "demo-u-selin"),
                listOf(
                    DemoComment("demo-u-zeynep", "Ben de aynı kuralı kullanıyorum, drawdown ciddi azaldı.", "I use the same rule, my drawdown dropped a lot.", 120),
                    DemoComment("demo-u-mert", "Stop'u girişe göre mi yoksa destek seviyesine göre mi koyuyorsun?", "Do you place the stop by percentage or below a support level?", 95),
                ),
            ),
            DemoPost(
                "demo-p-3", DEMO_ARGENT_AI_ID,
                "İpucu: Yarışmada sıralama yüzde getiriye göredir. Tek büyük bahis yerine kontrollü pozisyonlarla ilerlemek genelde daha istikrarlı sonuç verir." + NOTE_TR,
                "Tip: contest rankings are based on percentage return. Steady, controlled positions usually give more consistent results than a single large bet." + NOTE_EN,
                null, 330, listOf("demo-u-elif", "demo-u-zeynep"), emptyList(),
            ),
            DemoPost(
                "demo-p-4", "demo-u-zeynep",
                "Öğrenme sekmesindeki mum grafikleri dersini bitirdim, grafikleri okumak çok daha kolay oldu. Sıradaki hedef: hacim analizi. #ETH",
                "Finished the candlestick lesson in the Learn tab and charts are much easier to read now. Next goal: volume analysis. #ETH",
                "ETH", 610, listOf("demo-u-elif", "demo-u-can", "demo-u-selin", "demo-u-mert"),
                listOf(
                    DemoComment("demo-u-can", "Ben de başlayacağım, hangi sırayla ilerlemeni önerirsin?", "I am about to start it, which order would you suggest?", 560),
                    DemoComment("demo-u-zeynep", "Önce mumlar, sonra destek-direnç, hacim en sonda iyi gidiyor.", "Candles first, then support/resistance, volume last works well.", 540),
                    DemoComment("demo-u-elif", "Hacim dersi güzel, bitirince yaz bakalım.", "The volume lesson is good, tell us when you finish.", 500),
                ),
            ),
            DemoPost(
                "demo-p-5", "demo-u-mert",
                "Yarışmaya ilk kez katıldım. Hedefim sıralamada üst yarıya girmek, risk limitine dikkat edeceğim. Kolay gelsin herkese!",
                "Joined my first contest. My goal is the top half of the ranking while respecting my risk limit. Good luck everyone!",
                null, 1020, listOf("demo-u-elif", "demo-u-zeynep", "demo-u-can"),
                listOf(DemoComment("demo-u-elif", "Hoş geldin, başarılar!", "Welcome, good luck!", 980)),
            ),
            DemoPost(
                "demo-p-6", DEMO_ARGENT_AI_ID,
                "Haftalık özet önerisi: 1) Bu hafta bir ders tamamla 2) Portföyünde kaç pozisyon açık, gözden geçir 3) Bir yarışmanın sıralamasına göz at ve bir şey öğren. Küçük adımlar birikir." + NOTE_TR,
                "Weekly recap idea: 1) complete one lesson this week 2) review how many positions are open in your portfolio 3) look at one contest ranking and learn something from it. Small steps add up." + NOTE_EN,
                null, 1500, listOf("demo-u-selin", "demo-u-can", "demo-u-mert", "demo-u-zeynep"), emptyList(),
            ),
            DemoPost(
                "demo-p-7", "demo-u-selin",
                "Portföy sekmesinde dağılıma bakınca her şeyi tek varlığa yığdığımı fark ettim. Biraz çeşitlendirdim, daha rahat uyuyorum. #SOL",
                "Looking at the allocation in the Portfolio tab I noticed I had put everything into one asset. Diversified a bit and sleep better now. #SOL",
                "SOL", 2100, listOf("demo-u-zeynep", "demo-u-elif"),
                listOf(DemoComment("demo-u-zeynep", "Çeşitlendirme gerçekten hayat kurtarıyor.", "Diversification really is a lifesaver.", 2050)),
            ),
            DemoPost(
                "demo-p-8", "demo-u-can",
                "Simülasyonda ilk işlemimi yaptım, küçük bir zararla kapattım ama süreç çok öğretici oldu. Rozet de geldi 🚀",
                "Made my first simulated trade, closed it with a small loss, but the process was very educational. Got the badge too 🚀",
                null, 3000, listOf("demo-u-elif", "demo-u-mert", "demo-u-selin", "demo-u-zeynep"),
                listOf(
                    DemoComment("demo-u-mert", "Zarar da sürecin parçası, devam!", "Losses are part of the process, keep going!", 2950),
                    DemoComment("demo-u-selin", "Tebrikler, ilk adım en zoru.", "Congrats, the first step is the hardest.", 2900),
                ),
            ),
        )

    fun isEnabled(): Boolean = DEMO_COMMUNITY_ENABLED

    private fun authorOf(id: String): String = if (id == DEMO_ARGENT_AI_ID) aiId() else id

    private fun nameOf(id: String): String = if (id == DEMO_ARGENT_AI_ID) ARGENT_AI_NAME else byId[id]?.name ?: "?"

    private fun levelOf(xp: Long): Int = kotlin.math.sqrt(xp / 100.0).toInt() + 1

    private fun leagueOf(xp: Long): String = if (xp >= 1_500L) "Gold" else if (xp >= 500L) "Silver" else "Bronze"

    private fun toDto(p: DemoPost, now: Long, en: Boolean): SocialPostDto =
        DemoInteractions.decorate(SocialPostDto(
            id = p.id,
            authorId = authorOf(p.authorId),
            author = nameOf(p.authorId),
            body = if (en) p.en else p.tr,
            symbol = p.symbol,
            createdAt = now - p.agoMin * 60_000L,
            likes = p.likers.size,
            comments = p.comments.size,
            liked = false,
            following = false,
            mine = false,
        ))

    /** Adds the example posts to the first page of the "all" feed (newest first, or most liked first). */
    fun mergeFeed(page: List<SocialPostDto>, popular: Boolean, symbol: String?, en: Boolean): List<SocialPostDto> {
        if (!DEMO_COMMUNITY_ENABLED) return page
        val now = System.currentTimeMillis()
        val extra = posts.map { toDto(it, now, en) }.filter { symbol == null || it.symbol.equals(symbol, ignoreCase = true) }
        val known = page.map { it.id }.toSet()
        val all = page + extra.filter { it.id !in known }
        return if (popular) all.sortedByDescending { it.likes } else all.sortedByDescending { it.createdAt }
    }

    fun commentsOf(postId: String, en: Boolean): List<SocialCommentDto> {
        val now = System.currentTimeMillis()
        val post = posts.firstOrNull { it.id == postId } ?: return emptyList()
        return post.comments.mapIndexed { i, c ->
            SocialCommentDto("demo-c-${post.id}-$i", post.id, authorOf(c.authorId), nameOf(c.authorId), if (en) c.en else c.tr, now - c.agoMin * 60_000L)
        }
    }

    fun likersOf(postId: String): List<SocialUserDto> {
        val post = posts.firstOrNull { it.id == postId } ?: return emptyList()
        return post.likers.map { id -> userDto(id) }
    }

    /** Posts written by [ownerId] (a demo user, or the administrator account for the official posts). */
    fun postsOf(ownerId: String, en: Boolean): List<SocialPostDto> {
        if (!DEMO_COMMUNITY_ENABLED) return emptyList()
        val now = System.currentTimeMillis()
        return posts.filter { authorOf(it.authorId) == ownerId }.map { toDto(it, now, en) }
    }

    private fun userDto(id: String): SocialUserDto {
        if (id == DEMO_ARGENT_AI_ID) return SocialUserDto(aiId(), ARGENT_AI_NAME, 15, "Elite")
        val u = byId.getValue(id)
        return SocialUserDto(u.id, u.name, levelOf(u.xp), leagueOf(u.xp))
    }

    fun followList(ownerId: String, followers: Boolean): List<SocialUserDto> {
        val u = byId[ownerId] ?: return emptyList()
        val ids = if (followers) demoUsers.filter { u.id in it.follows }.map { it.id } else u.follows
        return ids.map { userDto(it) }
    }

    /** Public profile for a demo user or the local ARGENT AI feed id; null for every real account. */
    fun profile(userId: String, en: Boolean): SocialProfileDto? {
        if (!DEMO_COMMUNITY_ENABLED) return null
        val now = System.currentTimeMillis()
        if (userId == DEMO_ARGENT_AI_ID) {
            return SocialProfileDto(
                userId = userId, displayName = ARGENT_AI_NAME, posts = 0, memberSince = now - 400L * 86_400_000L,
            ).forArgentAi(en)
        }
        val u = byId[userId] ?: return null
        val level = levelOf(u.xp)
        val start = 100L * (level - 1) * (level - 1)
        val next = 100L * level * level
        val earned = ArgentAiBadgeCatalog.filter { it.code in u.badgeCodes }.mapIndexed { i, b ->
            com.argent.client.core.BadgeDto(
                code = b.code, title = if (en) b.titleEn else b.titleTr, description = if (en) b.descEn else b.descTr,
                icon = b.icon, earned = true, earnedAt = now - (u.joinedDaysAgo - i * 2).coerceAtLeast(1) * 86_400_000L,
                progress = b.target, target = b.target, tier = b.tier,
            )
        }
        return SocialProfileDto(
            userId = u.id, displayName = u.name, level = level, xp = u.xp, xpIntoLevel = u.xp - start, xpForNextLevel = next - start,
            league = leagueOf(u.xp), isMe = false, following = false, followsMe = false,
            followers = demoUsers.count { u.id in it.follows }, followingCount = u.follows.size,
            posts = postsOf(u.id, en).size, badges = earned, badgesTotal = ArgentAiBadgeCatalog.size,
            contestsJoined = 0, bestContestRank = null, contestHistory = emptyList(),
            memberSince = now - u.joinedDaysAgo * 86_400_000L,
        )
    }

    /** Demo accounts are shown in every public contest (from the moment it opens); invitation-only contests never include them. */
    fun appliesTo(contest: com.argent.client.core.ContestDto): Boolean = DEMO_COMMUNITY_ENABLED && !contest.privateContest

    /**
     * Local adjustments of a contest ranking: the administrator is removed (admins never rank) and the five demo
     * accounts are added with their own fixed, low returns. Ranks and the summary numbers are recalculated.
     */
    fun adjust(board: ContestLeaderboardDto, now: Long, me: com.argent.client.core.MeResponse? = null): ContestLeaderboardDto {
        val removedAdmin = board.entries.count { isArgentAi(it.userId) }
        val real = board.entries.filterNot { isArgentAi(it.userId) }
        val contest = board.contest
        val started = now >= contest.startsAt
        // The example players take part in every public contest. Before the start everybody is listed at 0%;
        // once it has started they carry their own fixed returns.
        val addDemos = appliesTo(contest)
        // A contest that has not started has no server ranking yet; show the player who already joined so that the
        // name is visible straight away (the server adds everybody once the contest starts).
        val addSelf = !started && contest.joined && me != null && me.role != "ADMIN" && real.none { it.isMe }
        if (removedAdmin == 0 && !addDemos && !addSelf) return board
        val demos =
            if (addDemos) {
                demoUsers.map { u ->
                    ContestEntryDto(
                        rank = 0, participant = u.name,
                        returnPercent = if (started) "%.4f".format(java.util.Locale.US, u.fixedReturn) else "0.0000",
                        joinedAt = contest.startsAt - 3_600_000L, isMe = false, level = levelOf(u.xp), league = leagueOf(u.xp),
                        badges = ArgentAiBadgeCatalog.filter { it.code in u.badgeCodes }.map { it.icon }.takeLast(3), userId = u.id,
                    )
                }
            } else {
                emptyList()
            }
        val self =
            if (addSelf && me != null) {
                listOf(ContestEntryDto(rank = 0, participant = me.displayName, returnPercent = "0.0000", joinedAt = now, isMe = true, userId = me.userId))
            } else {
                emptyList()
            }
        val ranked = (real + demos + self).sortedByDescending { it.returnPercent.toDoubleOrNull() ?: Double.NEGATIVE_INFINITY }
            .mapIndexed { i, e -> e.copy(rank = i + 1) }
        val values = ranked.mapNotNull { it.returnPercent.toDoubleOrNull() }.sorted()
        fun f(v: Double?) = if (v == null) "0" else "%.4f".format(java.util.Locale.US, v)
        val median =
            when {
                values.isEmpty() -> null
                values.size % 2 == 1 -> values[values.size / 2]
                else -> (values[values.size / 2 - 1] + values[values.size / 2]) / 2.0
            }
        val first = ranked.firstOrNull()
        val stats = board.stats?.let { s ->
            s.copy(
                participants = (s.participants - removedAdmin).coerceAtLeast(0),
                ranked = ranked.size,
                averageReturn = f(if (values.isEmpty()) null else values.average()),
                medianReturn = f(median),
                bestReturn = f(values.lastOrNull()),
                worstReturn = f(values.firstOrNull()),
                profitableShare = if (values.isEmpty()) "0" else "%.1f".format(java.util.Locale.US, values.count { it > 0 } * 100.0 / values.size),
                winner = first?.let { if (isDemoUser(it.userId)) "${it.participant} (Örnek hesap / Demo)" else it.participant },
            )
        }
        return board.copy(entries = ranked, stats = stats)
    }
}
