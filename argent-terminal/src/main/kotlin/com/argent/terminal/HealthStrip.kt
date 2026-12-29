package com.argent.terminal

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGoldDim
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentGreenDim
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanelAlt
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentRedDim
import com.argent.terminal.ui.ArgentSilver

internal enum class HealthLevel { OK, PARTIAL, CRITICAL, CONNECTING }

/** [ok] null means the row is informational only (no pass/fail). */
internal data class HealthItem(
    val label: String,
    val ok: Boolean?,
    val note: String? = null,
)

/** Reads the health banner text the trading desk already maintains; pure so it can be unit-tested. */
internal object HealthSummary {
    private val critical = setOf("DB", "LEDGER", "ENGINE PAUSED")

    private fun parts(health: String): List<String> = health.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }

    fun level(health: String): HealthLevel =
        when {
            health.startsWith("INFRA OK") -> HealthLevel.OK
            health.startsWith("INFRA DEGRADED") ->
                if (parts(health).drop(1).any { it in critical }) HealthLevel.CRITICAL else HealthLevel.PARTIAL
            health.startsWith("GATEWAY") -> HealthLevel.CRITICAL
            else -> HealthLevel.CONNECTING
        }

    fun items(
        health: String,
        english: Boolean,
    ): List<HealthItem> {
        if (health.startsWith("GATEWAY")) {
            return listOf(
                HealthItem(
                    "Gateway",
                    false,
                    if (english) "Cannot reach the gateway, retrying." else "Gateway'e ulaşılamıyor, yeniden deneniyor.",
                ),
            )
        }
        if (!health.startsWith("INFRA")) return emptyList()
        if (health.contains("SERVIS DETAYI YOK")) {
            return listOf(
                HealthItem(
                    "Gateway",
                    true,
                    if (english) "Responding. Per-service details are not shared with this session." else "Yanıt veriyor. Servis ayrıntıları bu oturumla paylaşılmıyor.",
                ),
            )
        }
        val all = parts(health)
        val failing = if (health.startsWith("INFRA DEGRADED")) all.drop(1).toSet() else emptySet()
        val services =
            listOf(
                Triple("DB", "PostgreSQL", if (english) "Database is not reachable." else "Veritabanına ulaşılamıyor."),
                Triple("REDIS", "Redis", if (english) "Cache and rate limiting are down." else "Önbellek ve hız sınırı çalışmıyor."),
                Triple(
                    "MQ",
                    "RabbitMQ",
                    if (english) {
                        "Not connected. Sign-in and orders still work; events stay inside the app."
                    } else {
                        "Bağlı değil. Giriş ve emirler çalışır; olaylar yalnızca uygulama içinde dağıtılır."
                    },
                ),
                Triple("LEDGER", if (english) "Ledger integrity" else "Defter bütünlüğü", if (english) "Ledger check failed." else "Defter kontrolü başarısız."),
                Triple(
                    "ENGINE PAUSED",
                    if (english) "Matching engine" else "Eşleştirme motoru",
                    if (english) "Paused." else "Duraklatıldı.",
                ),
            )
        val rows =
            services.map { (key, label, failNote) ->
                val failed = key in failing
                HealthItem(label, !failed, if (failed) failNote else null)
            }
        val info =
            all.mapNotNull { part ->
                when {
                    part.startsWith("CRYPTO ") -> HealthItem(if (english) "Crypto data" else "Kripto verisi", null, part.removePrefix("CRYPTO "))
                    part.startsWith("BIST ") -> HealthItem(if (english) "BIST data" else "BIST verisi", null, part.removePrefix("BIST "))
                    else -> null
                }
            }
        return rows + info
    }
}

/** Top-bar status strip: green = all good, amber = partial, red = critical. Click for per-service details. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun HealthStrip(
    health: String,
    modifier: Modifier = Modifier,
) {
    val english = LocalUiLanguage.current == "en"
    val level = HealthSummary.level(health)
    var open by remember { mutableStateOf(false) }
    val (fg, bg) =
        when (level) {
            HealthLevel.OK -> ArgentGreen to ArgentGreenDim
            HealthLevel.PARTIAL -> ArgentGold to ArgentGoldDim
            HealthLevel.CRITICAL -> ArgentRed to ArgentRedDim
            HealthLevel.CONNECTING -> ArgentMuted to ArgentPanelAlt
        }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = remember(fg) { TextStyle(color = fg, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
    Box(
        modifier.background(bg, RoundedCornerShape(4.dp)).clickable { open = true }.padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val textWidth =
                with(density) {
                    measurer.measure(AnnotatedString(health), style = style, maxLines = 1, softWrap = false).size.width.toDp()
                }
            if (textWidth <= maxWidth) {
                Text(health, color = fg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
            } else {
                Text(
                    "$health     •     $health",
                    color = fg,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_500, velocity = 12.dp),
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val items = HealthSummary.items(health, english)
            Column(Modifier.widthIn(min = 280.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (english) "System status" else "Sistem durumu", color = ArgentGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                if (items.isEmpty()) {
                    Text(if (english) "Connecting…" else "Bağlanıyor…", color = ArgentMuted, fontSize = 11.sp)
                }
                items.forEach { item ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.padding(top = 4.dp).size(8.dp)
                                .background(
                                    when (item.ok) {
                                        true -> ArgentGreen
                                        false -> if (level == HealthLevel.PARTIAL) ArgentGold else ArgentRed
                                        null -> ArgentMuted
                                    },
                                    CircleShape,
                                ),
                        )
                        Column {
                            Text(item.label, color = ArgentSilver, fontSize = 12.sp)
                            item.note?.let { Text(it, color = ArgentMuted, fontSize = 10.sp) }
                        }
                    }
                }
            }
        }
    }
}
