package com.argent.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Background colours for the initial-letter avatar. All of them keep white text readable.
 * Do not reorder or remove entries: the colour a user gets is `palette[hash(userId) % size]`,
 * so changing this list would change existing users' colours. Append new colours at the end only.
 */
private val AvatarPalette: List<Color> =
    listOf(
        Color(0xFFE53935), // red
        Color(0xFFD81B60), // pink
        Color(0xFF8E24AA), // purple
        Color(0xFF5E35B1), // deep purple
        Color(0xFF3949AB), // indigo
        Color(0xFF1E88E5), // blue
        Color(0xFF0288D1), // light blue
        Color(0xFF00838F), // cyan
        Color(0xFF00897B), // teal
        Color(0xFF43A047), // green
        Color(0xFF7CB342), // light green
        Color(0xFFC0A000), // olive gold
        Color(0xFFF4511E), // deep orange
        Color(0xFF6D4C41), // brown
        Color(0xFF546E7A), // blue grey
        Color(0xFFC2185B), // raspberry
    )

/** FNV-1a: stable on every device and app version (unlike a platform-dependent hash). */
private fun stableHash(text: String): Long {
    var h = 0xcbf29ce484222325uL
    for (b in text.toByteArray(Charsets.UTF_8)) {
        h = (h xor b.toULong()) * 0x100000001b3uL
    }
    return (h shr 1).toLong() // non-negative
}

/**
 * The avatar colour is derived once from the account's immutable user id, so each user gets a fixed, effectively random
 * colour that is identical on every screen and every device and never changes. [fallbackKey] (e.g. the display name)
 * is only used by the few lists that do not carry a user id.
 */
internal fun avatarColor(userId: String, fallbackKey: String = ""): Color {
    val key = userId.ifBlank { fallbackKey }.ifBlank { "?" }
    return AvatarPalette[(stableHash(key) % AvatarPalette.size).toInt()]
}

internal fun avatarInitial(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"
    val first = String(Character.toChars(trimmed.codePointAt(0)))
    return first.uppercase(java.util.Locale.getDefault())
}

/** Round initial-letter avatar with the user's permanent colour. Not changeable by the user. */
@Composable
internal fun UserAvatar(
    userId: String,
    name: String,
    size: Dp = 34.dp,
    fontSize: TextUnit = 14.sp,
    modifier: Modifier = Modifier,
) {
    // The administrator account (ARGENT AI) is the only account with a picture instead of an initial letter.
    if (isArgentAi(userId)) {
        Image(
            painter = painterResource(R.drawable.argent_ai_avatar),
            contentDescription = ARGENT_AI_NAME,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(CircleShape),
        )
        return
    }
    Box(
        modifier.size(size).clip(CircleShape).background(avatarColor(userId, name)),
        contentAlignment = Alignment.Center,
    ) {
        Text(avatarInitial(name), color = Color.White, fontWeight = FontWeight.Bold, fontSize = fontSize)
    }
}
