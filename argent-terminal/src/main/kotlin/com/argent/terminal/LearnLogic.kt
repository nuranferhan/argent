@file:Suppress("ktlint:standard:max-line-length")

package com.argent.terminal

import com.argent.client.core.LessonAnswerResultDto
import com.argent.client.core.LessonContentDto
import com.argent.client.core.LessonDetailDto
import com.argent.client.core.LessonQuestionPublicDto
import com.argent.client.core.LessonResultDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Offline-first learning data (bundled catalogue + on-device progress), mirroring the Android app. */

internal const val LEARN_PASS_SCORE = 70
internal const val LEARN_DAY_MS = 86_400_000L
private const val RETRY_DELAY_MS = 10 * 60_000L
private const val WORDS_PER_MINUTE = 170

internal data class LearnCat(
    val id: String,
    val tr: String,
    val en: String,
    val icon: String,
)

internal val LearnCats =
    listOf(
        LearnCat("basics", "Temeller", "Fundamentals", "📘"),
        LearnCat("orders", "Emir türleri", "Order types", "🧾"),
        LearnCat("technical", "Teknik analiz", "Technical analysis", "📈"),
        LearnCat("risk", "Risk yönetimi", "Risk management", "🛡️"),
        LearnCat("psychology", "Trader psikolojisi", "Trading psychology", "🧠"),
        LearnCat("markets", "BIST ve kripto", "BIST & crypto", "🌍"),
        LearnCat("data", "Veri ve API", "Data & API", "🔌"),
    )

internal fun learnLevelName(
    level: Int,
    en: Boolean,
) = when (level) {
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
) {
    val key: String get() = "$lessonId/$qid"
}

@Serializable
internal data class LearnState(
    val done: Map<String, Int> = emptyMap(),
    val doneAt: Map<String, Long> = emptyMap(),
    val wrong: List<WrongItem> = emptyList(),
    val exams: Map<String, Int> = emptyMap(),
)

private val learnJson =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

/** Progress is kept in a small file because java.util.prefs limits a value to 8 KB. */
internal class LearnStore(
    private val file: File = File(System.getProperty("user.home"), ".argent/learn-state.json"),
) {
    fun load(): LearnState =
        runCatching {
            learnJson.decodeFromString(LearnState.serializer(), file.readText())
        }.getOrDefault(LearnState())

    fun save(state: LearnState) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(learnJson.encodeToString(LearnState.serializer(), state))
        }
    }
}

internal object LocalLessons {
    val all: List<LessonContentDto> by lazy {
        runCatching {
            val stream = checkNotNull(LocalLessons::class.java.getResourceAsStream("/learning/lessons.json"))
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            learnJson.decodeFromString(ListSerializer(LessonContentDto.serializer()), text)
        }.getOrDefault(emptyList()).filter { it.active }
    }
}

internal fun pickText(
    en: Boolean,
    tr: String,
    english: String,
) = if (en && english.isNotBlank()) english else tr

internal fun pickTexts(
    en: Boolean,
    tr: List<String>,
    english: List<String>,
) = if (en && english.isNotEmpty()) english else tr

internal fun readMinutesOf(
    c: LessonContentDto,
    en: Boolean,
): Int {
    val texts =
        pickTexts(en, c.bodyTr, c.bodyEn) + pickTexts(en, c.stepsTr, c.stepsEn) +
            pickTexts(en, c.mistakesTr, c.mistakesEn)
    val words = texts.sumOf { it.trim().split(Regex("\\s+")).size }
    return (words / WORDS_PER_MINUTE + 1).coerceAtLeast(1)
}

internal fun localDetail(
    c: LessonContentDto,
    en: Boolean,
    state: LearnState,
): LessonDetailDto =
    LessonDetailDto(
        id = c.id,
        category = c.category,
        level = c.level,
        title = pickText(en, c.titleTr, c.titleEn),
        body = pickTexts(en, c.bodyTr, c.bodyEn),
        example = pickText(en, c.exampleTr, c.exampleEn),
        chart = c.chart,
        chartCaption = pickText(en, c.chartCaptionTr, c.chartCaptionEn),
        aiPrompt = pickText(en, c.aiPromptTr, c.aiPromptEn),
        questions =
            c.questions.map { q ->
                LessonQuestionPublicDto(
                    q.id,
                    pickText(en, q.promptTr, q.promptEn),
                    pickTexts(en, q.optionsTr, q.optionsEn),
                )
            },
        completed = c.id in state.done,
        score = state.done[c.id],
        steps = pickTexts(en, c.stepsTr, c.stepsEn),
        mistakes = pickTexts(en, c.mistakesTr, c.mistakesEn),
        glossary = pickTexts(en, c.glossaryTr, c.glossaryEn),
        chartSymbol = c.chartSymbol,
        interactive = c.interactive,
        readMinutes = readMinutesOf(c, en),
    )

/** Element i is the original option index shown at position i; grading keeps using original indices. */
internal fun optionOrder(size: Int): List<Int> = (0 until size).shuffled()

internal fun gradeLocal(
    c: LessonContentDto,
    answers: Map<String, Int>,
    en: Boolean,
): LessonResultDto {
    val results =
        c.questions.map { q ->
            LessonAnswerResultDto(
                q.id,
                answers[q.id] == q.correctIndex,
                q.correctIndex,
                pickText(en, q.explanationTr, q.explanationEn),
            )
        }
    val score = results.count { it.correct } * 100 / results.size.coerceAtLeast(1)
    return LessonResultDto(c.id, score, score >= LEARN_PASS_SCORE, results)
}

