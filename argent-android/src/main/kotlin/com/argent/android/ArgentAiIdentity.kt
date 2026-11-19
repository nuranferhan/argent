package com.argent.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.argent.client.core.MeResponse
import com.argent.client.core.ProfileDto
import com.argent.client.core.SocialProfileDto

/** Name shown everywhere for the administrator account. */
internal const val ARGENT_AI_NAME = "ARGENT AI"

/**
 * Account id (userId) of the administrator account, so that EVERY user's app recognises it (avatar, name, hidden
 * followers, no contest ranking). Leave it blank until you have copied the id: sign in with the admin account,
 * open Profile -> the small "ID" line under the e-mail address, copy it and paste it between the quotes, then rebuild.
 * While it is blank the admin's own app still works (recognised by role), other users' apps just see a normal account.
 */
internal const val ARGENT_AI_USER_ID = "22f6495a-0ffb-4547-9b4e-cf518ef8c237"

/** Highest level / league: Elite starts at 20,000 XP (level 15 on the server's curve). */
private const val ARGENT_AI_XP = 20_000L
private const val ARGENT_AI_LEVEL = 15
private const val ARGENT_AI_LEAGUE = "Elite"

internal object ArgentAiIdentity {
    /** Set when the signed-in account is the administrator; state-backed so screens refresh when it changes. */
    var ownAdminId: String? by mutableStateOf(null)
        private set

    fun noteSession(me: MeResponse?) {
        ownAdminId = if (me != null && me.role == "ADMIN") me.userId else null
    }

    fun isArgentAi(userId: String): Boolean {
        if (userId.isBlank()) return false
        return (ARGENT_AI_USER_ID.isNotBlank() && userId == ARGENT_AI_USER_ID) || userId == ownAdminId || userId == DEMO_ARGENT_AI_ID
    }
}

internal fun isArgentAi(userId: String): Boolean = ArgentAiIdentity.isArgentAi(userId)

/** [name] for everybody else, "ARGENT AI" for the administrator account. */
internal fun argentAiName(userId: String, name: String): String = if (isArgentAi(userId)) ARGENT_AI_NAME else name

/** Own profile of the administrator: new name, last level, every badge completed. Others are returned unchanged. */
internal fun ProfileDto.forArgentAi(english: Boolean): ProfileDto {
    if (role != "ADMIN") return this
    val now = System.currentTimeMillis()
    return copy(
        displayName = ARGENT_AI_NAME,
        level = ARGENT_AI_LEVEL,
        xp = ARGENT_AI_XP,
        xpIntoLevel = 1,
        xpForNextLevel = 1,
        league = ARGENT_AI_LEAGUE,
        nextLeague = null,
        xpToNextLeague = null,
        lessonsCompleted = if (lessonsTotal > 0) lessonsTotal else lessonsCompleted,
        bestContestRank = null,
        contestHistory = emptyList(),
        badges = argentAiBadges(english, badges.mapNotNull { it.earnedAt }.minOrNull() ?: now),
        newBadges = emptyList(),
    )
}

/** Public view of the administrator: same changes, plus no followers / following. Others are returned unchanged. */
internal fun SocialProfileDto.forArgentAi(english: Boolean): SocialProfileDto {
    if (!isArgentAi(userId)) return this
    val earned = argentAiBadges(english, badges.mapNotNull { it.earnedAt }.minOrNull() ?: System.currentTimeMillis())
    return copy(
        displayName = ARGENT_AI_NAME,
        level = ARGENT_AI_LEVEL,
        xp = ARGENT_AI_XP,
        xpIntoLevel = 1,
        xpForNextLevel = 1,
        league = ARGENT_AI_LEAGUE,
        followers = 0,
        followingCount = 0,
        followsMe = false,
        // Official ARGENT AI posts are added on the device, so they are counted on top of the server's number.
        posts = posts + DemoCommunity.postsOf(userId, english).size,
        badges = earned,
        badgesTotal = earned.size,
        bestContestRank = null,
        contestHistory = emptyList(),
    )
}
