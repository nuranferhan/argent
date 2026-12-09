package com.argent.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.terminal.ui.ArgentGold

/** Converts a Compose key-down event into a plain [KeyChord]; other events and unbound keys give null. */
internal fun KeyEvent.toChord(): KeyChord? {
    if (type != KeyEventType.KeyDown) return null
    val name =
        when (key) {
            Key.One -> "1"
            Key.Two -> "2"
            Key.Three -> "3"
            Key.Four -> "4"
            Key.Five -> "5"
            Key.Six -> "6"
            Key.Seven -> "7"
            Key.B -> "B"
            Key.S -> "S"
            Key.K -> "K"
            Key.DirectionDown -> "Down"
            Key.DirectionUp -> "Up"
            Key.Comma -> ","
            Key.Slash -> "/"
            Key.F1 -> "F1"
            Key.Escape -> "Escape"
            else -> return null
        }
    return KeyChord(name, command = isCtrlPressed || isMetaPressed, shift = isShiftPressed, alt = isAltPressed)
}

@Composable
internal fun ShortcutHelpDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val english = LocalUiLanguage.current == "en"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (english) "Keyboard shortcuts" else "Klavye kısayolları") },
        text = {
            Column(Modifier.widthIn(min = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalShortcuts.help.forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(row.keys, color = ArgentGold, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        Text(if (english) row.english else row.turkish, fontSize = 13.sp)
                    }
                }
                Text(
                    if (english) {
                        "Orders are never submitted from the keyboard; use the order ticket button."
                    } else {
                        "Emirler klavyeden gönderilmez; emir bileti düğmesini kullanın."
                    },
                    fontSize = 11.sp,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (english) "Close" else "Kapat") } },
    )
}
