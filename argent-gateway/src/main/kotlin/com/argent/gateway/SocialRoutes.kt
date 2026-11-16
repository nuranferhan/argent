package com.argent.gateway

import com.argent.gateway.api.ErrorResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import java.sql.ResultSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

private val socialLog = LoggerFactory.getLogger("ArgentSocial")

@Serializable data class SocialPhotoDto(val id: String, val url: String, val width: Int = 0, val height: Int = 0)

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
    // Always empty for now. The Android client already reads this list so photos can be switched on later.
    val photos: List<SocialPhotoDto> = emptyList(),
)

@Serializable data class SocialCommentDto(val id: String, val postId: String, val authorId: String, val author: String, val body: String, val createdAt: Long, val mine: Boolean = false)

@Serializable data class SocialPostRequest(val body: String, val symbol: String? = null, val photos: List<String> = emptyList())

@Serializable data class SocialCommentRequest(val body: String)

@Serializable data class SocialReportRequest(val kind: String, val targetId: String, val reason: String)

@Serializable data class SocialResolveRequest(val action: String)

@Serializable data class SocialTermsDto(val accepted: Boolean, val version: Int)

@Serializable data class SocialLikeDto(val liked: Boolean, val likes: Int)

@Serializable data class SocialFollowDto(val following: Boolean)

@Serializable data class SocialBlockedUserDto(val userId: String, val name: String)

@Serializable
data class SocialReportItemDto(
    val id: String,
    val kind: String,
    val targetId: String,
    val author: String,
    val excerpt: String,
    val reason: String,
    val createdAt: Long,
    val status: String,
    // Added later: id of the reported user and display name of whoever filed the report (admin screen only).
    val authorId: String = "",
    val reporter: String = "",
)

/** A person in a followers / following list. Never carries an e-mail address. */
@Serializable data class SocialUserDto(val userId: String, val name: String, val level: Int = 1, val league: String = "Bronze", val following: Boolean = false, val isMe: Boolean = false)

/**
 * What any signed-in user may see about another user: name, level, league, earned badges, contest placements and
 * social counts. Deliberately NOT included: e-mail, realized P/L, win rate, trade counts (the private performance summary).
 */
@Serializable
data class SocialProfileDto(
    val userId: String,
    val displayName: String,
    val level: Int,
    val xp: Long,
    val xpIntoLevel: Long,
    val xpForNextLevel: Long,
    val league: String,
    val isMe: Boolean,
    val following: Boolean,
    val followsMe: Boolean,
    val followers: Int,
    val followingCount: Int,
    val posts: Int,
    val badges: List<BadgeDto>,
    val badgesTotal: Int,
    val contestsJoined: Int,
    val bestContestRank: Int? = null,
    val contestHistory: List<ContestHistoryDto> = emptyList(),
    val memberSince: Long = 0L,
)

private const val SOCIAL_TERMS_VERSION = 1
private const val POST_MAX = 500
private const val COMMENT_MAX = 300
private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 3_600_000L
private const val DAY_MS = 86_400_000L

// Google Play / finance safety: links and promotional domains are not allowed in posts or comments.
private val linkPattern =
    Regex("""(?i)(https?://|www\.|t\.me/|\b[a-z0-9-]{2,}\.(com|net|org|io|me|co|ly|app|xyz|info|biz|ru|tr|link|site|online|shop|top|club)\b)""")
private val symbolPattern = Regex("^[A-Z0-9][A-Z0-9.\\-]{0,14}$")

private fun ApplicationCall.uuidParam(name: String): String? = parameters[name]?.let { runCatching { UUID.fromString(it) }.getOrNull() }?.toString()

private fun cleanText(raw: String): String = raw.trim().replace(Regex("\\r\\n?"), "\n").replace(Regex("\\n{3,}"), "\n\n")

private fun GatewayRouteContext.socialAccepted(userId: String): Boolean =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT 1 FROM social_terms WHERE user_id=? AND version>=?").use { s ->
            s.setString(1, userId)
            s.setInt(2, SOCIAL_TERMS_VERSION)
            s.executeQuery().use { it.next() }
        }
    }

private fun GatewayRouteContext.blockedEitherWay(a: String, b: String): Boolean =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT 1 FROM social_blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)").use { s ->
            s.setString(1, a); s.setString(2, b); s.setString(3, b); s.setString(4, a)
            s.executeQuery().use { it.next() }
        }
    }

private fun GatewayRouteContext.activeUser(id: String): Boolean =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT 1 FROM users WHERE id=? AND active=TRUE AND deleted_at IS NULL").use { s ->
            s.setString(1, id)
            s.executeQuery().use { it.next() }
        }
    }

/** Author of a live post, or null when the post is missing, removed or its author's account is gone. */
private fun GatewayRouteContext.postAuthor(postId: String): String? =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT p.author_id FROM social_posts p JOIN users u ON u.id=p.author_id WHERE p.id=?::uuid AND p.deleted_at IS NULL AND u.deleted_at IS NULL").use { s ->
            s.setString(1, postId)
            s.executeQuery().use { if (it.next()) it.getString(1) else null }
        }
    }

