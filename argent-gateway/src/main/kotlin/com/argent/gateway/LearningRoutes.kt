package com.argent.gateway

import com.argent.gateway.api.ErrorResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean
import javax.sql.DataSource

@Serializable
data class LessonQuestion(
    val id: String,
    val promptTr: String,
    val promptEn: String,
    val optionsTr: List<String>,
    val optionsEn: List<String>,
    val correctIndex: Int,
    val explanationTr: String = "",
    val explanationEn: String = "",
)

@Serializable
data class LessonContent(
    val id: String,
    val category: String,
    val level: Int,
    val order: Int = 0,
    val titleTr: String,
    val titleEn: String,
    val summaryTr: String = "",
    val summaryEn: String = "",
    val bodyTr: List<String>,
    val bodyEn: List<String>,
    val exampleTr: String = "",
    val exampleEn: String = "",
    val chart: List<Double> = emptyList(),
    val chartCaptionTr: String = "",
    val chartCaptionEn: String = "",
    val aiPromptTr: String = "",
    val aiPromptEn: String = "",
    val stepsTr: List<String> = emptyList(),
    val stepsEn: List<String> = emptyList(),
    val mistakesTr: List<String> = emptyList(),
    val mistakesEn: List<String> = emptyList(),
    val glossaryTr: List<String> = emptyList(),
    val glossaryEn: List<String> = emptyList(),
    val chartSymbol: String = "",
    val interactive: String = "",
    val questions: List<LessonQuestion>,
    val active: Boolean = true,
)

@Serializable data class LessonSummaryDto(val id: String, val category: String, val level: Int, val title: String, val summary: String, val questionCount: Int, val completed: Boolean, val score: Int? = null, val readMinutes: Int = 1)
@Serializable data class LessonCategoryDto(val id: String, val title: String, val icon: String, val lessons: List<LessonSummaryDto>, val completed: Int, val total: Int)
@Serializable data class LearningCatalogDto(val categories: List<LessonCategoryDto>, val completed: Int, val total: Int, val percent: Int, val streak: Int, val dailyTaskDone: Boolean, val dailyTaskTitle: String, val xp: Long)
@Serializable data class LessonQuestionPublicDto(val id: String, val prompt: String, val options: List<String>)
@Serializable data class LessonDetailDto(val id: String, val category: String, val level: Int, val title: String, val body: List<String>, val example: String, val chart: List<Double>, val chartCaption: String, val aiPrompt: String, val questions: List<LessonQuestionPublicDto>, val completed: Boolean, val score: Int? = null, val steps: List<String> = emptyList(), val mistakes: List<String> = emptyList(), val glossary: List<String> = emptyList(), val chartSymbol: String = "", val interactive: String = "", val readMinutes: Int = 1)
@Serializable data class LessonSubmitRequest(val answers: Map<String, Int>)
@Serializable data class LessonAnswerResultDto(val questionId: String, val correct: Boolean, val correctIndex: Int, val explanation: String)
@Serializable data class LessonResultDto(val lessonId: String, val score: Int, val passed: Boolean, val results: List<LessonAnswerResultDto>, val newBadges: List<String> = emptyList())

private val lessonJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val seeded = AtomicBoolean(false)

private data class CategorySpec(val id: String, val titleTr: String, val titleEn: String, val icon: String)

private val categories =
    listOf(
        CategorySpec("basics", "Temeller", "Fundamentals", "📘"),
        CategorySpec("orders", "Emir türleri", "Order types", "🧾"),
        CategorySpec("technical", "Teknik analiz", "Technical analysis", "📈"),
        CategorySpec("risk", "Risk yönetimi", "Risk management", "🛡️"),
        CategorySpec("psychology", "Trader psikolojisi", "Trading psychology", "🧠"),
        CategorySpec("markets", "BIST ve kripto", "BIST & crypto", "🌍"),
        CategorySpec("data", "Veri ve API", "Data & API", "🔌"),
    )

private const val PASS_SCORE = 70

