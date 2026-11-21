package com.argent.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.ContestDto
import com.argent.client.core.LearningProgressDto
import com.argent.client.core.MarketNewsDto
import com.argent.client.core.TickerDto
import com.argent.client.core.contests
import com.argent.client.core.learningProgress
import com.argent.client.core.marketNews

@Composable
private fun HomeCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Card(
        modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(16.dp),
    ) { Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() } }
}

/** Discover home: movers, news, learning progress, active contest and shortcuts. */
@Composable
internal fun ExploreHomePage(
    api: ArgentApi,
    tickers: Map<String, TickerDto>,
    isGuest: Boolean,
    onNavigate: (MenuDestination) -> Unit,
    onSymbolSelected: (String) -> Unit,
) {
    val en = LocalUiLanguage.current == "en"
    var news by remember { mutableStateOf(emptyList<MarketNewsDto>()) }
    var progress by remember { mutableStateOf<List<LearningProgressDto>?>(null) }
    var activeContest by remember { mutableStateOf<ContestDto?>(null) }
    // Headlines are translated by the gateway into the requested language. Re-ask a few times while a headline
    // that is in the other language has not been translated yet, and refetch when the app language changes.
    LaunchedEffect(en) {
        val lang = if (en) "en" else "tr"
        news = emptyList()
        repeat(5) { attempt ->
            runCatching { api.marketNews(lang).take(3) }.onSuccess { news = it }
            if (news.none { it.needsTranslationFor(lang) }) return@LaunchedEffect
            if (attempt < 4) kotlinx.coroutines.delay(4_000)
        }
    }
    // Anything the gateway left untranslated is translated on the device.
    val localTitles = rememberLocalHeadlineTitles(news, if (en) "en" else "tr")
    LaunchedEffect(isGuest) {
        if (!isGuest) {
            runCatching { progress = api.learningProgress() }
            runCatching {
                val now = System.currentTimeMillis()
                activeContest = api.contests().firstOrNull { now in it.startsAt until it.endsAt }
            }
        }
    }
    val optionCode = Regex(".*-\\d{8}-[CP]-.*")
    val movers =
        tickers.values.filter { !it.symbol.matches(optionCode) && it.dailyChangePercent?.toDoubleOrNull() != null }
            .sortedByDescending { it.dailyChangePercent?.toDoubleOrNull() ?: 0.0 }
    val gainers = movers.take(5).filter { (it.dailyChangePercent?.toDoubleOrNull() ?: 0.0) > 0 }
    val losers = movers.takeLast(5).reversed().filter { (it.dailyChangePercent?.toDoubleOrNull() ?: 0.0) < 0 }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { SectionHeader(if (en) "Discover" else "Keşfet", if (en) "Today's highlights" else "Bugünün öne çıkanları") }
        item {
            HomeCard {
                Text(if (en) "Today's movers" else "Bugünün hareketlileri", color = Gold, fontWeight = FontWeight.Bold)
                if (gainers.isEmpty() && losers.isEmpty()) {
                    Text(if (en) "Waiting for quotes…" else "Kotasyonlar bekleniyor…", color = Muted, fontSize = 12.sp)
                }
                (gainers + losers).forEach { t ->
                    Row(Modifier.fillMaxWidth().clickable { onSymbolSelected(t.symbol) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(t.symbol, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                        Text(t.price, fontSize = 12.sp, color = Muted)
                        PercentBadge(t.dailyChangePercent?.toDoubleOrNull())
                    }
                }
            }
        }
        if (news.isNotEmpty()) item {
            HomeCard {
                Text(if (en) "News" else "Haberler", color = Gold, fontWeight = FontWeight.Bold)
                news.forEach { n ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(localTitles[n.id]?.takeIf { n.translatedHeadline == null } ?: n.localizedHeadline(), fontSize = 12.sp, maxLines = 2)
                        Text(n.source, color = Muted, fontSize = 10.sp)
                    }
                }
            }
        }
        progress?.let { rows ->
            item {
                HomeCard(onClick = { onNavigate(MenuDestination.LEARN) }) {
                    val done = rows.count { it.quizScore >= 70 }
                    Text(if (en) "Keep learning" else "Öğrenmeye devam et", color = Gold, fontWeight = FontWeight.Bold)
                    Text(
                        if (en) "$done lessons completed · ${learningStreakDays(rows)}-day streak" else "$done ders tamamlandı · ${learningStreakDays(rows)} günlük seri",
                        color = Muted, fontSize = 12.sp,
                    )
                }
            }
        }
        activeContest?.let { c ->
            item {
                HomeCard(onClick = { onNavigate(MenuDestination.COMMUNITY) }) {
                    Text(if (en) "Active contest" else "Aktif yarışma", color = Gold, fontWeight = FontWeight.Bold)
                    Text(c.displayName(en), fontWeight = FontWeight.SemiBold)
                    Text(
                        remainingLabel(c.endsAt - System.currentTimeMillis(), en) + (if (en) " left" else " kaldı") + " · ${c.participants} " + (if (en) "participants" else "katılımcı"),
                        color = Muted, fontSize = 12.sp,
                    )
                }
            }
        }
        item { Text(if (en) "Shortcuts" else "Kısayollar", color = Muted, fontSize = 12.sp) }
        val shortcuts =
            listOf(
                Triple(MenuDestination.ANALYSIS, "◔", if (en) "Analysis" else "Analiz"),
                Triple(MenuDestination.REPORTS, "▤", if (en) "Reports" else "Raporlar"),
                Triple(MenuDestination.MARKET_TOOLS, "▦", if (en) "Market tools" else "Piyasa araçları"),
                Triple(MenuDestination.COMMUNITY, "♛", if (en) "Community" else "Topluluk"),
                Triple(MenuDestination.LEARN, "✎", if (en) "Learn" else "Öğren"),
            )
        shortcuts.chunked(2).forEach { pair ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (dest, glyph, label) ->
                        HomeCard(Modifier.weight(1f), onClick = { onNavigate(dest) }) {
                            Text(glyph, color = Gold, fontSize = 24.sp)
                            Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    if (pair.size == 1) Column(Modifier.weight(1f)) {}
                }
            }
        }
    }
}