private fun GatewayRouteContext.commentAuthor(commentId: String): String? =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT author_id FROM social_comments WHERE id=?::uuid AND deleted_at IS NULL").use { s ->
            s.setString(1, commentId)
            s.executeQuery().use { if (it.next()) it.getString(1) else null }
        }
    }

private fun GatewayRouteContext.recentPosts(userId: String, since: Long): Int =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT COUNT(*) FROM social_posts WHERE author_id=? AND created_at>?").use { s ->
            s.setString(1, userId); s.setLong(2, since)
            s.executeQuery().use { if (it.next()) it.getInt(1) else 0 }
        }
    }

private fun GatewayRouteContext.recentComments(userId: String, since: Long): Int =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT COUNT(*) FROM social_comments WHERE author_id=? AND created_at>?").use { s ->
            s.setString(1, userId); s.setLong(2, since)
            s.executeQuery().use { if (it.next()) it.getInt(1) else 0 }
        }
    }

private fun GatewayRouteContext.likeCount(postId: String): Int =
    dataSource.connection.use { c ->
        c.prepareStatement("SELECT COUNT(*) FROM social_likes WHERE post_id=?::uuid").use { s ->
            s.setString(1, postId)
            s.executeQuery().use { if (it.next()) it.getInt(1) else 0 }
        }
    }

private fun GatewayRouteContext.displayName(userId: String): String = auth.getUser(userId)?.displayName ?: "Trader"

private const val LEVEL_TTL_MS = 5 * MINUTE_MS
private val levelCache = ConcurrentHashMap<String, Triple<Long, Int, String>>()

/** Level and league of any user, cached for a few minutes so follower lists stay fast. */
private fun GatewayRouteContext.levelOf(userId: String): Pair<Int, String> {
    val now = System.currentTimeMillis()
    levelCache[userId]?.takeIf { now - it.first < LEVEL_TTL_MS }?.let { return it.second to it.third }
    val xp = runCatching { gamification().stats(userId, userId).xp }.getOrDefault(0L)
    val level = Gamification.level(xp)
    val league = Gamification.league(xp)
    levelCache[userId] = Triple(now, level, league)
    return level to league
}

private fun GatewayRouteContext.socialCount(sql: String, vararg args: String): Int =
    dataSource.connection.use { c ->
        c.prepareStatement(sql).use { s ->
            args.forEachIndexed { i, v -> s.setString(i + 1, v) }
            s.executeQuery().use { if (it.next()) it.getInt(1) else 0 }
        }
    }

private fun GatewayRouteContext.isFollowing(follower: String, followee: String): Boolean =
    socialCount("SELECT COUNT(*) FROM social_follows WHERE follower_id=? AND followee_id=?", follower, followee) > 0

private fun GatewayRouteContext.userList(sql: String, me: String, target: String, limit: Int, offset: Int): List<SocialUserDto> {
    val rows =
        dataSource.connection.use { c ->
            c.prepareStatement(sql).use { s ->
                s.setString(1, target); s.setString(2, me); s.setString(3, me); s.setInt(4, limit); s.setInt(5, offset)
                s.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(1) to r.getString(2)) } }
            }
        }
    return rows.map { (id, name) ->
        val (level, league) = levelOf(id)
        SocialUserDto(id, name, level, league, following = id != me && isFollowing(me, id), isMe = id == me)
    }
}

private fun GatewayRouteContext.publicProfile(me: String, target: String, english: Boolean): SocialProfileDto? {
    val user = auth.getUser(target)?.takeIf { it.active } ?: return null
    // The main account of a user shares the user's id; stats are the same numbers the private profile uses.
    val stats = gamification().stats(target, target)
    val xp = stats.xp
    val level = Gamification.level(xp)
    val start = Gamification.levelStart(level)
    val next = Gamification.levelStart(level + 1)
    val owned = gamification().earned(target)
    val earnedCodes = owned.keys + Gamification.eligible(stats)
    val badges =
        Gamification.badges.filter { it.code in earnedCodes }.map { spec ->
            BadgeDto(
                code = spec.code,
                title = if (english) spec.titleEn else spec.titleTr,
                description = if (english) spec.descEn else spec.descTr,
                icon = spec.icon,
                earned = true,
                earnedAt = owned[spec.code],
                progress = 1,
                target = 1,
                tier = spec.tier,
            )
        }
    val history =
        dataSource.connection.use { c ->
            c.prepareStatement(
                """
                SELECT c.id::text,c.name,r.rank,r.return_pct::text,c.ends_at,
                       (SELECT COUNT(*) FROM paper_contest_results x WHERE x.contest_id=c.id)
                FROM paper_contest_results r JOIN paper_contests c ON c.id=r.contest_id
                WHERE r.user_id=? AND r.flagged=FALSE ORDER BY c.ends_at DESC LIMIT 10
                """.trimIndent(),
            ).use { s ->
                s.setString(1, target)
                s.executeQuery().use { r ->
                    buildList { while (r.next()) add(ContestHistoryDto(r.getString(1), r.getString(2), r.getInt(3), r.getInt(6), r.getString(4), r.getLong(5))) }
                }
            }
        }
    return SocialProfileDto(
        userId = target,
        displayName = user.displayName,
        level = level,
        xp = xp,
        xpIntoLevel = xp - start,
        xpForNextLevel = next - start,
        league = Gamification.league(xp),
        isMe = target == me,
        following = target != me && isFollowing(me, target),
        followsMe = target != me && isFollowing(target, me),
        followers = socialCount("SELECT COUNT(*) FROM social_follows f JOIN users u ON u.id=f.follower_id WHERE f.followee_id=? AND u.deleted_at IS NULL", target),
        followingCount = socialCount("SELECT COUNT(*) FROM social_follows f JOIN users u ON u.id=f.followee_id WHERE f.follower_id=? AND u.deleted_at IS NULL", target),
        posts = socialCount("SELECT COUNT(*) FROM social_posts WHERE author_id=? AND deleted_at IS NULL", target),
        badges = badges,
        badgesTotal = Gamification.badges.size,
        contestsJoined = stats.contestsJoined,
        bestContestRank = stats.bestRank,
        contestHistory = history,
        memberSince = user.createdAt,
    )
}

