@file:Suppress("ktlint:standard:max-line-length")

package com.argent.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.argent.client.core.ArgentApi
import com.argent.client.core.LearningCatalogDto
import com.argent.client.core.LessonContentDto
import com.argent.client.core.LessonDetailDto
import com.argent.client.core.LessonResultDto
import com.argent.client.core.history
import com.argent.client.core.learningCatalog
import com.argent.client.core.lessonDetail
import com.argent.client.core.submitLesson
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentLine
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentPanelAlt
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

private const val EXAM_SECONDS = 600
private const val EXAM_SIZE = 10
private const val WEEKLY_GOAL = 3

private enum class LearnMode { HOME, LESSON, REVIEW, EXAM }

private data class ExamQuestion(
    val lessonId: String,
    val id: String,
    val prompt: String,
    val options: List<String>,
    val correct: Int,
    val explanation: String,
)

/** Desktop version of the Android "Learn" page: course list on the left, lesson / review / exam on the right. */
@Composable
internal fun LearnTab(
    api: ArgentApi,
    guestMode: Boolean,
    onFlash: (String) -> Unit,
    onOpenOrder: (String) -> Unit,
    onAskAssistant: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val en = LocalUiLanguage.current == "en"
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val local = LocalLessons.all
    val store = remember { LearnStore() }
    var state by remember { mutableStateOf(store.load()) }

    fun save(next: LearnState) {
        state = next
        store.save(next)
    }

    var catalog by remember { mutableStateOf<LearningCatalogDto?>(null) }
    var loading by remember { mutableStateOf(!guestMode) }
    var reload by remember { mutableStateOf(0) }
    var mode by remember { mutableStateOf(LearnMode.HOME) }
    var openId by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<LessonDetailDto?>(null) }
    var detailLocal by remember { mutableStateOf(false) }
    var answers by remember { mutableStateOf(emptyMap<String, Int>()) }
    var result by remember { mutableStateOf<LessonResultDto?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var category by remember { mutableStateOf<String?>(null) }
    var examLevel by remember { mutableStateOf(1) }
    var expanded by remember { mutableStateOf(false) }

    LaunchedEffect(guestMode, reload, en) {
        if (guestMode) {
            catalog = null
            loading = false
        } else {
            loading = true
            runCatching { api.learningCatalog(en) }.onSuccess { catalog = it }
            loading = false
        }
    }
    LaunchedEffect(openId, en) {
        detail = null
        answers = emptyMap()
        result = null
        detailLocal = false
        val id = openId ?: return@LaunchedEffect
        val bundled = local.firstOrNull { it.id == id }
        val remote = if (guestMode) null else runCatching { api.lessonDetail(id, en) }.getOrNull()
        when {
            remote != null -> detail = preferBundledEnglish(remote, bundled, en)
            bundled != null -> {
                detail = localDetail(bundled, en, state)
                detailLocal = true
            }
            else -> {
                onFlash(if (en) "Lesson could not be loaded." else "Ders yüklenemedi.")
                openId = null
                mode = LearnMode.HOME
            }
        }
    }

    // Server catalogue when it loaded, bundled catalogue otherwise, so the page is never empty.
    val server = catalog?.takeIf { it.categories.isNotEmpty() }
    val lessons: List<UiLesson> =
        remember(server, state, en) {
            if (server != null) {
                server.categories.flatMap { cat ->
                    cat.lessons.map { l ->
                        val c = local.firstOrNull { it.id == l.id }
                        UiLesson(
                            l.id,
                            l.category,
                            l.level,
                            if (c != null) preferBundledEnglishText(l.title, c.titleTr, c.titleEn, en) else l.title,
                            if (c !=
                                null
                            ) {
                                preferBundledEnglishText(l.summary, c.summaryTr, c.summaryEn, en)
                            } else {
                                l.summary
                            },
                            l.questionCount,
                            l.readMinutes,
                            l.completed || l.id in state.done,
                            l.score ?: state.done[l.id],
                        )
                    }
                }
            } else {
                local.sortedWith(compareBy({ it.level }, { it.order })).map { c ->
                    UiLesson(
                        c.id,
                        c.category,
                        c.level,
                        pickText(en, c.titleTr, c.titleEn),
                        pickText(en, c.summaryTr, c.summaryEn),
                        c.questions.size,
                        readMinutesOf(c, en),
                        c.id in state.done,
                        state.done[c.id],
                    )
                }
            }
        }

    fun goHome() {
        openId = null
        mode = LearnMode.HOME
        reload++
    }

    fun submit() {
        val d = detail ?: return
        if (submitting) return
        submitting = true
        val given = answers
        scope.launch {
            val bundled = local.firstOrNull { it.id == d.id }
            val remote =
                if (guestMode || detailLocal) {
                    null
                } else {
                    runCatching {
                        api.submitLesson(
                            d.id,
                            given,
                            en,
                        )
                    }.getOrNull()?.let { preferBundledEnglish(it, bundled, en) }
                }
            val graded = remote ?: bundled?.let { gradeLocal(it, given, en) }
            submitting = false
            if (graded == null) {
                onFlash(if (en) "Could not submit answers." else "Cevaplar gönderilemedi.")
                return@launch
            }
            // The user may have opened another lesson while the request was running.
            if (openId == d.id) result = graded
            save(applyResult(state, d, graded))
            if (graded.newBadges.isNotEmpty()) {
                onFlash(
                    (if (en) "New badge: " else "Yeni rozet: ") + graded.newBadges.joinToString(),
                )
            }
        }
    }

    val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxSize()) {
            CourseList(
                en = en,
                lessons = lessons,
                state = state,
                server = server,
                loading = loading,
                guestMode = guestMode,
                category = category,
                openId = openId,
                examLevel = examLevel,
                expanded = expanded,
                onExpand = { expanded = !expanded },
                onReload = { reload++ },
                onCategory = { category = it },
                onOpen = {
                    openId = it
                    mode = LearnMode.LESSON
                },
                onReview = {
                    openId = null
                    mode = LearnMode.REVIEW
                },
                onExamLevel = {
                    examLevel = it
                    if (mode == LearnMode.EXAM) mode = LearnMode.HOME
                },
                onExam = {
                    openId = null
                    mode = LearnMode.EXAM
                },
                modifier = Modifier.width(360.dp).fillMaxHeight(),
            )
            Box(Modifier.width(1.dp).fillMaxHeight().background(ArgentLine))
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when {
                    mode == LearnMode.LESSON && openId != null ->
                        key(openId, attempt) {
                            LessonView(
                                api = api,
                                d = detail,
                                en = en,
                                answers = answers,
                                result = result,
                                submitting = submitting,
                                guestMode = guestMode,
                                onPick = { q, i -> if (result == null) answers = answers + (q to i) },
                                onSubmit = ::submit,
                                onRetry = {
                                    answers = emptyMap()
                                    result = null
                                    attempt++
                                },
                                onBack = ::goHome,
                                onAi = {
                                    val prompt = detail?.aiPrompt.orEmpty()
                                    clipboard.setText(AnnotatedString(prompt))
                                    onAskAssistant(prompt)
                                },
                                onOpenOrder = onOpenOrder,
                            )
                        }
                    mode == LearnMode.REVIEW ->
                        ReviewView(
                            state,
                            en,
                            local,
                            ::goHome,
                        ) { item, ok -> save(reviewResult(state, item, ok)) }
                    mode == LearnMode.EXAM ->
                        key(examLevel) {
                            ExamView(examLevel, local, en, ::goHome) { score, wrong ->
                                val level = examLevel.toString()
                                val best = maxOf(score, state.exams[level] ?: 0)
                                save(addWrong(state.copy(exams = state.exams + (level to best)), wrong))
                            }
                        }
                    else -> Welcome(en)
                }
            }
        }
    }

    if (expanded) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                if (en) "Learn is open in a large window." else "Öğren büyük pencerede açık.",
                color = ArgentMuted,
                fontSize = 12.sp,
            )
        }
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize().padding(20.dp), color = ArgentPanelAlt) { content() }
        }
    } else {
        Box(modifier.fillMaxSize()) { content() }
    }
}

