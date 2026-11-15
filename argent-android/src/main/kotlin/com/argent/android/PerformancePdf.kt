package com.argent.android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.argent.client.core.PerformanceDto
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PAGE_W = 595
private const val PAGE_H = 842
private const val MARGIN = 36f
private const val FOOTER_H = 40f

private val NAVY = Color.parseColor("#0E1620")
private val GOLD = Color.parseColor("#C9A227")
private val INK = Color.parseColor("#17212B")
private val MUTED = Color.parseColor("#6B7785")
private val LINE = Color.parseColor("#E3E7EC")
private val PANEL = Color.parseColor("#F5F7FA")
private val GREEN = Color.parseColor("#0E9F6E")
private val RED = Color.parseColor("#D64545")

/** Professional multi-page performance report: branded header, KPI cards, P/L chart, benchmarks and methodology. */
internal fun writePerformancePdf(context: Context, uri: Uri, report: PerformanceDto, english: Boolean) {
    val document = PdfDocument()
    val writer = PdfPageWriter(document, english)
    try {
        writer.newPage()
        drawHeader(writer, report, english)
        drawKpis(writer, report, english)
        drawCurve(writer, report, english)
        drawBenchmarks(writer, report, english)
        drawCostsAndMethodology(writer, report, english)
        writer.finish()
        context.contentResolver.openOutputStream(uri)?.use(document::writeTo)
            ?: throw IOException("Could not open the selected file.")
    } finally {
        document.close()
    }
}

private class PdfPageWriter(private val document: PdfDocument, val english: Boolean) {
    private var page: PdfDocument.Page? = null
    var pageNumber = 0
        private set
    var y = MARGIN
    val canvas: Canvas get() = requireNotNull(page).canvas
    val contentBottom = PAGE_H - FOOTER_H - 12f
    val width = PAGE_W - MARGIN * 2

    fun newPage() {
        finishPage()
        pageNumber++
        page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create())
        y = MARGIN
        if (pageNumber > 1) {
            canvas.drawRect(0f, 0f, PAGE_W.toFloat(), 6f, fill(NAVY))
            canvas.drawText("ARGENT", MARGIN, 28f, text(11f, GOLD, bold = true))
            y = 52f
        }
    }

    fun ensure(height: Float) {
        if (y + height > contentBottom) newPage()
    }

    fun finish() = finishPage()

    private fun finishPage() {
        val current = page ?: return
        val c = current.canvas
        c.drawLine(MARGIN, PAGE_H - FOOTER_H, PAGE_W - MARGIN, PAGE_H - FOOTER_H, stroke(LINE, 1f))
        val footer = text(8f, MUTED)
        c.drawText(
            if (english) "Paper-trading simulation. Not investment advice." else "Sanal işlem simülasyonudur. Yatırım tavsiyesi değildir.",
            MARGIN,
            PAGE_H - 22f,
            footer,
        )
        val label = (if (english) "Page " else "Sayfa ") + pageNumber
        c.drawText(label, PAGE_W - MARGIN - footer.measureText(label), PAGE_H - 22f, footer)
        document.finishPage(current)
        page = null
    }
}

private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

private fun stroke(color: Int, width: Float) =
    Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = width; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }

private fun text(size: Float, color: Int, bold: Boolean = false) =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
    }

private fun fmtDate(millis: Long, english: Boolean): String =
    SimpleDateFormat(if (english) "MMM d, yyyy HH:mm" else "d MMM yyyy HH:mm", if (english) Locale.ENGLISH else Locale("tr", "TR")).format(Date(millis))

private fun signedColor(value: String?): Int {
    val number = value?.toDoubleOrNull() ?: return INK
    return if (number > 0) GREEN else if (number < 0) RED else INK
}

private fun drawHeader(w: PdfPageWriter, r: PerformanceDto, en: Boolean) {
    val c = w.canvas
    c.drawRect(0f, 0f, PAGE_W.toFloat(), 118f, fill(NAVY))
    c.drawRect(0f, 118f, PAGE_W.toFloat(), 122f, fill(GOLD))
    c.drawText("ARGENT", MARGIN, 52f, text(26f, GOLD, bold = true))
    c.drawText("PAPER TRADING", MARGIN + 118f, 52f, text(9f, Color.parseColor("#8E9AA8")))
    c.drawText(if (en) "Performance Report" else "Performans Raporu", MARGIN, 84f, text(18f, Color.WHITE, bold = true))
    val sub = text(9f, Color.parseColor("#AEB8C5"))
    c.drawText((if (en) "Generated: " else "Oluşturulma: ") + fmtDate(r.generatedAt, en), MARGIN, 102f, sub)
    // realized P/L badge
    val pnl = r.realizedPnl
    val badge = RectF(PAGE_W - MARGIN - 190f, 34f, PAGE_W - MARGIN, 96f)
    c.drawRoundRect(badge, 10f, 10f, fill(Color.parseColor("#17212B")))
    c.drawText(if (en) "REALIZED P/L" else "GERÇEKLEŞEN K/Z", badge.left + 12f, badge.top + 18f, text(8f, Color.parseColor("#8E9AA8")))
    val pnlColor = if ((pnl.toDoubleOrNull() ?: 0.0) >= 0) Color.parseColor("#2BD39B") else Color.parseColor("#FF6B6B")
    c.drawText(pnl, badge.left + 12f, badge.top + 46f, text(if (pnl.length > 11) 17f else 22f, pnlColor, bold = true))
    w.y = 144f
}