private fun ResultSet.toPost(me: String) =
    SocialPostDto(
        id = getString(1),
        authorId = getString(2),
        author = getString(3),
        body = getString(4),
        symbol = getString(5),
        createdAt = getLong(6),
        likes = getInt(7),
        comments = getInt(8),
        liked = getBoolean(9),
        following = getBoolean(10),
        mine = getString(2) == me,
    )

private const val POST_COLUMNS =
    """
    p.id::text, p.author_id, u.display_name, p.body, p.symbol, p.created_at,
    (SELECT COUNT(*) FROM social_likes l WHERE l.post_id=p.id),
    (SELECT COUNT(*) FROM social_comments c JOIN users cu ON cu.id=c.author_id WHERE c.post_id=p.id AND c.deleted_at IS NULL AND cu.deleted_at IS NULL),
    EXISTS(SELECT 1 FROM social_likes l2 WHERE l2.post_id=p.id AND l2.user_id=?),
    EXISTS(SELECT 1 FROM social_follows f WHERE f.follower_id=? AND f.followee_id=p.author_id)
    """

private suspend fun ApplicationCall.badRequest(message: String) = respond(HttpStatusCode.BadRequest, ErrorResponse(message))

/** Shared text checks for posts and comments. Returns an error message or null. */
private fun textProblem(body: String, max: Int): String? =
    when {
        body.isEmpty() -> "Write something first."
        body.length > max -> "Keep it within $max characters."
        linkPattern.containsMatchIn(body) -> "Links and promotional addresses are not allowed."
        else -> null
    }