@Composable
private fun CourseList(
    en: Boolean,
    lessons: List<UiLesson>,
    state: LearnState,
    server: LearningCatalogDto?,
    loading: Boolean,
    guestMode: Boolean,
    category: String?,
    openId: String?,
    examLevel: Int,
    expanded: Boolean,
    onExpand: () -> Unit,
    onReload: () -> Unit,
    onCategory: (String?) -> Unit,
    onOpen: (String) -> Unit,
    onReview: () -> Unit,
    onExamLevel: (Int) -> Unit,
    onExam: () -> Unit,
    modifier: Modifier,
) {
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    val startOfDay =
        LocalDate
            .now(zone)
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
    val done = lessons.count { it.completed }
    val percent = if (lessons.isEmpty()) 0 else done * 100 / lessons.size
    val dueCount = state.wrong.count { it.due <= now }
    val dailyDone = server?.dailyTaskDone == true || state.doneAt.values.any { it >= startOfDay }
    val weekly = state.doneAt.values.count { it >= now - 7 * LEARN_DAY_MS }

    LazyColumn(modifier, contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "progress") {
            PanelCard("$done/${lessons.size} ${if (en) "lessons" else "ders"} · $percent%") {
                LinearProgressIndicator(progress = {
                    percent / 100f
                }, modifier = Modifier.fillMaxWidth(), color = ArgentGreen, trackColor = ArgentLine)
                server?.let {
                    Text(
                        "🔥 ${it.streak} ${if (en) "day streak" else "günlük seri"} · ${it.xp} XP",
                        color = ArgentSilver,
                        fontSize = 12.sp,
                    )
                }
                Text(
                    (if (dailyDone) "✅ " else "🎯 ") +
                        (if (en) "Today: one 5-minute lesson" else "Bugün: 5 dakikalık bir ders"),
                    color = if (dailyDone) ArgentGreen else ArgentMuted,
                    fontSize = 11.sp,
                )
                Text(
                    (if (en) "Weekly goal: " else "Haftalık hedef: ") + "${minOf(weekly, WEEKLY_GOAL)}/$WEEKLY_GOAL",
                    color = if (weekly >= WEEKLY_GOAL) ArgentGreen else ArgentMuted,
                    fontSize = 11.sp,
                )
                if (guestMode) {
                    Text(
                        if (en) "Sign in to sync progress." else "İlerlemeyi eşitlemek için giriş yapın.",
                        color = ArgentMuted,
                        fontSize = 10.sp,
                    )
                }
                if (!guestMode && !loading && server == null) {
                    Text(
                        if (en) "Showing the built-in course (offline)." else "Uygulamadaki dersler gösteriliyor (çevrimdışı).",
                        color = ArgentMuted,
                        fontSize = 10.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactButton(
                        if (expanded) (if (en) "Shrink" else "Küçült") else (if (en) "Enlarge" else "Büyüt"),
                        onExpand,
                        primary = false,
                    )
                    if (!guestMode) {
                        CompactButton(
                            if (loading) {
                                "…"
                            } else if (en) {
                                "Refresh"
                            } else {
                                "Yenile"
                            },
                            onReload,
                            enabled = !loading,
                            primary = false,
                        )
                    }
                }
            }
        }
        if (state.wrong.isNotEmpty()) {
            item(key = "notebook") {
                PanelCard(
                    if (en) "📓 Mistake notebook" else "📓 Hata defteri",
                    "${state.wrong.size} ${if (en) "questions" else "soru"} · $dueCount ${if (en) "due for review" else "tekrar zamanı geldi"}",
                ) {
                    CompactButton(if (en) "Review" else "Tekrar et", onReview, enabled = dueCount > 0)
                }
            }
        }
        item(key = "exam") {
            PanelCard(
                if (en) "⏱ Timed level exam" else "⏱ Süreli seviye sınavı",
                if (en) "10 questions · 10 minutes · wrong answers go to your notebook." else "10 soru · 10 dakika · yanlışlar hata defterine eklenir.",
            ) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (1..3).forEach { level ->
                        val open = levelUnlocked(lessons, level)
                        val best = state.exams[level.toString()]?.let { " · %$it" }.orEmpty()
                        Chip(
                            (if (open) "" else "🔒 ") + learnLevelName(level, en) + best,
                            examLevel == level,
                            ArgentGold,
                        ) {
                            if (open) onExamLevel(level)
                        }
                    }
                }
                CompactButton(if (en) "Start exam" else "Sınava başla", onExam)
            }
        }
        item(key = "categories") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(if (en) "All" else "Tümü", category == null, ArgentGold) { onCategory(null) }
                LearnCats.filter { c -> lessons.any { it.category == c.id } }.forEach { cat ->
                    Chip(
                        "${cat.icon} ${if (en) cat.en else cat.tr}",
                        category == cat.id,
                        ArgentGold,
                    ) { onCategory(cat.id) }
                }
            }
        }
        (1..3).forEach { level ->
            val inLevel = lessons.filter { it.level == level && (category == null || it.category == category) }
            if (inLevel.isEmpty()) return@forEach
            val open = levelUnlocked(lessons, level)
            val previous = lessons.filter { it.level == level - 1 }
            item(key = "level-$level") {
                Column {
                    Text(
                        "${if (open) "🟢" else "🔒"} ${learnLevelName(
                            level,
                            en,
                        )} ${if (en) "path" else "yolu"}  ${inLevel.count { it.completed }}/${inLevel.size}",
                        color = ArgentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!open && previous.isNotEmpty()) {
                        val progress = "${previous.count { it.completed }}/${previous.size}"
                        Text(
                            if (en) {
                                "Unlocks after completing 60% of ${learnLevelName(level - 1, en)} lessons ($progress)."
                            } else {
                                "${learnLevelName(level - 1, en)} derslerinin %60'ı tamamlanınca açılır ($progress)."
                            },
                            color = ArgentMuted,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
            items(inLevel, key = { "lesson-${it.id}" }) { lesson ->
                LessonRow(
                    lesson,
                    en,
                    unlocked = open || lesson.completed,
                    selected = lesson.id == openId,
                ) { onOpen(lesson.id) }
            }
        }
        item(key = "disclaimer") {
            Text(
                if (en) {
                    "Educational content only. Nothing here is investment advice; paper trading results do not predict real results."
                } else {
                    "İçerikler yalnızca eğitim amaçlıdır; yatırım tavsiyesi değildir. Simülasyon sonuçları gerçek sonuçları öngörmez."
                },
                color = ArgentMuted,
                fontSize = 10.sp,
            )
        }
    }
}

