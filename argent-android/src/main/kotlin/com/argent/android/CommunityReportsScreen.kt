package com.argent.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.ContestReportDto
import com.argent.client.core.SocialReportItemDto
import com.argent.client.core.contestReports
import com.argent.client.core.deleteContestReport
import com.argent.client.core.deleteSocialReport
import com.argent.client.core.resolveSocialReport
import com.argent.client.core.socialReports
import kotlinx.coroutines.launch

/** "What is wrong?" dialog used by every place where a post, comment or user can be reported. */
@Composable
internal fun ReportReasonDialog(
    en: Boolean,
    title: String,
    subject: String,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (subject.isNotBlank()) Text(subject, color = Muted, fontSize = 12.sp, maxLines = 2)
                OutlinedTextField(
                    reason, { reason = it.take(300) },
                    label = { Text(if (en) "What is wrong? (abuse, spam, misleading, scam)" else "Sorun nedir? (taciz, spam, yanıltıcı, dolandırıcılık)") },
                )
            }
        },
        confirmButton = { TextButton(enabled = reason.trim().length >= 5, onClick = { onSend(reason.trim()) }) { Text(if (en) "Send" else "Gönder") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (en) "Cancel" else "Vazgeç") } },
    )
}

private enum class ReportFilter { OPEN, ALL }

private data class PendingRemoval(val report: SocialReportItemDto)

/**
 * Admin-only tab of the Community page: every report filed by users (posts, comments, users and contests).
 * The admin can open the reported user's profile, delete the reported content, dismiss the report or delete the report record.
 */
@Composable
internal fun CommunityReportsTab(
    api: ArgentApi,
    onMessage: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenCount: (Int) -> Unit,
) {
    val en = LocalUiLanguage.current == "en"
    val lang = if (en) "en" else "tr"
    val scope = rememberCoroutineScope()
    var social by remember { mutableStateOf(emptyList<SocialReportItemDto>()) }
    var contest by remember { mutableStateOf(emptyList<ContestReportDto>()) }
    var loading by remember { mutableStateOf(true) }
    var refreshKey by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf(ReportFilter.OPEN) }
    var pendingRemoval by remember { mutableStateOf<PendingRemoval?>(null) }

    LaunchedEffect(refreshKey) {
        loading = true
        runCatching { api.socialReports() }.onSuccess { social = it }.onFailure { onMessage(socialError(it, en)) }
        runCatching { api.contestReports() }.onSuccess { contest = it }
        onOpenCount(social.count { it.status == "OPEN" } + contest.count { it.status == "OPEN" })
        loading = false
    }

    val shownSocial = social.filter { filter == ReportFilter.ALL || it.status == "OPEN" }
    val shownContest = contest.filter { filter == ReportFilter.ALL || it.status == "OPEN" }

    fun resolve(report: SocialReportItemDto, action: String) {
        scope.launch {
            runCatching { api.resolveSocialReport(report.id, action) }
                .onSuccess {
                    refreshKey++
                    onMessage(
                        if (action == "DELETE_CONTENT") (if (en) "Content deleted" else "İçerik silindi") else (if (en) "Report dismissed" else "Şikayet reddedildi"),
                    )
                }
                .onFailure { onMessage(socialError(it, en)) }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Choice(if (en) "Open" else "Bekleyen", filter == ReportFilter.OPEN) { filter = ReportFilter.OPEN } }
                item { Choice(if (en) "All" else "Hepsi", filter == ReportFilter.ALL) { filter = ReportFilter.ALL } }
                item { Choice("↻", false) { refreshKey++ } }
            }
        }
        if (loading && social.isEmpty() && contest.isEmpty()) item(key = "loading") { LoadingSkeleton(3) }
        if (!loading && shownSocial.isEmpty() && shownContest.isEmpty()) item(key = "empty") {
            EmptyState(if (en) "No reports" else "Şikayet yok", if (en) "Reports from users appear here." else "Kullanıcıların şikayetleri burada görünür.", glyph = "✓")
        }
        items(shownSocial, key = { "s-" + it.id }) { report ->
            SocialReportCard(
                report, en, lang,
                onOpenProfile = { onOpenProfile(report.authorId) },
                onRemove = { pendingRemoval = PendingRemoval(report) },
                onDismiss = { resolve(report, "DISMISS") },
                onDeleteRecord = {
                    scope.launch {
                        runCatching { api.deleteSocialReport(report.id) }
                            .onSuccess { refreshKey++; onMessage(if (en) "Report deleted" else "Şikayet kaydı silindi") }
                            .onFailure { onMessage(socialError(it, en)) }
                    }
                },
            )
        }
        if (shownContest.isNotEmpty()) item(key = "contest-head") {
            Text(if (en) "CONTEST REPORTS" else "YARIŞMA ŞİKAYETLERİ", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        }
        items(shownContest, key = { "c-" + it.id }) { report ->
            ContestReportCard(report, en, lang, onDeleteRecord = {
                scope.launch {
                    runCatching { api.deleteContestReport(report.id) }
                        .onSuccess { refreshKey++; onMessage(if (en) "Report deleted" else "Şikayet kaydı silindi") }
                        .onFailure { onMessage(socialError(it, en)) }
                }
            })
        }
    }

    pendingRemoval?.let { pending ->
        val isUser = pending.report.kind == "USER"
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text(if (isUser) (if (en) "Delete all content of this user?" else "Bu kullanıcının tüm içerikleri silinsin mi?") else (if (en) "Delete this content?" else "İçerik silinsin mi?")) },
            text = {
                Text(
                    if (isUser) (if (en) "All posts and comments of ${pending.report.author} will be removed." else "${pending.report.author} adlı kullanıcının tüm gönderi ve yorumları kaldırılacak.")
                    else (if (en) "The reported ${kindLabel(pending.report.kind, true).lowercase()} will be removed for everyone." else "Şikayet edilen ${kindLabel(pending.report.kind, false).lowercase()} herkes için kaldırılacak."),
                    color = Muted, fontSize = 13.sp,
                )
            },
            confirmButton = { TextButton(onClick = { pendingRemoval = null; resolve(pending.report, "DELETE_CONTENT") }) { Text(if (en) "Delete" else "Sil", color = Red) } },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text(if (en) "Cancel" else "Vazgeç") } },
        )
    }
}

