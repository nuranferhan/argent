package com.argent.android

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.SocialBlockedUserDto
import com.argent.client.core.MeResponse
import com.argent.client.core.SocialCommentDto
import com.argent.client.core.SocialPostDto
import com.argent.client.core.SocialReportItemDto
import com.argent.client.core.acceptSocialTerms
import com.argent.client.core.blockUser
import com.argent.client.core.blockedUsers
import com.argent.client.core.createSocialComment
import com.argent.client.core.createSocialPost
import com.argent.client.core.deleteSocialComment
import com.argent.client.core.deleteSocialPost
import com.argent.client.core.followUser
import com.argent.client.core.likeSocialPost
import com.argent.client.core.me
import com.argent.client.core.reportSocial
import com.argent.client.core.resolveSocialReport
import com.argent.client.core.socialComments
import com.argent.client.core.socialFeed
import com.argent.client.core.socialPostLikes
import com.argent.client.core.SocialUserDto
import com.argent.client.core.socialReports
import com.argent.client.core.socialTerms
import com.argent.client.core.unblockUser
import com.argent.client.core.unfollowUser
import com.argent.client.core.unlikeSocialPost
import kotlinx.coroutines.launch

/** Name of the social tab. Change this single value to rename the feature in the UI. */
internal const val ARGENT_SOCIAL_TITLE = "Sosyal"
internal const val ARGENT_SOCIAL_TITLE_EN = "Social"

private const val FEED_PAGE = 20
private const val POST_LIMIT = 500
private const val COMMENT_LIMIT = 300

private enum class FeedMode { NEW, FOLLOWING, POPULAR, BLOCKED, REPORTS }

private data class ReportTarget(val kind: String, val id: String, val label: String)

private val socialErrorsTr =
    mapOf(
        "Write something first." to "Önce bir şey yaz.",
        "Links and promotional addresses are not allowed." to "Link ve reklam adresleri paylaşılamaz.",
        "Photo uploads are not available yet." to "Fotoğraf yükleme henüz kullanılamıyor.",
        "Invalid symbol." to "Geçersiz sembol.",
        "Accept the community rules before posting." to "Paylaşmadan önce topluluk kurallarını kabul etmelisin.",
        "Accept the community rules before commenting." to "Yorum yapmadan önce topluluk kurallarını kabul etmelisin.",
        "You are posting too fast. Please wait a little." to "Çok hızlı paylaşıyorsun. Biraz bekle.",
        "You are commenting too fast. Please wait a little." to "Çok hızlı yorum yapıyorsun. Biraz bekle.",
        "You already posted this." to "Bunu zaten paylaştın.",
        "Post not found." to "Gönderi bulunamadı.",
        "Comment not found." to "Yorum bulunamadı.",
        "Content not found." to "İçerik bulunamadı.",
        "User not found." to "Kullanıcı bulunamadı.",
        "You cannot interact with this user." to "Bu kullanıcıyla etkileşime giremezsin.",
        "You cannot follow this user." to "Bu kullanıcıyı takip edemezsin.",
        "You cannot follow yourself." to "Kendini takip edemezsin.",
        "You cannot block yourself." to "Kendini engelleyemezsin.",
        "You cannot report your own content." to "Kendi içeriğini bildiremezsin.",
        "You can only delete your own posts." to "Yalnızca kendi gönderilerini silebilirsin.",
        "You can only delete your own comments." to "Yalnızca kendi yorumlarını silebilirsin.",
        "Describe the problem in 5–300 characters." to "Sorunu 5–300 karakterle anlat.",
        "Administrator access required." to "Yönetici yetkisi gerekir.",
        "Report not found." to "Şikayet bulunamadı.",
    )

internal fun socialError(e: Throwable, en: Boolean): String {
    val raw = userMessage(e, en)
    if (en) return raw
    socialErrorsTr[raw]?.let { return it }
    Regex("Keep it within (\\d+) characters\\.").matchEntire(raw)?.let { return "En fazla ${it.groupValues[1]} karakter yaz." }
    return raw
}