@Composable
private fun LessonRow(
    lesson: UiLesson,
    en: Boolean,
    unlocked: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val icon = LearnCats.firstOrNull { it.id == lesson.category }?.icon.orEmpty()
    Row(
        Modifier
            .fillMaxWidth()
            .background(
                ArgentPanel,
                shape,
            ).border(1.dp, if (selected) ArgentGold else ArgentLine, shape)
            .clickable(enabled = unlocked, onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                lesson.title,
                color = if (unlocked) ArgentSilver else ArgentMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(lesson.summary, color = ArgentMuted, fontSize = 10.sp, maxLines = 2)
            Text(
                "$icon ${lesson.minutes} ${if (en) "min" else "dk"} · ${lesson.questions} ${if (en) "questions" else "soru"}" +
                    lesson.score?.let { " · %$it" }.orEmpty(),
                color = ArgentMuted,
                fontSize = 10.sp,
            )
        }
        if (lesson.completed) Text("✓", color = ArgentGreen, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (!unlocked) Text("🔒", fontSize = 14.sp)
    }
}

@Composable
private fun Welcome(en: Boolean) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            if (en) "Pick a lesson on the left to start." else "Başlamak için soldan bir ders seçin.",
            color = ArgentMuted,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun LearnColumn(content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun LessonView(
    api: ArgentApi,
    d: LessonDetailDto?,
    en: Boolean,
    answers: Map<String, Int>,
    result: LessonResultDto?,
    submitting: Boolean,
    guestMode: Boolean,
    onPick: (String, Int) -> Unit,
    onSubmit: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onAi: () -> Unit,
    onOpenOrder: (String) -> Unit,
) {
    if (d == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(if (en) "Loading…" else "Yükleniyor…", color = ArgentMuted, fontSize = 12.sp)
        }
        return
    }
    val orders = remember(d.id) { d.questions.associate { it.id to optionOrder(it.options.size) } }
    var live by remember(d.id) { mutableStateOf(emptyList<Float>()) }
    LaunchedEffect(d.id) {
        if (d.chartSymbol.isNotBlank()) {
            runCatching { api.history(d.chartSymbol) }.onSuccess { rows ->
                live =
                    rows.mapNotNull { it.price.toFloatOrNull() }.takeLast(80)
            }
        }
    }
    val symbol = d.chartSymbol.ifBlank { "BTCUSDT" }
    val series = if (live.size >= 2) live else d.chart.map { it.toFloat() }

    LearnColumn {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(d.title, color = ArgentGold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "⏱ ${d.readMinutes} ${if (en) "min read" else "dk okuma"} · ${learnLevelName(d.level, en)}",
                        color = ArgentMuted,
                        fontSize = 11.sp,
                    )
                }
                CompactButton(if (en) "← Lessons" else "← Dersler", onBack, primary = false)
            }
        }
        items(d.body) { Text(it, color = ArgentSilver, fontSize = 13.sp) }
        if (d.example.isNotBlank()) {
            item(
                key = "example",
            ) { InfoCard(if (en) "EXAMPLE" else "ÖRNEK", listOf(d.example)) }
        }
        if (d.steps.isNotEmpty()) {
            item(key = "steps") {
                InfoCard(
                    if (en) "STEP BY STEP" else "ADIM ADIM",
                    d.steps.mapIndexed {
                        i,
                        s,
                        ->
                        "${i + 1}. $s"
                    },
                )
            }
        }
        if (series.size >= 2) {
            item(key = "chart") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LearnLineChart(series, Modifier.fillMaxWidth().height(140.dp))
                    if (live.size >= 2) {
                        LiveSummary(live, symbol, en)
                    } else if (d.chartCaption.isNotBlank()) {
                        Text(d.chartCaption, color = ArgentMuted, fontSize = 11.sp)
                    }
                }
            }
        }
        if (d.interactive == "position") item(key = "sim-position") { PositionSimulator(en) { onOpenOrder(symbol) } }
        if (d.interactive == "stoploss") {
            item(key = "sim-stop") {
                StopLossSimulator(
                    en,
                    series.ifEmpty {
                        listOf(100f, 102f, 99f, 97f, 101f, 104f, 98f, 96f, 100f)
                    },
                ) { onOpenOrder(symbol) }
            }
        }
        if (d.mistakes.isNotEmpty()) {
            item(key = "mistakes") {
                InfoCard(if (en) "COMMON MISTAKES" else "SIK YAPILAN HATALAR", d.mistakes.map { "• $it" })
            }
        }
        if (d.glossary.isNotEmpty()) {
            item(
                key = "glossary",
            ) { InfoCard(if (en) "MINI GLOSSARY" else "MİNİ SÖZLÜK", d.glossary) }
        }
        if (d.aiPrompt.isNotBlank()) {
            item(key = "ai") {
                CompactButton(
                    if (en) "🤖 Apply this lesson with AI" else "🤖 Bu dersi AI ile uygula",
                    onAi,
                    primary = false,
                )
            }
        }
        item(key = "quiz-header") {
            Text(if (en) "QUIZ" else "TEST", color = ArgentGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        d.questions.forEachIndexed { index, q ->
            item(key = "q-${q.id}") {
                val r = result?.results?.firstOrNull { it.questionId == q.id }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        "${index + 1}. ${q.prompt}",
                        color = ArgentSilver,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    (orders[q.id] ?: q.options.indices.toList()).forEach { option ->
                        OptionRow(
                            text = q.options[option],
                            picked = answers[q.id] == option,
                            correct = r?.let { option == it.correctIndex },
                            enabled = result == null,
                        ) { onPick(q.id, option) }
                    }
                    if (r != null &&
                        r.explanation.isNotBlank()
                    ) {
                        Text(r.explanation, color = if (r.correct) ArgentGreen else ArgentMuted, fontSize = 12.sp)
                    }
                }
            }
        }
        item(key = "submit") {
            if (result == null) {
                CompactButton(
                    if (submitting) {
                        "…"
                    } else if (guestMode) {
                        (if (en) "Check answers" else "Cevapları kontrol et")
                    } else if (en) {
                        "Submit answers"
                    } else {
                        "Cevapları gönder"
                    },
                    onSubmit,
                    enabled = !submitting && answers.size == d.questions.size,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        (if (result.passed) (if (en) "Passed · " else "Başarılı · ") else (if (en) "Try again · " else "Tekrar dene · ")) +
                            "%${result.score}",
                        color = if (result.passed) ArgentGreen else ArgentRed,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!result.passed) {
                        Text(
                            if (en) "You need 70% to complete the lesson. Missed questions were added to your notebook." else "Dersi tamamlamak için %70 gerekir. Yanlışlar hata defterine eklendi.",
                            color = ArgentMuted,
                            fontSize = 11.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactButton(if (en) "Retake quiz" else "Testi yeniden çöz", onRetry, primary = false)
                        CompactButton(if (en) "Back to lessons" else "Derslere dön", onBack)
                    }
                }
            }
        }
    }
}

