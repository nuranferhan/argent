package com.argent.terminal

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Pure helpers behind the chart crosshair and the last-price tag. */
internal object ChartInteraction {
    /** Index of the sample under pointer position [x] on a plot [width] pixels wide; null when nothing is drawn. */
    fun indexAt(
        x: Float,
        width: Float,
        count: Int,
    ): Int? {
        if (count < 1 || width <= 0f || !x.isFinite()) return null
        if (count == 1) return 0
        return (x / width * (count - 1)).roundToInt().coerceIn(0, count - 1)
    }

    /** Horizontal pixel position of sample [index] when [count] samples span [width] pixels. */
    fun xFor(
        index: Int,
        width: Float,
        count: Int,
    ): Float = if (count <= 1) 0f else width * index / (count - 1)

    /** Price text with enough decimals to stay readable for both large and sub-unit instruments. */
    fun formatPrice(value: Float): String =
        when {
            !value.isFinite() -> "—"
            abs(value) >= 100f -> String.format(Locale.US, "%.2f", value)
            abs(value) >= 1f -> String.format(Locale.US, "%.3f", value)
            else -> String.format(Locale.US, "%.6f", value)
        }
}