/** The social feed: posts, likes, comments, follows, blocking and reporting. Tapping a name opens that user's profile. */
@Composable
internal fun ArgentAiFeed(api: ArgentApi, isAdmin: Boolean, onMessage: (String) -> Unit, onOpenProfile: (String) -> Unit = {}) {
    val en = LocalUiLanguage.current == "en"
    val lang = if (en) "en" else "tr"
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var mode by remember { mutableStateOf(FeedMode.NEW) }
    var symbolFilter by remember { mutableStateOf<String?>(null) }
    var posts by remember { mutableStateOf(emptyList<SocialPostDto>()) }
    var blocked by remember { mutableStateOf(emptyList<SocialBlockedUserDto>()) }
    var reports by remember { mutableStateOf(emptyList<SocialReportItemDto>()) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var canLoadMore by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableStateOf(0) }
    var termsAccepted by remember { mutableStateOf<Boolean?>(null) }
    var pendingAfterTerms by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showRules by remember { mutableStateOf(false) }
    var showCompose by remember { mutableStateOf(false) }
    var commentsFor by remember { mutableStateOf<SocialPostDto?>(null) }
    var reportTarget by remember { mutableStateOf<ReportTarget?>(null) }
    var blockTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var likersFor by remember { mutableStateOf<SocialPostDto?>(null) }

    LaunchedEffect(Unit) {
        runCatching { api.socialTerms() }.onSuccess { termsAccepted = it.accepted }
    }
    LaunchedEffect(mode, symbolFilter, refreshKey) {
        loading = true
        // The player's own likes/comments on the example posts are stored per user on the device.
        if (!DemoInteractions.isLoaded) runCatching { api.me() }.onSuccess { DemoInteractions.load(context, it.userId) }
        runCatching {
            when (mode) {
                FeedMode.NEW, FeedMode.FOLLOWING, FeedMode.POPULAR -> {
                    val page =
                        api.socialFeed(
                            scope = if (mode == FeedMode.FOLLOWING) "following" else "all",
                            sort = if (mode == FeedMode.POPULAR) "popular" else "new",
                            symbol = symbolFilter,
                            limit = FEED_PAGE,
                        )
                    posts = if (mode == FeedMode.FOLLOWING) page else DemoCommunity.mergeFeed(page, mode == FeedMode.POPULAR, symbolFilter, en)
                    canLoadMore = page.size >= FEED_PAGE
                }
                FeedMode.BLOCKED -> blocked = api.blockedUsers()
                FeedMode.REPORTS -> reports = api.socialReports()
            }
        }.onFailure { onMessage(socialError(it, en)) }
        loading = false
    }

    fun requireTerms(action: () -> Unit) {
        if (termsAccepted == true) {
            action()
        } else {
            pendingAfterTerms = action
            showRules = true
        }
    }

    fun loadMore() {
        if (loadingMore || posts.isEmpty()) return
        loadingMore = true
        scope.launch {
            runCatching {
                api.socialFeed(
                    scope = if (mode == FeedMode.FOLLOWING) "following" else "all",
                    sort = if (mode == FeedMode.POPULAR) "popular" else "new",
                    symbol = symbolFilter,
                    before = if (mode == FeedMode.POPULAR) null else posts.last().createdAt,
                    offset = if (mode == FeedMode.POPULAR) posts.size else 0,
                    limit = FEED_PAGE,
                )
            }.onSuccess { more ->
                val known = posts.map { it.id }.toSet()
                posts = posts + more.filter { it.id !in known }
                canLoadMore = more.size >= FEED_PAGE
            }.onFailure { onMessage(socialError(it, en)) }
            loadingMore = false
        }
    }

    fun toggleLike(post: SocialPostDto) {
        if (isDemoPost(post.id)) {
            // Example posts live on the device only, so the like is kept on the device too.
            val want = DemoInteractions.toggleLike(context, post.id)
            posts = posts.map { if (it.id == post.id) it.copy(liked = want, likes = (it.likes + if (want) 1 else -1).coerceAtLeast(0)) else it }
            return
        }
        val want = !post.liked
        posts = posts.map { if (it.id == post.id) it.copy(liked = want, likes = (it.likes + if (want) 1 else -1).coerceAtLeast(0)) else it }
        scope.launch {
            runCatching { if (want) api.likeSocialPost(post.id) else api.unlikeSocialPost(post.id) }
                .onSuccess { r -> posts = posts.map { if (it.id == post.id) it.copy(liked = r.liked, likes = r.likes) else it } }
                .onFailure {
                    posts = posts.map { if (it.id == post.id) post else it }
                    onMessage(socialError(it, en))
                }
        }
    }

    fun toggleFollow(post: SocialPostDto) {
        val want = !post.following
        posts = posts.map { if (it.authorId == post.authorId) it.copy(following = want) else it }
        scope.launch {
            runCatching { if (want) api.followUser(post.authorId) else api.unfollowUser(post.authorId) }
                .onSuccess {
                    onMessage(
                        if (want) (if (en) "Following ${post.author}" else "${post.author} takip ediliyor")
                        else (if (en) "Unfollowed ${post.author}" else "${post.author} takipten çıkarıldı"),
                    )
                }
                .onFailure {
                    posts = posts.map { p -> if (p.authorId == post.authorId) p.copy(following = !want) else p }
                    onMessage(socialError(it, en))
                }
        }
    }

    fun deletePost(post: SocialPostDto) {
        scope.launch {
            runCatching { api.deleteSocialPost(post.id) }
                .onSuccess {
                    posts = posts.filter { it.id != post.id }
                    onMessage(if (en) "Post deleted" else "Gönderi silindi")
                }
                .onFailure { onMessage(socialError(it, en)) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 10.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // The filter chips scroll together with the posts (they are not pinned to the top).
                item(key = "filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Choice(if (en) "Latest" else "Güncel", mode == FeedMode.NEW) { if (mode != FeedMode.NEW) { posts = emptyList(); mode = FeedMode.NEW } } }
                item { Choice(if (en) "Following" else "Takip ettiklerim", mode == FeedMode.FOLLOWING) { if (mode != FeedMode.FOLLOWING) { posts = emptyList(); mode = FeedMode.FOLLOWING } } }
                item { Choice(if (en) "Popular" else "Popüler", mode == FeedMode.POPULAR) { if (mode != FeedMode.POPULAR) { posts = emptyList(); mode = FeedMode.POPULAR } } }
                item { Choice(if (en) "Blocked" else "Engellenenler", mode == FeedMode.BLOCKED) { mode = FeedMode.BLOCKED } }
                // Reports moved to the admin-only "Reports" tab of the Community page (CommunityReportsScreen.kt).
                item { Choice("↻", false) { refreshKey++ } }
            }
                }
                symbolFilter?.let { s ->
                    item(key = "symbolFilter") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text((if (en) "Showing posts about " else "Gösterilen etiket: ") + "#" + s, color = Gold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { symbolFilter = null; posts = emptyList() }) { Text(if (en) "Clear" else "Temizle", fontSize = 12.sp) }
                        }
                    }
                }
                when (mode) {
                    FeedMode.BLOCKED -> {
                        if (loading) item { LoadingSkeleton(2) }
                        if (!loading && blocked.isEmpty()) item {
                            EmptyState(if (en) "No blocked users" else "Engellediğin kullanıcı yok", if (en) "Blocked users cannot follow you and you will not see their posts." else "Engellenen kişi seni takip edemez, gönderilerini de görmezsin.", glyph = "🚫")
                        }
                        items(blocked, key = { it.userId }) { user ->
                            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(user.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1)
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            runCatching { api.unblockUser(user.userId) }
                                                .onSuccess { blocked = blocked.filter { it.userId != user.userId }; onMessage(if (en) "Unblocked" else "Engel kaldırıldı") }
                                                .onFailure { onMessage(socialError(it, en)) }
                                        }
                                    }) { Text(if (en) "Unblock" else "Engeli kaldır", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                    FeedMode.REPORTS -> {
                        if (loading) item { LoadingSkeleton(2) }
                        if (!loading && reports.isEmpty()) item { EmptyState(if (en) "No reports" else "Şikayet yok", null, glyph = "✓") }
                        items(reports, key = { it.id }) { report ->
                            ReportCard(report, en, lang, onResolve = { action ->
                                scope.launch {
                                    runCatching { api.resolveSocialReport(report.id, action) }
                                        .onSuccess { refreshKey++; onMessage(if (en) "Done" else "Tamamlandı") }
                                        .onFailure { onMessage(socialError(it, en)) }
                                }
                            })
                        }
                    }
                    else -> {
                        if (loading && posts.isEmpty()) item { LoadingSkeleton(3) }
                        if (!loading && posts.isEmpty()) item {
                            EmptyState(
                                if (mode == FeedMode.FOLLOWING) (if (en) "Nothing here yet" else "Henüz gönderi yok") else (if (en) "No posts yet" else "Henüz paylaşım yok"),
                                if (mode == FeedMode.FOLLOWING) (if (en) "Follow people from the latest feed to see their posts here." else "Güncel akıştan birilerini takip et, gönderileri burada görünsün.") else (if (en) "Be the first to share something." else "İlk paylaşımı sen yap."),
                                glyph = "✎",
                            )
                        }
                        items(posts, key = { it.id }) { post ->
                            PostCard(
                                post, en, lang, isAdmin,
                                onLike = { toggleLike(post) },
                                onLikers = { likersFor = post },
                                onComments = { commentsFor = post },
                                onSymbol = { s -> posts = emptyList(); symbolFilter = s },
                                onOpenProfile = { onOpenProfile(post.authorId) },
                                onFollow = { toggleFollow(post) },
                                onReport = { reportTarget = ReportTarget("POST", post.id, post.body.take(60)) },
                                onBlock = { blockTarget = post.authorId to post.author },
                                onDelete = { deletePost(post) },
                            )
                        }
                        if (canLoadMore && posts.isNotEmpty()) item(key = "more") {
                            OutlinedButton(onClick = { loadMore() }, enabled = !loadingMore, modifier = Modifier.fillMaxWidth()) {
                                Text(if (loadingMore) (if (en) "Loading…" else "Yükleniyor…") else (if (en) "Load more" else "Daha fazla"))
                            }
                        }
                    }
                }
            }
        }
        if (mode == FeedMode.NEW || mode == FeedMode.FOLLOWING || mode == FeedMode.POPULAR) {
            FloatingActionButton(
                onClick = { requireTerms { showCompose = true } },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                containerColor = Gold,
            ) { Text(if (en) "+ Post" else "+ Paylaş", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
    }

    if (showRules) {
        RulesDialog(
            en,
            onAccept = {
                scope.launch {
                    runCatching { api.acceptSocialTerms() }
                        .onSuccess {
                            termsAccepted = true
                            showRules = false
                            val next = pendingAfterTerms
                            pendingAfterTerms = null
                            next?.invoke()
                        }
                        .onFailure { onMessage(socialError(it, en)) }
                }
            },
            onDismiss = { showRules = false; pendingAfterTerms = null },
        )
    }
    if (showCompose) {
        ComposeDialog(
            api, en, symbolFilter,
            onDismiss = { showCompose = false },
            onPosted = { created ->
                showCompose = false
                if (mode != FeedMode.POPULAR && (symbolFilter == null || symbolFilter == created.symbol)) posts = listOf(created) + posts
                onMessage(if (en) "Posted" else "Paylaşıldı")
            },
            onMessage = onMessage,
        )
    }
    likersFor?.let { post ->
        LikersSheet(api, post, en, onClose = { likersFor = null }, onOpenProfile = { id -> likersFor = null; onOpenProfile(id) }, onMessage = onMessage)
    }
    commentsFor?.let { post ->
        CommentsSheet(
            api, post, isAdmin, en, lang,
            requireTerms = { action -> requireTerms(action) },
            onClose = { commentsFor = null },
            onCountChange = { delta -> posts = posts.map { if (it.id == post.id) it.copy(comments = (it.comments + delta).coerceAtLeast(0)) else it } },
            onReport = { kind, id, label -> reportTarget = ReportTarget(kind, id, label) },
            onBlock = { userId, name -> blockTarget = userId to name },
            onOpenProfile = { id -> commentsFor = null; onOpenProfile(id) },
            onMessage = onMessage,
        )
    }
    reportTarget?.let { target ->
        var reason by remember(target.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text(if (en) "Report" else "Bildir") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.label, color = Muted, fontSize = 12.sp, maxLines = 2)
                    OutlinedTextField(
                        reason, { reason = it.take(300) },
                        label = { Text(if (en) "What is wrong? (abuse, spam, misleading, scam)" else "Sorun nedir? (taciz, spam, yanıltıcı, dolandırıcılık)") },
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = reason.trim().length >= 5, onClick = {
                    reportTarget = null
                    scope.launch {
                        runCatching { api.reportSocial(target.kind, target.id, reason.trim()) }
                            .onSuccess { onMessage(if (en) "Thanks, your report was sent." else "Teşekkürler, bildiriminiz iletildi.") }
                            .onFailure { onMessage(socialError(it, en)) }
                    }
                }) { Text(if (en) "Send" else "Gönder") }
            },
            dismissButton = { TextButton(onClick = { reportTarget = null }) { Text(if (en) "Cancel" else "Vazgeç") } },
        )
    }
    blockTarget?.let { (userId, name) ->
        AlertDialog(
            onDismissRequest = { blockTarget = null },
            title = { Text(if (en) "Block $name?" else "$name engellensin mi?") },
            text = {
                Text(
                    if (en) "They will not be able to follow you or interact with your posts, and you will no longer see their posts or comments. You can unblock them any time from the Blocked tab." else "Bu kişi seni takip edemez, gönderilerinle etkileşime giremez; sen de onun gönderi ve yorumlarını görmezsin. Engeli istediğin zaman \"Engellenenler\" sekmesinden kaldırabilirsin.",
                    color = Muted, fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    blockTarget = null
                    scope.launch {
                        runCatching { api.blockUser(userId) }
                            .onSuccess {
                                posts = posts.filter { it.authorId != userId }
                                if (commentsFor?.authorId == userId) commentsFor = null
                                onMessage(if (en) "User blocked" else "Kullanıcı engellendi")
                            }
                            .onFailure { onMessage(socialError(it, en)) }
                    }
                }) { Text(if (en) "Block" else "Engelle", color = Red) }
            },
            dismissButton = { TextButton(onClick = { blockTarget = null }) { Text(if (en) "Cancel" else "Vazgeç") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PostCard(
    post: SocialPostDto,
    en: Boolean,
    lang: String,
    isAdmin: Boolean,
    onLike: () -> Unit,
    onLikers: () -> Unit,
    onComments: () -> Unit,
    onSymbol: (String) -> Unit,
    onOpenProfile: () -> Unit,
    onFollow: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                UserAvatar(post.authorId, post.author, 34.dp, 14.sp, Modifier.clickable { onOpenProfile() })
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (post.mine) "${argentAiName(post.authorId, post.author)} (${if (en) "you" else "sen"})" else argentAiName(post.authorId, post.author), fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.clickable { onOpenProfile() })
                        if (isDemoUser(post.authorId)) DemoChip(en)
                    }
                    Text(fmt(post.createdAt, lang), color = Muted, fontSize = 10.sp, maxLines = 1)
                }
                if (!post.mine && post.following) Text(if (en) "Following" else "Takipte", color = Green, fontSize = 10.sp)
                if (!isDemoPost(post.id)) Box {
                    TextButton(onClick = { menu = true }) { Text("⋯", fontSize = 18.sp, color = Muted) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (!post.mine) {
                            DropdownMenuItem(
                                text = { Text(if (post.following) (if (en) "Unfollow" else "Takibi bırak") else (if (en) "Follow" else "Takip et")) },
                                onClick = { menu = false; onFollow() },
                            )
                            DropdownMenuItem(text = { Text(if (en) "Report post" else "Gönderiyi bildir") }, onClick = { menu = false; onReport() })
                            DropdownMenuItem(text = { Text(if (en) "Block user" else "Kullanıcıyı engelle", color = Red) }, onClick = { menu = false; onBlock() })
                        }
                        if (post.mine || isAdmin) {
                            DropdownMenuItem(text = { Text(if (en) "Delete" else "Sil", color = Red) }, onClick = { menu = false; confirmDelete = true })
                        }
                    }
                }
            }
            Text(post.body, fontSize = 14.sp)
            post.symbol?.let { s ->
                Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Gold.copy(alpha = .16f)).clickable { onSymbol(s) }.padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text("#$s", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            // Space reserved for photos: nothing is drawn while the list is empty (it always is for now).
            if (post.photos.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    post.photos.take(3).forEach { _ ->
                        Box(Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(Line), contentAlignment = Alignment.Center) { Text("📷") }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // Tap = like / unlike, long-press = see who liked this post.
                Box(
                    Modifier.clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onLike, onLongClick = { if (post.likes > 0) onLikers() }).padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text((if (post.liked) "♥ " else "♡ ") + post.likes, color = if (post.liked) Red else Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = onComments) { Text("💬 ${post.comments}", color = Muted, fontSize = 13.sp) }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (en) "Delete this post?" else "Gönderi silinsin mi?") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(if (en) "Delete" else "Sil", color = Red) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(if (en) "Cancel" else "Vazgeç") } },
        )
    }
}

