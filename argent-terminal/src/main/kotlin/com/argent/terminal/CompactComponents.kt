package com.argent.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.terminal.ui.ArgentBg
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentLine
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentPanelAlt
import com.argent.terminal.ui.ArgentSilver

/** Slim single-line text field (32 dp) with a small label on top. Replaces the 56 dp Material outlined field. */
@Composable
internal fun CompactField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    type: KeyboardType = KeyboardType.Text,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    Column(modifier) {
        Text(label, color = if (focused) ArgentGold else ArgentMuted, fontSize = 10.sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(2.dp))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = ArgentSilver, fontSize = 12.sp),
            cursorBrush = SolidColor(ArgentGold),
            keyboardOptions = KeyboardOptions(keyboardType = type),
            modifier =
                Modifier.fillMaxWidth().height(32.dp)
                    .onFocusChanged { focused = it.isFocused }
                    .background(ArgentPanelAlt, shape)
                    .border(1.dp, if (focused) ArgentGold else ArgentLine, shape),
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize().padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) { inner() }
            },
        )
    }
}

/** Slim 30 dp button. [primary] = filled, otherwise outlined. */
@Composable
internal fun CompactButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
    color: Color = ArgentGold,
) {
    val shape = RoundedCornerShape(6.dp)
    val background = if (!enabled) ArgentPanelAlt else if (primary) color else Color.Transparent
    val foreground = if (!enabled) ArgentMuted else if (primary) ArgentBg else color
    val outline = if (primary) Color.Transparent else if (enabled) color.copy(alpha = 0.7f) else ArgentLine
    Box(
        modifier.height(30.dp).clip(shape).background(background).border(1.dp, outline, shape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = foreground, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Text-only action used in the top bar. */
@Composable
internal fun CompactAction(
    text: String,
    onClick: () -> Unit,
    color: Color = ArgentGold,
) {
    Text(
        text,
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** Titled card used by the Explore panel. */
@Composable
internal fun PanelCard(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth().background(ArgentPanel, shape).border(1.dp, ArgentLine, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = ArgentGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        subtitle?.let { Text(it, color = ArgentMuted, fontSize = 10.sp) }
        content()
    }
}
