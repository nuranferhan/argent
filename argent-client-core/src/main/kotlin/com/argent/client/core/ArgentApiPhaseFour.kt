package com.argent.client.core

import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable

@Serializable data class WatchlistDto(val id: String, val name: String, val symbols: List<String> = emptyList())
@Serializable data class WatchlistRequestDto(val name: String)
@Serializable data class WatchlistSymbolRequestDto(val symbol: String)
@Serializable data class JournalDto(val tradeId: String, val note: String, val tags: List<String> = emptyList(), val updatedAt: Long = 0)
@Serializable data class JournalRequestDto(val note: String, val tags: List<String> = emptyList())
@Serializable data class SimulationPreferencesDto(val commissionBps: String, val slippageBps: String)
@Serializable data class SimulationPreferencesRequestDto(val commissionBps: String, val slippageBps: String)
@Serializable data class PaperAccountResetRequestDto(val password: String)
@Serializable data class PersonalPortfolioDto(val tenantId: String, val name: String, val active: Boolean)
@Serializable data class PersonalPortfolioRequestDto(val name: String)
@Serializable data class PersonalPortfolioSessionDto(val portfolio: PersonalPortfolioDto, val accessToken: String, val refreshToken: String, val expiresInSeconds: Long)
@Serializable data class ContestCreateRequestDto(
    val name: String,
    val startsAt: Long,
    val endsAt: Long,
    val description: String = "",
    val allowedMarkets: List<String> = listOf("BIST", "CRYPTO", "US_EQUITY"),
    val commissionBps: String = "0",
    val shortAllowed: Boolean = false,
    val marginAllowed: Boolean = false,
    val maxReturnPct: String = "1000",
    val privateContest: Boolean = false,
    val recurrence: String = "NONE",
)
@Serializable data class ContestDto(
    val id: String,
    val name: String,
    val startsAt: Long,
    val endsAt: Long,
    val participants: Int,
    val joined: Boolean,
    val description: String = "",
    val allowedMarkets: List<String> = emptyList(),
    val commissionBps: String = "0",
    val shortAllowed: Boolean = false,
    val marginAllowed: Boolean = false,
    val maxReturnPct: String = "1000",
    val recurrence: String = "NONE",
    val privateContest: Boolean = false,
    val inviteCode: String? = null,
    val finalized: Boolean = false,
    val status: String = "UPCOMING",
)
@Serializable data class ContestStatsDto(
    val participants: Int = 0,
    val ranked: Int = 0,
    val flagged: Int = 0,
    val averageReturn: String = "0",
    val medianReturn: String = "0",
    val bestReturn: String = "0",
    val worstReturn: String = "0",
    val profitableShare: String = "0",
    val winner: String? = null,
)
@Serializable data class ContestEntryDto(val rank: Int, val participant: String, val returnPercent: String, val joinedAt: Long, val isMe: Boolean = false, val level: Int = 1, val league: String = "Bronze", val badges: List<String> = emptyList(), val userId: String = "")
@Serializable data class ContestLeaderboardDto(val contest: ContestDto, val scoring: String, val entries: List<ContestEntryDto>, val finalized: Boolean = false, val stats: ContestStatsDto? = null, val updatedAt: Long = 0)
@Serializable data class NotificationPreferencesDto(
    val orderUpdates: Boolean = false,
    val priceAlerts: Boolean = false,
    val securityNotices: Boolean = false,
    val dailySummary: Boolean = false,
    val performanceReports: Boolean = false,
    val contestUpdates: Boolean = false,
    val streakReminders: Boolean = false,
    val watchlistMovements: Boolean = false,
    val productNews: Boolean = false,
    val assistantCreditRenewal: Boolean = false,
    val marketing: Boolean = false,
)
@Serializable data class PerformancePointDto(val at: Long, val pnl: String)
@Serializable data class PerformanceDto(val generatedAt: Long, val closedTrades: Int, val winRate: String, val profitFactor: String?, val maxDrawdown: String, val sharpe: String?, val realizedPnl: String, val equityCurve: List<PerformancePointDto>, val methodology: String, val benchmarks: Map<String, String>, val commissionBps: String = "0", val slippageBps: String = "0")
@Serializable data class LearningProgressDto(val lessonId: String, val completedAt: Long, val quizScore: Int)
@Serializable data class LearningQuestionDto(val id: String, val prompt: String, val options: List<String>, val promptTr: String = prompt, val optionsTr: List<String> = options)
@Serializable data class LearningLessonDto(val id: String, val title: String, val body: String, val questions: List<LearningQuestionDto>, val titleTr: String = title, val bodyTr: String = body)
@Serializable data class LearningProgressRequestDto(val answers: Map<String, String>)

@Serializable data class ContestJoinRequestDto(val code: String? = null)
suspend fun ArgentApi.performance(days: Int? = null): PerformanceDto =
    get(if (days == null) "/api/v1/analytics/performance" else "/api/v1/analytics/performance?days=$days")
