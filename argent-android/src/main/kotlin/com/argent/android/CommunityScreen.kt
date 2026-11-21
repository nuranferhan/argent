package com.argent.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.ContestDto
import com.argent.client.core.ContestEntryDto
import com.argent.client.core.ContestLeaderboardDto
import com.argent.client.core.MeResponse
import com.argent.client.core.contestLeaderboard
import com.argent.client.core.contestReports
import com.argent.client.core.contests
import com.argent.client.core.createContest
import com.argent.client.core.deleteContest
import com.argent.client.core.reportContest
import com.argent.client.core.joinContest
import com.argent.client.core.joinContestWithCode
import com.argent.client.core.joinPrivateContest
import com.argent.client.core.me
import com.argent.client.core.socialReports
import kotlinx.coroutines.launch

private enum class CommunityTab { SOCIAL, CONTESTS, LEADERBOARD, REPORTS }

private enum class ContestFilter { ALL, SOON, LIVE, ENDED }

private enum class ContestPhase { SOON, LIVE, ENDED }

private fun ContestDto.phase(now: Long): ContestPhase = when {
    now < startsAt -> ContestPhase.SOON
    now >= endsAt -> ContestPhase.ENDED
    else -> ContestPhase.LIVE
}

/** The contest the leaderboard opens on: a live one the player joined, any live one, the next upcoming, else the latest. */
private fun defaultContestId(contests: List<ContestDto>, now: Long): String? =
    contests.firstOrNull { it.joined && it.phase(now) == ContestPhase.LIVE }?.id
        ?: contests.firstOrNull { it.phase(now) == ContestPhase.LIVE }?.id
        ?: contests.filter { it.phase(now) == ContestPhase.SOON }.minByOrNull { it.startsAt }?.id
        ?: contests.maxByOrNull { it.endsAt }?.id

