package com.argent.android

import android.content.Context
import com.argent.client.core.LessonAnswerResultDto
import com.argent.client.core.LessonContentDto
import com.argent.client.core.LessonDetailDto
import com.argent.client.core.LessonQuestionPublicDto
import com.argent.client.core.LessonResultDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Offline-first learning data: a bundled catalogue (assets/learning/lessons.json) plus on-device progress. */

internal const val LEARN_PASS_SCORE = 70
private const val DAY_MS = 86_400_000L

internal data class LearnCat(val id: String, val tr: String, val en: String, val icon: String)

internal val LearnCats = listOf(
    LearnCat("basics", "Temeller", "Fundamentals", "📘"),
    LearnCat("orders", "Emir türleri", "Order types", "🧾"),
    LearnCat("technical", "Teknik analiz", "Technical analysis", "📈"),
    LearnCat("risk", "Risk yönetimi", "Risk management", "🛡️"),
    LearnCat("psychology", "Trader psikolojisi", "Trading psychology", "🧠"),
    LearnCat("markets", "BIST ve kripto", "BIST & crypto", "🌍"),
    LearnCat("data", "Veri ve API", "Data & API", "🔌"),
)

internal fun learnLevelName(level: Int, en: Boolean) = when (level) {
    1 -> if (en) "Beginner" else "Başlangıç"
    2 -> if (en) "Intermediate" else "Orta"
    else -> if (en) "Advanced" else "İleri"
}

@Serializable
internal data class WrongItem(
    val lessonId: String,
    val qid: String,
    val prompt: String,
    val options: List<String>,
    val correct: Int,
    val explanation: String = "",
    val box: Int = 0,
    val due: Long = 0,
) { val key: String get() = "$lessonId/$qid" }

@Serializable
internal data class LearnState(
    val done: Map<String, Int> = emptyMap(),
    val doneAt: Map<String, Long> = emptyMap(),
    val wrong: List<WrongItem> = emptyList(),
    val exams: Map<String, Int> = emptyMap(),
)

internal class LearnStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("argent-learn", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    var state: LearnState
        get() = runCatching { json.decodeFromString(LearnState.serializer(), prefs.getString("state", "").orEmpty()) }.getOrDefault(LearnState())
        set(value) { prefs.edit().putString("state", json.encodeToString(LearnState.serializer(), value)).apply() }
}

internal object LocalLessons {
    @Volatile private var cache: List<LessonContentDto>? = null

