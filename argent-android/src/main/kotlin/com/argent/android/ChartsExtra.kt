package com.argent.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

internal data class DonutSlice(val label: String, val value: Double, val color: Color? = null)

private val DonutPalette = listOf(
    Color(0xFFE0B22F), Color(0xFF4FB3A9), Color(0xFF6C8EF5), Color(0xFFE0745C),
    Color(0xFFA67CE0), Color(0xFF7CC36E), Color(0xFFD98BB7), Color(0xFF8E99A6),
)

/** Donut chart with centre label and a legend that shows each slice's share. Slices beyond [maxSlices] are folded into "Other". */
@Composable
internal fun DonutChart(
    title: String,
    slices: List<DonutSlice>,
    centerTop: String,
    centerBottom: String = "",
    otherLabel: String = "Other",
    maxSlices: Int = 6,
) {
    val positive = slices.filter { it.value > 0.0 }.sortedByDescending { it.value }
    val shown = if (positive.size > maxSlices) positive.take(maxSlices - 1) + DonutSlice(otherLabel, positive.drop(maxSlices - 1).sumOf { it.value }) else positive
    val total = shown.sumOf { it.value }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            if (total <= 0.0) {
                Text("—", color = Muted)
                return@Column
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                    val track = Line
                    Canvas(Modifier.size(132.dp)) {
                        val stroke = 22.dp.toPx()
                        val inset = stroke / 2
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        drawArc(track, 0f, 360f, false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
                        var start = -90f
                        shown.forEachIndexed { i, s ->
                            val sweep = (s.value / total * 360.0).toFloat()
                            val gap = if (shown.size > 1) 1.5f else 0f
                            drawArc(
                                s.color ?: DonutPalette[i % DonutPalette.size], start, (sweep - gap).coerceAtLeast(0.5f), false,
                                topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke, cap = StrokeCap.Butt),
                            )
                            start += sweep
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(centerTop, color = AppText, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                        if (centerBottom.isNotBlank()) Text(centerBottom, color = Muted, fontSize = 9.sp, maxLines = 1)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    shown.forEachIndexed { i, s ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(9.dp).clip(CircleShape).background(s.color ?: DonutPalette[i % DonutPalette.size]))
                            Text(s.label, color = AppText, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(1f))
                            Text("%.1f%%".format(Locale.US, s.value / total * 100.0), color = Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

internal data class HeatCell(val label: String, val value: Double, val caption: String = "")

/** Red/green heatmap tiles scaled to the largest absolute value in [cells]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ValueHeatmap(title: String, cells: List<HeatCell>, valueFormat: (Double) -> String) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            if (cells.isEmpty()) {
                Text("—", color = Muted)
                return@Column
            }
            val maxAbs = cells.maxOf { kotlin.math.abs(it.value) }.coerceAtLeast(1e-9)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                cells.forEach { c ->
                    val t = (kotlin.math.abs(c.value) / maxAbs).toFloat().coerceIn(0f, 1f)
                    val bg = lerp(Panel, if (c.value >= 0) Green else Red, 0.25f + 0.6f * t)
                    val onTile = if (bg.luminance() > 0.45f) Color(0xFF14202B) else Color.White
                    Column(
                        Modifier.width(92.dp).clip(RoundedCornerShape(10.dp)).background(bg).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(c.label, color = onTile, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                        Text(valueFormat(c.value), color = onTile, fontSize = 12.sp, maxLines = 1)
                        if (c.caption.isNotBlank()) Text(c.caption, color = onTile.copy(alpha = .75f), fontSize = 9.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * Process-wide holder for results produced inside LazyColumn items. State kept with plain `remember`
 * inside an item is dropped when the item scrolls out of view; this keeps it until the app process ends.
 */
/** One-shot prompt passed from the lessons screen to the AI assistant input. */
internal object AssistantHandoff {
    @Volatile var prompt: String? = null
}

internal object KeptState {
    private val values = HashMap<String, androidx.compose.runtime.MutableState<Any?>>()

    @Suppress("UNCHECKED_CAST")
    fun <T> of(key: String, initial: T): androidx.compose.runtime.MutableState<T> =
        synchronized(values) { values.getOrPut(key) { androidx.compose.runtime.mutableStateOf<Any?>(initial) } } as androidx.compose.runtime.MutableState<T>
}