private fun drawSection(w: PdfPageWriter, title: String) {
    w.ensure(40f)
    w.canvas.drawRect(MARGIN, w.y - 11f, MARGIN + 3f, w.y + 3f, fill(GOLD))
    w.canvas.drawText(title.uppercase(), MARGIN + 10f, w.y, text(10f, INK, bold = true))
    w.y += 14f
}

private fun drawKpis(w: PdfPageWriter, r: PerformanceDto, en: Boolean) {
    drawSection(w, if (en) "Key metrics" else "Temel göstergeler")
    data class Kpi(val label: String, val value: String, val note: String, val color: Int)
    val kpis = listOf(
        Kpi(if (en) "Closed trades" else "Kapanan işlem", r.closedTrades.toString(), if (en) "Sell executions" else "Satışla kapanan", INK),
        Kpi(if (en) "Win rate" else "Kazanma oranı", "${r.winRate}%", if (en) "Profitable share" else "Kârlı işlem payı", if ((r.winRate.toDoubleOrNull() ?: 0.0) >= 50) GREEN else INK),
        Kpi(if (en) "Profit factor" else "Kâr faktörü", r.profitFactor ?: "—", if (en) "Above 1 is profitable" else "1'in üstü kârlı", (r.profitFactor?.toDoubleOrNull() ?: 0.0).let { if (it >= 1) GREEN else if (it > 0) RED else INK }),
        Kpi(if (en) "Max drawdown" else "En yüksek düşüş", r.maxDrawdown, if (en) "Peak-to-trough" else "Zirveden en büyük düşüş", if ((r.maxDrawdown.toDoubleOrNull() ?: 0.0) > 0) RED else INK),
        Kpi("Sharpe", r.sharpe ?: "—", if (en) "Annualized, daily" else "Yıllıklandırılmış", signedColor(r.sharpe)),
        Kpi(if (en) "Costs" else "Maliyet", "${r.commissionBps}+${r.slippageBps} bps", if (en) "Commission + slippage" else "Komisyon + kayma", INK),
    )
    val gap = 10f
    val cardW = (w.width - gap * 2) / 3f
    val cardH = 62f
    kpis.chunked(3).forEach { row ->
        w.ensure(cardH + gap)
        row.forEachIndexed { i, k ->
            val left = MARGIN + i * (cardW + gap)
            val rect = RectF(left, w.y, left + cardW, w.y + cardH)
            w.canvas.drawRoundRect(rect, 8f, 8f, fill(PANEL))
            w.canvas.drawRoundRect(rect, 8f, 8f, stroke(LINE, 0.8f))
            w.canvas.drawText(k.label, left + 10f, w.y + 16f, text(8f, MUTED))
            val valuePaint = text(if (k.value.length > 9) 13f else 17f, k.color, bold = true)
            w.canvas.drawText(k.value, left + 10f, w.y + 38f, valuePaint)
            w.canvas.drawText(k.note, left + 10f, w.y + 53f, text(7f, MUTED))
        }
        w.y += cardH + gap
    }
    w.y += 6f
}