@Composable
private fun ReportCard(report: SocialReportItemDto, en: Boolean, lang: String, onResolve: (String) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${report.kind} · ${report.author}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text(report.status, color = if (report.status == "OPEN") Gold else Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            if (report.excerpt.isNotBlank()) Text(report.excerpt, fontSize = 13.sp, maxLines = 4)
            Text((if (en) "Reason: " else "Neden: ") + report.reason, color = Muted, fontSize = 12.sp)
            Text(fmt(report.createdAt, lang), color = Muted, fontSize = 10.sp)
            if (report.status == "OPEN") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onResolve("DELETE_CONTENT") }) { Text(if (en) "Remove content" else "İçeriği kaldır", fontSize = 12.sp) }
                    OutlinedButton(onClick = { onResolve("DISMISS") }) { Text(if (en) "Dismiss" else "Reddet", fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun RulesDialog(en: Boolean, onAccept: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (en) "Community rules" else "Topluluk kuralları") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val rules =
                    if (en) {
                        listOf(
                            "Be respectful. No harassment, hate speech, threats or sexual content.",
                            "Posts are not investment advice. This app only simulates trading with virtual money.",
                            "No links, ads, promotions, spam or scams. Do not share personal data.",
                            "You can report any post, comment or user and block users. Administrators may remove content that breaks these rules.",
                            "If you delete your account, your posts and comments are deleted as well.",
                        )
                    } else {
                        listOf(
                            "Saygılı ol. Taciz, nefret söylemi, tehdit ve müstehcen içerik yasaktır.",
                            "Paylaşımlar yatırım tavsiyesi değildir. Uygulama yalnızca sanal parayla işlem simülasyonu sunar.",
                            "Link, reklam, tanıtım, spam ve dolandırıcılık yasaktır. Kişisel verilerini paylaşma.",
                            "Her gönderiyi, yorumu ve kullanıcıyı bildirebilir, kullanıcıları engelleyebilirsin. Yöneticiler kurallara aykırı içeriği kaldırabilir.",
                            "Hesabını silersen gönderi ve yorumların da silinir.",
                        )
                    }
                rules.forEach { Text("• $it", fontSize = 13.sp) }
            }
        },
        confirmButton = { Button(onClick = onAccept) { Text(if (en) "I agree" else "Kabul ediyorum") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (en) "Cancel" else "Vazgeç") } },
    )
}

