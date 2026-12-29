@file:Suppress("ktlint:standard:max-line-length")

package com.argent.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.LessonContentDto
import com.argent.terminal.ui.ArgentGold
import com.argent.terminal.ui.ArgentGreen
import com.argent.terminal.ui.ArgentMuted
import com.argent.terminal.ui.ArgentPanel
import com.argent.terminal.ui.ArgentRed
import com.argent.terminal.ui.ArgentSilver
import kotlinx.coroutines.delay

@Composable
internal fun InfoCard(
    title: String,
    lines: List<String>,
) {
    PanelCard(title) { lines.forEach { Text(it, color = ArgentSilver, fontSize = 12.sp) } }
}

@Composable
internal fun LearnLineChart(
    values: List<Float>,
    modifier: Modifier,
) {
    Canvas(modifier.background(ArgentPanel, RoundedCornerShape(8.dp)).padding(8.dp)) {
        val min = values.min()
        val range = (values.max() - min).takeIf { it > 0f } ?: 1f
        val step = size.width / (values.size - 1)
        val color = if (values.last() >= values.first()) ArgentGreen else ArgentRed
        val points = values.mapIndexed { i, v -> Offset(i * step, size.height - (v - min) / range * size.height) }
        points.zipWithNext { a, b -> drawLine(color, a, b, strokeWidth = 2.dp.toPx()) }
    }
}

@Composable
internal fun LiveSummary(
    live: List<Float>,
    symbol: String,
    en: Boolean,
) {
    val first = live.first()
    val last = live.last()
    val change = if (first != 0f) (last - first) / first * 100 else 0f
    Text(
        (if (en) "Live data · $symbol · start " else "Canlı veri · $symbol · başlangıç ") + "%.2f".format(first) +
            (if (en) " → now " else " → son ") + "%.2f".format(last) + " (%+.2f%%)".format(change) +
            (if (en) " · high " else " · en yüksek ") + "%.2f".format(live.max()) +
            (if (en) " · low " else " · en düşük ") + "%.2f".format(live.min()),
        color = ArgentMuted,
        fontSize = 11.sp,
    )
    Text(
        if (en) {
            "Read it together: where was the high and the low, and did the last move continue or reverse?"
        } else {
            "Birlikte okuyalım: tepe ve dip nerede, son hareket devam mı etti yoksa geri mi döndü?"
        },
        color = ArgentSilver,
        fontSize = 12.sp,
    )
}

@Composable
internal fun PositionSimulator(
    en: Boolean,
    onOpenOrder: () -> Unit,
) {
    var account by remember { mutableStateOf("10000") }
    var risk by remember { mutableStateOf("2") }
    var entry by remember { mutableStateOf("50") }
    var stop by remember { mutableStateOf("48") }

    fun number(text: String) = text.replace(',', '.').toDoubleOrNull()

    fun clean(text: String) = text.filter { it.isDigit() || it == '.' || it == ',' }

    val balance = number(account)
    val riskPercent = number(risk)
    val price = number(entry)
    val stopPrice = number(stop)
    val distance = if (price != null && stopPrice != null) price - stopPrice else null
    val amount = if (balance != null && riskPercent != null) balance * riskPercent / 100 else null
    val quantity = if (amount != null && distance != null && distance > 0) amount / distance else null

    PanelCard(if (en) "SIMULATION · POSITION SIZE" else "SİMÜLASYON · POZİSYON BÜYÜKLÜĞÜ") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactField(if (en) "Account" else "Hesap", account, { account = clean(it) }, Modifier.weight(1f))
            CompactField("Risk %", risk, { risk = clean(it) }, Modifier.weight(1f))
            CompactField(if (en) "Entry" else "Giriş", entry, { entry = clean(it) }, Modifier.weight(1f))
            CompactField("Stop", stop, { stop = clean(it) }, Modifier.weight(1f))
        }
        if (quantity != null && amount != null && price != null) {
            Text(
                (if (en) "You risk " else "Riskiniz ") + "%.2f".format(amount) + (if (en) " → size " else " → adet ") +
                    "%.2f".format(quantity) +
                    (if (en) " units · position value " else " · pozisyon değeri ") + "%.2f".format(quantity * price),
                color = ArgentGreen,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        } else {
            Text(
                if (en) "Entry must be above the stop (long trade)." else "Giriş, stop'un üstünde olmalı (alım işlemi).",
                color = ArgentMuted,
                fontSize = 11.sp,
            )
        }
        CompactButton(
            if (en) "Try it on the order screen (paper)" else "Emir ekranında dene (paper)",
            onOpenOrder,
            primary = false,
        )
    }
}