private fun pick(en: Boolean, tr: String, enText: String) = if (en && enText.isNotBlank()) enText else tr
private fun pickList(en: Boolean, tr: List<String>, enList: List<String>) = if (en && enList.isNotEmpty()) enList else tr
private fun readMinutes(l: LessonContent, en: Boolean): Int {
    val words = pickList(en, l.bodyTr, l.bodyEn).plus(pickList(en, l.stepsTr, l.stepsEn)).plus(pickList(en, l.mistakesTr, l.mistakesEn)).sumOf { it.split(Regex("\\s+")).size }
    return (words / 170 + 1).coerceAtLeast(1)
}

private val lessonLog = LoggerFactory.getLogger("ArgentLearning")

/** Lessons bundled in the jar; used to seed the database and as a fallback if the database has none. */
private val bundledLessons: List<LessonContent> by lazy {
    runCatching {
        val text = object {}.javaClass.getResourceAsStream("/learning/lessons.json")?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("lessons.json missing from the jar")
        lessonJson.decodeFromString<List<LessonContent>>(text).mapIndexed { index, l -> if (l.order != 0) l else l.copy(order = index + 1) }
    }.onFailure { lessonLog.error("Bundled lessons could not be read: {}", it.toString()) }.getOrDefault(emptyList())
}

/** Inserts bundled lessons; an existing row is replaced only if it is an older-format lesson, so newer admin edits are kept. */
private fun ensureSeeded(ds: DataSource) {
    if (!seeded.compareAndSet(false, true)) return
    runCatching {
        val now = System.currentTimeMillis()
        ds.connection.use { c ->
            c.prepareStatement("INSERT INTO learning_lessons(id,sort_order,active,content,updated_at) VALUES (?,?,TRUE,?,?) ON CONFLICT(id) DO UPDATE SET content=EXCLUDED.content,sort_order=EXCLUDED.sort_order,updated_at=EXCLUDED.updated_at WHERE learning_lessons.content NOT LIKE '%\"stepsTr\"%'").use { s ->
                bundledLessons.forEach { lesson ->
                    s.setString(1, lesson.id); s.setInt(2, lesson.order)
                    s.setString(3, lessonJson.encodeToString(LessonContent.serializer(), lesson)); s.setLong(4, now)
                    s.addBatch()
                }
                s.executeBatch()
            }
        }
    }.onFailure { seeded.set(false); lessonLog.error("Lesson seeding failed: {}", it.toString()) }
}

/** Lets other services (profile/XP) make sure the lesson catalogue exists before counting it. */
internal fun ensureLessonsSeeded(ds: DataSource) = ensureSeeded(ds)

private fun loadLessons(ds: DataSource, includeInactive: Boolean = false): List<LessonContent> {
    ensureSeeded(ds)
    val fromDb =
        runCatching {
            ds.connection.use { c ->
                c.prepareStatement("SELECT content,active FROM learning_lessons ${if (includeInactive) "" else "WHERE active=TRUE"} ORDER BY sort_order,id").use { s ->
                    s.executeQuery().use { r ->
                        buildList {
                            while (r.next()) {
                                runCatching { lessonJson.decodeFromString<LessonContent>(r.getString(1)).copy(active = r.getBoolean(2)) }
                                    .onFailure { lessonLog.warn("Skipping unreadable lesson row: {}", it.toString()) }
                                    .getOrNull()?.let(::add)
                            }
                        }
                    }
                }
            }
        }.onFailure { lessonLog.error("Lessons could not be read from the database: {}", it.toString()) }.getOrDefault(emptyList())
    return fromDb.ifEmpty { bundledLessons }
}

private fun progressOf(ds: DataSource, userId: String): Map<String, Pair<Long, Int>> =
    ds.connection.use { c ->
        c.prepareStatement("SELECT lesson_id,completed_at,quiz_score FROM user_learning_progress WHERE user_id=?").use { s ->
            s.setString(1, userId)
            s.executeQuery().use { r -> buildMap { while (r.next()) put(r.getString(1), r.getLong(2) to r.getInt(3)) } }
        }
    }