/** One answer option. [correct] is null until the question has been graded. */
@Composable
private fun OptionRow(
    text: String,
    picked: Boolean,
    correct: Boolean?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val color: Color =
        when {
            correct == true -> ArgentGreen
            correct == false && picked -> ArgentRed
            picked -> ArgentGold
            else -> ArgentLine
        }
    val mark =
        when {
            correct == true -> "✓ "
            correct == false && picked -> "✗ "
            picked -> "● "
            else -> "○ "
        }
    val shape = RoundedCornerShape(6.dp)
    Text(
        mark + text,
        color = ArgentSilver,
        fontSize = 12.sp,
        modifier =
            Modifier
                .fillMaxWidth()
                .background(if (picked) color.copy(alpha = 0.18f) else ArgentPanel, shape)
                .border(
                    1.dp,
                    color,
                    shape,
                ).clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 7.dp),
    )
}

@Composable
private fun InfoCard(
    title: String,
    lines: List<String>,
) {
    PanelCard(title) { lines.forEach { Text(it, color = ArgentSilver, fontSize = 12.sp) } }
}

@Composable
private fun LearnLineChart(
    values: List<Float>,
    modifier: Modifier,
) {
    Canvas(modifier.background(ArgentPanel, RoundedCornerShape(8.dp)).padding(8.dp)) {
        val min = values.min()
        val range = (values.max() - min).takeIf { it > 0f } ?: 1f
        val step = size.width / (values.size - 1)
        val color = if (values.last() >= values.first()) ArgentGreen else ArgentRed
        val points = values.mapIndexed { i, v -> Offset(i * step, size.height - (v - min) / range * size.height) }
        points.zipWithNext { a, b -> drawLine(color, a, b, strokeWidth = 2.dp.toPx()) }
    }
}