@Composable
internal fun CommunityPage(api: ArgentApi, onMessage: (String) -> Unit) {
    val en = LocalUiLanguage.current == "en"
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(CommunityTab.SOCIAL) }
    var contests by remember { mutableStateOf(emptyList<ContestDto>()) }
    var loading by remember { mutableStateOf(true) }
    var inviteCode by remember { mutableStateOf("") }
    var selectedContestId by remember { mutableStateOf<String?>(null) }
    var board by remember { mutableStateOf<ContestLeaderboardDto?>(null) }
    var boardLoading by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var isAdmin by remember { mutableStateOf(false) }
    var meUser by remember { mutableStateOf<MeResponse?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(ContestFilter.ALL) }
    var reportTarget by remember { mutableStateOf<ContestDto?>(null) }
    var profileUserId by remember { mutableStateOf<String?>(null) }
    var openReports by remember { mutableStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun share(text: String) {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, text) }
        context.startActivity(android.content.Intent.createChooser(send, null))
    }

    suspend fun reload() {
        contests = api.contests()
        if (selectedContestId == null || contests.none { it.id == selectedContestId }) selectedContestId = defaultContestId(contests, System.currentTimeMillis())
    }
    LaunchedEffect(Unit) {
        runCatching { reload() }.onFailure { onMessage(userMessage(it, en)) }
        loading = false
    }
    LaunchedEffect(Unit) {
        runCatching { api.me() }.onSuccess { isAdmin = it.role == "ADMIN"; meUser = it }
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    // Admins see how many user reports are waiting on the "Reports" tab; the count is refreshed every minute.
    LaunchedEffect(isAdmin) {
        while (isAdmin) {
            val social = runCatching { api.socialReports().count { it.status == "OPEN" } }.getOrNull()
            val contest = runCatching { api.contestReports().count { it.status == "OPEN" } }.getOrNull()
            if (social != null) openReports = social + (contest ?: 0)
            kotlinx.coroutines.delay(60_000)
        }
    }
    LaunchedEffect(selectedContestId, tab) {
        val id = selectedContestId
        if (tab == CommunityTab.LEADERBOARD && id != null) {
            boardLoading = true
            var first = true
            while (true) {
                runCatching { api.contestLeaderboard(id) }
                    .onSuccess {
                        val who = meUser ?: runCatching { api.me() }.getOrNull()?.also { meUser = it }
                        board = DemoCommunity.adjust(it, System.currentTimeMillis(), who)
                    }
                    .onFailure { if (first) onMessage(userMessage(it, en)) }
                boardLoading = false
                first = false
                if (board?.finalized == true) break
                kotlinx.coroutines.delay(20_000)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = Ink) {
                Tab(selected = tab == CommunityTab.SOCIAL, onClick = { tab = CommunityTab.SOCIAL }, text = { Text(if (en) ARGENT_SOCIAL_TITLE_EN else ARGENT_SOCIAL_TITLE, fontSize = 12.sp) })
                Tab(selected = tab == CommunityTab.CONTESTS, onClick = { tab = CommunityTab.CONTESTS }, text = { Text(if (en) "Contests" else "Yarışmalar", fontSize = 12.sp) })
                Tab(selected = tab == CommunityTab.LEADERBOARD, onClick = { tab = CommunityTab.LEADERBOARD }, text = { Text(if (en) "Leaderboard" else "Sıralama", fontSize = 12.sp) })
                if (isAdmin) {
                    Tab(
                        selected = tab == CommunityTab.REPORTS,
                        onClick = { tab = CommunityTab.REPORTS },
                        text = { Text((if (en) "Reports" else "Şikayetler") + if (openReports > 0) " ($openReports)" else "", fontSize = 12.sp) },
                    )
                }
            }
            when (tab) {
                CommunityTab.SOCIAL -> ArgentAiFeed(api, isAdmin, onMessage, onOpenProfile = { profileUserId = it })
                CommunityTab.CONTESTS ->
                    LazyColumn(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item {
                            Text(
                                if (en) "Everyone starts from the same baseline equity when the contest begins. Ranking is by your total profit rate (% return) across all stocks and assets during the contest; usernames are shown. Suspicious results are flagged. Entries close one minute before the start." else "Yarışma başladığında herkes aynı başlangıç varlığından başlar. Sıralama, yarışma süresince tüm hisse ve varlıklardaki toplam kâr oranına (% getiri) göredir; kullanıcı adları görünür. Şüpheli sonuçlar işaretlenir. Kayıt, başlangıçtan 1 dakika önce kapanır.",
                                color = Muted, fontSize = 11.sp,
                            )
                        }
                        if (!isAdmin) item(key = "invite") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(inviteCode, { inviteCode = it.uppercase().take(12) }, Modifier.weight(1f), label = { Text(if (en) "Invite code" else "Davet kodu") }, singleLine = true)
                                Button(enabled = inviteCode.length >= 4, onClick = {
                                    scope.launch {
                                        runCatching { api.joinContestWithCode(inviteCode.trim()); reload() }
                                            .onSuccess { inviteCode = ""; onMessage(if (en) "Joined contest" else "Yarışmaya katıldın") }
                                            .onFailure { onMessage(userMessage(it, en)) }
                                    }
                                }) { Text(if (en) "Join" else "Katıl") }
                            }
                        }
                        item(key = "filters") {
                            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(ContestFilter.values().toList(), key = { it.name }) { f ->
                                    Choice(
                                        when (f) {
                                            ContestFilter.ALL -> if (en) "All" else "Hepsi"
                                            ContestFilter.SOON -> if (en) "Upcoming" else "Yaklaşan"
                                            ContestFilter.LIVE -> if (en) "Live" else "Canlı"
                                            ContestFilter.ENDED -> if (en) "Ended" else "Biten"
                                        },
                                        filter == f,
                                    ) { filter = f }
                                }
                            }
                        }
                        if (loading) item { LoadingSkeleton(2) }
                        val shown = contests.filter { c ->
                            when (filter) {
                                ContestFilter.ALL -> true
                                ContestFilter.SOON -> c.phase(now) == ContestPhase.SOON
                                ContestFilter.LIVE -> c.phase(now) == ContestPhase.LIVE
                                ContestFilter.ENDED -> c.phase(now) == ContestPhase.ENDED
                            }
                        }
                        if (!loading && shown.isEmpty()) item {
                            EmptyState(
                                if (en) "No contests here" else "Yarışma yok",
                                if (isAdmin) (if (en) "Tap + to open the first contest." else "İlk yarışmayı açmak için + düğmesine dokun.") else (if (en) "New contests are coming soon." else "Yeni yarışmalar yakında."),
                                glyph = "🏁",
                            )
                        }
                        items(shown, key = { it.id }) { contest ->
                            ContestCard(
                                contest, now, en, isAdmin,
                                onJoin = {
                                    scope.launch {
                                        runCatching { api.joinContest(contest.id); reload() }
                                            .onSuccess { onMessage(if (en) "Joined contest" else "Yarışmaya katıldın") }
                                            .onFailure { onMessage(userMessage(it, en)) }
                                    }
                                },
                                onLeaderboard = { selectedContestId = contest.id; tab = CommunityTab.LEADERBOARD },
                                onShare = {
                                    share(
                                        (if (en) "Join the ARGENT paper-trading contest \"" else "ARGENT simülasyon yarışmasına katıl: \"") + contest.displayName(en) + "\"" +
                                            (contest.inviteCode?.let { (if (en) ". Invite code: " else ". Davet kodu: ") + it } ?: ""),
                                    )
                                },
                                onReport = { reportTarget = contest },
                                onDelete = {
                                    scope.launch {
                                        runCatching { api.deleteContest(contest.id); reload() }
                                            .onSuccess { onMessage(if (en) "Contest removed" else "Yarışma silindi") }
                                            .onFailure { onMessage(userMessage(it, en)) }
                                    }
                                },
                            )
                        }
                    }
                CommunityTab.LEADERBOARD -> LeaderboardTab(contests, selectedContestId, { selectedContestId = it }, board, boardLoading, en, now, onShare = { share(it) }, onOpenProfile = { profileUserId = it })
                CommunityTab.REPORTS ->
                    if (isAdmin) CommunityReportsTab(api, onMessage, onOpenProfile = { profileUserId = it }, onOpenCount = { openReports = it }) else Unit
            }
        }
        if (isAdmin && tab == CommunityTab.CONTESTS) {
            FloatingActionButton(
                onClick = { showCreate = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                containerColor = Gold,
            ) { Text(if (en) "+ Contest" else "+ Yarışma", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
    }
    if (showCreate) {
        CreateContestSheet(api, en, onDismiss = { showCreate = false }, onCreated = { created ->
            showCreate = false
            scope.launch { runCatching { reload() } }
            selectedContestId = created.id
        }, onMessage = onMessage)
    }
    profileUserId?.let { id ->
        UserProfileSheet(api, id, onDismiss = { profileUserId = null }, onMessage = onMessage)
    }
    reportTarget?.let { target ->
        var reason by remember(target.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text(if (en) "Report this contest" else "Yarışmayı bildir") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.displayName(en), color = Muted, fontSize = 12.sp)
                    OutlinedTextField(reason, { reason = it.take(300) }, label = { Text(if (en) "What is wrong? (rule violation, offensive name, cheating)" else "Sorun nedir? (kural ihlali, uygunsuz isim, hile)") })
                }
            },
            confirmButton = {
                TextButton(enabled = reason.trim().length >= 5, onClick = {
                    reportTarget = null
                    scope.launch {
                        runCatching { api.reportContest(target.id, reason.trim()) }
                            .onSuccess { onMessage(if (en) "Thanks, your report was sent." else "Teşekkürler, bildiriminiz iletildi.") }
                            .onFailure { onMessage(userMessage(it, en)) }
                    }
                }) { Text(if (en) "Send" else "Gönder") }
            },
            dismissButton = { TextButton(onClick = { reportTarget = null }) { Text(if (en) "Cancel" else "Vazgeç") } },
        )
    }
}

