package com.argent.terminal

import com.argent.client.core.PerformanceDto
import java.io.ByteArrayOutputStream
import java.text.Normalizer

/** Small dependency-free PDF writer for the terminal performance export. */
internal fun performancePdf(report: PerformanceDto, english: Boolean): ByteArray {
    val lines = buildList {
        add(if (english) "ARGENT PERFORMANCE REPORT" else "ARGENT PERFORMANS RAPORU")
        add("")
        add("${if (english) "Generated at" else "Olusturulma"}: ${java.time.Instant.ofEpochMilli(report.generatedAt)}")
        add("${if (english) "Closed trades" else "Kapanan islemler"}: ${report.closedTrades}")
        add("${if (english) "Win rate" else "Kazanma orani"}: ${report.winRate}%")
        add("${if (english) "Profit factor" else "Kar faktoru"}: ${report.profitFactor ?: "-"}")
        add("${if (english) "Maximum drawdown" else "En yuksek dusus"}: ${report.maxDrawdown}")
        add("${if (english) "Sharpe ratio" else "Sharpe orani"}: ${report.sharpe ?: "-"}")
        add("${if (english) "Realized PnL" else "Gerceklesen K/Z"}: ${report.realizedPnl}")
        add("${if (english) "Commission" else "Komisyon"}: ${report.commissionBps} bps")
        add("${if (english) "Slippage" else "Kayma"}: ${report.slippageBps} bps")
        add("")
        add(if (english) "BENCHMARKS" else "KIYASLAMA")
        report.benchmarks.toSortedMap().forEach { (name, value) -> add("$name: $value") }
        add("")
        add(if (english) "EQUITY CURVE OBSERVATIONS" else "OZSERMAYE EGRISI GOZLEMLERI")
        report.equityCurve.takeLast(24).forEach { point -> add("${java.time.Instant.ofEpochMilli(point.at)}  ${point.pnl}") }
        add("")
        add(if (english) "Methodology" else "Yontem")
        add(report.methodology)
        add("")
        add(if (english) "Paper trading report. Not investment advice." else "Sanal islem raporudur. Yatirim tavsiyesi degildir.")
    }.flatMap { it.chunked(92).ifEmpty { listOf("") } }.take(54)

    val content = buildString {
        append("BT\n/F1 10 Tf\n48 748 Td\n14 TL\n")
        lines.forEachIndexed { index, line ->
            if (index > 0) append("T*\n")
            append("(").append(pdfEscape(ascii(line))).append(") Tj\n")
        }
        append("ET")
    }.toByteArray(Charsets.ISO_8859_1)
    val objects = listOf(
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
        "<< /Length ${content.size} >>\nstream\n${content.toString(Charsets.ISO_8859_1)}\nendstream",
    )
    val output = ByteArrayOutputStream()
    output.write("%PDF-1.4\n%ARGENT\n".toByteArray(Charsets.US_ASCII))
    val offsets = mutableListOf(0)
    objects.forEachIndexed { index, body ->
        offsets += output.size()
        output.write("${index + 1} 0 obj\n$body\nendobj\n".toByteArray(Charsets.ISO_8859_1))
    }
    val xref = output.size()
    output.write("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
    offsets.drop(1).forEach { output.write("%010d 00000 n \n".format(it).toByteArray(Charsets.US_ASCII)) }
    output.write("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n".toByteArray(Charsets.US_ASCII))
    return output.toByteArray()
}

private fun ascii(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
    .replace(Regex("\\p{M}+"), "")
    .map { if (it.code in 32..126) it else '?' }
    .joinToString("")

private fun pdfEscape(value: String): String = value.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