@Composable
private fun LiveSummary(
    live: List<Float>,
    symbol: String,
    en: Boolean,
) {
    val first = live.first()
    val last = live.last()
    val change = if (first != 0f) (last - first) / first * 100 else 0f
    Text(
        (if (en) "Live data · $symbol · start " else "Canlı veri · $symbol · başlangıç ") + "%.2f".format(first) +
            (if (en) " → now " else " → son ") + "%.2f".format(last) + " (%+.2f%%)".format(change) +
            (if (en) " · high " else " · en yüksek ") + "%.2f".format(live.max()) +
            (if (en) " · low " else " · en düşük ") + "%.2f".format(live.min()),
        color = ArgentMuted,
        fontSize = 11.sp,
    )
    Text(
        if (en) {
            "Read it together: where was the high and the low, and did the last move continue or reverse?"
        } else {
            "Birlikte okuyalım: tepe ve dip nerede, son hareket devam mı etti yoksa geri mi döndü?"
        },
        color = ArgentSilver,
        fontSize = 12.sp,
    )
}

@Composable
private fun PositionSimulator(
    en: Boolean,
    onOpenOrder: () -> Unit,
) {
    var account by remember { mutableStateOf("10000") }
    var risk by remember { mutableStateOf("2") }
    var entry by remember { mutableStateOf("50") }
    var stop by remember { mutableStateOf("48") }

    fun number(text: String) = text.replace(',', '.').toDoubleOrNull()

    fun clean(text: String) = text.filter { it.isDigit() || it == '.' || it == ',' }

    val balance = number(account)
    val riskPercent = number(risk)
    val price = number(entry)
    val stopPrice = number(stop)
    val distance = if (price != null && stopPrice != null) price - stopPrice else null
    val amount = if (balance != null && riskPercent != null) balance * riskPercent / 100 else null
    val quantity = if (amount != null && distance != null && distance > 0) amount / distance else null

    PanelCard(if (en) "SIMULATION · POSITION SIZE" else "SİMÜLASYON · POZİSYON BÜYÜKLÜĞÜ") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactField(if (en) "Account" else "Hesap", account, { account = clean(it) }, Modifier.weight(1f))
            CompactField("Risk %", risk, { risk = clean(it) }, Modifier.weight(1f))
            CompactField(if (en) "Entry" else "Giriş", entry, { entry = clean(it) }, Modifier.weight(1f))
            CompactField("Stop", stop, { stop = clean(it) }, Modifier.weight(1f))
        }
        if (quantity != null && amount != null && price != null) {
            Text(
                (if (en) "You risk " else "Riskiniz ") + "%.2f".format(amount) + (if (en) " → size " else " → adet ") +
                    "%.2f".format(quantity) +
                    (if (en) " units · position value " else " · pozisyon değeri ") + "%.2f".format(quantity * price),
                color = ArgentGreen,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        } else {
            Text(
                if (en) "Entry must be above the stop (long trade)." else "Giriş, stop'un üstünde olmalı (alım işlemi).",
                color = ArgentMuted,
                fontSize = 11.sp,
            )
        }
        CompactButton(
            if (en) "Try it on the order screen (paper)" else "Emir ekranında dene (paper)",
            onOpenOrder,
            primary = false,
        )
    }
}