private fun drawCurve(w: PdfPageWriter, r: PerformanceDto, en: Boolean) {
    drawSection(w, if (en) "Realized P/L curve" else "Gerçekleşen K/Z eğrisi")
    val values = r.equityCurve.mapNotNull { it.pnl.toFloatOrNull() }
    val chartH = 150f
    w.ensure(chartH + 28f)
    val c = w.canvas
    val box = RectF(MARGIN, w.y, MARGIN + w.width, w.y + chartH)
    c.drawRoundRect(box, 8f, 8f, fill(PANEL))
    if (values.size < 2) {
        c.drawText(if (en) "Not enough closed trades to draw a curve yet." else "Eğri için henüz yeterli kapanan işlem yok.", box.left + 14f, box.centerY(), text(9f, MUTED))
        w.y += chartH + 16f
        return
    }
    val inner = RectF(box.left + 46f, box.top + 14f, box.right - 14f, box.bottom - 22f)
    val minV = minOf(values.min(), 0f)
    val maxV = maxOf(values.max(), 0f)
    val span = (maxV - minV).coerceAtLeast(0.0001f)
    fun px(i: Int) = inner.left + inner.width() * i / (values.size - 1).toFloat()
    fun py(v: Float) = inner.bottom - (v - minV) / span * inner.height()
    val grid = stroke(LINE, 0.6f)
    val axis = text(7f, MUTED)
    for (i in 0..4) {
        val gy = inner.top + inner.height() * i / 4f
        c.drawLine(inner.left, gy, inner.right, gy, grid)
        val v = maxV - span * i / 4f
        c.drawText("%.0f".format(Locale.US, v), box.left + 6f, gy + 3f, axis)
    }
    c.drawLine(inner.left, py(0f), inner.right, py(0f), stroke(MUTED, 0.9f).apply { pathEffect = android.graphics.DashPathEffect(floatArrayOf(4f, 3f), 0f) })
    val line = Path()
    values.forEachIndexed { i, v -> if (i == 0) line.moveTo(px(i), py(v)) else line.lineTo(px(i), py(v)) }
    val area = Path(line).apply { lineTo(px(values.lastIndex), inner.bottom); lineTo(px(0), inner.bottom); close() }
    val up = values.last() >= 0
    val accent = if (up) GREEN else RED
    c.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, inner.top, 0f, inner.bottom, Color.argb(70, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
    })
    c.drawPath(line, stroke(accent, 2f))
    c.drawCircle(px(values.lastIndex), py(values.last()), 3.2f, fill(accent))
    val first = r.equityCurve.first().at
    val last = r.equityCurve.last().at
    val dateFmt = SimpleDateFormat("d MMM yy", if (en) Locale.ENGLISH else Locale("tr", "TR"))
    c.drawText(dateFmt.format(Date(first)), inner.left, box.bottom - 7f, axis)
    val lastLabel = dateFmt.format(Date(last))
    c.drawText(lastLabel, inner.right - axis.measureText(lastLabel), box.bottom - 7f, axis)
    w.y += chartH + 16f
}

private fun drawBenchmarks(w: PdfPageWriter, r: PerformanceDto, en: Boolean) {
    if (r.benchmarks.isEmpty()) return
    drawSection(w, if (en) "Market benchmarks" else "Piyasa karşılaştırmaları")
    val rowH = 22f
    r.benchmarks.entries.forEachIndexed { index, (name, value) ->
        w.ensure(rowH)
        val rect = RectF(MARGIN, w.y, MARGIN + w.width, w.y + rowH)
        if (index % 2 == 0) w.canvas.drawRect(rect, fill(PANEL))
        w.canvas.drawText(name, MARGIN + 10f, w.y + 15f, text(9.5f, INK))
        val shown = if (value.toDoubleOrNull() != null) "$value%" else if (en) "n/a" else "yok"
        val paint = text(9.5f, signedColor(value), bold = true)
        w.canvas.drawText(shown, MARGIN + w.width - 10f - paint.measureText(shown), w.y + 15f, paint)
        w.y += rowH
    }
    w.y += 14f
}

private fun drawCostsAndMethodology(w: PdfPageWriter, r: PerformanceDto, en: Boolean) {
    drawSection(w, if (en) "Methodology" else "Yöntem")
    val body = text(8.5f, MUTED)
    wrap(r.methodology, body, w.width).forEach { line ->
        w.ensure(13f)
        w.canvas.drawText(line, MARGIN, w.y, body)
        w.y += 12f
    }
    w.y += 8f
    w.ensure(30f)
    val note = if (en) "Results are simulated with virtual funds and configured cost assumptions; they do not predict live-market outcomes." else "Sonuçlar sanal bakiye ve ayarlı maliyet varsayımlarıyla simüle edilmiştir; canlı piyasa sonucunu öngörmez."
    wrap(note, text(8.5f, INK), w.width).forEach { line ->
        w.ensure(13f)
        w.canvas.drawText(line, MARGIN, w.y, text(8.5f, INK))
        w.y += 12f
    }
}

private fun wrap(textValue: String, paint: Paint, maxWidth: Float): List<String> {
    val out = ArrayList<String>()
    textValue.split('\n').forEach { paragraph ->
        var line = StringBuilder()
        paragraph.split(' ').forEach { word ->
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) <= maxWidth) {
                line = StringBuilder(candidate)
            } else {
                if (line.isNotEmpty()) out += line.toString()
                line = StringBuilder(word)
            }
        }
        out += line.toString()
    }
    return out
}
