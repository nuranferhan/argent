package com.argent.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.LearningCatalogDto
import com.argent.client.core.LearningProgressDto
import com.argent.client.core.LessonDetailDto
import com.argent.client.core.LessonResultDto
import com.argent.client.core.history
import com.argent.client.core.learningCatalog
import com.argent.client.core.lessonDetail
import com.argent.client.core.submitLesson
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val DAY = 86_400_000L
private val BodyText: Color get() = AppText

private enum class LearnMode { HOME, LESSON, REVIEW, EXAM }

private data class ExamQuestion(val lessonId: String, val id: String, val prompt: String, val options: List<String>, val correct: Int, val explanation: String)

@Composable
internal fun LearnPage(
    api: ArgentApi,
    isGuest: Boolean,
    onMessage: (String) -> Unit,
    onNavigate: (MenuDestination) -> Unit,
    onOpenAssistant: () -> Unit = {},
    onSymbolSelected: (String) -> Unit = {},
) {
    val en = LocalUiLanguage.current == "en"
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val local = remember { LocalLessons.load(ctx) }
    val store = remember { LearnStore(ctx) }
    var st by remember { mutableStateOf(store.state) }
    fun save(next: LearnState) { st = next; store.state = next }

    var catalog by remember { mutableStateOf<LearningCatalogDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableStateOf(0) }
    var mode by remember { mutableStateOf(LearnMode.HOME) }
    var openId by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<LessonDetailDto?>(null) }
    var detailLocal by remember { mutableStateOf(false) }
    var answers by remember { mutableStateOf(emptyMap<String, Int>()) }
    var result by remember { mutableStateOf<LessonResultDto?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    var examLevel by remember { mutableStateOf(1) }

    LaunchedEffect(isGuest, reload, en) {
        loading = true
        runCatching { api.learningCatalog(en) }.onSuccess { catalog = it }
        loading = false
    }
    LaunchedEffect(openId, en) {
        val id = openId
        detail = null; answers = emptyMap(); result = null; detailLocal = false
        if (id != null) {
            runCatching { api.lessonDetail(id, en) }
                .onSuccess { detail = preferBundledEnglish(it, local.firstOrNull { c -> c.id == id }, en) }
                .onFailure {
                    val content = local.firstOrNull { c -> c.id == id }
                    if (content != null) { detail = localDetail(content, en, st); detailLocal = true } else { onMessage(userMessage(it, en)); openId = null; mode = LearnMode.HOME }
                }
        }
    }

    // Unified lesson list: server catalogue when it loaded, bundled catalogue otherwise (the page is never empty).
    val server = catalog?.takeIf { it.categories.isNotEmpty() }
    val lessons: List<UiLesson> = remember(server, local, st, en) {
        if (server != null) {
            server.categories.flatMap { cat -> cat.lessons.map { l ->
                val bundled = local.firstOrNull { c -> c.id == l.id }
                UiLesson(
                    l.id, l.category, l.level,
                    if (bundled != null) preferBundledEnglishText(l.title, bundled.titleTr, bundled.titleEn, en) else l.title,
                    if (bundled != null) preferBundledEnglishText(l.summary, bundled.summaryTr, bundled.summaryEn, en) else l.summary,
                    l.questionCount, l.readMinutes, l.completed || st.done.containsKey(l.id), l.score ?: st.done[l.id],
                )
            } }
        } else {
            local.map { c ->
                UiLesson(c.id, c.category, c.level, if (en && c.titleEn.isNotBlank()) c.titleEn else c.titleTr, if (en && c.summaryEn.isNotBlank()) c.summaryEn else c.summaryTr,
                    c.questions.size, readMinutesOf(c, en), st.done.containsKey(c.id), st.done[c.id])
            }
        }
    }

    if (mode == LearnMode.LESSON && openId != null) {
        val d = detail
        LessonView(
            api, d, en, answers, result, isGuest,
            onPick = { q, i -> if (result == null) answers = answers + (q to i) },
            onBack = { openId = null; mode = LearnMode.HOME; reload++ },
            onSubmit = {
                scope.launch {
                    val dd = d ?: return@launch
                    val serverResult = if (detailLocal) null else runCatching { api.submitLesson(dd.id, answers, en) }.getOrNull()
                        ?.let { preferBundledEnglish(it, local.firstOrNull { c -> c.id == dd.id }, en) }
                    val res = serverResult ?: local.firstOrNull { it.id == dd.id }?.let { gradeLocal(it, answers, en) }
                    if (res == null) { onMessage(if (en) "Could not submit answers." else "Cevaplar gönderilemedi."); return@launch }
                    result = res
                    var next = st
                    if (res.passed) next = next.copy(done = next.done + (dd.id to maxOf(res.score, next.done[dd.id] ?: 0)), doneAt = next.doneAt + (dd.id to System.currentTimeMillis()))
                    val wrongItems = dd.questions.mapNotNull { q ->
                        val r = res.results.firstOrNull { it.questionId == q.id }
                        if (r != null && !r.correct) WrongItem(dd.id, q.id, q.prompt, q.options, r.correctIndex, r.explanation) else null
                    }
                    next = removeWrong(next, res.results.filter { it.correct }.map { "${dd.id}/${it.questionId}" })
                    save(addWrong(next, wrongItems))
                    if (res.newBadges.isNotEmpty()) onMessage((if (en) "New badge: " else "Yeni rozet: ") + res.newBadges.joinToString())
                }
            },
            onAi = {
                AssistantHandoff.prompt = d?.aiPrompt.orEmpty()
                clipboard.setText(AnnotatedString(AssistantHandoff.prompt.orEmpty()))
                onOpenAssistant()
            },
            onOpenOrder = { symbol -> onSymbolSelected(symbol) },
        )
        return
    }
    if (mode == LearnMode.REVIEW) {
        ReviewView(st, en, local, onBack = { mode = LearnMode.HOME }, onAnswer = { item, ok -> save(reviewResult(st, item, ok)) })
        return
    }
    if (mode == LearnMode.EXAM) {
        ExamView(
            level = examLevel, local = local, en = en,
            onBack = { mode = LearnMode.HOME },
            onFinished = { score, wrong ->
                save(addWrong(st.copy(exams = st.exams + (examLevel.toString() to maxOf(score, st.exams[examLevel.toString()] ?: 0))), wrong))
            },
        )
        return
    }

    val now = System.currentTimeMillis()
    val dueCount = st.wrong.count { it.due <= now }
    val doneCount = lessons.count { it.completed }
    val percent = if (lessons.isEmpty()) 0 else doneCount * 100 / lessons.size
    val startOfDay = LocalDate.now(ZoneId.systemDefault()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val dailyDone = server != null && catalog?.dailyTaskDone == true || st.doneAt.values.any { it >= startOfDay }
    val weekly = st.doneAt.values.count { it >= now - 7 * DAY }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "hdr") { SectionHeader(if (en) "Learn" else "Öğren") }
        if (loading && catalog == null) item(key = "load") { LoadingSkeleton(1) }
        if (!loading && server == null) item(key = "offline") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (en) "Showing the built-in course (offline)." else "Uygulamadaki ders kataloğu gösteriliyor (çevrimdışı).", color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { reload++ }) { Text(if (en) "Refresh" else "Yenile", fontSize = 11.sp) }
            }
        }
        item(key = "progress") {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("$doneCount/${lessons.size} ${if (en) "lessons" else "ders"} · $percent%", color = Gold, fontWeight = FontWeight.Bold)
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Line)) {
                        Box(Modifier.fillMaxWidth((percent / 100f).coerceIn(0.01f, 1f)).height(6.dp).background(Green))
                    }
                    server?.let { Text("🔥 ${it.streak} ${if (en) "day streak" else "günlük seri"} · ${it.xp} XP", color = BodyText, fontSize = 12.sp) }
                    Text(
                        (if (dailyDone) "✅ " else "🎯 ") + (if (en) "Today: one 5-minute lesson" else "Bugün: 5 dakikalık bir ders"),
                        color = if (dailyDone) Green else Muted, fontSize = 12.sp,
                    )
                    Text((if (en) "Weekly goal: " else "Haftalık hedef: ") + "${minOf(weekly, 3)}/3", color = if (weekly >= 3) Green else Muted, fontSize = 12.sp)
                    if (isGuest) Text(if (en) "Sign in to sync progress." else "İlerlemeyi eşitlemek için giriş yapın.", color = Muted, fontSize = 11.sp)
                }
            }
        }
        if (st.wrong.isNotEmpty()) item(key = "wrongbook") {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(if (en) "📓 Mistake notebook" else "📓 Hata defteri", color = Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("${st.wrong.size} ${if (en) "questions" else "soru"} · $dueCount ${if (en) "due for review" else "tekrar zamanı geldi"}", color = Muted, fontSize = 11.sp)
                    }
                    Button(enabled = dueCount > 0, onClick = { mode = LearnMode.REVIEW }) { Text(if (en) "Review" else "Tekrar et", fontSize = 12.sp) }
                }
            }
        }
        if (local.isNotEmpty()) item(key = "exam") {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (en) "⏱ Timed level exam" else "⏱ Süreli seviye sınavı", color = Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(if (en) "10 questions · 10 minutes · wrong answers go to your notebook." else "10 soru · 10 dakika · yanlışlar hata defterine eklenir.", color = Muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        (1..3).forEach { lv ->
                            val open = levelUnlocked(lessons, lv)
                            Choice((if (open) "" else "🔒 ") + learnLevelName(lv, en) + (st.exams[lv.toString()]?.let { " · %$it" } ?: ""), examLevel == lv) { if (open) examLevel = lv }
                        }
                    }
                    Button(onClick = { mode = LearnMode.EXAM }, modifier = Modifier.fillMaxWidth()) { Text(if (en) "Start exam" else "Sınava başla") }
                }
            }
        }
        item(key = "cats") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Choice(if (en) "All" else "Tümü", category == null) { category = null } }
                items(LearnCats.filter { c -> lessons.any { it.category == c.id } }, key = { it.id }) { cat ->
                    Choice("${cat.icon} ${if (en) cat.en else cat.tr}", category == cat.id) { category = cat.id }
                }
            }
        }
        (1..3).forEach { lv ->
            val inLevel = lessons.filter { it.level == lv && (category == null || it.category == category) }
            if (inLevel.isEmpty()) return@forEach
            val open = levelUnlocked(lessons, lv)
            val prevDone = lessons.filter { it.level == lv - 1 }
            item(key = "lv-$lv") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${if (open) "🟢" else "🔒"} ${learnLevelName(lv, en)} ${if (en) "path" else "yolu"}  ${inLevel.count { it.completed }}/${inLevel.size}", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    if (!open && prevDone.isNotEmpty()) Text(
                        if (en) "Unlocks after completing 60% of ${learnLevelName(lv - 1, en)} lessons (${prevDone.count { it.completed }}/${prevDone.size})." else "${learnLevelName(lv - 1, en)} derslerinin %60'ı tamamlanınca açılır (${prevDone.count { it.completed }}/${prevDone.size}).",
                        color = Muted, fontSize = 11.sp,
                    )
                }
            }
            items(inLevel, key = { "l-${it.id}" }) { l ->
                val unlocked = open || l.completed
                val cat = LearnCats.firstOrNull { it.id == l.category }
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(l.title, color = if (unlocked) BodyText else Muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(l.summary, color = Muted, fontSize = 11.sp, maxLines = 2)
                            Text(
                                "${cat?.icon.orEmpty()} ${l.minutes} ${if (en) "min" else "dk"} · ${l.questions} ${if (en) "questions" else "soru"}" + (l.score?.let { " · %$it" } ?: ""),
                                color = Muted, fontSize = 10.sp,
                            )
                        }
                        if (l.completed) Text("✓", color = Green, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        if (unlocked) Button(onClick = { openId = l.id; mode = LearnMode.LESSON }) {
                            Text(if (l.completed) (if (en) "Review" else "Tekrar") else (if (en) "Start" else "Başla"), fontSize = 12.sp)
                        } else Text("🔒", fontSize = 18.sp)
                    }
                }
            }
        }
        item(key = "disclaimer") {
            Text(
                if (en) "Educational content only. Nothing here is investment advice; paper trading results do not predict real results." else "İçerikler yalnızca eğitim amaçlıdır; yatırım tavsiyesi değildir. Simülasyon sonuçları gerçek sonuçları öngörmez.",
                color = Muted, fontSize = 10.sp,
            )
        }
    }
}

