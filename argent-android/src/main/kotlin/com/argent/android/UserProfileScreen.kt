package com.argent.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.BadgeDto
import com.argent.client.core.SocialPostDto
import com.argent.client.core.SocialProfileDto
import com.argent.client.core.SocialUserDto
import com.argent.client.core.blockUser
import com.argent.client.core.followUser
import com.argent.client.core.reportSocial
import com.argent.client.core.socialFollowers
import com.argent.client.core.socialFollowing
import com.argent.client.core.socialProfile
import com.argent.client.core.socialUserPosts
import com.argent.client.core.unfollowUser
import kotlinx.coroutines.launch

private const val LIST_PAGE = 30
private const val POSTS_PAGE = 20

/** Parts of a profile that can be opened from the counters. */
internal enum class SocialSection { BADGES, POSTS, FOLLOWERS, FOLLOWING }

/**
 * Public profile of another user, opened by tapping a user name (feed, comments, leaderboard, follower lists).
 * It shows name, level, league, achievements, contest results and the social counters. The e-mail address and the
 * private performance summary are never part of this screen: the server does not send them.
 * Tapping a person inside the followers / following lists opens that person's profile on top; "‹" goes back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UserProfileSheet(
    api: ArgentApi,
    userId: String,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val en = LocalUiLanguage.current == "en"
    var stack by remember(userId) { mutableStateOf(listOf(userId)) }
    val current = stack.last()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        UserProfileContent(
            api = api,
            userId = current,
            canGoBack = stack.size > 1,
            onBack = { stack = stack.dropLast(1) },
            onOpenUser = { id -> if (id != current) stack = stack + id },
            onClose = onDismiss,
            onMessage = onMessage,
            en = en,
        )
    }
}

@Composable
private fun UserProfileContent(
    api: ArgentApi,
    userId: String,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    onClose: () -> Unit,
    onMessage: (String) -> Unit,
    en: Boolean,
) {
    val scope = rememberCoroutineScope()
    var profile by remember(userId) { mutableStateOf<SocialProfileDto?>(null) }
    var failed by remember(userId) { mutableStateOf(false) }
    var reload by remember(userId) { mutableStateOf(0) }
    var section by remember(userId) { mutableStateOf(SocialSection.BADGES) }
    var menu by remember(userId) { mutableStateOf(false) }
    var reportOpen by remember(userId) { mutableStateOf(false) }
    var blockOpen by remember(userId) { mutableStateOf(false) }
    var busy by remember(userId) { mutableStateOf(false) }

    LaunchedEffect(userId, reload) {
        runCatching { DemoCommunity.profile(userId, en) ?: api.socialProfile(userId, en) }
            .onSuccess { profile = it.forArgentAi(en); failed = false }
            .onFailure { failed = true; if (profile == null) onMessage(socialError(it, en)) }
    }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (canGoBack) TextButton(onClick = onBack) { Text("‹ " + (if (en) "Back" else "Geri"), color = Gold) }
            Box(Modifier.weight(1f))
            val p = profile
            if (p != null && !p.isMe && !isLocalOnlyUser(p.userId)) {
                Box {
                    TextButton(onClick = { menu = true }) { Text("⋯", fontSize = 20.sp, color = Muted) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(if (en) "Report user" else "Kullanıcıyı bildir") }, onClick = { menu = false; reportOpen = true })
                        DropdownMenuItem(text = { Text(if (en) "Block user" else "Kullanıcıyı engelle", color = Red) }, onClick = { menu = false; blockOpen = true })
                    }
                }
            }
            TextButton(onClick = onClose) { Text(if (en) "Close" else "Kapat", color = Muted) }
        }

        val p = profile
        if (p == null) {
            if (failed) {
                EmptyState(if (en) "Profile unavailable" else "Profil görüntülenemiyor", if (en) "This user could not be found." else "Bu kullanıcı bulunamadı.", glyph = "?")
            } else {
                LoadingSkeleton(3)
            }
            return@Column
        }

        SocialProfileHeader(p, en)

        if (isDemoUser(p.userId)) {
            Text(
                if (en) "Demo account: an example profile, not a real person. Following, reporting and blocking are disabled."
                else "Örnek hesap: gerçek bir kişi değildir, örnek profildir. Takip, bildirme ve engelleme kapalıdır.",
                color = Muted, fontSize = 11.sp,
            )
        }

        if (!p.isMe && !isLocalOnlyUser(p.userId)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (p.following) {
                    OutlinedButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            runCatching { api.unfollowUser(p.userId) }
                                .onSuccess { reload++ }
                                .onFailure { onMessage(socialError(it, en)) }
                            busy = false
                        }
                    }, modifier = Modifier.weight(1f)) { Text(if (en) "Following ✓" else "Takiptesin ✓") }
                } else {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            runCatching { api.followUser(p.userId) }
                                .onSuccess { reload++ }
                                .onFailure { onMessage(socialError(it, en)) }
                            busy = false
                        }
                    }, modifier = Modifier.weight(1f)) { Text(if (p.followsMe) (if (en) "Follow back" else "Sen de takip et") else (if (en) "Follow" else "Takip et")) }
                }
            }
        }

        SocialCountsRow(p, section, en) { section = it }

        when (section) {
            SocialSection.BADGES -> {
                AchievementsBlock(p, en)
                Text(
                    if (en) "Performance details are private and only visible to the account owner." else "Performans özeti gizlidir; yalnızca hesap sahibi görebilir.",
                    color = Muted, fontSize = 10.sp,
                )
            }
            SocialSection.POSTS -> UserPostsColumn(api, p.userId, en, onMessage)
            SocialSection.FOLLOWERS -> FollowListColumn(api, p.userId, followers = true, en = en, onOpen = onOpenUser, onMessage = onMessage)
            SocialSection.FOLLOWING -> FollowListColumn(api, p.userId, followers = false, en = en, onOpen = onOpenUser, onMessage = onMessage)
        }
    }

    if (reportOpen) {
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { reportOpen = false },
            title = { Text(if (en) "Report user" else "Kullanıcıyı bildir") },
            text = {
                OutlinedTextField(
                    reason, { reason = it.take(300) },
                    label = { Text(if (en) "What is wrong? (abuse, spam, scam)" else "Sorun nedir? (taciz, spam, dolandırıcılık)") },
                )
            },
            confirmButton = {
                TextButton(enabled = reason.trim().length >= 5, onClick = {
                    reportOpen = false
                    scope.launch {
                        runCatching { api.reportSocial("USER", userId, reason.trim()) }
                            .onSuccess { onMessage(if (en) "Thanks, your report was sent." else "Teşekkürler, bildiriminiz iletildi.") }
                            .onFailure { onMessage(socialError(it, en)) }
                    }
                }) { Text(if (en) "Send" else "Gönder") }
            },
            dismissButton = { TextButton(onClick = { reportOpen = false }) { Text(if (en) "Cancel" else "Vazgeç") } },
        )
    }
    if (blockOpen) {
        AlertDialog(
            onDismissRequest = { blockOpen = false },
            title = { Text(if (en) "Block this user?" else "Kullanıcı engellensin mi?") },
            text = {
                Text(
                    if (en) "You will no longer see each other's posts and they cannot follow you. You can unblock from the Blocked list." else "Birbirinizin gönderilerini görmezsiniz ve bu kişi seni takip edemez. Engeli \"Engellenenler\" listesinden kaldırabilirsin.",
                    color = Muted, fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    blockOpen = false
                    scope.launch {
                        runCatching { api.blockUser(userId) }
                            .onSuccess { onMessage(if (en) "User blocked" else "Kullanıcı engellendi"); onClose() }
                            .onFailure { onMessage(socialError(it, en)) }
                    }
                }) { Text(if (en) "Block" else "Engelle", color = Red) }
            },
            dismissButton = { TextButton(onClick = { blockOpen = false }) { Text(if (en) "Cancel" else "Vazgeç") } },
        )
    }
}

@Composable
internal fun SocialProfileHeader(p: SocialProfileDto, en: Boolean) {
    val color = leagueColor(p.league)
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                UserAvatar(p.userId, p.displayName, 60.dp, 26.sp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (p.isMe) "${p.displayName} (${if (en) "you" else "sen"})" else p.displayName, color = AppText, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        if (isDemoUser(p.userId)) DemoChip(en)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${if (en) "Level" else "Seviye"} ${p.level}", color = AppText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(p.league.uppercase(), color = color, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                    if (p.memberSince > 0) {
                        Text(
                            (if (en) "Member since " else "Üyelik: ") + java.text.SimpleDateFormat("MMM yyyy", java.util.Locale(if (en) "en" else "tr")).format(java.util.Date(p.memberSince)),
                            color = Muted, fontSize = 10.sp,
                        )
                    }
                }
            }
            val fraction = if (p.xpForNextLevel <= 0) 0f else (p.xpIntoLevel.toFloat() / p.xpForNextLevel).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF26303B))) {
                Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(color))
            }
            Text("${p.xp} XP", color = Muted, fontSize = 11.sp)
        }
    }
}

/** Posts / followers / following counters; tapping one opens that list. */
@Composable
internal fun SocialCountsRow(p: SocialProfileDto, selected: SocialSection?, en: Boolean, showAchievements: Boolean = true, onSelect: (SocialSection) -> Unit) {
    val items =
        listOf(
            Triple(SocialSection.POSTS, if (en) "Posts" else "Gönderi", p.posts),
            Triple(SocialSection.FOLLOWERS, if (en) "Followers" else "Takipçi", p.followers),
            Triple(SocialSection.FOLLOWING, if (en) "Following" else "Takip", p.followingCount),
        ).filter { (section, _, _) -> !(isArgentAi(p.userId) && section != SocialSection.POSTS) } // ARGENT AI: no followers / following shown
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (section, label, value) ->
            val active = selected == section
            Card(
                Modifier.weight(1f).clickable { onSelect(section) },
                colors = CardDefaults.cardColors(containerColor = if (active) Gold.copy(alpha = .16f) else Panel),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value.toString(), color = if (active) Gold else AppText, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(label, color = Muted, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
    if (showAchievements) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice(if (en) "Achievements" else "Başarılar", selected == SocialSection.BADGES) { onSelect(SocialSection.BADGES) }
        }
    }
}