internal fun Route.registerSocialRoutes(ctx: GatewayRouteContext) {
    authenticate("auth") {
        get("/api/v1/social/terms") {
            val p = call.requireArgentPrincipal()
            call.respond(SocialTermsDto(ctx.socialAccepted(p.userId), SOCIAL_TERMS_VERSION))
        }

        post("/api/v1/social/terms/accept") {
            val p = call.requireArgentPrincipal()
            ctx.dataSource.connection.use { c ->
                c.prepareStatement(
                    "INSERT INTO social_terms(user_id,version,accepted_at) VALUES (?,?,?) ON CONFLICT (user_id) DO UPDATE SET version=EXCLUDED.version, accepted_at=EXCLUDED.accepted_at",
                ).use { s ->
                    s.setString(1, p.userId); s.setInt(2, SOCIAL_TERMS_VERSION); s.setLong(3, System.currentTimeMillis())
                    s.executeUpdate()
                }
            }
            call.respond(SocialTermsDto(true, SOCIAL_TERMS_VERSION))
        }

        get("/api/v1/social/feed") {
            val p = call.requireArgentPrincipal()
            val q = call.request.queryParameters
            val followingOnly = q["scope"].equals("following", ignoreCase = true)
            val popular = q["sort"].equals("popular", ignoreCase = true)
            val symbol = q["symbol"]?.trim()?.removePrefix("\$")?.uppercase()?.takeIf { it.isNotEmpty() }
            if (symbol != null && !symbolPattern.matches(symbol)) return@get call.badRequest("Invalid symbol.")
            val limit = (q["limit"]?.toIntOrNull() ?: 20).coerceIn(1, 50)
            val before = q["before"]?.toLongOrNull()
            val offset = (q["offset"]?.toIntOrNull() ?: 0).coerceIn(0, 500)
            val args = mutableListOf<Any>(p.userId, p.userId)
            val sql = StringBuilder("SELECT $POST_COLUMNS FROM social_posts p JOIN users u ON u.id=p.author_id WHERE p.deleted_at IS NULL AND u.deleted_at IS NULL")
            sql.append(" AND NOT EXISTS (SELECT 1 FROM social_blocks b WHERE (b.blocker_id=? AND b.blocked_id=p.author_id) OR (b.blocker_id=p.author_id AND b.blocked_id=?))")
            args += p.userId; args += p.userId
            if (followingOnly) {
                sql.append(" AND (p.author_id=? OR p.author_id IN (SELECT followee_id FROM social_follows WHERE follower_id=?))")
                args += p.userId; args += p.userId
            }
            if (symbol != null) {
                sql.append(" AND p.symbol=?")
                args += symbol
            }
            if (popular) {
                sql.append(" AND p.created_at>?")
                args += System.currentTimeMillis() - 7 * DAY_MS
                sql.append(" ORDER BY ((SELECT COUNT(*) FROM social_likes l3 WHERE l3.post_id=p.id)*2 + (SELECT COUNT(*) FROM social_comments c3 WHERE c3.post_id=p.id AND c3.deleted_at IS NULL)) DESC, p.created_at DESC LIMIT ? OFFSET ?")
                args += limit; args += offset
            } else {
                if (before != null) {
                    sql.append(" AND p.created_at<?")
                    args += before
                }
                sql.append(" ORDER BY p.created_at DESC LIMIT ?")
                args += limit
            }
            val posts =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement(sql.toString()).use { s ->
                        args.forEachIndexed { i, v -> s.setObject(i + 1, v) }
                        s.executeQuery().use { r -> buildList { while (r.next()) add(r.toPost(p.userId)) } }
                    }
                }
            call.respond(posts)
        }

        post("/api/v1/social/posts") {
            val p = call.requireArgentPrincipal()
            val req = call.receive<SocialPostRequest>()
            // Photo upload is intentionally disabled for now: reject anything that tries to attach one.
            if (req.photos.isNotEmpty()) return@post call.badRequest("Photo uploads are not available yet.")
            val body = cleanText(req.body)
            textProblem(body, POST_MAX)?.let { return@post call.badRequest(it) }
            val symbol = req.symbol?.trim()?.removePrefix("\$")?.uppercase()?.takeIf { it.isNotEmpty() }
            if (symbol != null && !symbolPattern.matches(symbol)) return@post call.badRequest("Invalid symbol.")
            if (!ctx.socialAccepted(p.userId)) return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("Accept the community rules before posting."))
            val now = System.currentTimeMillis()
            if (ctx.recentPosts(p.userId, now - MINUTE_MS) >= 3 || ctx.recentPosts(p.userId, now - HOUR_MS) >= 30) {
                return@post call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("You are posting too fast. Please wait a little."))
            }
            val duplicate =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("SELECT 1 FROM social_posts WHERE author_id=? AND body=? AND created_at>? AND deleted_at IS NULL").use { s ->
                        s.setString(1, p.userId); s.setString(2, body); s.setLong(3, now - 10 * MINUTE_MS)
                        s.executeQuery().use { it.next() }
                    }
                }
            if (duplicate) return@post call.respond(HttpStatusCode.Conflict, ErrorResponse("You already posted this."))
            val id = UUID.randomUUID().toString()
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("INSERT INTO social_posts(id,author_id,body,symbol,created_at) VALUES (?::uuid,?,?,?,?)").use { s ->
                    s.setString(1, id); s.setString(2, p.userId); s.setString(3, body)
                    s.setString(4, symbol); s.setLong(5, now)
                    s.executeUpdate()
                }
            }
            call.respond(HttpStatusCode.Created, SocialPostDto(id, p.userId, ctx.displayName(p.userId), body, symbol, now, mine = true))
        }

        delete("/api/v1/social/posts/{id}") {
            val p = call.requireArgentPrincipal()
            val id = call.uuidParam("id") ?: return@delete call.badRequest("Invalid post id.")
            val author = ctx.postAuthor(id) ?: return@delete call.respond(HttpStatusCode.NotFound, ErrorResponse("Post not found."))
            if (author != p.userId && p.role != "ADMIN") return@delete call.respond(HttpStatusCode.Forbidden, ErrorResponse("You can only delete your own posts."))
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("UPDATE social_posts SET deleted_at=? WHERE id=?::uuid AND deleted_at IS NULL").use { s ->
                    s.setLong(1, System.currentTimeMillis()); s.setString(2, id)
                    s.executeUpdate()
                }
            }
            call.respond(mapOf("deleted" to true))
        }

        get("/api/v1/social/posts/{id}/comments") {
            val p = call.requireArgentPrincipal()
            val id = call.uuidParam("id") ?: return@get call.badRequest("Invalid post id.")
            val author = ctx.postAuthor(id) ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Post not found."))
            if (author != p.userId && ctx.blockedEitherWay(p.userId, author)) return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Post not found."))
            val comments =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement(
                        """
                        SELECT c.id::text, c.post_id::text, c.author_id, u.display_name, c.body, c.created_at
                        FROM social_comments c JOIN users u ON u.id=c.author_id
                        WHERE c.post_id=?::uuid AND c.deleted_at IS NULL AND u.deleted_at IS NULL
                          AND NOT EXISTS (SELECT 1 FROM social_blocks b WHERE (b.blocker_id=? AND b.blocked_id=c.author_id) OR (b.blocker_id=c.author_id AND b.blocked_id=?))
                        ORDER BY c.created_at ASC LIMIT 200
                        """.trimIndent(),
                    ).use { s ->
                        s.setString(1, id); s.setString(2, p.userId); s.setString(3, p.userId)
                        s.executeQuery().use { r ->
                            buildList { while (r.next()) add(SocialCommentDto(r.getString(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5), r.getLong(6), r.getString(3) == p.userId)) }
                        }
                    }
                }
            call.respond(comments)
        }

        post("/api/v1/social/posts/{id}/comments") {
            val p = call.requireArgentPrincipal()
            val id = call.uuidParam("id") ?: return@post call.badRequest("Invalid post id.")
            val body = cleanText(call.receive<SocialCommentRequest>().body)
            textProblem(body, COMMENT_MAX)?.let { return@post call.badRequest(it) }
            val author = ctx.postAuthor(id) ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Post not found."))
            if (author != p.userId && ctx.blockedEitherWay(p.userId, author)) return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("You cannot interact with this user."))
            if (!ctx.socialAccepted(p.userId)) return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("Accept the community rules before commenting."))
            val now = System.currentTimeMillis()
            if (ctx.recentComments(p.userId, now - MINUTE_MS) >= 6 || ctx.recentComments(p.userId, now - HOUR_MS) >= 120) {
                return@post call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("You are commenting too fast. Please wait a little."))
            }
            val commentId = UUID.randomUUID().toString()
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("INSERT INTO social_comments(id,post_id,author_id,body,created_at) VALUES (?::uuid,?::uuid,?,?,?)").use { s ->
                    s.setString(1, commentId); s.setString(2, id); s.setString(3, p.userId); s.setString(4, body); s.setLong(5, now)
                    s.executeUpdate()
                }
            }
            call.respond(HttpStatusCode.Created, SocialCommentDto(commentId, id, p.userId, ctx.displayName(p.userId), body, now, mine = true))
        }

        delete("/api/v1/social/comments/{id}") {
            val p = call.requireArgentPrincipal()
            val id = call.uuidParam("id") ?: return@delete call.badRequest("Invalid comment id.")
            val author = ctx.commentAuthor(id) ?: return@delete call.respond(HttpStatusCode.NotFound, ErrorResponse("Comment not found."))
            if (author != p.userId && p.role != "ADMIN") return@delete call.respond(HttpStatusCode.Forbidden, ErrorResponse("You can only delete your own comments."))
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("UPDATE social_comments SET deleted_at=? WHERE id=?::uuid AND deleted_at IS NULL").use { s ->
                    s.setLong(1, System.currentTimeMillis()); s.setString(2, id)
                    s.executeUpdate()
                }
            }
            call.respond(mapOf("deleted" to true))
        }

        post("/api/v1/social/posts/{id}/like") {
            val p = call.requireArgentPrincipal()
            val id = call.uuidParam("id") ?: return@post call.badRequest("Invalid post id.")
            val author = ctx.postAuthor(id) ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Post not found."))
            if (author != p.userId && ctx.blockedEitherWay(p.userId, author)) return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("You cannot interact with this user."))
            // Primary key (post_id, user_id) guarantees one like per user.
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("INSERT INTO social_likes(post_id,user_id,created_at) VALUES (?::uuid,?,?) ON CONFLICT DO NOTHING").use { s ->
                    s.setString(1, id); s.setString(2, p.userId); s.setLong(3, System.currentTimeMillis())
                    s.executeUpdate()
                }
            }
            call.respond(SocialLikeDto(true, ctx.likeCount(id)))
        }

        delete("/api/v1/social/posts/{id}/like") {
            val p = call.requireArgentPrincipal()
            val id = call.uuidParam("id") ?: return@delete call.badRequest("Invalid post id.")
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("DELETE FROM social_likes WHERE post_id=?::uuid AND user_id=?").use { s ->
                    s.setString(1, id); s.setString(2, p.userId)
                    s.executeUpdate()
                }
            }
            call.respond(SocialLikeDto(false, ctx.likeCount(id)))
        }

        // Who liked a post (long-press on the like button). No e-mail addresses; blocked users are left out.
        get("/api/v1/social/posts/{id}/likes") {
            val p = call.requireArgentPrincipal()
            val id = call.uuidParam("id") ?: return@get call.badRequest("Invalid post id.")
            val author = ctx.postAuthor(id) ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Post not found."))
            if (author != p.userId && ctx.blockedEitherWay(p.userId, author)) return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Post not found."))
            val q = call.request.queryParameters
            val limit = (q["limit"]?.toIntOrNull() ?: 30).coerceIn(1, 50)
            val offset = (q["offset"]?.toIntOrNull() ?: 0).coerceIn(0, 2000)
            call.respond(
                ctx.userList(
                    """
                    SELECT l.user_id, u.display_name FROM social_likes l JOIN users u ON u.id=l.user_id
                    WHERE l.post_id=?::uuid AND u.deleted_at IS NULL
                      AND NOT EXISTS (SELECT 1 FROM social_blocks b WHERE (b.blocker_id=? AND b.blocked_id=l.user_id) OR (b.blocker_id=l.user_id AND b.blocked_id=?))
                    ORDER BY l.created_at DESC LIMIT ? OFFSET ?
                    """.trimIndent(),
                    p.userId, id, limit, offset,
                ),
            )
        }

        post("/api/v1/social/users/{id}/follow") {
            val p = call.requireArgentPrincipal()
            val target = call.parameters["id"]?.trim().orEmpty()
            if (target.isEmpty() || target.length > 64) return@post call.badRequest("Invalid user.")
            if (target == p.userId) return@post call.badRequest("You cannot follow yourself.")
            if (!ctx.activeUser(target)) return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found."))
            if (ctx.blockedEitherWay(p.userId, target)) return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("You cannot follow this user."))
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("INSERT INTO social_follows(follower_id,followee_id,created_at) VALUES (?,?,?) ON CONFLICT DO NOTHING").use { s ->
                    s.setString(1, p.userId); s.setString(2, target); s.setLong(3, System.currentTimeMillis())
                    s.executeUpdate()
                }
            }
            call.respond(SocialFollowDto(true))
        }

        delete("/api/v1/social/users/{id}/follow") {
            val p = call.requireArgentPrincipal()
            val target = call.parameters["id"]?.trim().orEmpty()
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("DELETE FROM social_follows WHERE follower_id=? AND followee_id=?").use { s ->
                    s.setString(1, p.userId); s.setString(2, target)
                    s.executeUpdate()
                }
            }
            call.respond(SocialFollowDto(false))
        }

        get("/api/v1/social/blocks") {
            val p = call.requireArgentPrincipal()
            val rows =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("SELECT b.blocked_id, u.display_name FROM social_blocks b JOIN users u ON u.id=b.blocked_id WHERE b.blocker_id=? AND u.deleted_at IS NULL ORDER BY b.created_at DESC").use { s ->
                        s.setString(1, p.userId)
                        s.executeQuery().use { r -> buildList { while (r.next()) add(SocialBlockedUserDto(r.getString(1), r.getString(2))) } }
                    }
                }
            call.respond(rows)
        }

        post("/api/v1/social/users/{id}/block") {
            val p = call.requireArgentPrincipal()
            val target = call.parameters["id"]?.trim().orEmpty()
            if (target.isEmpty() || target.length > 64) return@post call.badRequest("Invalid user.")
            if (target == p.userId) return@post call.badRequest("You cannot block yourself.")
            if (!ctx.activeUser(target)) return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found."))
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("INSERT INTO social_blocks(blocker_id,blocked_id,created_at) VALUES (?,?,?) ON CONFLICT DO NOTHING").use { s ->
                    s.setString(1, p.userId); s.setString(2, target); s.setLong(3, System.currentTimeMillis())
                    s.executeUpdate()
                }
                // A block removes follows in both directions.
                c.prepareStatement("DELETE FROM social_follows WHERE (follower_id=? AND followee_id=?) OR (follower_id=? AND followee_id=?)").use { s ->
                    s.setString(1, p.userId); s.setString(2, target); s.setString(3, target); s.setString(4, p.userId)
                    s.executeUpdate()
                }
            }
            call.respond(mapOf("blocked" to true))
        }

        delete("/api/v1/social/users/{id}/block") {
            val p = call.requireArgentPrincipal()
            val target = call.parameters["id"]?.trim().orEmpty()
            ctx.dataSource.connection.use { c ->
                c.prepareStatement("DELETE FROM social_blocks WHERE blocker_id=? AND blocked_id=?").use { s ->
                    s.setString(1, p.userId); s.setString(2, target)
                    s.executeUpdate()
                }
            }
            call.respond(mapOf("blocked" to false))
        }

        post("/api/v1/social/reports") {
            val p = call.requireArgentPrincipal()
            val req = call.receive<SocialReportRequest>()
            val kind = req.kind.trim().uppercase()
            val reason = req.reason.trim()
            if (kind !in setOf("POST", "COMMENT", "USER")) return@post call.badRequest("Unsupported report type.")
            if (reason.length !in 5..300) return@post call.badRequest("Describe the problem in 5–300 characters.")
            val targetId =
                if (kind == "USER") req.targetId.trim().takeIf { it.isNotEmpty() && it.length <= 64 }
                else runCatching { UUID.fromString(req.targetId.trim()).toString() }.getOrNull()
            if (targetId == null) return@post call.badRequest("Invalid report target.")
            val author =
                when (kind) {
                    "POST" -> ctx.postAuthor(targetId)
                    "COMMENT" -> ctx.commentAuthor(targetId)
                    else -> targetId.takeIf { ctx.activeUser(it) }
                } ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Content not found."))
            if (author == p.userId) return@post call.badRequest("You cannot report your own content.")
            val inserted =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("INSERT INTO social_reports(id,kind,target_id,reporter_id,reason,created_at) VALUES (?::uuid,?,?,?,?,?) ON CONFLICT DO NOTHING").use { s ->
                        s.setString(1, UUID.randomUUID().toString()); s.setString(2, kind); s.setString(3, targetId)
                        s.setString(4, p.userId); s.setString(5, reason); s.setLong(6, System.currentTimeMillis())
                        s.executeUpdate()
                    }
                }
            call.respond(HttpStatusCode.Created, mapOf("reported" to (inserted > 0).toString()))
        }

        // ---- Public profiles: visible to every signed-in user; e-mail and the performance summary are never exposed. ----
        get("/api/v1/social/users/{id}/profile") {
            val p = call.requireArgentPrincipal()
            val target = call.parameters["id"]?.trim().orEmpty()
            if (target.isEmpty() || target.length > 64) return@get call.badRequest("Invalid user.")
            if (target != p.userId && ctx.blockedEitherWay(p.userId, target)) return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found."))
            val english = call.request.queryParameters["language"]?.startsWith("en", ignoreCase = true) == true
            val profile = ctx.publicProfile(p.userId, target, english) ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found."))
            call.respond(profile)
        }

        get("/api/v1/social/users/{id}/followers") {
            val p = call.requireArgentPrincipal()
            val target = call.parameters["id"]?.trim().orEmpty()
            if (target.isEmpty() || target.length > 64) return@get call.badRequest("Invalid user.")
            if (target != p.userId && ctx.blockedEitherWay(p.userId, target)) return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found."))
            val q = call.request.queryParameters
            val limit = (q["limit"]?.toIntOrNull() ?: 30).coerceIn(1, 50)
            val offset = (q["offset"]?.toIntOrNull() ?: 0).coerceIn(0, 2000)
            call.respond(
                ctx.userList(
                    """
                    SELECT f.follower_id, u.display_name FROM social_follows f JOIN users u ON u.id=f.follower_id
                    WHERE f.followee_id=? AND u.deleted_at IS NULL
                      AND NOT EXISTS (SELECT 1 FROM social_blocks b WHERE (b.blocker_id=? AND b.blocked_id=f.follower_id) OR (b.blocker_id=f.follower_id AND b.blocked_id=?))
                    ORDER BY f.created_at DESC LIMIT ? OFFSET ?
                    """.trimIndent(),
                    p.userId, target, limit, offset,
                ),
            )
        }

        get("/api/v1/social/users/{id}/following") {
            val p = call.requireArgentPrincipal()
            val target = call.parameters["id"]?.trim().orEmpty()
            if (target.isEmpty() || target.length > 64) return@get call.badRequest("Invalid user.")
            if (target != p.userId && ctx.blockedEitherWay(p.userId, target)) return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found."))
            val q = call.request.queryParameters
            val limit = (q["limit"]?.toIntOrNull() ?: 30).coerceIn(1, 50)
            val offset = (q["offset"]?.toIntOrNull() ?: 0).coerceIn(0, 2000)
            call.respond(
                ctx.userList(
                    """
                    SELECT f.followee_id, u.display_name FROM social_follows f JOIN users u ON u.id=f.followee_id
                    WHERE f.follower_id=? AND u.deleted_at IS NULL
                      AND NOT EXISTS (SELECT 1 FROM social_blocks b WHERE (b.blocker_id=? AND b.blocked_id=f.followee_id) OR (b.blocker_id=f.followee_id AND b.blocked_id=?))
                    ORDER BY f.created_at DESC LIMIT ? OFFSET ?
                    """.trimIndent(),
                    p.userId, target, limit, offset,
                ),
            )
        }

        get("/api/v1/social/users/{id}/posts") {
            val p = call.requireArgentPrincipal()
            val target = call.parameters["id"]?.trim().orEmpty()
            if (target.isEmpty() || target.length > 64) return@get call.badRequest("Invalid user.")
            if (target != p.userId && ctx.blockedEitherWay(p.userId, target)) return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found."))
            val q = call.request.queryParameters
            val limit = (q["limit"]?.toIntOrNull() ?: 20).coerceIn(1, 50)
            val before = q["before"]?.toLongOrNull()
            val args = mutableListOf<Any>(p.userId, p.userId, target)
            val sql = StringBuilder("SELECT $POST_COLUMNS FROM social_posts p JOIN users u ON u.id=p.author_id WHERE p.author_id=? AND p.deleted_at IS NULL AND u.deleted_at IS NULL")
            if (before != null) {
                sql.append(" AND p.created_at<?")
                args += before
            }
            sql.append(" ORDER BY p.created_at DESC LIMIT ?")
            args += limit
            val posts =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement(sql.toString()).use { s ->
                        args.forEachIndexed { i, v -> s.setObject(i + 1, v) }
                        s.executeQuery().use { r -> buildList { while (r.next()) add(r.toPost(p.userId)) } }
                    }
                }
            call.respond(posts)
        }

        get("/api/v1/admin/social/reports") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@get call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val rows =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement(
                        """
                        SELECT r.id::text, r.kind, r.target_id, r.reason, r.created_at, r.status,
                               COALESCE(p.body, c.body, ''), COALESCE(p.author_id, c.author_id, CASE WHEN r.kind='USER' THEN r.target_id END), r.reporter_id
                        FROM social_reports r
                        LEFT JOIN social_posts p ON r.kind='POST' AND p.id::text=r.target_id
                        LEFT JOIN social_comments c ON r.kind='COMMENT' AND c.id::text=r.target_id
                        ORDER BY (r.status='OPEN') DESC, r.created_at DESC LIMIT 200
                        """.trimIndent(),
                    ).use { s ->
                        s.executeQuery().use { r ->
                            buildList {
                                while (r.next()) {
                                    val authorId = r.getString(8)
                                    add(
                                        SocialReportItemDto(
                                            r.getString(1), r.getString(2), r.getString(3), authorId?.let { ctx.displayName(it) }.orEmpty(), r.getString(7).take(200),
                                            r.getString(4), r.getLong(5), r.getString(6), authorId.orEmpty(), ctx.displayName(r.getString(9)),
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            call.respond(rows)
        }

        post("/api/v1/admin/social/reports/{id}/resolve") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val id = call.uuidParam("id") ?: return@post call.badRequest("Invalid report id.")
            val action = call.receive<SocialResolveRequest>().action.trim().uppercase()
            if (action !in setOf("DELETE_CONTENT", "DISMISS")) return@post call.badRequest("Unsupported action.")
            val now = System.currentTimeMillis()
            ctx.dataSource.connection.use { c ->
                val report =
                    c.prepareStatement("SELECT kind,target_id FROM social_reports WHERE id=?::uuid").use { s ->
                        s.setString(1, id)
                        s.executeQuery().use { r -> if (r.next()) r.getString(1) to r.getString(2) else null }
                    } ?: return@use call.respond(HttpStatusCode.NotFound, ErrorResponse("Report not found."))
                if (action == "DISMISS") {
                    c.prepareStatement("UPDATE social_reports SET status='DISMISSED' WHERE id=?::uuid").use { s -> s.setString(1, id); s.executeUpdate() }
                    return@use call.respond(mapOf("status" to "DISMISSED"))
                }
                val (kind, target) = report
                when (kind) {
                    "POST" -> c.prepareStatement("UPDATE social_posts SET deleted_at=? WHERE id::text=? AND deleted_at IS NULL").use { s -> s.setLong(1, now); s.setString(2, target); s.executeUpdate() }
                    "COMMENT" -> c.prepareStatement("UPDATE social_comments SET deleted_at=? WHERE id::text=? AND deleted_at IS NULL").use { s -> s.setLong(1, now); s.setString(2, target); s.executeUpdate() }
                    else -> {
                        c.prepareStatement("UPDATE social_posts SET deleted_at=? WHERE author_id=? AND deleted_at IS NULL").use { s -> s.setLong(1, now); s.setString(2, target); s.executeUpdate() }
                        c.prepareStatement("UPDATE social_comments SET deleted_at=? WHERE author_id=? AND deleted_at IS NULL").use { s -> s.setLong(1, now); s.setString(2, target); s.executeUpdate() }
                    }
                }
                c.prepareStatement("UPDATE social_reports SET status='RESOLVED' WHERE kind=? AND target_id=? AND status='OPEN'").use { s -> s.setString(1, kind); s.setString(2, target); s.executeUpdate() }
                socialLog.info("Admin {} removed reported {} {}", p.userId, kind, target)
                call.respond(mapOf("status" to "RESOLVED"))
            }
        }

        // Removes the report record itself (the reported content is left as it is).
        delete("/api/v1/admin/social/reports/{id}") {
            val p = call.requireArgentPrincipal()
            if (p.role != "ADMIN") return@delete call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required."))
            val id = call.uuidParam("id") ?: return@delete call.badRequest("Invalid report id.")
            val removed =
                ctx.dataSource.connection.use { c ->
                    c.prepareStatement("DELETE FROM social_reports WHERE id=?::uuid").use { s -> s.setString(1, id); s.executeUpdate() }
                }
            if (removed == 0) return@delete call.respond(HttpStatusCode.NotFound, ErrorResponse("Report not found."))
            call.respond(mapOf("deleted" to true))
        }
    }
}

/**
 * Account deletion: hard-deletes every social row that belongs to deleted accounts.
 * Queries already hide such content immediately; this removes the rows themselves.
 */
internal fun purgeDeletedUserSocialContent(ds: DataSource) {
    val gone = "(SELECT id FROM users WHERE deleted_at IS NOT NULL)"
    ds.connection.use { c ->
        listOf(
            "DELETE FROM social_posts WHERE author_id IN $gone",
            "DELETE FROM social_comments WHERE author_id IN $gone",
            "DELETE FROM social_likes WHERE user_id IN $gone",
            "DELETE FROM social_follows WHERE follower_id IN $gone OR followee_id IN $gone",
            "DELETE FROM social_blocks WHERE blocker_id IN $gone OR blocked_id IN $gone",
            "DELETE FROM social_reports WHERE reporter_id IN $gone",
            "DELETE FROM social_terms WHERE user_id IN $gone",
        ).forEach { sql -> c.createStatement().use { it.executeUpdate(sql) } }
    }
}