@Composable
private fun ComposeDialog(
    api: ArgentApi,
    en: Boolean,
    presetSymbol: String?,
    onDismiss: () -> Unit,
    onPosted: (SocialPostDto) -> Unit,
    onMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var body by remember { mutableStateOf("") }
    var symbol by remember { mutableStateOf(presetSymbol.orEmpty()) }
    var sending by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text(if (en) "New post" else "Yeni paylaşım") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    body, { body = it.take(POST_LIMIT) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (en) "What's on your mind?" else "Ne düşünüyorsun?") },
                    minLines = 3, maxLines = 6,
                )
                Text("${body.length}/$POST_LIMIT", color = Muted, fontSize = 10.sp)
                OutlinedTextField(
                    symbol, { symbol = it.uppercase().filter { ch -> ch in 'A'..'Z' || ch in '0'..'9' || ch == '.' || ch == '-' }.take(15) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(if (en) "Tag a stock or coin (optional, e.g. BTC)" else "Hisse/coin etiketle (isteğe bağlı, örn. BTC)") },
                )
                Text(
                    if (en) "No links or ads. Not investment advice." else "Link ve reklam yok. Yatırım tavsiyesi değildir.",
                    color = Muted, fontSize = 10.sp,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = body.trim().isNotEmpty() && !sending, onClick = {
                sending = true
                // "#BTC" (or the older "$BTC") written inside the text also works as a tag when the tag field is empty.
                val tag = symbol.ifBlank { Regex("[#\\$]([A-Za-z0-9][A-Za-z0-9.\\-]{0,14})").find(body)?.groupValues?.get(1)?.trimEnd('.', '-')?.uppercase().orEmpty() }
                scope.launch {
                    runCatching { api.createSocialPost(body.trim(), tag.ifBlank { null }) }
                        .onSuccess { onPosted(it) }
                        .onFailure { onMessage(socialError(it, en)); sending = false }
                }
            }) { Text(if (sending) (if (en) "Posting…" else "Paylaşılıyor…") else (if (en) "Post" else "Paylaş")) }
        },
        dismissButton = { TextButton(enabled = !sending, onClick = onDismiss) { Text(if (en) "Cancel" else "Vazgeç") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentsSheet(
    api: ArgentApi,
    post: SocialPostDto,
    isAdmin: Boolean,
    en: Boolean,
    lang: String,
    requireTerms: (() -> Unit) -> Unit,
    onClose: () -> Unit,
    onCountChange: (Int) -> Unit,
    onReport: (String, String, String) -> Unit,
    onBlock: (String, String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var meUser by remember { mutableStateOf<MeResponse?>(null) }
    var comments by remember(post.id) { mutableStateOf(emptyList<SocialCommentDto>()) }
    var loading by remember(post.id) { mutableStateOf(true) }
    var text by remember(post.id) { mutableStateOf("") }
    var sending by remember(post.id) { mutableStateOf(false) }

    LaunchedEffect(post.id) {
        if (isDemoPost(post.id)) {
            runCatching { api.me() }.onSuccess { meUser = it; DemoInteractions.load(context, it.userId) }
            comments = DemoCommunity.commentsOf(post.id, en) + DemoInteractions.commentsFor(post.id)
        } else {
            runCatching { api.socialComments(post.id) }
                .onSuccess { comments = it }
                .onFailure { onMessage(socialError(it, en)) }
        }
        loading = false
    }

    fun send() {
        val body = text.trim()
        if (body.isEmpty() || sending) return
        if (isDemoPost(post.id)) {
            // Example accounts cannot answer, but the comment is kept on the device like any other reaction.
            requireTerms {
                comments = comments + DemoInteractions.addComment(context, post.id, body, meUser)
                text = ""
                onCountChange(1)
            }
            return
        }
        requireTerms {
            sending = true
            scope.launch {
                runCatching { api.createSocialComment(post.id, body) }
                    .onSuccess { created -> comments = comments + created; text = ""; onCountChange(1) }
                    .onFailure { onMessage(socialError(it, en)) }
                sending = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (en) "Comments" else "Yorumlar", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(post.body, color = Muted, fontSize = 12.sp, maxLines = 3)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) item { LoadingSkeleton(2) }
                if (!loading && comments.isEmpty()) item { Text(if (en) "No comments yet. Start the conversation." else "Henüz yorum yok. Sohbeti sen başlat.", color = Muted, fontSize = 12.sp) }
                items(comments, key = { it.id }) { c ->
                    var menu by remember { mutableStateOf(false) }
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(if (c.mine) "${argentAiName(c.authorId, c.author)} (${if (en) "you" else "sen"})" else argentAiName(c.authorId, c.author), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.clickable { onOpenProfile(c.authorId) }, maxLines = 1)
                                    if (isDemoUser(c.authorId)) DemoChip(en)
                                }
                                Text(fmt(c.createdAt, lang), color = Muted, fontSize = 10.sp)
                                if (!isDemoComment(c.id) || DemoInteractions.isMine(c.id)) Box {
                                    TextButton(onClick = { menu = true }) { Text("⋯", color = Muted) }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        if (!c.mine) {
                                            DropdownMenuItem(text = { Text(if (en) "Report comment" else "Yorumu bildir") }, onClick = { menu = false; onReport("COMMENT", c.id, c.body.take(60)) })
                                            DropdownMenuItem(text = { Text(if (en) "Block user" else "Kullanıcıyı engelle", color = Red) }, onClick = { menu = false; onBlock(c.authorId, c.author) })
                                        }
                                        if (c.mine || isAdmin) {
                                            DropdownMenuItem(
                                                text = { Text(if (en) "Delete" else "Sil", color = Red) },
                                                onClick = {
                                                    menu = false
                                                    if (DemoInteractions.isMine(c.id)) {
                                                        DemoInteractions.deleteComment(context, c.id)
                                                        comments = comments.filter { it.id != c.id }
                                                        onCountChange(-1)
                                                    } else {
                                                        scope.launch {
                                                            runCatching { api.deleteSocialComment(c.id) }
                                                                .onSuccess { comments = comments.filter { it.id != c.id }; onCountChange(-1) }
                                                                .onFailure { onMessage(socialError(it, en)) }
                                                        }
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            Text(c.body, fontSize = 13.sp)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    text, { text = it.take(COMMENT_LIMIT) },
                    modifier = Modifier.weight(1f),
                    label = { Text(if (en) "Write a comment" else "Yorum yaz") },
                    maxLines = 3,
                )
                Button(enabled = text.trim().isNotEmpty() && !sending, onClick = { send() }) { Text(if (en) "Send" else "Gönder") }
            }
        }
    }
}

/** People who liked [post] (opened by long-pressing the like button). Tapping a name opens that profile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LikersSheet(api: ArgentApi, post: SocialPostDto, en: Boolean, onClose: () -> Unit, onOpenProfile: (String) -> Unit, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var users by remember(post.id) { mutableStateOf(emptyList<SocialUserDto>()) }
    var loading by remember(post.id) { mutableStateOf(true) }
    var loadingMore by remember(post.id) { mutableStateOf(false) }
    var canMore by remember(post.id) { mutableStateOf(false) }
    var failed by remember(post.id) { mutableStateOf(false) }

    LaunchedEffect(post.id) {
        if (isDemoPost(post.id)) {
            users = DemoCommunity.likersOf(post.id)
        } else {
            runCatching { api.socialPostLikes(post.id, 0, FEED_PAGE + 10) }
                .onSuccess { users = it; canMore = it.size >= FEED_PAGE + 10 }
                .onFailure { failed = true; onMessage(socialError(it, en)) }
        }
        loading = false
    }

    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text((if (en) "Liked by " else "Beğenenler ") + "(${post.likes})", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) item { LoadingSkeleton(3) }
                if (!loading && users.isEmpty()) item {
                    Text(
                        if (failed) (if (en) "The list could not be loaded." else "Liste yüklenemedi.") else (if (en) "No likes yet." else "Henüz beğeni yok."),
                        color = Muted, fontSize = 12.sp,
                    )
                }
                items(users, key = { it.userId }) { u ->
                    Card(Modifier.fillMaxWidth().clickable { onOpenProfile(u.userId) }, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            UserAvatar(u.userId, u.name, 34.dp, 14.sp)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(if (u.isMe) "${argentAiName(u.userId, u.name)} (${if (en) "you" else "sen"})" else argentAiName(u.userId, u.name), fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    if (isDemoUser(u.userId)) DemoChip(en)
                                }
                            }
                        }
                    }
                }
                if (canMore && users.isNotEmpty()) item(key = "more") {
                    OutlinedButton(enabled = !loadingMore, modifier = Modifier.fillMaxWidth(), onClick = {
                        loadingMore = true
                        scope.launch {
                            runCatching { api.socialPostLikes(post.id, users.size, FEED_PAGE + 10) }
                                .onSuccess { more ->
                                    val known = users.map { it.userId }.toSet()
                                    users = users + more.filter { it.userId !in known }
                                    canMore = more.size >= FEED_PAGE + 10
                                }
                                .onFailure { onMessage(socialError(it, en)) }
                            loadingMore = false
                        }
                    }) { Text(if (loadingMore) (if (en) "Loading…" else "Yükleniyor…") else (if (en) "Load more" else "Daha fazla")) }
                }
            }
        }
    }
}
