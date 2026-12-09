package com.argent.terminal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentRed
import java.util.prefs.Preferences

/** A named snapshot of the desk's layout. */
internal data class TerminalLayout(
    val name: String = "",
    val dockHeightDp: Float = 420f,
    val bottomTab: Int = 0,
    val showWatchlist: Boolean = true,
    val showTicket: Boolean = true,
    val candleMode: Boolean = false,
    val timeframeSeconds: Int = 60,
) {
    companion object {
        val DEFAULT = TerminalLayout()
    }
}

/** Saved layouts live in the same user preferences node as the other terminal settings. */
internal object TerminalLayouts {
    const val MAX_LAYOUTS = 12
    const val MAX_NAME = 30
    private const val KEY = "layouts"

    fun sanitizeName(raw: String): String =
        raw.replace(Regex("[\\t\\r\\n]"), " ").replace(Regex("\\s+"), " ").trim().take(MAX_NAME)

    fun serialize(layouts: List<TerminalLayout>): String =
        layouts.joinToString("\n") {
            listOf(
                sanitizeName(it.name),
                it.dockHeightDp,
                it.bottomTab,
                if (it.showWatchlist) 1 else 0,
                if (it.showTicket) 1 else 0,
                if (it.candleMode) 1 else 0,
                it.timeframeSeconds,
            ).joinToString("\t")
        }

    fun parse(raw: String): List<TerminalLayout> =
        raw.lines().mapNotNull { line ->
            val parts = line.split("\t")
            if (parts.size < 7) return@mapNotNull null
            runCatching {
                TerminalLayout(
                    name = sanitizeName(parts[0]),
                    dockHeightDp = parts[1].toFloat().coerceIn(180f, 700f),
                    bottomTab = parts[2].toInt().coerceIn(0, 6),
                    showWatchlist = parts[3] == "1",
                    showTicket = parts[4] == "1",
                    candleMode = parts[5] == "1",
                    timeframeSeconds = parts[6].toInt(),
                )
            }.getOrNull()?.takeIf { it.name.isNotEmpty() }
        }.take(MAX_LAYOUTS)

    /** Saving under an existing name (case-insensitive) replaces it; the oldest layout drops when the list is full. */
    fun upsert(
        layouts: List<TerminalLayout>,
        layout: TerminalLayout,
    ): List<TerminalLayout> {
        val clean = layout.copy(name = sanitizeName(layout.name))
        if (clean.name.isEmpty()) return layouts
        val index = layouts.indexOfFirst { it.name.equals(clean.name, ignoreCase = true) }
        val updated = if (index >= 0) layouts.toMutableList().also { it[index] = clean } else layouts + clean
        return updated.takeLast(MAX_LAYOUTS)
    }

    fun remove(
        layouts: List<TerminalLayout>,
        name: String,
    ): List<TerminalLayout> = layouts.filterNot { it.name.equals(name, ignoreCase = true) }

    private val node: Preferences by lazy { Preferences.userRoot().node("com/argent/terminal") }

    fun load(): List<TerminalLayout> = runCatching { parse(node.get(KEY, "")) }.getOrDefault(emptyList())

    fun save(layouts: List<TerminalLayout>) {
        runCatching { node.put(KEY, serialize(layouts)) }
    }

    fun panelVisible(key: String): Boolean = runCatching { node.getBoolean(key, true) }.getOrDefault(true)

    fun savePanelVisible(
        key: String,
        visible: Boolean,
    ) {
        runCatching { node.putBoolean(key, visible) }
    }
}

/** Top-bar "Layout" menu: save the current layout, apply or delete saved ones, show or hide side panels. */
@Composable
internal fun LayoutMenu(
    current: () -> TerminalLayout,
    onApply: (TerminalLayout) -> Unit,
    onFlash: (String) -> Unit,
) {
    val english = LocalUiLanguage.current == "en"
    var menuOpen by remember { mutableStateOf(false) }
    var saveOpen by remember { mutableStateOf(false) }
    var layouts by remember { mutableStateOf(TerminalLayouts.load()) }
    var name by remember { mutableStateOf("") }
    Box {
        CompactAction(
            if (english) "Layout ▾" else "Düzen ▾",
            {
                layouts = TerminalLayouts.load()
                menuOpen = true
            },
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            val now = current()
            DropdownMenuItem(
                text = { Text(if (english) "Save current layout…" else "Mevcut düzeni kaydet…", fontSize = 12.sp) },
                onClick = {
                    menuOpen = false
                    name = ""
                    saveOpen = true
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (now.showWatchlist) {
                            if (english) "Hide markets panel" else "Piyasalar panelini gizle"
                        } else if (english) {
                            "Show markets panel"
                        } else {
                            "Piyasalar panelini göster"
                        },
                        fontSize = 12.sp,
                    )
                },
                onClick = {
                    menuOpen = false
                    onApply(now.copy(showWatchlist = !now.showWatchlist))
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (now.showTicket) {
                            if (english) "Hide order ticket" else "Emir panelini gizle"
                        } else if (english) {
                            "Show order ticket"
                        } else {
                            "Emir panelini göster"
                        },
                        fontSize = 12.sp,
                    )
                },
                onClick = {
                    menuOpen = false
                    onApply(now.copy(showTicket = !now.showTicket))
                },
            )
            DropdownMenuItem(
                text = { Text(if (english) "Reset to default layout" else "Varsayılan düzene dön", fontSize = 12.sp) },
                onClick = {
                    menuOpen = false
                    onApply(TerminalLayout.DEFAULT)
                    onFlash(if (english) "Default layout restored." else "Varsayılan düzen geri yüklendi.")
                },
            )
            if (layouts.isNotEmpty()) {
                Text(
                    if (english) "SAVED LAYOUTS" else "KAYITLI DÜZENLER",
                    color = ArgentGold,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                layouts.forEach { layout ->
                    DropdownMenuItem(
                        text = {
                            Row(Modifier.widthIn(min = 200.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(layout.name, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Text(
                                    "✕",
                                    color = ArgentRed,
                                    fontSize = 12.sp,
                                    modifier =
                                        Modifier.clickable {
                                            val remaining = TerminalLayouts.remove(layouts, layout.name)
                                            layouts = remaining
                                            TerminalLayouts.save(remaining)
                                        }.padding(start = 12.dp),
                                )
                            }
                        },
                        onClick = {
                            menuOpen = false
                            onApply(layout)
                            onFlash(if (english) "Layout applied: ${layout.name}" else "Düzen uygulandı: ${layout.name}")
                        },
                    )
                }
            }
        }
    }
    if (saveOpen) {
        AlertDialog(
            onDismissRequest = { saveOpen = false },
            title = { Text(if (english) "Save layout" else "Düzeni kaydet") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(TerminalLayouts.MAX_NAME) },
                    label = { Text(if (english) "Layout name" else "Düzen adı") },
                    singleLine = true,
                    colors = fieldColors(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = TerminalLayouts.sanitizeName(name).isNotEmpty(),
                    onClick = {
                        val clean = TerminalLayouts.sanitizeName(name)
                        val updated = TerminalLayouts.upsert(layouts, current().copy(name = clean))
                        layouts = updated
                        TerminalLayouts.save(updated)
                        saveOpen = false
                        onFlash(if (english) "Layout saved: $clean" else "Düzen kaydedildi: $clean")
                    },
                ) { Text(if (english) "Save" else "Kaydet") }
            },
            dismissButton = { TextButton(onClick = { saveOpen = false }) { Text(if (english) "Cancel" else "İptal") } },
        )
    }
}
