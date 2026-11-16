package com.argent.client.core

import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable

@Serializable data class SocialPhotoDto(val id: String = "", val url: String = "", val width: Int = 0, val height: Int = 0)

@Serializable
data class SocialPostDto(
    val id: String,
    val authorId: String,
    val author: String,
    val body: String,
    val symbol: String? = null,
    val createdAt: Long,
    val likes: Int = 0,
    val comments: Int = 0,
    val liked: Boolean = false,
    val following: Boolean = false,
    val mine: Boolean = false,
    // Always empty today; the client already reads it so photos can be enabled later without a rewrite.
    val photos: List<SocialPhotoDto> = emptyList(),
)

@Serializable data class SocialCommentDto(val id: String, val postId: String, val authorId: String, val author: String, val body: String, val createdAt: Long, val mine: Boolean = false)
@Serializable data class SocialPostRequestDto(val body: String, val symbol: String? = null, val photos: List<String> = emptyList())
@Serializable data class SocialCommentRequestDto(val body: String)
@Serializable data class SocialReportRequestDto(val kind: String, val targetId: String, val reason: String)
@Serializable data class SocialResolveRequestDto(val action: String)
@Serializable data class SocialTermsDto(val accepted: Boolean = false, val version: Int = 1)
@Serializable data class SocialLikeDto(val liked: Boolean = false, val likes: Int = 0)
@Serializable data class SocialFollowDto(val following: Boolean = false)
@Serializable data class SocialBlockedUserDto(val userId: String, val name: String)
@Serializable
data class SocialReportItemDto(
    val id: String,
    val kind: String,
    val targetId: String,
    val author: String = "",
    val excerpt: String = "",
    val reason: String,
    val createdAt: Long,
    val status: String,
    val authorId: String = "",
    val reporter: String = "",
)

private suspend inline fun <reified T> ArgentApi.deleteJson(path: String): T {
    var response = client.delete("$baseUrl$path") { token?.let { header("Authorization", "Bearer $it") } }
    if (response.status == HttpStatusCode.Unauthorized && refreshSession()) {
        response = client.delete("$baseUrl$path") { token?.let { header("Authorization", "Bearer $it") } }
    }
    if (!response.status.isSuccess()) fail(response.bodyAsText())
    return response.body()
}

/** scope: "all" or "following"; sort: "new" or "popular"; before: pagination cursor for "new"; offset: pagination for "popular". */
suspend fun ArgentApi.socialFeed(scope: String = "all", sort: String = "new", symbol: String? = null, before: Long? = null, offset: Int = 0, limit: Int = 20): List<SocialPostDto> {
    val query = buildList {
        add("scope=$scope")
        add("sort=$sort")
        add("limit=$limit")
        if (!symbol.isNullOrBlank()) add("symbol=${symbol.trim().removePrefix("\$")}")
        if (before != null) add("before=$before")
        if (offset > 0) add("offset=$offset")
    }.joinToString("&")
    return get("/api/v1/social/feed?$query")
}

suspend fun ArgentApi.socialTerms(): SocialTermsDto = get("/api/v1/social/terms")
suspend fun ArgentApi.acceptSocialTerms(): SocialTermsDto = post("/api/v1/social/terms/accept", Unit)
suspend fun ArgentApi.createSocialPost(body: String, symbol: String?): SocialPostDto = post("/api/v1/social/posts", SocialPostRequestDto(body, symbol))
suspend fun ArgentApi.deleteSocialPost(id: String): Map<String, Boolean> = deleteJson("/api/v1/social/posts/$id")
suspend fun ArgentApi.socialComments(postId: String): List<SocialCommentDto> = get("/api/v1/social/posts/$postId/comments")
suspend fun ArgentApi.createSocialComment(postId: String, body: String): SocialCommentDto = post("/api/v1/social/posts/$postId/comments", SocialCommentRequestDto(body))
suspend fun ArgentApi.deleteSocialComment(id: String): Map<String, Boolean> = deleteJson("/api/v1/social/comments/$id")
suspend fun ArgentApi.likeSocialPost(id: String): SocialLikeDto = post("/api/v1/social/posts/$id/like", Unit)
suspend fun ArgentApi.unlikeSocialPost(id: String): SocialLikeDto = deleteJson("/api/v1/social/posts/$id/like")
suspend fun ArgentApi.socialPostLikes(postId: String, offset: Int = 0, limit: Int = 30): List<SocialUserDto> =
    get("/api/v1/social/posts/$postId/likes?offset=$offset&limit=$limit")