private fun validate(lesson: LessonContent): String? =
    when {
        !lesson.id.matches(Regex("[a-z0-9-]{1,64}")) -> "Lesson id must use lowercase letters, digits and dashes."
        lesson.category !in categories.map { it.id } -> "Unknown category. Use: ${categories.joinToString { it.id }}."
        lesson.level !in 1..3 -> "Level must be 1, 2 or 3."
        lesson.bodyTr.isEmpty() -> "Provide Turkish body paragraphs (English is optional and falls back to Turkish)."
        lesson.questions.size !in 3..10 -> "Provide between 3 and 8 questions."
        lesson.questions.any { (it.optionsEn.isNotEmpty() && it.optionsTr.size != it.optionsEn.size) || it.optionsTr.size !in 2..5 || it.correctIndex !in it.optionsTr.indices } -> "Each question needs matching 2–5 options and a valid correctIndex."
        lesson.questions.map { it.id }.toSet().size != lesson.questions.size -> "Question ids must be unique."
        else -> null
    }

internal fun Route.registerLearningRoutes(ctx: GatewayRouteContext) {
    authenticate("auth") {
        get("/api/v1/learning/catalog") {
            val p = call.requireArgentPrincipal()
            val en = call.request.queryParameters["language"]?.startsWith("en", ignoreCase = true) == true
            val lessons = loadLessons(ctx.dataSource)
            val progress = progressOf(ctx.dataSource, p.userId)
            val startOfDay = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
            val stats = ctx.gamification().stats(p.userId, p.accountId)
            val cats =
                categories.mapNotNull { cat ->
                    val items = lessons.filter { it.category == cat.id }.sortedWith(compareBy({ it.level }, { it.order }))
                    if (items.isEmpty()) return@mapNotNull null
                    LessonCategoryDto(
                        id = cat.id,
                        title = if (en) cat.titleEn else cat.titleTr,
                        icon = cat.icon,
                        lessons = items.map { l ->
                            LessonSummaryDto(l.id, l.category, l.level, pick(en, l.titleTr, l.titleEn), pick(en, l.summaryTr, l.summaryEn), l.questions.size, progress.containsKey(l.id), progress[l.id]?.second, readMinutes(l, en))
                        },
                        completed = items.count { progress.containsKey(it.id) },
                        total = items.size,
                    )
                }
            val total = lessons.size
            val done = lessons.count { progress.containsKey(it.id) }
            call.respond(
                LearningCatalogDto(
                    categories = cats,
                    completed = done,
                    total = total,
                    percent = if (total == 0) 0 else done * 100 / total,
                    streak = stats.streak,
                    dailyTaskDone = progress.values.any { it.first >= startOfDay },
                    dailyTaskTitle = if (en) "Complete one lesson today" else "Bugün bir ders tamamla",
                    xp = stats.xp,
                ),
            )
        }

        get("/api/v1/learning/lesson/{id}") {
            val p = call.requireArgentPrincipal()
            val en = call.request.queryParameters["language"]?.startsWith("en", ignoreCase = true) == true
            val lesson = loadLessons(ctx.dataSource).firstOrNull { it.id == call.parameters["id"] }
                ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Lesson not found."))
            val progress = progressOf(ctx.dataSource, p.userId)[lesson.id]
            call.respond(
                LessonDetailDto(
                    id = lesson.id,
                    category = lesson.category,
                    level = lesson.level,
                    title = pick(en, lesson.titleTr, lesson.titleEn),
                    body = pickList(en, lesson.bodyTr, lesson.bodyEn),
                    example = pick(en, lesson.exampleTr, lesson.exampleEn),
                    chart = lesson.chart,
                    chartCaption = pick(en, lesson.chartCaptionTr, lesson.chartCaptionEn),
                    aiPrompt = pick(en, lesson.aiPromptTr, lesson.aiPromptEn),
                    questions = lesson.questions.map { q -> LessonQuestionPublicDto(q.id, pick(en, q.promptTr, q.promptEn), if (en && q.optionsEn.isNotEmpty()) q.optionsEn else q.optionsTr) },
                    completed = progress != null,
                    score = progress?.second,
                    steps = pickList(en, lesson.stepsTr, lesson.stepsEn),
                    mistakes = pickList(en, lesson.mistakesTr, lesson.mistakesEn),
                    glossary = pickList(en, lesson.glossaryTr, lesson.glossaryEn),
                    chartSymbol = lesson.chartSymbol,
                    interactive = lesson.interactive,
                    readMinutes = readMinutes(lesson, en),
                ),
            )
        }

        post("/api/v1/learning/lesson/{id}/submit") {
            val p = call.requireArgentPrincipal()
            val en = call.request.queryParameters["language"]?.startsWith("en", ignoreCase = true) == true
            val lesson = loadLessons(ctx.dataSource).firstOrNull { it.id == call.parameters["id"] }
                ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Lesson not found."))
            val body = call.receive<LessonSubmitRequest>()
            if (body.answers.keys != lesson.questions.map { it.id }.toSet()) {
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Answer every quiz question."))
            }
            val results = lesson.questions.map { q ->
                LessonAnswerResultDto(q.id, body.answers[q.id] == q.correctIndex, q.correctIndex, pick(en, q.explanationTr, q.explanationEn))
            }
            val score = results.count { it.correct } * 100 / results.size
            val passed = score >= PASS_SCORE
            var newBadges = emptyList<String>()
            if (passed) {
                val now = System.currentTimeMillis()
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("INSERT INTO user_learning_progress(user_id,lesson_id,completed_at,quiz_score) VALUES (?,?,?,?) ON CONFLICT(user_id,lesson_id) DO UPDATE SET completed_at=EXCLUDED.completed_at,quiz_score=GREATEST(user_learning_progress.quiz_score,EXCLUDED.quiz_score)").use { s ->
                        s.setString(1, p.userId); s.setString(2, lesson.id); s.setLong(3, now); s.setInt(4, score); s.executeUpdate()
                    }
                }
                val gamification = ctx.gamification()
                gamification.recordActivity(p.userId)
                val fresh = gamification.award(p.userId, gamification.stats(p.userId, p.accountId, fresh = true))
                newBadges = fresh.mapNotNull { code -> Gamification.badges.firstOrNull { it.code == code }?.let { if (en) it.titleEn else it.titleTr } }
            }
            call.respond(LessonResultDto(lesson.id, score, passed, results, newBadges))
        }

        get("/api/v1/admin/learning/lessons") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@get call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            call.respond(loadLessons(ctx.dataSource, includeInactive = true))
        }

        put("/api/v1/admin/learning/lessons/{id}") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@put call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val id = call.parameters["id"].orEmpty()
            val lesson = call.receive<LessonContent>().copy(id = id)
            validate(lesson)?.let { return@put call.respond(HttpStatusCode.BadRequest, ErrorResponse(it)) }
            ensureSeeded(ctx.dataSource)
            ctx.dataSource.connection.use { c ->
                c.prepareStatement(
                    "INSERT INTO learning_lessons(id,sort_order,active,content,updated_at) VALUES (?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET sort_order=EXCLUDED.sort_order,active=EXCLUDED.active,content=EXCLUDED.content,updated_at=EXCLUDED.updated_at",
                ).use { s ->
                    s.setString(1, id); s.setInt(2, if (lesson.order != 0) lesson.order else 1000); s.setBoolean(3, lesson.active)
                    s.setString(4, lessonJson.encodeToString(LessonContent.serializer(), lesson)); s.setLong(5, System.currentTimeMillis())
                    s.executeUpdate()
                }
            }
            call.respond(lesson)
        }

        delete("/api/v1/admin/learning/lessons/{id}") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@delete call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val id = call.parameters["id"].orEmpty()
            val changed = ctx.dataSource.connection.use { c ->
                c.prepareStatement("UPDATE learning_lessons SET active=FALSE,updated_at=? WHERE id=?").use { s -> s.setLong(1, System.currentTimeMillis()); s.setString(2, id); s.executeUpdate() }
            }
            if (changed == 0) call.respond(HttpStatusCode.NotFound, ErrorResponse("Lesson not found.")) else call.respond(mapOf("deactivated" to true))
        }
    }
}