suspend fun ArgentApi.watchlists(): List<WatchlistDto> = get("/api/v1/watchlists")
suspend fun ArgentApi.createWatchlist(name: String): WatchlistDto = post("/api/v1/watchlists", WatchlistRequestDto(name))
suspend fun ArgentApi.deleteWatchlist(id: String) { requireSuccess(client.delete("$baseUrl/api/v1/watchlists/$id") { token?.let { headers.append("Authorization", "Bearer $it") } }) }
suspend fun ArgentApi.addWatchlistSymbol(id: String, symbol: String): WatchlistDto = post("/api/v1/watchlists/$id/symbols", WatchlistSymbolRequestDto(symbol))
suspend fun ArgentApi.removeWatchlistSymbol(id: String, symbol: String) { requireSuccess(client.delete("$baseUrl/api/v1/watchlists/$id/symbols/$symbol") { token?.let { headers.append("Authorization", "Bearer $it") } }) }
suspend fun ArgentApi.tradeJournal(tradeId: String): JournalDto = get("/api/v1/trades/$tradeId/journal")
suspend fun ArgentApi.saveTradeJournal(tradeId: String, note: String, tags: List<String>): JournalDto = this.put("/api/v1/trades/$tradeId/journal", JournalRequestDto(note, tags))
suspend fun ArgentApi.simulationPreferences(): SimulationPreferencesDto = get("/api/v1/simulation/preferences")
suspend fun ArgentApi.saveSimulationPreferences(commissionBps: String, slippageBps: String): SimulationPreferencesDto = this.put("/api/v1/simulation/preferences", SimulationPreferencesRequestDto(commissionBps, slippageBps))
suspend fun ArgentApi.notificationPreferences(): NotificationPreferencesDto = get("/api/v1/notifications/preferences")
suspend fun ArgentApi.saveNotificationPreferences(preferences: NotificationPreferencesDto): NotificationPreferencesDto = this.put("/api/v1/notifications/preferences", preferences)
suspend fun ArgentApi.learningProgress(): List<LearningProgressDto> = get("/api/v1/learning/progress")
suspend fun ArgentApi.learningLessons(): List<LearningLessonDto> = get("/api/v1/learning/lessons")
suspend fun ArgentApi.completeLesson(id: String, answers: Map<String, String>): LearningProgressDto = post("/api/v1/learning/$id/complete", LearningProgressRequestDto(answers))
suspend fun ArgentApi.resetPaperAccount(password: String): Map<String, Boolean> = post("/api/v1/account/reset-paper", PaperAccountResetRequestDto(password))
suspend fun ArgentApi.personalPortfolios(): List<PersonalPortfolioDto> = get("/api/v1/portfolios")
suspend fun ArgentApi.createPersonalPortfolio(name: String): PersonalPortfolioDto {
    val result: PersonalPortfolioSessionDto = post("/api/v1/portfolios", PersonalPortfolioRequestDto(name))
    saveTokens(TokenResponse(result.accessToken, result.refreshToken, result.expiresInSeconds))
    return result.portfolio
}
suspend fun ArgentApi.activatePersonalPortfolio(tenantId: String) {
    val tokens: TokenResponse = post("/api/v1/portfolios/$tenantId/activate", Unit)
    saveTokens(tokens)
}
suspend fun ArgentApi.contests(): List<ContestDto> = get("/api/v1/community/contests")
suspend fun ArgentApi.createContest(request: ContestCreateRequestDto): ContestDto = post("/api/v1/community/contests", request)
suspend fun ArgentApi.createContest(name: String, startsAt: Long, endsAt: Long): ContestDto = createContest(ContestCreateRequestDto(name, startsAt, endsAt))
suspend fun ArgentApi.joinContest(id: String): Map<String, String> = post("/api/v1/community/contests/$id/join", Unit)
suspend fun ArgentApi.joinContestWithCode(code: String): Map<String, String> = post("/api/v1/community/contests/join-code", ContestJoinRequestDto(code))
suspend fun ArgentApi.joinPrivateContest(id: String, code: String): Map<String, String> = post("/api/v1/community/contests/$id/join", ContestJoinRequestDto(code))
suspend fun ArgentApi.contestLeaderboard(id: String): ContestLeaderboardDto = get("/api/v1/community/contests/$id/leaderboard")

private suspend fun requireSuccess(response: io.ktor.client.statement.HttpResponse) { if (!response.status.isSuccess()) error(response.status.description) }

@Serializable data class ContestReportRequestDto(val reason: String, val participant: String = "")
@Serializable data class ContestReportDto(val id: String, val contestId: String, val contestName: String, val target: String, val reason: String, val createdAt: Long, val status: String)

suspend fun ArgentApi.reportContest(id: String, reason: String, participant: String = ""): Map<String, String> =
    post("/api/v1/community/contests/$id/report", ContestReportRequestDto(reason, participant))
suspend fun ArgentApi.contestReports(): List<ContestReportDto> = get("/api/v1/admin/community/reports")
suspend fun ArgentApi.deleteContest(id: String) {
    var response = client.delete("$baseUrl/api/v1/community/contests/$id") { token?.let { header("Authorization", "Bearer $it") } }
    if (response.status == HttpStatusCode.Unauthorized && refreshSession()) {
        response = client.delete("$baseUrl/api/v1/community/contests/$id") { token?.let { header("Authorization", "Bearer $it") } }
    }
    if (!response.status.isSuccess()) fail(response.bodyAsText())
}
