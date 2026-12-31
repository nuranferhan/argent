package com.argent.android

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun Choice(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (selected) Gold.copy(alpha = .18f) else Panel,
        shape = RoundedCornerShape(9.dp),
    ) {
        Text(
            text,
            color = if (selected) Gold else Muted,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun Field(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        // A password keyboard does not learn or suggest what is typed.
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboard),
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    )
}

@Composable
internal fun MetricCard(
    title: String,
    value: String,
    detail: String,
) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = Muted, fontSize = 12.sp)
            Text(value, color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun DataRow(
    title: String,
    detail: String,
) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(13.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Muted, fontSize = 11.sp)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Shared helpers and design tokens (error text, status labels, KPI/empty/skeleton components)
// ---------------------------------------------------------------------------------------------

/** Tinted backgrounds for positive/negative badges. */
internal val GreenBg: Color get() = Green.copy(alpha = .14f)
internal val RedBg: Color get() = Red.copy(alpha = .14f)

/** Latest UI language, so non-composable callbacks can localize errors. Updated from MainScreen. */
@Volatile internal var uiLanguageSnapshot: String = "tr"

/**
 * User-facing error text: never shows raw exception messages. Details go to logcat.
 * The only exception is the gateway's own error body (thrown by ArgentApi as IllegalStateException),
 * which the server writes for end users on purpose.
 */
internal fun userMessage(e: Throwable, en: Boolean = uiLanguageSnapshot == "en"): String {
    android.util.Log.w("ARGENT", "UI operation failed", e)
    val serverText = (e as? IllegalStateException)?.message?.trim()
    return when {
        e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException ||
            e is kotlinx.coroutines.TimeoutCancellationException || e is java.io.IOException ->
            if (en) "Connection problem. Please try again." else "Bağlantı sorunu. Lütfen tekrar deneyin."
        e is kotlinx.serialization.SerializationException ->
            if (en) "Unexpected server response." else "Sunucudan beklenmeyen yanıt geldi."
        serverText != null && serverText.length in 3..200 && !serverText.startsWith("{") && !serverText.startsWith("<") -> serverText
        else -> if (en) "Something went wrong." else "Bir sorun oluştu."
    }
}

internal fun statusLabel(status: String, tr: Boolean): String = when (status) {
    "FILLED" -> if (tr) "gerçekleşti" else "filled"
    "PARTIALLY_FILLED" -> if (tr) "kısmen gerçekleşti" else "partially filled"
    "REJECTED" -> if (tr) "reddedildi" else "rejected"
    "CANCELLED", "CANCELED" -> if (tr) "iptal edildi" else "cancelled"
    "NEW", "PENDING" -> if (tr) "alındı" else "accepted"
    else -> status
}

internal fun orderTypeLabel(code: String, language: String): String {
    val en = language == "en"
    return when (code) {
        "LIMIT" -> if (en) "Limit" else "Limit"
        "MARKET" -> "Market"
        "IOC" -> "IOC"
        "FOK" -> "FOK"
        "STOP" -> "Stop"
        "STOP_LIMIT" -> "Stop-Limit"
        "TRAILING_STOP" -> if (en) "Trailing stop" else "Takip eden stop"
        "OCO" -> "OCO"
        "BRACKET" -> if (en) "Bracket" else "Bracket"
        else -> code
    }
}

@Composable
internal fun SectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 2)
            subtitle?.let { Text(it, color = Muted, fontSize = 11.sp) }
        }
        action?.invoke()
    }
}

/** Percent badge, green/red tinted. */
@Composable
internal fun PercentBadge(percent: Double?, modifier: Modifier = Modifier) {
    val positive = (percent ?: 0.0) >= 0.0
    val color = if (percent == null) Muted else if (positive) Green else Red
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(if (percent == null) Panel else if (positive) GreenBg else RedBg).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(
            if (percent == null) "–" else (if (positive) "▲ " else "▼ ") + "%.2f%%".format(kotlin.math.abs(percent)),
            color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        )
    }
}

@Composable
internal fun KpiCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    valueColor: Color = Gold,
) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Muted, fontSize = 11.sp, maxLines = 2)
            Text(value, color = valueColor, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            note?.let { Text(it, color = Muted, fontSize = 10.sp, maxLines = 3) }
        }
    }
}

@Composable
internal fun EmptyState(
    title: String,
    body: String? = null,
    modifier: Modifier = Modifier,
    glyph: String = "◌",
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(glyph, color = Muted, fontSize = 28.sp)
            Text(title, color = AppText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            body?.let { Text(it, color = Muted, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            if (actionLabel != null && onAction != null) OutlinedButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** Loading skeleton block. */
@Composable
internal fun ShimmerBox(modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 64.dp) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = .35f, targetValue = .8f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "shimmerAlpha",
    )
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(14.dp)).background(Line.copy(alpha = alpha)))
}

@Composable
internal fun LoadingSkeleton(rows: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { repeat(rows) { ShimmerBox() } }
}

/** Formats an epoch-millisecond value in the user's locale and zone. */
private val localizedDateTimeFormatter: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM)
        .withZone(java.time.ZoneId.systemDefault())

internal fun fmt(ms: Long, lang: String): String =
    localizedDateTimeFormatter.withLocale(java.util.Locale(lang)).format(java.time.Instant.ofEpochMilli(ms))

/** "2g 4s" / "2d 4h" style remaining-time label. */
internal fun remainingLabel(ms: Long, en: Boolean): String {
    val minutes = (ms / 60_000L).coerceAtLeast(0)
    val d = minutes / 1_440; val h = (minutes % 1_440) / 60; val m = minutes % 60
    return when {
        d > 0 -> if (en) "${d}d ${h}h" else "${d}g ${h}s"
        h > 0 -> if (en) "${h}h ${m}m" else "${h}s ${m}dk"
        else -> if (en) "${m}m" else "${m}dk"
    }
}

/** Heuristic for messages that arrive from child screens without an explicit error flag. */
internal fun looksLikeError(text: String): Boolean =
    listOf("hata", "başarısız", "gönderilemedi", "açılamadı", "failed", "error", "rejected", "could not", "unavailable", "sorun")
        .any { text.contains(it, ignoreCase = true) }