@Composable
private fun ContestCard(contest: ContestDto, now: Long, en: Boolean, isAdmin: Boolean, onJoin: () -> Unit, onLeaderboard: () -> Unit, onShare: () -> Unit, onReport: () -> Unit, onDelete: () -> Unit) {
    val phase = contest.phase(now)
    val total = (contest.endsAt - contest.startsAt).coerceAtLeast(1L)
    val progress = ((now - contest.startsAt).toFloat() / total).coerceIn(0f, 1f)
    val (badgeText, badgeColor) =
        when (phase) {
            ContestPhase.SOON -> (if (en) "Soon" else "Yakında") to Gold
            ContestPhase.LIVE -> (if (en) "Live" else "Devam ediyor") to Green
            ContestPhase.ENDED -> (if (en) "Ended" else "Bitti") to Muted
        }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(contest.displayName(en), fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 2)
                Box(Modifier.clip(RoundedCornerShape(8.dp)).background(badgeColor.copy(alpha = .16f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(badgeText, color = badgeColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
            }
            val lang = if (en) "en" else "tr"
            Text(
                when (phase) {
                    ContestPhase.SOON -> (if (en) "Starts in " else "Başlamasına ") + remainingLabel(contest.startsAt - now, en) + (if (en) "" else " var")
                    ContestPhase.LIVE -> remainingLabel(contest.endsAt - now, en) + (if (en) " left" else " kaldı")
                    ContestPhase.ENDED -> (if (en) "Ended " else "Bitiş: ") + fmt(contest.endsAt, lang)
                },
                color = AppText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
            if (phase == ContestPhase.LIVE) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Line)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceAtLeast(0.02f)).background(Green))
                }
            }
            Text(
                "${fmt(contest.startsAt, lang)} → ${fmt(contest.endsAt, lang)}",
                color = Muted, fontSize = 10.sp,
            )
            Text(contest.displayDescription(en), color = Muted, fontSize = 11.sp, maxLines = 3)
            Text(
                listOfNotNull(
                    contest.allowedMarkets.takeIf { it.isNotEmpty() }?.joinToString("/"),
                    "${if (en) "Commission" else "Komisyon"} ${contest.commissionBps} bps",
                    (if (en) "Short " else "Açığa satış ") + if (contest.shortAllowed) "✓" else "✗",
                    (if (en) "Margin " else "Marjin ") + if (contest.marginAllowed) "✓" else "✗",
                    contest.recurrence.takeIf { it != "NONE" },
                    if (contest.privateContest) (if (en) "Private" else "Özel") else null,
                ).joinToString(" · "),
                color = Muted, fontSize = 10.sp,
            )
            Text("${contest.participants} ${if (en) "participants" else "katılımcı"}", color = Muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isAdmin) {
                    // The administrator never competes, so the ranking stays fair for everybody else.
                    Text(if (en) "Administrators cannot take part in contests" else "Yönetici yarışmalara katılamaz", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                } else if (contest.joined) {
                    Text(if (en) "You joined ✓" else "Katıldın ✓", color = Green, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                } else if (phase == ContestPhase.SOON && now < contest.startsAt - 60_000L) {
                    Button(onClick = onJoin, modifier = Modifier.weight(1f)) { Text(if (en) "Join" else "Katıl", maxLines = 1) }
                } else if (phase == ContestPhase.SOON || phase == ContestPhase.LIVE) {
                    Text(if (en) "Registration closed" else "Kayıt kapandı", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                } else {
                    Box(Modifier.weight(1f))
                }
                androidx.compose.material3.OutlinedButton(onClick = onLeaderboard) { Text(if (en) "Leaderboard" else "Sıralama", maxLines = 1, softWrap = false) }
            }
            contest.inviteCode?.let { code ->
                Text((if (en) "Invite code: " else "Davet kodu: ") + code, color = Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onShare) { Text(if (en) "Share" else "Paylaş", fontSize = 12.sp) }
                if (!isAdmin) TextButton(onClick = onReport) { Text(if (en) "Report" else "Bildir", fontSize = 12.sp, color = Muted) }
                if (isAdmin && phase == ContestPhase.SOON) TextButton(onClick = onDelete) { Text(if (en) "Delete" else "Sil", fontSize = 12.sp, color = Red) }
            }
        }
    }
}