@Composable
internal fun StopLossSimulator(
    en: Boolean,
    path: List<Float>,
    onOpenOrder: () -> Unit,
) {
    var stopPercent by remember { mutableStateOf(3f) }
    val entry = path.first()
    val stopPrice = entry * (1 - stopPercent / 100f)
    val hit = path.min() <= stopPrice
    val exit = if (hit) stopPrice else path.last()
    val pnl = (exit - entry) / entry * 100

    PanelCard(if (en) "SIMULATION · SET A STOP-LOSS" else "SİMÜLASYON · STOP-LOSS KOY") {
        Text(
            (if (en) "You buy at the first price " else "İlk fiyattan alırsınız: ") + "%.2f".format(entry) +
                (if (en) ". Stop distance: " else ". Stop mesafesi: ") + "%.1f%%".format(stopPercent) + " → stop " +
                "%.2f".format(stopPrice),
            color = ArgentMuted,
            fontSize = 12.sp,
        )
        Slider(value = stopPercent, onValueChange = { stopPercent = it }, valueRange = 0.5f..10f)
        Text(
            if (hit) {
                (if (en) "Stop triggered. Loss limited to " else "Stop tetiklendi. Kayıp şununla sınırlandı: ") +
                    "%.2f%%".format(pnl)
            } else {
                (if (en) "Stop not triggered. Result at the last price: " else "Stop tetiklenmedi. Son fiyatla sonuç: ") +
                    "%+.2f%%".format(pnl)
            },
            color =
                if (hit) {
                    ArgentRed
                } else if (pnl >= 0) {
                    ArgentGreen
                } else {
                    ArgentMuted
                },
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            if (en) "Past data only; it does not predict what happens next." else "Yalnızca geçmiş veriyle; sonraki hareketi öngörmez.",
            color = ArgentMuted,
            fontSize = 10.sp,
        )
        CompactButton(
            if (en) "Place a paper order with a stop" else "Paper hesapta stop'lu emir dene",
            onOpenOrder,
            primary = false,
        )
    }
}

