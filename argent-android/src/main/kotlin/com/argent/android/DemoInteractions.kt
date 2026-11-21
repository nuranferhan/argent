package com.argent.android

import android.content.Context
import com.argent.client.core.MeResponse
import com.argent.client.core.SocialCommentDto
import com.argent.client.core.SocialPostDto

/**
 * Likes and comments on the example (demo account / ARGENT AI) posts. Those posts exist only on the device, so
 * the player's reactions to them are kept on the device too, per signed-in user. They never reach the server.
 */
internal object DemoInteractions {
    private const val FILE = "argent-demo-social"
    private const val MAX_COMMENTS = 200

    private class Entry(val id: String, val postId: String, val authorId: String, val author: String, val body: String, val at: Long)

    private var loadedFor: String? = null
    private val liked = HashSet<String>()
    private val comments = ArrayList<Entry>()

    val isLoaded: Boolean get() = loadedFor != null

    @Synchronized
    fun load(context: Context, userId: String) {
        if (loadedFor == userId) return
        liked.clear()
        comments.clear()
        val prefs = context.applicationContext.getSharedPreferences(FILE, 0)
        liked.addAll(prefs.getStringSet("liked_$userId", emptySet()).orEmpty())
        runCatching {
            val arr = org.json.JSONArray(prefs.getString("comments_$userId", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                comments += Entry(o.getString("id"), o.getString("postId"), o.getString("authorId"), o.getString("author"), o.getString("body"), o.getLong("at"))
            }
        }
        loadedFor = userId
    }

    private fun save(context: Context) {
        val userId = loadedFor ?: return
        val arr = org.json.JSONArray()
        comments.forEach {
            arr.put(
                org.json.JSONObject().put("id", it.id).put("postId", it.postId).put("authorId", it.authorId)
                    .put("author", it.author).put("body", it.body).put("at", it.at),
            )
        }
        context.applicationContext.getSharedPreferences(FILE, 0).edit()
            .putStringSet("liked_$userId", HashSet(liked)).putString("comments_$userId", arr.toString()).apply()
    }

    /** Adds this user's own like / comments on top of the fixed example numbers. */
    @Synchronized
    fun decorate(post: SocialPostDto): SocialPostDto {
        if (!isDemoPost(post.id) || loadedFor == null) return post
        val mine = post.id in liked
        val extra = comments.count { it.postId == post.id }
        return post.copy(liked = mine, likes = post.likes + if (mine) 1 else 0, comments = post.comments + extra)
    }

    @Synchronized
    fun toggleLike(context: Context, postId: String): Boolean {
        val now = if (postId in liked) { liked.remove(postId); false } else { liked.add(postId); true }
        save(context)
        return now
    }

    @Synchronized
    fun commentsFor(postId: String): List<SocialCommentDto> =
        comments.filter { it.postId == postId }.map { SocialCommentDto(it.id, it.postId, it.authorId, it.author, it.body, it.at, mine = true) }

    @Synchronized
    fun addComment(context: Context, postId: String, body: String, me: MeResponse?): SocialCommentDto {
        val now = System.currentTimeMillis()
        val entry = Entry("demo-c-mine-$now", postId, me?.userId ?: "me", me?.displayName ?: "", body, now)
        comments += entry
        while (comments.size > MAX_COMMENTS) comments.removeAt(0)
        save(context)
        return SocialCommentDto(entry.id, entry.postId, entry.authorId, entry.author, entry.body, entry.at, mine = true)
    }

    fun isMine(commentId: String): Boolean = commentId.startsWith("demo-c-mine-")

    @Synchronized
    fun deleteComment(context: Context, commentId: String) {
        comments.removeAll { it.id == commentId }
        save(context)
    }
}