@Composable
private fun LeaderboardTab(
    contests: List<ContestDto>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    board: ContestLeaderboardDto?,
    loading: Boolean,
    en: Boolean,
    now: Long,
    onShare: (String) -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
) {
    Column(Modifier.fillMaxSize()) {
        if (contests.isEmpty()) {
            Column(Modifier.padding(16.dp)) {
                EmptyState(if (en) "No open contests" else "Açık yarışma yok", if (en) "New contests are coming soon." else "Yeni yarışmalar yakında.", glyph = "🏁")
            }
            return@Column
        }
        // The ranking follows the ACTIVE contests (live first, then upcoming). Finished contests keep their final
        // result and stay reachable under "Ended".
        val activeList =
            contests.filter { it.phase(now) != ContestPhase.ENDED }
                .sortedWith(compareBy<ContestDto>({ it.phase(now) != ContestPhase.LIVE }, { !it.joined }, { it.startsAt }))
        val endedList = contests.filter { it.phase(now) == ContestPhase.ENDED }.sortedByDescending { it.endsAt }
        var showEnded by remember { mutableStateOf(contests.firstOrNull { it.id == selectedId }?.phase(now) == ContestPhase.ENDED) }
        val shownList = if (showEnded) endedList else activeList
        LaunchedEffect(showEnded, shownList.map { it.id }, selectedId) {
            if (shownList.isNotEmpty() && shownList.none { it.id == selectedId }) onSelect(shownList.first().id)
        }
        val selected = shownList.firstOrNull { it.id == selectedId }
        val entries = if (selected != null) board?.takeIf { it.contest.id == selectedId }?.entries.orEmpty() else emptyList()
        val me = entries.firstOrNull { it.isMe }
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val phase = selected?.phase(now)
            // The Active/Ended switch and the contest names are list items now, so they scroll away with the ranking.
            item(key = "scope") {
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item(key = "scope-active") { Choice((if (en) "Active" else "Aktif") + " (${activeList.size})", !showEnded) { showEnded = false } }
                    item(key = "scope-ended") { Choice((if (en) "Ended" else "Biten") + " (${endedList.size})", showEnded) { showEnded = true } }
                }
            }
            if (shownList.isNotEmpty()) item(key = "contests") {
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(shownList, key = { it.id }) { c -> Choice(c.displayName(en), c.id == selectedId) { onSelect(c.id) } }
                }
            }
            if (shownList.isEmpty()) {
                item(key = "noactive") {
                    EmptyState(
                        if (showEnded) (if (en) "No ended contests" else "Biten yarışma yok") else (if (en) "No active contest" else "Aktif yarışma yok"),
                        if (showEnded) (if (en) "Final results appear here after a contest ends." else "Yarışma bitince final sonuçları burada görünür.")
                        else (if (en) "Rankings follow the active contests. Tap \"Ended\" to see final results." else "Sıralama aktif yarışmalara göre oluşur. Final sonuçları için \"Biten\" seçeneğine dokun."),
                        glyph = "🏁",
                    )
                }
            }
            if (selected != null) item(key = "lbhead") {
                Text(
                    when (phase) {
                        ContestPhase.SOON -> if (en) "Registered players are listed here. The ranking is set when the contest starts; everyone's starting equity is recorded at that moment." else "Kayıtlı oyuncular burada listelenir. Sıralama yarışma başlayınca belirlenir; herkesin başlangıç varlığı o anda kaydedilir."
                        ContestPhase.ENDED -> if (en) "Final ranking by total profit rate (%) across all stocks. This contest has ended; in new contests everyone starts again from 0%." else "Tüm hisselerdeki toplam kâr oranına (%) göre final sıralaması. Bu yarışma bitti; yeni yarışmalarda herkes %0'dan yeniden başlar."
                        else -> if (en) "Live ranking by total profit rate (%) across all stocks" else "Tüm hisselerdeki toplam kâr oranına (%) göre canlı sıralama"
                    },
                    color = Muted, fontSize = 11.sp,
                )
            }
            board?.takeIf { selected != null && it.contest.id == selectedId }?.stats?.takeIf { board.finalized }?.let { st ->
                item(key = "stats") {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(if (en) "FINAL RESULT" else "SONUÇ", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            st.winner?.let { Text("🏆 $it", fontWeight = FontWeight.Bold) }
                            Text("${if (en) "Participants" else "Katılımcı"}: ${st.participants} · ${if (en) "ranked" else "sıralı"}: ${st.ranked}" + if (st.flagged > 0) " · ${if (en) "flagged" else "işaretli"}: ${st.flagged}" else "", color = Muted, fontSize = 11.sp)
                            Text("${if (en) "Average" else "Ortalama"} %${st.averageReturn} · ${if (en) "Median" else "Medyan"} %${st.medianReturn}", color = Muted, fontSize = 11.sp)
                            Text("${if (en) "Best" else "En iyi"} %${st.bestReturn} · ${if (en) "Worst" else "En kötü"} %${st.worstReturn}", color = Muted, fontSize = 11.sp)
                            Text("${if (en) "Profitable share" else "Kârda olan"} %${st.profitableShare}", color = Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
            if (me != null && board?.takeIf { it.contest.id == selectedId }?.finalized == true) item(key = "sharecard") {
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        val name = selected?.displayName(en).orEmpty()
                        onShare((if (en) "I finished #${me.rank} in the ARGENT contest \"$name\" with ${me.returnPercent}% return." else "ARGENT \"$name\" yarışmasında ${me.rank}. oldum, getiri %${me.returnPercent}."))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (en) "Share my result" else "Sonucumu paylaş") }
            }
            if (selected != null && loading && entries.isEmpty()) item { LoadingSkeleton(3) }
            if (selected != null && !loading && entries.isEmpty() && phase != ContestPhase.SOON) item {
                EmptyState(if (en) "No ranked entrants yet" else "Henüz sıralanan katılımcı yok", if (en) "Entries appear once players join and the contest starts." else "Oyuncular katıldıkça ve yarışma başladıkça sıralama burada görünür.")
            }
            val maxAbs = entries.maxOfOrNull { kotlin.math.abs(it.returnPercent.toDoubleOrNull() ?: 0.0) }?.coerceAtLeast(1e-9) ?: 1.0
            items(entries, key = { it.userId.ifBlank { it.participant } + "#" + it.rank }) { entry -> LeaderboardRow(entry, maxAbs, en, onOpenProfile, preStart = phase == ContestPhase.SOON) }
        }
        if (me != null) {
            Surface(color = Panel, tonalElevation = 4.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    LeaderboardRow(me, entries.maxOf { kotlin.math.abs(it.returnPercent.toDoubleOrNull() ?: 0.0) }.coerceAtLeast(1e-9), en, onOpenProfile, preStart = selected?.phase(now) == ContestPhase.SOON)
                }
            }
        }
    }
}

