package com.argent.android

import com.argent.client.core.BadgeDto

/** One badge of the public catalogue (same codes, icons, texts and tiers the gateway awards). */
internal data class ArgentAiBadge(
    val code: String,
    val icon: String,
    val titleTr: String,
    val titleEn: String,
    val descTr: String,
    val descEn: String,
    val tier: String,
    val target: Int,
)

/**
 * Local copy of the gateway's badge catalogue, used only to show the ARGENT AI account with every badge completed.
 * If a badge is added on the server later, add it here too (the server's own list is still shown for everybody else).
 */
internal val ArgentAiBadgeCatalog: List<ArgentAiBadge> =
    listOf(
        ArgentAiBadge("FIRST_TRADE", "🚀", "İlk işlem", "First trade", "İlk işlemini gerçekleştirdin.", "You executed your first trade.", "bronze", 1),
        ArgentAiBadge("TRADES_25", "🛒", "25 işlem", "25 trades", "25 işleme ulaştın.", "You reached 25 executed trades.", "bronze", 25),
        ArgentAiBadge("TRADES_100", "⚡", "100 işlem", "100 trades", "100 işleme ulaştın.", "You reached 100 executed trades.", "silver", 100),
        ArgentAiBadge("TRADES_500", "🌊", "500 işlem", "500 trades", "500 işleme ulaştın.", "You reached 500 executed trades.", "gold", 500),
        ArgentAiBadge("TRADES_1500", "🦈", "1500 işlem", "1500 trades", "1500 işleme ulaştın.", "You reached 1500 executed trades.", "elite", 1500),
        ArgentAiBadge("CLOSED_1", "🎯", "İlk kapanış", "First close", "İlk pozisyonunu kapattın.", "You closed your first position.", "bronze", 1),
        ArgentAiBadge("CLOSED_25", "📊", "25 kapanış", "25 closes", "25 kapanan işleme ulaştın.", "You reached 25 closed trades.", "silver", 25),
        ArgentAiBadge("CLOSED_100", "🧮", "100 kapanış", "100 closes", "100 kapanan işleme ulaştın.", "You reached 100 closed trades.", "gold", 100),
        ArgentAiBadge("PROFIT_WEEK", "📈", "Kârlı hafta", "Profitable week", "Bir haftayı net kârla kapattın.", "You closed a week with net realized profit.", "silver", 1),
        ArgentAiBadge("WINS_10", "✅", "10 kazanç", "10 wins", "10 kârlı kapanış yaptın.", "You made 10 profitable closes.", "silver", 10),
        ArgentAiBadge("WINS_50", "💰", "50 kazanç", "50 wins", "50 kârlı kapanış yaptın.", "You made 50 profitable closes.", "gold", 50),
        ArgentAiBadge("WIN_RATE_60", "🎖️", "Keskin nişancı", "Sharpshooter", "En az 20 kapanan işlemde %60 kazanma oranı.", "A 60% win rate over at least 20 closed trades.", "elite", 60),
        ArgentAiBadge("CONTEST_JOINED", "🏁", "Yarışmacı", "Contestant", "Bir yarışmaya katıldın.", "You entered a contest.", "bronze", 1),
        ArgentAiBadge("CONTESTS_5", "🥊", "5 yarışma", "5 contests", "5 yarışmaya katıldın.", "You entered 5 contests.", "silver", 5),
        ArgentAiBadge("CONTESTS_20", "🛡️", "Yarışma gazisi", "Contest veteran", "20 yarışmaya katıldın.", "You entered 20 contests.", "gold", 20),
        ArgentAiBadge("TOP10", "🏅", "İlk 10", "Top 10 finish", "Bir yarışmada ilk 10'a girdin.", "You finished in the top 10 of a contest.", "silver", 1),
        ArgentAiBadge("PODIUM", "🏆", "Podyum", "Podium", "Bir yarışmada ilk 3'e girdin.", "You finished in the top 3 of a contest.", "gold", 1),
        ArgentAiBadge("CONTEST_WIN", "👑", "Şampiyon", "Champion", "Bir yarışmayı 1. sırada bitirdin.", "You won a contest.", "elite", 1),
        ArgentAiBadge("PODIUMS_3", "🔱", "Podyum abonesi", "Podium regular", "3 farklı yarışmada ilk 3'e girdin.", "You finished top 3 in 3 contests.", "elite", 3),
        ArgentAiBadge("LESSON_FIRST", "🎓", "İlk ders", "First lesson", "İlk dersini tamamladın.", "You completed your first lesson.", "bronze", 1),
        ArgentAiBadge("LESSONS_5", "📚", "5 ders", "5 lessons", "5 ders tamamladın.", "You completed 5 lessons.", "silver", 5),
        ArgentAiBadge("LESSONS_15", "📖", "15 ders", "15 lessons", "15 ders tamamladın.", "You completed 15 lessons.", "gold", 15),
        ArgentAiBadge("LESSONS_ALL", "🧠", "Tüm dersler", "All lessons", "Tüm dersleri tamamladın.", "You completed every lesson.", "elite", 1),
        ArgentAiBadge("STREAK_3", "🔥", "3 günlük seri", "3-day streak", "3 gün üst üste aktif oldun.", "You were active 3 days in a row.", "bronze", 3),
        ArgentAiBadge("STREAK_7", "🌟", "7 günlük seri", "7-day streak", "7 gün üst üste aktif oldun.", "You were active 7 days in a row.", "silver", 7),
        ArgentAiBadge("STREAK_30", "💎", "30 günlük seri", "30-day streak", "30 gün üst üste aktif oldun.", "You were active 30 days in a row.", "gold", 30),
        ArgentAiBadge("STREAK_100", "☄️", "100 günlük seri", "100-day streak", "100 gün üst üste aktif oldun.", "You were active 100 days in a row.", "elite", 100),
        ArgentAiBadge("DAYS_10", "📅", "10 aktif gün", "10 active days", "Toplam 10 gün aktif oldun.", "You were active on 10 different days.", "bronze", 10),
        ArgentAiBadge("DAYS_60", "🗓️", "60 aktif gün", "60 active days", "Toplam 60 gün aktif oldun.", "You were active on 60 different days.", "silver", 60),
        ArgentAiBadge("DAYS_200", "🏔️", "200 aktif gün", "200 active days", "Toplam 200 gün aktif oldun.", "You were active on 200 different days.", "gold", 200),
        ArgentAiBadge("XP_1500", "🥇", "Altın lig", "Gold league", "Altın lige yükseldin (1.500 XP).", "You reached the Gold league (1,500 XP).", "gold", 1500),
        ArgentAiBadge("XP_12000", "🌌", "Usta lig", "Master league", "Usta lige yükseldin (12.000 XP).", "You reached the Master league (12,000 XP).", "gold", 12000),
        ArgentAiBadge("XP_20000", "🦅", "Elit lig", "Elite league", "Elit lige yükseldin (20.000 XP).", "You reached the Elite league (20,000 XP).", "elite", 20000),
    )

/** Every badge of the catalogue as "earned" (progress = target). Used for the ARGENT AI account only. */
internal fun argentAiBadges(english: Boolean, earnedAt: Long): List<BadgeDto> =
    ArgentAiBadgeCatalog.map { b ->
        BadgeDto(
            code = b.code,
            title = if (english) b.titleEn else b.titleTr,
            description = if (english) b.descEn else b.descTr,
            icon = b.icon,
            earned = true,
            earnedAt = earnedAt,
            isNew = false,
            progress = b.target,
            target = b.target,
            tier = b.tier,
        )
    }