suspend fun ArgentApi.followUser(userId: String): SocialFollowDto = post("/api/v1/social/users/$userId/follow", Unit)
suspend fun ArgentApi.unfollowUser(userId: String): SocialFollowDto = deleteJson("/api/v1/social/users/$userId/follow")
suspend fun ArgentApi.blockUser(userId: String): Map<String, Boolean> = post("/api/v1/social/users/$userId/block", Unit)
suspend fun ArgentApi.unblockUser(userId: String): Map<String, Boolean> = deleteJson("/api/v1/social/users/$userId/block")
suspend fun ArgentApi.blockedUsers(): List<SocialBlockedUserDto> = get("/api/v1/social/blocks")
suspend fun ArgentApi.reportSocial(kind: String, targetId: String, reason: String): Map<String, String> =
    post("/api/v1/social/reports", SocialReportRequestDto(kind, targetId, reason))
suspend fun ArgentApi.socialReports(): List<SocialReportItemDto> = get("/api/v1/admin/social/reports")
suspend fun ArgentApi.resolveSocialReport(id: String, action: String): Map<String, String> =
    post("/api/v1/admin/social/reports/$id/resolve", SocialResolveRequestDto(action))

/** A person in a followers / following list (no e-mail address is ever sent). */
@Serializable data class SocialUserDto(val userId: String, val name: String, val level: Int = 1, val league: String = "Bronze", val following: Boolean = false, val isMe: Boolean = false)

/** Public profile of any user. The private performance summary (P/L, win rate, trade counts) is not part of it. */
@Serializable
data class SocialProfileDto(
    val userId: String,
    val displayName: String,
    val level: Int = 1,
    val xp: Long = 0,
    val xpIntoLevel: Long = 0,
    val xpForNextLevel: Long = 1,
    val league: String = "Bronze",
    val isMe: Boolean = false,
    val following: Boolean = false,
    val followsMe: Boolean = false,
    val followers: Int = 0,
    val followingCount: Int = 0,
    val posts: Int = 0,
    val badges: List<BadgeDto> = emptyList(),
    val badgesTotal: Int = 0,
    val contestsJoined: Int = 0,
    val bestContestRank: Int? = null,
    val contestHistory: List<ContestHistoryDto> = emptyList(),
    val memberSince: Long = 0L,
)

suspend fun ArgentApi.socialProfile(userId: String, english: Boolean): SocialProfileDto =
    get("/api/v1/social/users/$userId/profile?language=${if (english) "en" else "tr"}")
suspend fun ArgentApi.socialFollowers(userId: String, offset: Int = 0, limit: Int = 30): List<SocialUserDto> =
    get("/api/v1/social/users/$userId/followers?offset=$offset&limit=$limit")
suspend fun ArgentApi.socialFollowing(userId: String, offset: Int = 0, limit: Int = 30): List<SocialUserDto> =
    get("/api/v1/social/users/$userId/following?offset=$offset&limit=$limit")
suspend fun ArgentApi.socialUserPosts(userId: String, before: Long? = null, limit: Int = 20): List<SocialPostDto> =
    get("/api/v1/social/users/$userId/posts?limit=$limit" + (before?.let { "&before=$it" } ?: ""))

// ---- Admin: remove a report record (the reported content itself is handled with resolveSocialReport) ----
suspend fun ArgentApi.deleteSocialReport(id: String): Map<String, Boolean> = deleteJson("/api/v1/admin/social/reports/$id")
suspend fun ArgentApi.deleteContestReport(id: String): Map<String, Boolean> = deleteJson("/api/v1/admin/community/reports/$id")