@Composable
private fun LessonView(
    api: ArgentApi, d: LessonDetailDto?, en: Boolean, answers: Map<String, Int>, result: LessonResultDto?, isGuest: Boolean,
    onPick: (String, Int) -> Unit, onBack: () -> Unit, onSubmit: () -> Unit, onAi: () -> Unit, onOpenOrder: (String) -> Unit,
) {
    if (d == null) {
        Column(Modifier.fillMaxSize().padding(16.dp)) { LoadingSkeleton(3) }
        return
    }
    val optionOrders = remember(d.id) { d.questions.associate { it.id to optionOrder(it.options.size) } }
    var live by remember(d.id) { mutableStateOf<List<Float>>(emptyList()) }
    LaunchedEffect(d.id) {
        if (d.chartSymbol.isNotBlank()) {
            runCatching { api.history(d.chartSymbol) }.onSuccess { rows -> live = rows.mapNotNull { it.price.toFloatOrNull() }.takeLast(80) }
        }
    }
    val symbol = d.chartSymbol.ifBlank { "BTCUSDT" }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "back") { OutlinedButton(onClick = onBack) { Text(if (en) "← Lessons" else "← Dersler") } }
        item(key = "title") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(d.title, color = Gold, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("⏱ ${d.readMinutes} ${if (en) "min read" else "dk okuma"} · ${learnLevelName(d.level, en)}", color = Muted, fontSize = 11.sp)
            }
        }
        items(d.body.size, key = { "body$it" }) { i -> Text(d.body[i], color = BodyText, fontSize = 14.sp) }
        if (d.example.isNotBlank()) item(key = "example") { InfoCard(if (en) "EXAMPLE" else "ÖRNEK", listOf(d.example)) }
        if (d.steps.isNotEmpty()) item(key = "steps") { InfoCard(if (en) "STEP BY STEP" else "ADIM ADIM", d.steps.mapIndexed { i, s -> "${i + 1}. $s" }) }

        val series = if (live.size >= 2) live else d.chart.map { it.toFloat() }
        if (series.size >= 2) item(key = "chart") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                NativeLineChart(series, Modifier.fillMaxWidth().height(140.dp))
                if (live.size >= 2) {
                    val first = live.first(); val last = live.last()
                    val change = if (first != 0f) (last - first) / first * 100 else 0f
                    Text(
                        (if (en) "Live data · $symbol · " else "Canlı veri · $symbol · ") +
                            (if (en) "start " else "başlangıç ") + "%.2f".format(first) + " → " + (if (en) "now " else "son ") + "%.2f".format(last) +
                            " (%+.2f%%) · ".format(change) + (if (en) "high " else "en yüksek ") + "%.2f".format(live.max()) + " · " + (if (en) "low " else "en düşük ") + "%.2f".format(live.min()),
                        color = Muted, fontSize = 11.sp,
                    )
                    Text(if (en) "Read it together: where was the high and the low, and did the last move continue or reverse?" else "Birlikte okuyalım: tepe ve dip nerede, son hareket devam mı etti yoksa geri mi döndü?", color = BodyText, fontSize = 12.sp)
                } else if (d.chartCaption.isNotBlank()) Text(d.chartCaption, color = Muted, fontSize = 11.sp)
            }
        }
        if (d.interactive == "position") item(key = "sim-position") { PositionSimulator(en, onOpenOrder = { onOpenOrder(symbol) }) }
        if (d.interactive == "stoploss") item(key = "sim-stop") { StopLossSimulator(en, series.ifEmpty { listOf(100f, 102f, 99f, 97f, 101f, 104f, 98f, 96f, 100f) }, onOpenOrder = { onOpenOrder(symbol) }) }
        if (d.mistakes.isNotEmpty()) item(key = "mistakes") { InfoCard(if (en) "COMMON MISTAKES" else "SIK YAPILAN HATALAR", d.mistakes.map { "• $it" }) }
        if (d.glossary.isNotEmpty()) item(key = "glossary") { InfoCard(if (en) "MINI GLOSSARY" else "MİNİ SÖZLÜK", d.glossary) }
        if (d.aiPrompt.isNotBlank()) item(key = "ai") {
            OutlinedButton(onClick = onAi, modifier = Modifier.fillMaxWidth()) { Text(if (en) "🤖 Apply this lesson with AI" else "🤖 Bu dersi AI ile uygula") }
        }
        item(key = "qhdr") { Text(if (en) "QUIZ" else "TEST", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        d.questions.forEachIndexed { qi, q ->
            item(key = "q-${q.id}") {
                val r = result?.results?.firstOrNull { it.questionId == q.id }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${qi + 1}. ${q.prompt}", color = AppText, fontWeight = FontWeight.Medium)
                    (optionOrders[q.id] ?: q.options.indices.toList()).forEach { oi ->
                        val option = q.options[oi]
                        val picked = answers[q.id] == oi
                        val label = when {
                            r != null && oi == r.correctIndex -> "✓ $option"
                            r != null && picked && !r.correct -> "✗ $option"
                            else -> option
                        }
                        if (picked) Button(onClick = { onPick(q.id, oi) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                        else OutlinedButton(onClick = { onPick(q.id, oi) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                    }
                    if (r != null && r.explanation.isNotBlank()) Text(r.explanation, color = if (r.correct) Green else Muted, fontSize = 12.sp)
                }
            }
        }
        item(key = "submit") {
            val res = result
            if (res == null) {
                Button(enabled = answers.size == d.questions.size, onClick = onSubmit, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isGuest) (if (en) "Check answers" else "Cevapları kontrol et") else (if (en) "Submit answers" else "Cevapları gönder"))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        (if (res.passed) (if (en) "Passed · " else "Başarılı · ") else (if (en) "Try again · " else "Tekrar dene · ")) + "%${res.score}",
                        color = if (res.passed) Green else Red, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    )
                    if (!res.passed) Text(if (en) "You need 70% to complete the lesson. Missed questions were added to your notebook." else "Dersi tamamlamak için %70 gerekir. Yanlışlar hata defterine eklendi.", color = Muted, fontSize = 11.sp)
                    OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(if (en) "Back to lessons" else "Derslere dön") }
                }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, lines: List<String>) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            lines.forEach { Text(it, color = Muted, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun PositionSimulator(en: Boolean, onOpenOrder: () -> Unit) {
    var account by remember { mutableStateOf("10000") }
    var riskPct by remember { mutableStateOf("2") }
    var entry by remember { mutableStateOf("50") }
    var stop by remember { mutableStateOf("48") }
    val a = account.toDoubleOrNull(); val r = riskPct.toDoubleOrNull(); val e = entry.toDoubleOrNull(); val s = stop.toDoubleOrNull()
    val distance = if (e != null && s != null) e - s else null
    val riskAmount = if (a != null && r != null) a * r / 100 else null
    val qty = if (riskAmount != null && distance != null && distance > 0) riskAmount / distance else null
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (en) "SIMULATION · POSITION SIZE" else "SİMÜLASYON · POZİSYON BÜYÜKLÜĞÜ", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(account, { account = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.weight(1f), label = { Text(if (en) "Account" else "Hesap") }, singleLine = true)
                OutlinedTextField(riskPct, { riskPct = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.weight(1f), label = { Text(if (en) "Risk %" else "Risk %") }, singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(entry, { entry = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.weight(1f), label = { Text(if (en) "Entry" else "Giriş") }, singleLine = true)
                OutlinedTextField(stop, { stop = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.weight(1f), label = { Text("Stop") }, singleLine = true)
            }
            if (qty != null && riskAmount != null && e != null) {
                Text((if (en) "You risk " else "Riskiniz ") + "%.2f".format(riskAmount) + (if (en) " → size " else " → adet ") + "%.2f".format(qty) + (if (en) " units · position value " else " · pozisyon değeri ") + "%.2f".format(qty * e), color = Green, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            } else Text(if (en) "Entry must be above the stop (long trade)." else "Giriş, stop'un üstünde olmalı (alım işlemi).", color = Muted, fontSize = 11.sp)
            OutlinedButton(onClick = onOpenOrder, modifier = Modifier.fillMaxWidth()) { Text(if (en) "Try it on the order screen (paper)" else "Emir ekranında dene (paper)") }
        }
    }
}

@Composable
private fun StopLossSimulator(en: Boolean, path: List<Float>, onOpenOrder: () -> Unit) {
    var stopPct by remember { mutableStateOf(3f) }
    val entry = path.first()
    val stopPrice = entry * (1 - stopPct / 100f)
    val lowest = path.min()
    val hit = lowest <= stopPrice
    val exit = if (hit) stopPrice else path.last()
    val pnl = (exit - entry) / entry * 100
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (en) "SIMULATION · SET A STOP-LOSS" else "SİMÜLASYON · STOP-LOSS KOY", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text((if (en) "You buy at the first price " else "İlk fiyattan alırsınız: ") + "%.2f".format(entry) + (if (en) ". Stop distance: " else ". Stop mesafesi: ") + "%.1f%%".format(stopPct) + " → stop " + "%.2f".format(stopPrice), color = Muted, fontSize = 12.sp)
            Slider(value = stopPct, onValueChange = { stopPct = it }, valueRange = 0.5f..10f)
            Text(
                if (hit) (if (en) "Stop triggered. Loss limited to " else "Stop tetiklendi. Kayıp şununla sınırlandı: ") + "%.2f%%".format(pnl)
                else (if (en) "Stop not triggered. Result at the last price: " else "Stop tetiklenmedi. Son fiyatla sonuç: ") + "%+.2f%%".format(pnl),
                color = if (hit) Red else if (pnl >= 0) Green else Muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            )
            Text(if (en) "Past data only; it does not predict what happens next." else "Yalnızca geçmiş veriyle; sonraki hareketi öngörmez.", color = Muted, fontSize = 10.sp)
            OutlinedButton(onClick = onOpenOrder, modifier = Modifier.fillMaxWidth()) { Text(if (en) "Place a paper order with a stop" else "Paper hesapta stop'lu emir dene") }
        }
    }
}

@Composable
private fun ReviewView(st: LearnState, en: Boolean, local: List<com.argent.client.core.LessonContentDto>, onBack: () -> Unit, onAnswer: (WrongItem, Boolean) -> Unit) {
    val now = remember { System.currentTimeMillis() }
    val queue = remember { st.wrong.filter { it.due <= now }.shuffled() }
    var index by remember { mutableStateOf(0) }
    var picked by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = onBack) { Text(if (en) "← Lessons" else "← Dersler") }
        Text(if (en) "📓 Mistake notebook" else "📓 Hata defteri", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        val item = queue.getOrNull(index)?.let { localizeWrong(it, local, en) }
        if (item == null) {
            Text(if (en) "All due questions reviewed. Missed ones come back sooner; correct ones return after longer gaps." else "Zamanı gelen sorular tamamlandı. Yanlışlar daha erken, doğrular daha geç tekrar gelir.", color = BodyText)
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(if (en) "Done" else "Bitti") }
            return@Column
        }
        Text("${index + 1}/${queue.size}", color = Muted, fontSize = 11.sp)
        Text(item.prompt, color = AppText, fontWeight = FontWeight.Medium)
        val order = remember(index) { optionOrder(item.options.size) }
        order.forEach { oi ->
            val option = item.options[oi]
            val p = picked
            val label = when {
                p != null && oi == item.correct -> "✓ $option"
                p == oi && oi != item.correct -> "✗ $option"
                else -> option
            }
            OutlinedButton(enabled = p == null, onClick = { picked = oi; onAnswer(item, oi == item.correct) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
        }
        if (picked != null) {
            if (item.explanation.isNotBlank()) Text(item.explanation, color = Muted, fontSize = 12.sp)
            Button(onClick = { picked = null; index++ }, modifier = Modifier.fillMaxWidth()) { Text(if (en) "Next" else "Sonraki") }
        }
    }
}

@Composable
private fun ExamView(level: Int, local: List<com.argent.client.core.LessonContentDto>, en: Boolean, onBack: () -> Unit, onFinished: (Int, List<WrongItem>) -> Unit) {
    val questions = remember(level) {
        local.filter { it.level == level }.flatMap { c ->
            c.questions.map { q ->
                ExamQuestion(
                    c.id, q.id, if (en && q.promptEn.isNotBlank()) q.promptEn else q.promptTr,
                    if (en && q.optionsEn.isNotEmpty()) q.optionsEn else q.optionsTr, q.correctIndex,
                    if (en && q.explanationEn.isNotBlank()) q.explanationEn else q.explanationTr,
                )
            }
        }.shuffled().take(10)
    }
    val examOrders = remember(questions) { questions.map { optionOrder(it.options.size) } }
    var remaining by remember { mutableStateOf(600) }
    var answers by remember { mutableStateOf(emptyMap<Int, Int>()) }
    var finished by remember { mutableStateOf(false) }
    var score by remember { mutableStateOf(0) }

    fun finish() {
        if (finished) return
        finished = true
        score = if (questions.isEmpty()) 0 else questions.indices.count { answers[it] == questions[it].correct } * 100 / questions.size
        val wrong = questions.indices.filter { answers[it] != questions[it].correct }.map { i ->
            val q = questions[i]; WrongItem(q.lessonId, q.id, q.prompt, q.options, q.correct, q.explanation)
        }
        onFinished(score, wrong)
    }
    LaunchedEffect(finished) {
        while (!finished && remaining > 0) { delay(1000); remaining-- }
        if (!finished) finish()
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { OutlinedButton(onClick = onBack) { Text(if (en) "← Lessons" else "← Dersler") } }
        item {
            Text("⏱ ${learnLevelName(level, en)} ${if (en) "exam" else "sınavı"}" + if (!finished) "  ·  %d:%02d".format(remaining / 60, remaining % 60) else "", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        if (questions.isEmpty()) item { Text(if (en) "No questions available for this level." else "Bu seviye için soru yok.", color = Muted) }
        questions.forEachIndexed { qi, q ->
            item(key = "eq-$qi") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${qi + 1}. ${q.prompt}", color = AppText, fontWeight = FontWeight.Medium)
                    (examOrders.getOrNull(qi) ?: q.options.indices.toList()).forEach { oi ->
                        val option = q.options[oi]
                        val picked = answers[qi] == oi
                        val label = when {
                            finished && oi == q.correct -> "✓ $option"
                            finished && picked && oi != q.correct -> "✗ $option"
                            else -> option
                        }
                        if (picked) Button(enabled = !finished, onClick = { answers = answers + (qi to oi) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                        else OutlinedButton(enabled = !finished, onClick = { answers = answers + (qi to oi) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                    }
                    if (finished && q.explanation.isNotBlank()) Text(q.explanation, color = Muted, fontSize = 12.sp)
                }
            }
        }
        item {
            if (!finished && questions.isNotEmpty()) Button(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { Text(if (en) "Finish exam" else "Sınavı bitir") }
            if (finished) Text((if (en) "Score: " else "Puan: ") + "%$score", color = if (score >= LEARN_PASS_SCORE) Green else Red, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }
}

internal fun learningStreakDays(progress: List<LearningProgressDto>): Int {
    if (progress.isEmpty()) return 0
    val zone = ZoneId.of("Europe/Istanbul")
    val dates = progress.mapNotNull { row ->
        row.completedAt.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    }.toSet()
    val today = LocalDate.now(zone)
    var cursor = if (today in dates) today else today.minusDays(1)
    if (cursor !in dates) return 0
    var streak = 0
    while (cursor in dates) {
        streak++
        cursor = cursor.minusDays(1)
    }
    return streak
}