@Composable
private fun StopLossSimulator(
    en: Boolean,
    path: List<Float>,
    onOpenOrder: () -> Unit,
) {
    var stopPercent by remember { mutableStateOf(3f) }
    val entry = path.first()
    val stopPrice = entry * (1 - stopPercent / 100f)
    val hit = path.min() <= stopPrice
    val exit = if (hit) stopPrice else path.last()
    val pnl = (exit - entry) / entry * 100

    PanelCard(if (en) "SIMULATION · SET A STOP-LOSS" else "SİMÜLASYON · STOP-LOSS KOY") {
        Text(
            (if (en) "You buy at the first price " else "İlk fiyattan alırsınız: ") + "%.2f".format(entry) +
                (if (en) ". Stop distance: " else ". Stop mesafesi: ") + "%.1f%%".format(stopPercent) + " → stop " +
                "%.2f".format(stopPrice),
            color = ArgentMuted,
            fontSize = 12.sp,
        )
        Slider(value = stopPercent, onValueChange = { stopPercent = it }, valueRange = 0.5f..10f)
        Text(
            if (hit) {
                (if (en) "Stop triggered. Loss limited to " else "Stop tetiklendi. Kayıp şununla sınırlandı: ") +
                    "%.2f%%".format(pnl)
            } else {
                (if (en) "Stop not triggered. Result at the last price: " else "Stop tetiklenmedi. Son fiyatla sonuç: ") +
                    "%+.2f%%".format(pnl)
            },
            color =
                if (hit) {
                    ArgentRed
                } else if (pnl >= 0) {
                    ArgentGreen
                } else {
                    ArgentMuted
                },
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            if (en) "Past data only; it does not predict what happens next." else "Yalnızca geçmiş veriyle; sonraki hareketi öngörmez.",
            color = ArgentMuted,
            fontSize = 10.sp,
        )
        CompactButton(
            if (en) "Place a paper order with a stop" else "Paper hesapta stop'lu emir dene",
            onOpenOrder,
            primary = false,
        )
    }
}