private fun kindLabel(kind: String, en: Boolean): String =
    when (kind) {
        "POST" -> if (en) "Post" else "Gönderi"
        "COMMENT" -> if (en) "Comment" else "Yorum"
        "USER" -> if (en) "User" else "Kullanıcı"
        else -> kind
    }

@Composable
private fun SocialReportCard(
    report: SocialReportItemDto,
    en: Boolean,
    lang: String,
    onOpenProfile: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
    onDeleteRecord: () -> Unit,
) {
    val open = report.status == "OPEN"
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${kindLabel(report.kind, en)} · ${report.author.ifBlank { "—" }}", color = AppText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text(
                    when (report.status) {
                        "OPEN" -> if (en) "OPEN" else "BEKLİYOR"
                        "RESOLVED" -> if (en) "REMOVED" else "SİLİNDİ"
                        "DISMISSED" -> if (en) "DISMISSED" else "REDDEDİLDİ"
                        else -> report.status
                    },
                    color = if (open) Gold else Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                )
            }
            if (report.excerpt.isNotBlank()) Text("“${report.excerpt}”", color = AppText, fontSize = 13.sp, maxLines = 4)
            Text((if (en) "Reason: " else "Neden: ") + report.reason, color = Muted, fontSize = 12.sp)
            Text(
                (if (en) "Reported by " else "Bildiren: ") + report.reporter.ifBlank { "—" } + " · " + fmt(report.createdAt, lang),
                color = Muted, fontSize = 10.sp,
            )
            if (open) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = onRemove) {
                        Text(if (report.kind == "USER") (if (en) "Delete their content" else "İçeriklerini sil") else (if (en) "Delete content" else "İçeriği sil"), fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onDismiss) { Text(if (en) "Dismiss" else "Reddet", fontSize = 12.sp) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (report.authorId.isNotBlank()) TextButton(onClick = onOpenProfile) { Text(if (en) "Open profile" else "Profili aç", fontSize = 12.sp) }
                TextButton(onClick = onDeleteRecord) { Text(if (en) "Delete report" else "Kaydı sil", fontSize = 12.sp, color = Red) }
            }
        }
    }
}

@Composable
private fun ContestReportCard(report: ContestReportDto, en: Boolean, lang: String, onDeleteRecord: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(contestDisplayName(report.contestName, "NONE", en), color = AppText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text(report.status, color = if (report.status == "OPEN") Gold else Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            if (report.target.isNotBlank()) Text((if (en) "Participant: " else "Katılımcı: ") + report.target, color = AppText, fontSize = 12.sp)
            Text((if (en) "Reason: " else "Neden: ") + report.reason, color = Muted, fontSize = 12.sp)
            Text(fmt(report.createdAt, lang), color = Muted, fontSize = 10.sp)
            TextButton(onClick = onDeleteRecord) { Text(if (en) "Delete report" else "Kaydı sil", fontSize = 12.sp, color = Red) }
        }
    }
}