    fun load(context: Context): List<LessonContentDto> {
        cache?.let { return it }
        val parsed = runCatching {
            val text = context.applicationContext.assets.open("learning/lessons.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            Json { ignoreUnknownKeys = true }.decodeFromString(ListSerializer(LessonContentDto.serializer()), text)
        }.getOrDefault(emptyList()).filter { it.active }
        if (parsed.isNotEmpty()) cache = parsed
        return parsed
    }
}

private fun pick(en: Boolean, tr: String, e: String) = if (en && e.isNotBlank()) e else tr
private fun pickList(en: Boolean, tr: List<String>, e: List<String>) = if (en && e.isNotEmpty()) e else tr

internal fun readMinutesOf(c: LessonContentDto, en: Boolean): Int {
    val words = (pickList(en, c.bodyTr, c.bodyEn) + pickList(en, c.stepsTr, c.stepsEn) + pickList(en, c.mistakesTr, c.mistakesEn))
        .sumOf { it.trim().split(Regex("\\s+")).size }
    return (words / 170 + 1).coerceAtLeast(1)
}

internal fun localDetail(c: LessonContentDto, en: Boolean, st: LearnState): LessonDetailDto =
    LessonDetailDto(
        id = c.id, category = c.category, level = c.level, title = pick(en, c.titleTr, c.titleEn),
        body = pickList(en, c.bodyTr, c.bodyEn), example = pick(en, c.exampleTr, c.exampleEn),
        chart = c.chart, chartCaption = pick(en, c.chartCaptionTr, c.chartCaptionEn), aiPrompt = pick(en, c.aiPromptTr, c.aiPromptEn),
        questions = c.questions.map { q -> LessonQuestionPublicDto(q.id, pick(en, q.promptTr, q.promptEn), if (en && q.optionsEn.isNotEmpty()) q.optionsEn else q.optionsTr) },
        completed = st.done.containsKey(c.id), score = st.done[c.id],
        steps = pickList(en, c.stepsTr, c.stepsEn), mistakes = pickList(en, c.mistakesTr, c.mistakesEn), glossary = pickList(en, c.glossaryTr, c.glossaryEn),
        chartSymbol = c.chartSymbol, interactive = c.interactive, readMinutes = readMinutesOf(c, en),
    )

/**
 * Random on-screen order of a question's options: element i is the ORIGINAL index shown at position i.
 * Answers, grading and the mistake notebook keep using original indices, so only the display is shuffled
 * (the bundled/server content has every correct answer first). A fresh order is drawn every time a quiz is opened.
 */
internal fun optionOrder(size: Int): List<Int> = (0 until size).shuffled()

internal fun gradeLocal(c: LessonContentDto, answers: Map<String, Int>, en: Boolean): LessonResultDto {
    val results = c.questions.map { q ->
        LessonAnswerResultDto(q.id, answers[q.id] == q.correctIndex, q.correctIndex, pick(en, q.explanationTr, q.explanationEn))
    }
    val score = results.count { it.correct } * 100 / results.size.coerceAtLeast(1)
    return LessonResultDto(c.id, score, score >= LEARN_PASS_SCORE, results)
}

internal fun removeWrong(st: LearnState, keys: Collection<String>): LearnState =
    if (keys.isEmpty()) st else st.copy(wrong = st.wrong.filterNot { it.key in keys })

internal fun addWrong(st: LearnState, items: List<WrongItem>): LearnState {
    if (items.isEmpty()) return st
    val keys = items.map { it.key }.toSet()
    val now = System.currentTimeMillis()
    return st.copy(wrong = st.wrong.filterNot { it.key in keys } + items.map { it.copy(box = 0, due = now) })
}

/** Leitner-style spaced repetition: 1, 3, 7, 14, 30 days; a miss starts again. */
internal fun reviewResult(st: LearnState, item: WrongItem, correct: Boolean): LearnState {
    val intervals = longArrayOf(1, 3, 7, 14, 30)
    val rest = st.wrong.filterNot { it.key == item.key }
    val now = System.currentTimeMillis()
    return if (!correct) {
        st.copy(wrong = rest + item.copy(box = 0, due = now + 10 * 60_000L))
    } else {
        val nextBox = item.box + 1
        if (nextBox > intervals.size) st.copy(wrong = rest) else st.copy(wrong = rest + item.copy(box = nextBox, due = now + intervals[nextBox - 1] * DAY_MS))
    }
}

internal data class UiLesson(
    val id: String, val category: String, val level: Int, val title: String, val summary: String,
    val questions: Int, val minutes: Int, val completed: Boolean, val score: Int?,
)

internal fun levelUnlocked(all: List<UiLesson>, level: Int): Boolean {
    if (level <= 1) return true
    val previous = all.filter { it.level == level - 1 }
    if (previous.isEmpty()) return levelUnlocked(all, level - 1)
    return previous.count { it.completed } * 100 >= previous.size * 60 && levelUnlocked(all, level - 1)
}

/**
 * The gateway answers in Turkish whenever a lesson row in its database has no English text (older rows were seeded
 * before the English course was complete). The bundled course is always complete, so in English mode every field that
 * still comes back identical to the Turkish original (or empty) is replaced with the bundled English text.
 */
private fun englishOr(server: String, tr: String, en: String): String =
    if (en.isNotBlank() && (server.isBlank() || server == tr) && en != tr) en else server

private fun englishOrList(server: List<String>, tr: List<String>, en: List<String>): List<String> =
    if (en.isNotEmpty() && (server.isEmpty() || server == tr) && en != tr) en else server

internal fun preferBundledEnglish(server: LessonDetailDto, c: LessonContentDto?, en: Boolean): LessonDetailDto {
    if (!en || c == null) return server
    return server.copy(
        title = englishOr(server.title, c.titleTr, c.titleEn),
        body = englishOrList(server.body, c.bodyTr, c.bodyEn),
        example = englishOr(server.example, c.exampleTr, c.exampleEn),
        chartCaption = englishOr(server.chartCaption, c.chartCaptionTr, c.chartCaptionEn),
        aiPrompt = englishOr(server.aiPrompt, c.aiPromptTr, c.aiPromptEn),
        steps = englishOrList(server.steps, c.stepsTr, c.stepsEn),
        mistakes = englishOrList(server.mistakes, c.mistakesTr, c.mistakesEn),
        glossary = englishOrList(server.glossary, c.glossaryTr, c.glossaryEn),
        questions = server.questions.map { q ->
            val bundled = c.questions.firstOrNull { it.id == q.id } ?: return@map q
            q.copy(
                prompt = englishOr(q.prompt, bundled.promptTr, bundled.promptEn),
                options = if (bundled.optionsEn.size == q.options.size) englishOrList(q.options, bundled.optionsTr, bundled.optionsEn) else q.options,
            )
        },
    )
}

internal fun preferBundledEnglish(server: LessonResultDto, c: LessonContentDto?, en: Boolean): LessonResultDto {
    if (!en || c == null) return server
    return server.copy(
        results = server.results.map { r ->
            val q = c.questions.firstOrNull { it.id == r.questionId } ?: return@map r
            r.copy(explanation = englishOr(r.explanation, q.explanationTr, q.explanationEn))
        },
    )
}

internal fun preferBundledEnglishText(server: String, tr: String, en: String, useEnglish: Boolean): String =
    if (useEnglish) englishOr(server, tr, en) else server

/** Mistake-notebook entries are stored in the language that was active when they were missed; show them in the current one. */
internal fun localizeWrong(item: WrongItem, local: List<LessonContentDto>, en: Boolean): WrongItem {
    val q = local.firstOrNull { it.id == item.lessonId }?.questions?.firstOrNull { it.id == item.qid } ?: return item
    val optionsOk = (if (en) q.optionsEn else q.optionsTr).size == item.options.size
    return item.copy(
        prompt = if (en) q.promptEn.ifBlank { q.promptTr } else q.promptTr,
        options = if (!optionsOk) item.options else if (en && q.optionsEn.isNotEmpty()) q.optionsEn else q.optionsTr,
        explanation = if (en) q.explanationEn.ifBlank { q.explanationTr } else q.explanationTr,
    )
}