@Composable
private fun ReviewView(
    state: LearnState,
    en: Boolean,
    local: List<LessonContentDto>,
    onBack: () -> Unit,
    onAnswer: (WrongItem, Boolean) -> Unit,
) {
    val queue = remember { state.wrong.filter { it.due <= System.currentTimeMillis() }.shuffled() }
    var index by remember { mutableStateOf(0) }
    var picked by remember { mutableStateOf<Int?>(null) }
    val current = queue.getOrNull(index)?.let { localizeWrong(it, local, en) }
    val order = remember(index) { optionOrder(current?.options?.size ?: 0) }

    LearnColumn {
        item(key = "title") {
            Text(
                if (en) "📓 Mistake notebook" else "📓 Hata defteri",
                color = ArgentGold,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (current == null) {
            item(key = "done") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (en) {
                            "All due questions reviewed. Missed ones come back sooner; correct ones return after longer gaps."
                        } else {
                            "Zamanı gelen sorular tamamlandı. Yanlışlar daha erken, doğrular daha geç tekrar gelir."
                        },
                        color = ArgentSilver,
                        fontSize = 12.sp,
                    )
                    CompactButton(if (en) "Done" else "Bitti", onBack)
                }
            }
        } else {
            item(key = "question-$index") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${index + 1}/${queue.size}", color = ArgentMuted, fontSize = 11.sp)
                    Text(current.prompt, color = ArgentSilver, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    order.forEach { option ->
                        OptionRow(
                            text = current.options[option],
                            picked = picked == option,
                            correct = picked?.let { option == current.correct },
                            enabled = picked == null,
                        ) {
                            picked = option
                            onAnswer(current, option == current.correct)
                        }
                    }
                    if (picked != null) {
                        if (current.explanation.isNotBlank()) {
                            Text(
                                current.explanation,
                                color = ArgentMuted,
                                fontSize = 12.sp,
                            )
                        }
                        CompactButton(if (en) "Next" else "Sonraki", {
                            picked = null
                            index++
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamView(
    level: Int,
    local: List<LessonContentDto>,
    en: Boolean,
    onBack: () -> Unit,
    onFinished: (Int, List<WrongItem>) -> Unit,
) {
    // Draw the questions once; switching language only changes their text.
    val drawn =
        remember {
            local
                .filter { it.level == level }
                .flatMap { c ->
                    c.questions.map { c.id to it }
                }.shuffled()
                .take(EXAM_SIZE)
        }
    val questions =
        drawn.map { (lessonId, q) ->
            ExamQuestion(
                lessonId,
                q.id,
                pickText(en, q.promptTr, q.promptEn),
                pickTexts(en, q.optionsTr, q.optionsEn),
                q.correctIndex,
                pickText(en, q.explanationTr, q.explanationEn),
            )
        }
    val orders = remember { drawn.map { optionOrder(it.second.optionsTr.size) } }
    val deadline = remember { System.currentTimeMillis() + EXAM_SECONDS * 1000L }
    var remaining by remember { mutableStateOf(EXAM_SECONDS) }
    var answers by remember { mutableStateOf(emptyMap<Int, Int>()) }
    var finished by remember { mutableStateOf(false) }
    var score by remember { mutableStateOf(0) }

    fun finish() {
        if (finished || questions.isEmpty()) return
        finished = true
        score = questions.indices.count { answers[it] == questions[it].correct } * 100 / questions.size
        val wrong =
            questions.indices.filter { answers[it] != questions[it].correct }.map { i ->
                val q = questions[i]
                WrongItem(q.lessonId, q.id, q.prompt, q.options, q.correct, q.explanation)
            }
        onFinished(score, wrong)
    }

    LaunchedEffect(Unit) {
        while (!finished && remaining > 0) {
            delay(500)
            remaining = ((deadline - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
        }
    }
    LaunchedEffect(remaining == 0) { if (remaining == 0) finish() }

    Column(Modifier.fillMaxSize()) {
        // Outside the scrolling list so the countdown stays visible.
        Row(
            Modifier.fillMaxWidth().background(ArgentPanel).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "⏱ ${learnLevelName(level, en)} ${if (en) "exam" else "sınavı"}" +
                    if (!finished) "  ·  %d:%02d".format(remaining / 60, remaining % 60) else "  ·  %$score",
                color =
                    if (!finished) {
                        ArgentGold
                    } else if (score >= LEARN_PASS_SCORE) {
                        ArgentGreen
                    } else {
                        ArgentRed
                    },
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (!finished && questions.isNotEmpty()) CompactButton(if (en) "Finish exam" else "Sınavı bitir", ::finish)
            CompactButton(if (en) "← Lessons" else "← Dersler", onBack, primary = false)
        }
        LearnColumn {
            if (questions.isEmpty()) {
                item {
                    Text(
                        if (en) "No questions available for this level." else "Bu seviye için soru yok.",
                        color = ArgentMuted,
                        fontSize = 12.sp,
                    )
                }
            }
            questions.forEachIndexed { index, q ->
                item(key = "exam-$index") {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "${index + 1}. ${q.prompt}",
                            color = ArgentSilver,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        orders[index].forEach { option ->
                            OptionRow(
                                text = q.options.getOrElse(option) { "" },
                                picked = answers[index] == option,
                                correct = if (finished) option == q.correct else null,
                                enabled = !finished,
                            ) { answers = answers + (index to option) }
                        }
                        if (finished &&
                            q.explanation.isNotBlank()
                        ) {
                            Text(q.explanation, color = ArgentMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
