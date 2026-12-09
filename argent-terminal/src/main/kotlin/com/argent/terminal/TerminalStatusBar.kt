package com.argent.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentRed
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Coarse gateway state derived from the health banner text the trading desk already maintains. */
internal enum class ConnectionState {
    CONNECTING,
    LIVE,
    DEGRADED,
    OFFLINE,
    ;

    companion object {
        fun from(health: String): ConnectionState =
            when {
                health.startsWith("INFRA OK") -> LIVE
                health.startsWith("INFRA DEGRADED") -> DEGRADED
                health.startsWith("GATEWAY") -> OFFLINE
                else -> CONNECTING
            }
    }
}

/** Round-trip time of the last gateway health check, bucketed for colouring. */
internal enum class LatencyBand {
    FAST,
    OK,
    SLOW,
    ;

    companion object {
        fun of(milliseconds: Long): LatencyBand =
            when {
                milliseconds < 150 -> FAST
                milliseconds < 500 -> OK
                else -> SLOW
            }
    }
}

@Composable
internal fun TerminalStatusBar(
    symbol: String,
    health: String,
    user: String,
    instrumentCount: Int,
    livePriceCount: Int,
    latencyMs: Long? = null,
) {
    val english = LocalUiLanguage.current == "en"
    val state = ConnectionState.from(health)
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    var clock by remember { mutableStateOf(formatter.format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            clock = formatter.format(Date())
            delay(1_000)
        }
    }
    val (label, color) =
        when (state) {
            ConnectionState.LIVE -> (if (english) "LIVE" else "CANLI") to ArgentGreen
            ConnectionState.DEGRADED -> (if (english) "DEGRADED" else "KISMİ") to ArgentGold
            ConnectionState.OFFLINE -> (if (english) "OFFLINE" else "ÇEVRİMDIŞI") to ArgentRed
            ConnectionState.CONNECTING -> (if (english) "CONNECTING" else "BAĞLANIYOR") to ArgentMuted
        }
    Row(
        Modifier.fillMaxWidth().background(ArgentPanel).padding(horizontal = 12.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, color = color, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.width(14.dp))
        StatusItem(symbol)
        StatusItem(if (english) "$instrumentCount symbols" else "$instrumentCount sembol")
        StatusItem(if (english) "$livePriceCount live prices" else "$livePriceCount canlı fiyat")
        latencyMs?.let { milliseconds ->
            StatusItem(
                "$milliseconds ms",
                when (LatencyBand.of(milliseconds)) {
                    LatencyBand.FAST -> ArgentGreen
                    LatencyBand.OK -> ArgentGold
                    LatencyBand.SLOW -> ArgentRed
                },
            )
        }
        Spacer(Modifier.weight(1f))
        StatusItem(user)
        StatusItem("Ctrl+K", Color.Unspecified)
        Text(clock, color = ArgentMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun StatusItem(
    text: String,
    color: Color = ArgentMuted,
) {
    Text(
        text,
        color = if (color == Color.Unspecified) ArgentGold else color,
        fontSize = 10.sp,
        fontFamily = FontFamily.Monospace,
        maxLines = 1,
        modifier = Modifier.padding(end = 14.dp),
    )
}