@Composable
internal fun ReviewView(
    state: LearnState,
    en: Boolean,
    local: List<LessonContentDto>,
    onBack: () -> Unit,
    onAnswer: (WrongItem, Boolean) -> Unit,
) {
    val queue = remember { state.wrong.filter { it.due <= System.currentTimeMillis() }.shuffled() }
    var index by remember { mutableStateOf(0) }
    var picked by remember { mutableStateOf<Int?>(null) }
    val current = queue.getOrNull(index)?.let { localizeWrong(it, local, en) }
    val order = remember(index) { optionOrder(current?.options?.size ?: 0) }

    LearnColumn {
        item(key = "title") {
            Text(
                if (en) "📓 Mistake notebook" else "📓 Hata defteri",
                color = ArgentGold,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (current == null) {
            item(key = "done") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (en) {
                            "All due questions reviewed. Missed ones come back sooner; correct ones return after longer gaps."
                        } else {
                            "Zamanı gelen sorular tamamlandı. Yanlışlar daha erken, doğrular daha geç tekrar gelir."
                        },
                        color = ArgentSilver,
                        fontSize = 12.sp,
                    )
                    CompactButton(if (en) "Done" else "Bitti", onBack)
                }
            }
        } else {
            item(key = "question-$index") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${index + 1}/${queue.size}", color = ArgentMuted, fontSize = 11.sp)
                    Text(current.prompt, color = ArgentSilver, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    order.forEach { option ->
                        OptionRow(
                            text = current.options[option],
                            picked = picked == option,
                            correct = picked?.let { option == current.correct },
                            enabled = picked == null,
                        ) {
                            picked = option
                            onAnswer(current, option == current.correct)
                        }
                    }
                    if (picked != null) {
                        if (current.explanation.isNotBlank()) {
                            Text(
                                current.explanation,
                                color = ArgentMuted,
                                fontSize = 12.sp,
                            )
                        }
                        CompactButton(if (en) "Next" else "Sonraki", {
                            picked = null
                            index++
                        })
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExamView(
    level: Int,
    local: List<LessonContentDto>,
    en: Boolean,
    onBack: () -> Unit,
    onFinished: (Int, List<WrongItem>) -> Unit,
) {
    // Draw the questions once; switching language only changes their text.
    val drawn =
        remember {
            local
                .filter { it.level == level }
                .flatMap { c ->
                    c.questions.map { c.id to it }
                }.shuffled()
                .take(EXAM_SIZE)
        }
    val questions =
        drawn.map { (lessonId, q) ->
            ExamQuestion(
                lessonId,
                q.id,
                pickText(en, q.promptTr, q.promptEn),
                pickTexts(en, q.optionsTr, q.optionsEn),
                q.correctIndex,
                pickText(en, q.explanationTr, q.explanationEn),
            )
        }
    val orders = remember { drawn.map { optionOrder(it.second.optionsTr.size) } }
    val deadline = remember { System.currentTimeMillis() + EXAM_SECONDS * 1000L }
    var remaining by remember { mutableStateOf(EXAM_SECONDS) }
    var answers by remember { mutableStateOf(emptyMap<Int, Int>()) }
    var finished by remember { mutableStateOf(false) }
    var score by remember { mutableStateOf(0) }

    fun finish() {
        if (finished || questions.isEmpty()) return
        finished = true
        score = questions.indices.count { answers[it] == questions[it].correct } * 100 / questions.size
        val wrong =
            questions.indices.filter { answers[it] != questions[it].correct }.map { i ->
                val q = questions[i]
                WrongItem(q.lessonId, q.id, q.prompt, q.options, q.correct, q.explanation)
            }
        onFinished(score, wrong)
    }

    LaunchedEffect(Unit) {
        while (!finished && remaining > 0) {
            delay(500)
            remaining = ((deadline - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
        }
    }
    LaunchedEffect(remaining == 0) { if (remaining == 0) finish() }

    Column(Modifier.fillMaxSize()) {
        // Outside the scrolling list so the countdown stays visible.
        Row(
            Modifier.fillMaxWidth().background(ArgentPanel).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "⏱ ${learnLevelName(level, en)} ${if (en) "exam" else "sınavı"}" +
                    if (!finished) "  ·  %d:%02d".format(remaining / 60, remaining % 60) else "  ·  %$score",
                color =
                    if (!finished) {
                        ArgentGold
                    } else if (score >= LEARN_PASS_SCORE) {
                        ArgentGreen
                    } else {
                        ArgentRed
                    },
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (!finished && questions.isNotEmpty()) CompactButton(if (en) "Finish exam" else "Sınavı bitir", ::finish)
            CompactButton(if (en) "← Lessons" else "← Dersler", onBack, primary = false)
        }
        LearnColumn {
            if (questions.isEmpty()) {
                item {
                    Text(
                        if (en) "No questions available for this level." else "Bu seviye için soru yok.",
                        color = ArgentMuted,
                        fontSize = 12.sp,
                    )
                }
            }
            questions.forEachIndexed { index, q ->
                item(key = "exam-$index") {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "${index + 1}. ${q.prompt}",
                            color = ArgentSilver,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        orders[index].forEach { option ->
                            OptionRow(
                                text = q.options.getOrElse(option) { "" },
                                picked = answers[index] == option,
                                correct = if (finished) option == q.correct else null,
                                enabled = !finished,
                            ) { answers = answers + (index to option) }
                        }
                        if (finished &&
                            q.explanation.isNotBlank()
                        ) {
                            Text(q.explanation, color = ArgentMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
