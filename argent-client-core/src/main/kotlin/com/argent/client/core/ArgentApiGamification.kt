package com.argent.client.core

import kotlinx.serialization.Serializable

@Serializable data class BadgeDto(val code: String, val title: String, val description: String, val icon: String, val earned: Boolean, val earnedAt: Long? = null, val isNew: Boolean = false, val progress: Int = 0, val target: Int = 1, val tier: String = "bronze")
@Serializable data class ContestHistoryDto(val contestId: String, val name: String, val rank: Int, val participants: Int, val returnPercent: String, val endedAt: Long)
@Serializable data class ProfileDto(
    val userId: String,
    val displayName: String,
    val email: String,
    val role: String,
    val level: Int,
    val xp: Long,
    val xpIntoLevel: Long,
    val xpForNextLevel: Long,
    val league: String,
    val nextLeague: String? = null,
    val xpToNextLeague: Long? = null,
    val streak: Int = 0,
    val bestStreak: Int = 0,
    val lessonsCompleted: Int = 0,
    val lessonsTotal: Int = 0,
    val tradesCount: Int = 0,
    val contestsJoined: Int = 0,
    val bestContestRank: Int? = null,
    val closedTrades: Int = 0,
    val winRate: String = "0",
    val realizedPnl: String = "0",
    val contestHistory: List<ContestHistoryDto> = emptyList(),
    val badges: List<BadgeDto> = emptyList(),
    val newBadges: List<String> = emptyList(),
)

@Serializable data class LessonSummaryDto(val id: String, val category: String, val level: Int, val title: String, val summary: String, val questionCount: Int, val completed: Boolean, val score: Int? = null, val readMinutes: Int = 1)
@Serializable data class LessonCategoryDto(val id: String, val title: String, val icon: String, val lessons: List<LessonSummaryDto>, val completed: Int, val total: Int)
@Serializable data class LearningCatalogDto(val categories: List<LessonCategoryDto>, val completed: Int, val total: Int, val percent: Int, val streak: Int, val dailyTaskDone: Boolean, val dailyTaskTitle: String, val xp: Long)
@Serializable data class LessonQuestionPublicDto(val id: String, val prompt: String, val options: List<String>)
@Serializable data class LessonDetailDto(val id: String, val category: String, val level: Int, val title: String, val body: List<String>, val example: String = "", val chart: List<Double> = emptyList(), val chartCaption: String = "", val aiPrompt: String = "", val questions: List<LessonQuestionPublicDto>, val completed: Boolean = false, val score: Int? = null, val steps: List<String> = emptyList(), val mistakes: List<String> = emptyList(), val glossary: List<String> = emptyList(), val chartSymbol: String = "", val interactive: String = "", val readMinutes: Int = 1)
@Serializable data class LessonSubmitRequestDto(val answers: Map<String, Int>)
@Serializable data class LessonAnswerResultDto(val questionId: String, val correct: Boolean, val correctIndex: Int, val explanation: String = "")
@Serializable data class LessonResultDto(val lessonId: String, val score: Int, val passed: Boolean, val results: List<LessonAnswerResultDto>, val newBadges: List<String> = emptyList())

@Serializable
data class LessonQuestionContentDto(
    val id: String, val promptTr: String, val promptEn: String = "", val optionsTr: List<String>, val optionsEn: List<String> = emptyList(),
    val correctIndex: Int, val explanationTr: String = "", val explanationEn: String = "",
)

@Serializable
data class LessonContentDto(
    val id: String, val category: String, val level: Int, val order: Int = 0,
    val titleTr: String, val titleEn: String = "", val summaryTr: String = "", val summaryEn: String = "",
    val bodyTr: List<String>, val bodyEn: List<String> = emptyList(), val exampleTr: String = "", val exampleEn: String = "",
    val chart: List<Double> = emptyList(), val chartCaptionTr: String = "", val chartCaptionEn: String = "",
    val aiPromptTr: String = "", val aiPromptEn: String = "",
    val stepsTr: List<String> = emptyList(), val stepsEn: List<String> = emptyList(), val mistakesTr: List<String> = emptyList(), val mistakesEn: List<String> = emptyList(),
    val glossaryTr: List<String> = emptyList(), val glossaryEn: List<String> = emptyList(), val chartSymbol: String = "", val interactive: String = "",
    val questions: List<LessonQuestionContentDto>, val active: Boolean = true,
)

private fun lang(english: Boolean) = if (english) "en" else "tr"

suspend fun ArgentApi.profile(english: Boolean): ProfileDto = get("/api/v1/profile?language=${lang(english)}")
suspend fun ArgentApi.learningCatalog(english: Boolean): LearningCatalogDto = get("/api/v1/learning/catalog?language=${lang(english)}")
suspend fun ArgentApi.lessonDetail(id: String, english: Boolean): LessonDetailDto = get("/api/v1/learning/lesson/$id?language=${lang(english)}")
suspend fun ArgentApi.submitLesson(id: String, answers: Map<String, Int>, english: Boolean): LessonResultDto =
    post("/api/v1/learning/lesson/$id/submit?language=${lang(english)}", LessonSubmitRequestDto(answers))
suspend fun ArgentApi.adminLessons(): List<LessonContentDto> = get("/api/v1/admin/learning/lessons")
suspend fun ArgentApi.saveAdminLesson(lesson: LessonContentDto): LessonContentDto = put("/api/v1/admin/learning/lessons/${lesson.id}", lesson)