@Composable
private fun LeaderboardRow(entry: ContestEntryDto, maxAbs: Double, en: Boolean, onOpenProfile: (String) -> Unit = {}, preStart: Boolean = false) {
    val value = entry.returnPercent.toDoubleOrNull()
    // Gold / silver / bronze for the first three. Only the card (border, tint) and a round rank badge change:
    // fonts and text sizes stay exactly the same as every other row.
    val medal =
        if (preStart) {
            null
        } else {
            when (entry.rank) {
                1 -> Color(0xFFFFD34D)
                2 -> Color(0xFFC0C6CF)
                3 -> Color(0xFFCD8B52)
                else -> null
            }
        }
    val medalBorder = medal?.let { if (IsLightTheme) lerp(it, Color(0xFF1B2530), .35f) else it }
    Card(
        modifier = if (entry.userId.isNotBlank()) Modifier.clickable { onOpenProfile(entry.userId) } else Modifier,
        colors =
            CardDefaults.cardColors(
                containerColor =
                    when {
                        medal != null -> lerp(Panel, medal, if (IsLightTheme) .22f else .14f)
                        entry.isMe -> Gold.copy(alpha = .16f)
                        else -> Panel
                    },
            ),
        shape = RoundedCornerShape(14.dp),
        border = medalBorder?.let { BorderStroke(1.5.dp, it) },
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(24.dp).let { if (medal != null) it.clip(CircleShape).background(medal) else it },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (preStart) "–" else "${entry.rank}",
                        color = if (medal != null) Color(0xFF1B2530) else Muted,
                        fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, softWrap = false,
                    )
                }
                UserAvatar(entry.userId, entry.participant, 30.dp, 13.sp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (entry.isMe) "${argentAiName(entry.userId, entry.participant)} (${if (en) "you" else "sen"})" else argentAiName(entry.userId, entry.participant),
                            fontWeight = if (entry.isMe) FontWeight.Bold else FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isDemoUser(entry.userId)) DemoChip(en)
                    }
                    Text(
                        "${entry.league} · ${if (en) "Lv" else "Sv"} ${entry.level}" + if (entry.badges.isNotEmpty()) "  " + entry.badges.take(3).joinToString("") else "",
                        color = leagueColor(entry.league), fontSize = 10.sp, maxLines = 1,
                    )
                }
                PercentBadge(value)
            }
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Line)) {
                Box(
                    Modifier.fillMaxHeight()
                        .fillMaxWidth((kotlin.math.abs(value ?: 0.0) / maxAbs).toFloat().coerceIn(0.02f, 1f))
                        .background(if ((value ?: 0.0) >= 0) Green else Red),
                )
            }
        }
    }
}
