package com.argent.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.BadgeDto
import com.argent.client.core.ProfileDto
import com.argent.client.core.SocialProfileDto
import com.argent.client.core.profile
import com.argent.client.core.socialProfile

internal fun leagueColor(league: String): Color {
    // On the light theme the pale league colours were almost invisible on white cards, so darker shades are used there.
    val light = IsLightTheme
    return when (league) {
        "Silver" -> if (light) Color(0xFF5B6773) else Color(0xFFB8C2CC)
        "Gold" -> if (light) Color(0xFF8A6500) else Color(0xFFE0B22F)
        "Platinum" -> if (light) Color(0xFF0E7490) else Color(0xFF6EC6D9)
        "Diamond" -> if (light) Color(0xFF2F5BD8) else Color(0xFF7AA2FF)
        "Master" -> if (light) Color(0xFF9333B8) else Color(0xFFD16BFF)
        "Elite" -> if (light) Color(0xFFC21B4B) else Color(0xFFFF4D7A)
        else -> if (light) Color(0xFF9A5A24) else Color(0xFFC07A3E)
    }
}

@Composable
internal fun ProfilePage(api: ArgentApi, onMessage: (String) -> Unit, onNavigate: (MenuDestination) -> Unit) {
    val en = LocalUiLanguage.current == "en"
    var profile by remember { mutableStateOf<ProfileDto?>(null) }
    var failed by remember { mutableStateOf(false) }
    // The profile is recomputed on the server from the account's real trades, lessons, contests and activity days,
    // so it is refreshed while the page is open to keep XP, streak and badges in step with what the user just did.
    LaunchedEffect(en) {
        while (true) {
            runCatching { api.profile(en).forArgentAi(en) }
                .onSuccess {
                    profile = it
                    failed = false
                    if (it.newBadges.isNotEmpty()) onMessage((if (en) "New badge: " else "Yeni rozet: ") + it.newBadges.joinToString())
                }
                .onFailure { failed = true; if (profile == null) onMessage(userMessage(it, en)) }
            delay(8_000)
        }
    }
    val p = profile
    if (p == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (failed) Text(if (en) "Profile could not be loaded." else "Profil yüklenemedi.", color = Muted) else CircularProgressIndicator(color = Gold)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "header") { ProfileHeader(p, en) }
        item(key = "social") { OwnSocialSection(api, p.userId, en, onMessage) }
        item(key = "stats") {
            val stats = listOf(
                (if (en) "Lessons" else "Ders") to "${p.lessonsCompleted}/${p.lessonsTotal}",
                (if (en) "Streak" else "Seri") to "${p.streak} ${if (en) "d" else "g"}",
                (if (en) "Trades" else "İşlem") to p.tradesCount.toString(),
                (if (en) "Contests" else "Yarışma") to p.contestsJoined.toString(),
                (if (en) "Best rank" else "En iyi sıra") to (p.bestContestRank?.let { "#$it" } ?: "—"),
                (if (en) "Win rate" else "Kazanma") to "${p.winRate}%",
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stats.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label, value) ->
                            Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(label, color = Muted, fontSize = 10.sp)
                                    Text(value, color = AppText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "perf") {
            val pnl = p.realizedPnl.toDoubleOrNull() ?: 0.0
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (en) "PERFORMANCE SUMMARY" else "PERFORMANS ÖZETİ", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("${if (en) "Realized P/L" else "Gerçekleşen K/Z"}: ${p.realizedPnl}", color = if (pnl >= 0) Green else Red, fontWeight = FontWeight.SemiBold)
                    Text("${if (en) "Closed trades" else "Kapanan işlem"}: ${p.closedTrades}", color = Muted, fontSize = 12.sp)
                    Button(onClick = { onNavigate(MenuDestination.REPORTS) }) { Text(if (en) "Open reports" else "Raporları aç") }
                }
            }
        }
        item(key = "badges-title") { Text((if (en) "BADGES " else "ROZETLER ") + "${p.badges.count { it.earned }}/${p.badges.size}", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        items(p.badges.chunked(3), key = { row -> row.first().code }) { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { BadgeTile(it, en, Modifier.weight(1f).fillMaxHeight()) }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
        item(key = "xp-sources") {
            Text(
                if (en) "XP: +5 per trade · +10 per profitable close (max 100) · +50 per lesson · +100 per contest · +150 top 10 · +150 podium · +10 per active day · +5 per best-streak day (max 60)"
                else "XP: işlem başına +5 · kârlı kapanış başına +10 (en çok 100) · ders başına +50 · yarışma başına +100 · ilk 10 +150 · podyum +150 · aktif gün başına +10 · en iyi seri günü başına +5 (en çok 60)",
                color = Muted, fontSize = 10.sp, lineHeight = 13.sp,
            )
        }
        if (p.contestHistory.isNotEmpty()) {
            item(key = "history-title") { Text(if (en) "CONTEST RESULTS" else "YARIŞMA DERECELERİ", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            items(p.contestHistory, key = { it.contestId }) { h ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("#${h.rank}", color = Gold, fontWeight = FontWeight.Bold, modifier = Modifier.width(44.dp))
                        Column(Modifier.weight(1f)) {
                            Text(contestDisplayName(h.name, "NONE", en), color = AppText, fontSize = 13.sp)
                            Text("${h.participants} ${if (en) "participants" else "katılımcı"}", color = Muted, fontSize = 11.sp)
                        }
                        val r = h.returnPercent.toDoubleOrNull() ?: 0.0
                        Text("%+.2f%%".format(java.util.Locale.US, r), color = if (r >= 0) Green else Red, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Own page: posts, followers and following (the same lists other people see on this user's public profile). */
@Composable
private fun OwnSocialSection(api: ArgentApi, userId: String, en: Boolean, onMessage: (String) -> Unit) {
    var social by remember(userId) { mutableStateOf<SocialProfileDto?>(null) }
    var section by remember(userId) { mutableStateOf<SocialSection?>(SocialSection.POSTS) }
    var openUser by remember(userId) { mutableStateOf<String?>(null) }
    LaunchedEffect(userId, en) {
        while (true) {
            runCatching { api.socialProfile(userId, en) }.onSuccess { social = it.forArgentAi(en) }
            delay(15_000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val s = social
        if (s == null) {
            ShimmerBox(height = 56.dp)
        } else {
            SocialCountsRow(s, section, en, showAchievements = false) { picked -> section = picked }
            when (section) {
                SocialSection.POSTS -> UserPostsColumn(api, userId, en, onMessage)
                SocialSection.FOLLOWERS -> FollowListColumn(api, userId, followers = true, en = en, onOpen = { openUser = it }, onMessage = onMessage)
                SocialSection.FOLLOWING -> FollowListColumn(api, userId, followers = false, en = en, onOpen = { openUser = it }, onMessage = onMessage)
                else -> Unit
            }
        }
    }
    openUser?.let { id -> UserProfileSheet(api, id, onDismiss = { openUser = null }, onMessage = onMessage) }
}

@Composable
private fun ProfileHeader(p: ProfileDto, en: Boolean) {
    val color = leagueColor(p.league)
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                UserAvatar(p.userId, p.displayName, 64.dp, 28.sp)
                Column {
                    Text(p.displayName, color = AppText, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(p.email, color = Muted, fontSize = 11.sp)
                    // Administrator only: the account id to paste into ARGENT_AI_USER_ID (ArgentAiIdentity.kt).
                    if (p.role == "ADMIN") androidx.compose.foundation.text.selection.SelectionContainer {
                        Text("ID: ${p.userId}", color = Muted, fontSize = 9.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.league.uppercase(), color = color, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        if (p.role == "ADMIN") Text(if (en) "ADMIN" else "YÖNETİCİ", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            val fraction = if (p.xpForNextLevel <= 0) 0f else (p.xpIntoLevel.toFloat() / p.xpForNextLevel).coerceIn(0f, 1f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${if (en) "Level" else "Seviye"} ${p.level}", color = AppText, fontWeight = FontWeight.SemiBold)
                Text("${p.xp} XP", color = Muted, fontSize = 12.sp)
            }
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF26303B))) {
                Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(color))
            }
            Text(
                "${p.xpIntoLevel}/${p.xpForNextLevel} XP" + (p.nextLeague?.let { " · ${p.xpToNextLeague} XP → $it" } ?: ""),
                color = Muted, fontSize = 11.sp,
            )
        }
    }
}

internal fun badgeTierColor(tier: String): Color = when (tier) {
    "gold" -> Color(0xFFE0B22F)
    "silver" -> Color(0xFFB8C2CC)
    "elite" -> Color(0xFFFF4D7A)
    else -> Color(0xFFC07A3E)
}

/** Round medal: tier-coloured and glowing once earned; the badge's own icon stays visible (dimmed, with a small lock) while locked. */
@Composable
internal fun BadgeMedal(badge: BadgeDto, size: androidx.compose.ui.unit.Dp = 56.dp) {
    val tier = badgeTierColor(badge.tier)
    val shape = CircleShape
    Box(contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(size).clip(shape)
                .background(
                    if (badge.earned) Brush.radialGradient(listOf(tier.copy(alpha = .55f), tier.copy(alpha = .18f)))
                    else Brush.radialGradient(listOf(Muted.copy(alpha = .22f), Muted.copy(alpha = .08f))),
                )
                .border(if (badge.earned) 3.dp else 2.dp, if (badge.earned) tier else Muted.copy(alpha = .45f), shape),
            contentAlignment = Alignment.Center,
        ) {
            Text(badge.icon, fontSize = (size.value * 0.5f).sp, modifier = Modifier.alpha(if (badge.earned) 1f else .35f))
        }
        if (!badge.earned) {
            Text("🔒", fontSize = (size.value * 0.24f).sp, modifier = Modifier.align(Alignment.BottomEnd))
        }
    }
}

@Composable
private fun BadgeTile(badge: BadgeDto, en: Boolean, modifier: Modifier) {
    val tier = badgeTierColor(badge.tier)
    Card(
        modifier,
        colors = CardDefaults.cardColors(containerColor = if (badge.earned) Panel else Panel.copy(alpha = .6f)),
        shape = RoundedCornerShape(12.dp),
        border = if (badge.earned) androidx.compose.foundation.BorderStroke(1.dp, tier.copy(alpha = .6f)) else null,
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BadgeMedal(badge)
            Text(badge.title, color = if (badge.earned) AppText else Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(badge.description, color = Muted, fontSize = 9.sp, maxLines = 3, lineHeight = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (badge.earned) {
                val date = badge.earnedAt?.let { java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.getDefault()).format(java.util.Date(it)) }
                Text(
                    (if (en) "Unlocked" else "Kazanıldı") + (date?.let { " · $it" } ?: ""),
                    color = tier, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                )
            } else {
                val fraction = if (badge.target <= 0) 0f else (badge.progress.toFloat() / badge.target).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Muted.copy(alpha = .25f))) {
                    Box(Modifier.fillMaxWidth(fraction).height(5.dp).background(tier))
                }
                Text("${badge.progress}/${badge.target}", color = Muted, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}
