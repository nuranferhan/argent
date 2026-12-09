package com.argent.terminal

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.BinanceTestnetOrderDto
import com.argent.client.core.MeResponse
import com.argent.client.core.TickerDto
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentRed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun TopBar(
    me: MeResponse,
    tickers: Map<String, TickerDto>,
    health: String,
    onLogout: () -> Unit,
    api: ArgentApi,
    selectedSymbol: String,
    scope: CoroutineScope,
    guestMode: Boolean,
    onFlash: (String) -> Unit,
    onMeChanged: (MeResponse) -> Unit,
    onWorkspaceClosed: () -> Unit,
    onSettings: () -> Unit,
    onExplore: (String) -> Unit,
    onShortcuts: () -> Unit = {},
    onPalette: () -> Unit = {},
    currentLayout: () -> TerminalLayout = { TerminalLayout.DEFAULT },
    onApplyLayout: (TerminalLayout) -> Unit = {},
) {
    var workspaceOpen by remember { mutableStateOf(false) }
    var exploreOpen by remember { mutableStateOf(false) }
    var lastTestnetOrder by remember { mutableStateOf<BinanceTestnetOrderDto?>(null) }
    val loginRequiredMessage = guestLoginMessage()
    Row(
        Modifier.fillMaxWidth().heightIn(
            min = 44.dp,
        ).background(ArgentPanel).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painterResource("argent-icon.png"),
            contentDescription = "ARGENT",
            modifier = Modifier.size(26.dp),
            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
        )
        Spacer(Modifier.width(14.dp))
        val marketTickerText =
            tickers.values.filterNot { "20261218" in it.symbol }.sortedBy { it.symbol }
                .joinToString("     •     ") { "${it.symbol} ${compact(it.price)}" }
        if (marketTickerText.isNotBlank()) {
            TickerMarquee(
                text = "$marketTickerText     •     ",
                modifier = Modifier.weight(1f).height(28.dp),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        HealthStrip(health, Modifier.widthIn(min = 210.dp, max = 270.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (guestMode) guestLabel() else "${me.displayName} · ${me.role}",
            color = ArgentMuted,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        CompactAction(if (LocalUiLanguage.current == "en") "Settings" else "Ayarlar", onSettings)
        CompactAction(if (LocalUiLanguage.current == "en") "Command · Ctrl+K" else "Komut · Ctrl+K", onPalette)
        CompactAction(if (LocalUiLanguage.current == "en") "Shortcuts" else "Kısayollar", onShortcuts)
        Box {
            CompactAction(if (LocalUiLanguage.current == "en") "Explore ▾" else "Keşfet ▾", { exploreOpen = true })
            DropdownMenu(expanded = exploreOpen, onDismissRequest = { exploreOpen = false }) {
                listOf("analysis", "reports", "journal", "market_tools", "learn").forEach { destination ->
                    val en = LocalUiLanguage.current == "en"
                    val label = when (destination) {
                        "analysis" -> if (en) "Analysis" else "Analiz"
                        "reports" -> if (en) "Reports" else "Raporlar"
                        "journal" -> if (en) "Trade journal" else "İşlem günlüğü"
                        "learn" -> if (en) "Learn" else "Öğren"
                        else -> if (en) "Screener & tools" else "Tarayıcı ve araçlar"
                    }
                    DropdownMenuItem(
                        text = { Text(label, fontSize = 12.sp) },
                        modifier = Modifier.heightIn(min = 32.dp),
                        onClick = { exploreOpen = false; onExplore(destination) },
                    )
                }
            }
        }
        LayoutMenu(currentLayout, onApplyLayout, onFlash)
        CompactAction(if (LocalUiLanguage.current == "en") "Workspace" else "Çalışma alanı", {
            if (guestMode) onFlash(loginRequiredMessage) else workspaceOpen = true
        })
        CompactAction(
            if (guestMode) {
                if (LocalUiLanguage.current == "en") "Sign in" else "Giriş yap"
            } else if (LocalUiLanguage.current == "en") {
                "Sign out"
            } else {
                "Çıkış"
            },
            {
                if (guestMode) {
                    onLogout()
                } else {
                    scope.launch {
                        api.logout()
                        onLogout()
                    }
                }
            },
            color = ArgentRed,
        )
    }
    if (workspaceOpen) {
        WorkspaceDialog(
            api = api,
            me = me,
            selectedSymbol = selectedSymbol,
            scope = scope,
            onClose = { workspaceOpen = false },
            onFlash = onFlash,
            onMeChanged = onMeChanged,
            onWorkspaceClosed = onWorkspaceClosed,
            testnetOrder = lastTestnetOrder,
            onTestnetOrderChanged = { lastTestnetOrder = it },
        )
    }
}
