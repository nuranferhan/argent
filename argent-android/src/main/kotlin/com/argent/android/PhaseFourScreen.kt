package com.argent.android

import androidx.compose.runtime.Composable
import com.argent.client.core.ArgentApi
import com.argent.client.core.InstrumentDto
import com.argent.client.core.TickerDto

/**
 * Router for the "Explore" menu destinations. Each destination lives in its own file:
 * AnalysisScreen, ReportsScreen, MarketToolsScreen, CommunityScreen and LearnScreen.
 */
@Composable
internal fun PhaseFourScreen(
    section: MenuDestination,
    api: ArgentApi,
    instruments: List<InstrumentDto>,
    tickers: Map<String, TickerDto>,
    isGuest: Boolean,
    onSignIn: () -> Unit,
    onMessage: (String) -> Unit,
    onSymbolSelected: (String) -> Unit = {},
    onNavigate: (MenuDestination) -> Unit = {},
    onOpenAssistant: () -> Unit = {},
) {
    val en = LocalUiLanguage.current == "en"
    if (section == MenuDestination.OPEN_SOURCE_LICENSES) {
        LicensesPage()
        return
    }
    if (isGuest && section != MenuDestination.MARKET_TOOLS && section != MenuDestination.EXPLORE) {
        GuestAccessPage(section.label(en), onSignIn)
        return
    }
    when (section) {
        MenuDestination.EXPLORE -> ExploreHomePage(api, tickers, isGuest, onNavigate, onSymbolSelected)
        MenuDestination.ANALYSIS -> AnalysisPage(api, instruments, tickers, onMessage)
        MenuDestination.REPORTS -> ReportsPage(api, onMessage)
        MenuDestination.MARKET_TOOLS -> MarketToolsPage(api, instruments, tickers, isGuest, onMessage, onSymbolSelected)
        MenuDestination.COMMUNITY -> CommunityPage(api, onMessage)
        MenuDestination.LEARN -> LearnPage(api, isGuest, onMessage, onNavigate, onOpenAssistant, onSymbolSelected)
        MenuDestination.PROFILE -> ProfilePage(api, onMessage, onNavigate)
        MenuDestination.ADMIN -> AdminPage(api, onMessage)
        else -> Unit
    }
}

private fun MenuDestination.label(en: Boolean): String = when (this) {
    MenuDestination.EXPLORE -> if (en) "Discover" else "Keşfet"
    MenuDestination.ANALYSIS -> if (en) "Analysis" else "Analiz"
    MenuDestination.COMMUNITY -> if (en) "Community" else "Topluluk"
    MenuDestination.LEARN -> if (en) "Learn" else "Öğren"
    MenuDestination.MARKET_TOOLS -> if (en) "Market tools" else "Piyasa araçları"
    MenuDestination.REPORTS -> if (en) "Reports" else "Raporlar"
    MenuDestination.PROFILE -> if (en) "Profile" else "Profil"
    MenuDestination.ADMIN -> if (en) "Administration" else "Yönetim"
    else -> if (en) "Workspace" else "Çalışma alanı"
}