/** Records a submitted quiz: progress when passed, mistake notebook updated either way. */
internal fun applyResult(
    state: LearnState,
    detail: LessonDetailDto,
    result: LessonResultDto,
    now: Long = System.currentTimeMillis(),
): LearnState {
    var next = state
    if (result.passed) {
        val best = maxOf(result.score, state.done[detail.id] ?: 0)
        next = next.copy(done = next.done + (detail.id to best), doneAt = next.doneAt + (detail.id to now))
    }
    val solved =
        result.results
            .filter { it.correct }
            .map { "${detail.id}/${it.questionId}" }
            .toSet()
    val missed =
        detail.questions.mapNotNull { q ->
            val r = result.results.firstOrNull { it.questionId == q.id }
            if (r != null &&
                !r.correct
            ) {
                WrongItem(detail.id, q.id, q.prompt, q.options, r.correctIndex, r.explanation)
            } else {
                null
            }
        }
    return addWrong(next.copy(wrong = next.wrong.filterNot { it.key in solved }), missed, now)
}

internal fun addWrong(
    state: LearnState,
    items: List<WrongItem>,
    now: Long = System.currentTimeMillis(),
): LearnState {
    if (items.isEmpty()) return state
    val keys = items.map { it.key }.toSet()
    return state.copy(wrong = state.wrong.filterNot { it.key in keys } + items.map { it.copy(box = 0, due = now) })
}

/** Leitner-style spaced repetition: 1, 3, 7, 14, 30 days; a miss starts again. */
internal fun reviewResult(
    state: LearnState,
    item: WrongItem,
    correct: Boolean,
    now: Long = System.currentTimeMillis(),
): LearnState {
    val intervals = longArrayOf(1, 3, 7, 14, 30)
    val rest = state.wrong.filterNot { it.key == item.key }
    if (!correct) return state.copy(wrong = rest + item.copy(box = 0, due = now + RETRY_DELAY_MS))
    val box = item.box + 1
    if (box > intervals.size) return state.copy(wrong = rest)
    return state.copy(wrong = rest + item.copy(box = box, due = now + intervals[box - 1] * LEARN_DAY_MS))
}

/** Shows a stored mistake in the currently selected language. */
internal fun localizeWrong(
    item: WrongItem,
    local: List<LessonContentDto>,
    en: Boolean,
): WrongItem {
    val q = local.firstOrNull { it.id == item.lessonId }?.questions?.firstOrNull { it.id == item.qid } ?: return item
    val options = pickTexts(en, q.optionsTr, q.optionsEn)
    return item.copy(
        prompt = pickText(en, q.promptTr, q.promptEn),
        options = if (options.size == item.options.size) options else item.options,
        explanation = pickText(en, q.explanationTr, q.explanationEn),
    )
}

internal data class UiLesson(
    val id: String,
    val category: String,
    val level: Int,
    val title: String,
    val summary: String,
    val questions: Int,
    val minutes: Int,
    val completed: Boolean,
    val score: Int?,
)

/** A level opens once 60% of the previous level is completed. */
internal fun levelUnlocked(
    all: List<UiLesson>,
    level: Int,
): Boolean {
    if (level <= 1) return true
    val previous = all.filter { it.level == level - 1 }
    if (previous.isEmpty()) return levelUnlocked(all, level - 1)
    return previous.count { it.completed } * 100 >= previous.size * 60 && levelUnlocked(all, level - 1)
}

/** The server falls back to Turkish for rows without English text; use the bundled English instead. */
private fun englishOr(
    server: String,
    tr: String,
    en: String,
): String = if (en.isNotBlank() && (server.isBlank() || server == tr)) en else server

private fun englishOrList(
    server: List<String>,
    tr: List<String>,
    en: List<String>,
): List<String> = if (en.isNotEmpty() && (server.isEmpty() || server == tr)) en else server

internal fun preferBundledEnglish(
    server: LessonDetailDto,
    c: LessonContentDto?,
    en: Boolean,
): LessonDetailDto {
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
        questions =
            server.questions.map { q ->
                val bundled = c.questions.firstOrNull { it.id == q.id } ?: return@map q
                q.copy(
                    prompt = englishOr(q.prompt, bundled.promptTr, bundled.promptEn),
                    options =
                        if (bundled.optionsEn.size ==
                            q.options.size
                        ) {
                            englishOrList(q.options, bundled.optionsTr, bundled.optionsEn)
                        } else {
                            q.options
                        },
                )
            },
    )
}

internal fun preferBundledEnglish(
    server: LessonResultDto,
    c: LessonContentDto?,
    en: Boolean,
): LessonResultDto {
    if (!en || c == null) return server
    return server.copy(
        results =
            server.results.map { r ->
                val q = c.questions.firstOrNull { it.id == r.questionId } ?: return@map r
                r.copy(explanation = englishOr(r.explanation, q.explanationTr, q.explanationEn))
            },
    )
}

internal fun preferBundledEnglishText(
    server: String,
    tr: String,
    english: String,
    en: Boolean,
): String = if (en) englishOr(server, tr, english) else server