/** Earned badges and contest placements; locked badges are not listed on other people's profiles. */
@Composable
internal fun AchievementsBlock(p: SocialProfileDto, en: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text((if (en) "ACHIEVEMENTS " else "BAŞARILAR ") + "${p.badges.size}/${p.badgesTotal}", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        if (p.badges.isEmpty()) {
            Text(if (en) "No badges earned yet." else "Henüz kazanılmış rozet yok.", color = Muted, fontSize = 12.sp)
        } else {
            p.badges.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { PublicBadgeTile(it, Modifier.weight(1f)) }
                    repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniStat(if (en) "Contests" else "Yarışma", p.contestsJoined.toString(), Modifier.weight(1f))
            MiniStat(if (en) "Best rank" else "En iyi sıra", p.bestContestRank?.let { "#$it" } ?: "—", Modifier.weight(1f))
        }
        if (p.contestHistory.isNotEmpty()) {
            Text(if (en) "CONTEST RESULTS" else "YARIŞMA DERECELERİ", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            p.contestHistory.forEach { h ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("#${h.rank}", color = Gold, fontWeight = FontWeight.Bold, modifier = Modifier.width(44.dp))
                        Column(Modifier.weight(1f)) {
                            Text(contestDisplayName(h.name, "NONE", en), color = AppText, fontSize = 13.sp, maxLines = 1)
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

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, color = Muted, fontSize = 10.sp)
            Text(value, color = AppText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@Composable
private fun PublicBadgeTile(badge: BadgeDto, modifier: Modifier) {
    val tier = badgeTierColor(badge.tier)
    Card(
        modifier,
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, tier.copy(alpha = .6f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BadgeMedal(badge, 48.dp)
            Text(badge.title, color = AppText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(badge.description, color = Muted, fontSize = 9.sp, maxLines = 3, lineHeight = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** Followers or following of [ownerId]. Plain column (no nested scrolling) so it can live inside any scrolling parent. */
@Composable
internal fun FollowListColumn(
    api: ArgentApi,
    ownerId: String,
    followers: Boolean,
    en: Boolean,
    onOpen: (String) -> Unit,
    onMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var users by remember(ownerId, followers) { mutableStateOf(emptyList<SocialUserDto>()) }
    var loading by remember(ownerId, followers) { mutableStateOf(true) }
    var loadingMore by remember(ownerId, followers) { mutableStateOf(false) }
    var canMore by remember(ownerId, followers) { mutableStateOf(false) }
    var menuFor by remember(ownerId, followers) { mutableStateOf<String?>(null) }
    var reportUser by remember(ownerId, followers) { mutableStateOf<SocialUserDto?>(null) }

    // The administrator's followers / following are never listed.
    if (isArgentAi(ownerId)) return

    suspend fun page(offset: Int) = if (followers) api.socialFollowers(ownerId, offset, LIST_PAGE) else api.socialFollowing(ownerId, offset, LIST_PAGE)

    LaunchedEffect(ownerId, followers) {
        loading = true
        runCatching { if (isDemoUser(ownerId)) DemoCommunity.followList(ownerId, followers) else page(0) }
            .onSuccess { users = it; canMore = it.size >= LIST_PAGE }
            .onFailure { onMessage(socialError(it, en)) }
        loading = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (followers) (if (en) "FOLLOWERS" else "TAKİPÇİLER") else (if (en) "FOLLOWING" else "TAKİP EDİLENLER"),
            color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        )
        if (loading) LoadingSkeleton(2)
        if (!loading && users.isEmpty()) {
            Text(
                if (followers) (if (en) "No followers yet." else "Henüz takipçi yok.") else (if (en) "Not following anyone yet." else "Henüz kimse takip edilmiyor."),
                color = Muted, fontSize = 12.sp,
            )
        }
        users.forEach { user ->
            Card(
                Modifier.fillMaxWidth().clickable { onOpen(user.userId) },
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UserAvatar(user.userId, user.name, 34.dp, 14.sp)
                    Column(Modifier.weight(1f)) {
                        Text(if (user.isMe) "${argentAiName(user.userId, user.name)} (${if (en) "you" else "sen"})" else argentAiName(user.userId, user.name), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text("${if (en) "Level" else "Seviye"} ${user.level} · ${user.league}", color = leagueColor(user.league), fontSize = 10.sp, maxLines = 1)
                    }
                    if (isDemoUser(user.userId)) DemoChip(en)
                    if (!user.isMe && !isLocalOnlyUser(user.userId)) {
                        val want = !user.following
                        OutlinedButton(onClick = {
                            users = users.map { if (it.userId == user.userId) it.copy(following = want) else it }
                            scope.launch {
                                runCatching { if (want) api.followUser(user.userId) else api.unfollowUser(user.userId) }
                                    .onFailure {
                                        users = users.map { u -> if (u.userId == user.userId) u.copy(following = !want) else u }
                                        onMessage(socialError(it, en))
                                    }
                            }
                        }) { Text(if (user.following) (if (en) "Following" else "Takipte") else (if (en) "Follow" else "Takip et"), fontSize = 11.sp, maxLines = 1, softWrap = false) }
                        Box {
                            TextButton(onClick = { menuFor = user.userId }) { Text("⋯", fontSize = 18.sp, color = Muted) }
                            DropdownMenu(expanded = menuFor == user.userId, onDismissRequest = { menuFor = null }) {
                                DropdownMenuItem(text = { Text(if (en) "Report user" else "Kullanıcıyı bildir") }, onClick = { menuFor = null; reportUser = user })
                            }
                        }
                    }
                }
            }
        }
        reportUser?.let { target ->
            ReportReasonDialog(
                en, if (en) "Report user" else "Kullanıcıyı bildir", target.name,
                onDismiss = { reportUser = null },
                onSend = { reason ->
                    reportUser = null
                    scope.launch {
                        runCatching { api.reportSocial("USER", target.userId, reason) }
                            .onSuccess { onMessage(if (en) "Thanks, your report was sent." else "Teşekkürler, bildiriminiz iletildi.") }
                            .onFailure { onMessage(socialError(it, en)) }
                    }
                },
            )
        }
        if (canMore && users.isNotEmpty()) {
            OutlinedButton(onClick = {
                if (loadingMore) return@OutlinedButton
                loadingMore = true
                scope.launch {
                    runCatching { page(users.size) }
                        .onSuccess { more ->
                            val known = users.map { it.userId }.toSet()
                            users = users + more.filter { it.userId !in known }
                            canMore = more.size >= LIST_PAGE
                        }
                        .onFailure { onMessage(socialError(it, en)) }
                    loadingMore = false
                }
            }, enabled = !loadingMore, modifier = Modifier.fillMaxWidth()) {
                Text(if (loadingMore) (if (en) "Loading…" else "Yükleniyor…") else (if (en) "Load more" else "Daha fazla"))
            }
        }
    }
}

/** Posts written by [ownerId] (read-only list). */
@Composable
internal fun UserPostsColumn(api: ArgentApi, ownerId: String, en: Boolean, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val lang = if (en) "en" else "tr"
    var posts by remember(ownerId) { mutableStateOf(emptyList<SocialPostDto>()) }
    var loading by remember(ownerId) { mutableStateOf(true) }
    var loadingMore by remember(ownerId) { mutableStateOf(false) }
    var canMore by remember(ownerId) { mutableStateOf(false) }
    var reportPost by remember(ownerId) { mutableStateOf<SocialPostDto?>(null) }

    LaunchedEffect(ownerId) {
        loading = true
        runCatching { if (isLocalOnlyUser(ownerId)) emptyList() else api.socialUserPosts(ownerId, null, POSTS_PAGE) }
            .onSuccess {
                val local = DemoCommunity.postsOf(ownerId, en)
                val known = it.map { p -> p.id }.toSet()
                posts = (it + local.filter { p -> p.id !in known }).sortedByDescending { p -> p.createdAt }
                canMore = it.size >= POSTS_PAGE
            }
            .onFailure { onMessage(socialError(it, en)) }
        loading = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (en) "POSTS" else "GÖNDERİLER", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        if (loading) LoadingSkeleton(2)
        if (!loading && posts.isEmpty()) Text(if (en) "No posts yet." else "Henüz gönderi yok.", color = Muted, fontSize = 12.sp)
        posts.forEach { post ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(post.body, fontSize = 13.sp)
                    post.symbol?.let { s ->
                        Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Gold.copy(alpha = .16f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                            Text("#$s", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(fmt(post.createdAt, lang), color = Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                        Text("♥ ${post.likes}", color = Muted, fontSize = 11.sp)
                        Text("💬 ${post.comments}", color = Muted, fontSize = 11.sp)
                        if (!post.mine && !isDemoPost(post.id)) TextButton(onClick = { reportPost = post }) { Text(if (en) "Report" else "Bildir", color = Muted, fontSize = 11.sp) }
                    }
                }
            }
        }
        reportPost?.let { target ->
            ReportReasonDialog(
                en, if (en) "Report post" else "Gönderiyi bildir", target.body.take(60),
                onDismiss = { reportPost = null },
                onSend = { reason ->
                    reportPost = null
                    scope.launch {
                        runCatching { api.reportSocial("POST", target.id, reason) }
                            .onSuccess { onMessage(if (en) "Thanks, your report was sent." else "Teşekkürler, bildiriminiz iletildi.") }
                            .onFailure { onMessage(socialError(it, en)) }
                    }
                },
            )
        }
        if (canMore && posts.isNotEmpty()) {
            OutlinedButton(onClick = {
                if (loadingMore) return@OutlinedButton
                loadingMore = true
                scope.launch {
                    runCatching { api.socialUserPosts(ownerId, posts.last().createdAt, POSTS_PAGE) }
                        .onSuccess { more ->
                            val known = posts.map { it.id }.toSet()
                            posts = posts + more.filter { it.id !in known }
                            canMore = more.size >= POSTS_PAGE
                        }
                        .onFailure { onMessage(socialError(it, en)) }
                    loadingMore = false
                }
            }, enabled = !loadingMore, modifier = Modifier.fillMaxWidth()) {
                Text(if (loadingMore) (if (en) "Loading…" else "Yükleniyor…") else (if (en) "Load more" else "Daha fazla"))
            }
        }
    }
}
