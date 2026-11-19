package com.argent.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.argent.client.core.MeResponse

/** Non-clickable group heading: same look as the "ARGENT" title above it (gold, bold), without any accent bar. */
@Composable
private fun DrawerSectionLabel(text: String) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
        Text(text.uppercase(), color = Gold, fontWeight = FontWeight.Bold)
    }
}

internal enum class MenuDestination { EXPLORE, ANALYSIS, COMMUNITY, LEARN, MARKET_TOOLS, REPORTS, WORKSPACE, OPEN_SOURCE_LICENSES, PROFILE, ADMIN }

@Composable
internal fun ArgentDrawerContent(
    me: MeResponse,
    isGuest: Boolean,
    selectedPage: Page,
    selectedMenu: MenuDestination?,
    onPage: (Page) -> Unit,
    onWorkspace: () -> Unit,
    onPhaseFour: (MenuDestination) -> Unit,
    onLicenses: () -> Unit,
    onSignIn: () -> Unit,
    onSecureLogout: () -> Unit,
) {
    val language = LocalUiLanguage.current
    ModalDrawerSheet {
      // The whole sheet scrolls so every entry stays reachable on short screens and in landscape.
      Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        if (!isGuest) {
            NavigationDrawerItem(
                label = {
                    Column {
                        Text(if (language == "en") "Profile" else "Profil", fontWeight = FontWeight.Bold)
                        Text("${argentAiName(me.userId, me.displayName)} · ${me.tenantRole}", color = Muted)
                    }
                },
                icon = { UserAvatar(me.userId, argentAiName(me.userId, me.displayName), 32.dp) },
                selected = selectedMenu == MenuDestination.PROFILE,
                onClick = { onPhaseFour(MenuDestination.PROFILE) },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("ARGENT", color = Gold, fontWeight = FontWeight.Bold)
            if (isGuest) Text(if (language == "en") "Guest account" else "Misafir hesabı", color = Muted)
            if (isGuest) {
                NavigationDrawerItem(
                    label = { Text(if (language == "en") "Sign in" else "Giriş yap") },
                    selected = false,
                    onClick = onSignIn,
                )
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        DrawerSectionLabel(if (language == "en") "TRADING" else "İŞLEM")
        listOf(Page.TRADE, Page.PORTFOLIO, Page.ORDERS, Page.ASSISTANT).forEach { page ->
            NavigationDrawerItem(
                label = { Text(page.localizedTitle(language)) },
                selected = selectedMenu == null && selectedPage == page,
                onClick = { onPage(page) },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        DrawerSectionLabel(if (language == "en") "EXPLORE" else "KEŞFET")
        listOf(MenuDestination.EXPLORE, MenuDestination.ANALYSIS, MenuDestination.REPORTS, MenuDestination.COMMUNITY, MenuDestination.LEARN, MenuDestination.MARKET_TOOLS).forEach { destination ->
            NavigationDrawerItem(
                label = { Text(destination.drawerLabel(language)) },
                selected = selectedMenu == destination,
                onClick = { onPhaseFour(destination) },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        DrawerSectionLabel(if (language == "en") "ACCOUNT" else "HESAP")
        NavigationDrawerItem(
            label = { Text(if (language == "en") "Workspace" else "Çalışma alanı") },
            selected = selectedMenu == MenuDestination.WORKSPACE,
            onClick = onWorkspace,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        NavigationDrawerItem(
            label = { Text(if (language == "en") "Settings" else "Ayarlar") },
            selected = selectedMenu == null && selectedPage == Page.SETTINGS,
            onClick = { onPage(Page.SETTINGS) },
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        if (me.role == "ADMIN" && !isGuest) {
            NavigationDrawerItem(
                label = { Text(if (language == "en") "Administration" else "Yönetim") },
                selected = selectedMenu == MenuDestination.ADMIN,
                onClick = { onPhaseFour(MenuDestination.ADMIN) },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        DrawerSectionLabel(if (language == "en") "INFORMATION" else "BİLGİ")
        NavigationDrawerItem(
            label = { Text(if (language == "en") "Licenses & attributions" else "Lisanslar") },
            selected = selectedMenu == MenuDestination.OPEN_SOURCE_LICENSES,
            onClick = onLicenses,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        NavigationDrawerItem(
            label = {
                Text(
                    if (isGuest) (if (language == "en") "Exit guest mode" else "Misafir modundan çık") else (if (language == "en") "Secure sign out" else "Güvenli çıkış"),
                    color = Red,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            icon = { Text("⎋", color = Red) },
            selected = false,
            onClick = onSecureLogout,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 24.dp))
      }
    }
}

private fun MenuDestination.drawerLabel(language: String): String = when (this) {
    MenuDestination.EXPLORE -> if (language == "en") "Discover" else "Keşfet"
    MenuDestination.ANALYSIS -> if (language == "en") "Analysis" else "Analiz"
    MenuDestination.REPORTS -> if (language == "en") "Reports" else "Raporlar"
    MenuDestination.COMMUNITY -> if (language == "en") "Community" else "Topluluk"
    MenuDestination.LEARN -> if (language == "en") "Learn" else "Öğren"
    MenuDestination.MARKET_TOOLS -> if (language == "en") "Market tools" else "Piyasa araçları"
    else -> ""
}
