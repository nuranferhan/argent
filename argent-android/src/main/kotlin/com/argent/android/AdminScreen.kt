package com.argent.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.ContestCreateRequestDto
import com.argent.client.core.ContestDto
import com.argent.client.core.LessonContentDto
import com.argent.client.core.adminLessons
import com.argent.client.core.contests
import com.argent.client.core.createContest
import com.argent.client.core.saveAdminLesson
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private val adminJson = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }
private val dayMs = 86_400_000L

@Composable
internal fun AdminPage(api: ArgentApi, onMessage: (String) -> Unit) {
    val en = LocalUiLanguage.current == "en"
    var tab by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(if (en) "Contests" else "Yarışmalar") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(if (en) "Lessons" else "Dersler") })
        }
        if (tab == 0) AdminContests(api, en, onMessage) else AdminLessons(api, en, onMessage)
    }
}

@Composable
private fun AdminContests(api: ArgentApi, en: Boolean, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(emptyList<ContestDto>()) }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var startInDays by remember { mutableStateOf("0") }
    var durationDays by remember { mutableStateOf("7") }
    var commission by remember { mutableStateOf("0") }
    var maxReturn by remember { mutableStateOf("1000") }
    var privateContest by remember { mutableStateOf(false) }
    var recurrence by remember { mutableStateOf("NONE") }
    var markets by remember { mutableStateOf(setOf("BIST", "CRYPTO", "US_EQUITY")) }
    var busy by remember { mutableStateOf(false) }

    suspend fun reload() { list = runCatching { api.contests() }.getOrDefault(list) }
    LaunchedEffect(Unit) { reload() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "form") {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (en) "NEW CONTEST" else "YENİ YARIŞMA", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(name, { name = it }, label = { Text(if (en) "Name" else "Ad") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(description, { description = it }, label = { Text(if (en) "Description / rules" else "Açıklama / kurallar") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(startInDays, { startInDays = it.filter(Char::isDigit) }, label = { Text(if (en) "Starts in (days)" else "Başlangıç (gün)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(durationDays, { durationDays = it.filter(Char::isDigit) }, label = { Text(if (en) "Duration (days)" else "Süre (gün)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(commission, { commission = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text(if (en) "Fee shown to players (bps)" else "Oyunculara gösterilen ücret (bps)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(maxReturn, { maxReturn = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text(if (en) "Max return % (anti-cheat)" else "Maks. getiri % (hile)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("BIST", "CRYPTO", "US_EQUITY").forEach { m ->
                            FilterChip(selected = m in markets, onClick = { markets = if (m in markets) markets - m else markets + m }, label = { Text(m, fontSize = 11.sp) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("NONE" to (if (en) "One-off" else "Tek sefer"), "WEEKLY" to (if (en) "Weekly" else "Haftalık"), "MONTHLY" to (if (en) "Monthly" else "Aylık")).forEach { (v, l) ->
                            FilterChip(selected = recurrence == v, onClick = { recurrence = v }, label = { Text(l, fontSize = 11.sp) })
                        }
                    }
                    Text(
                        if (en) "Spot trading only: short selling and margin are not available in contests." else "Yalnızca spot işlem: yarışmalarda açığa satış ve marjin kullanılamaz.",
                        color = Muted, fontSize = 11.sp,
                    )
                    SwitchRow(if (en) "Private (invite code)" else "Özel (davet kodu)", privateContest) { privateContest = it }
                    Button(
                        enabled = !busy && name.isNotBlank() && markets.isNotEmpty(),
                        onClick = {
                            scope.launch {
                                busy = true
                                val start = System.currentTimeMillis() + 10 * 60_000L + (startInDays.toLongOrNull() ?: 0L) * dayMs
                                val end = start + (durationDays.toLongOrNull() ?: 7L).coerceAtLeast(1L) * dayMs
                                runCatching {
                                    api.createContest(ContestCreateRequestDto(name.trim(), start, end, description.trim(), markets.toList(), commission.ifBlank { "0" }, false, false, maxReturn.ifBlank { "1000" }, privateContest, recurrence))
                                }.onSuccess {
                                    onMessage(if (en) "Contest created" + (it.inviteCode?.let { c -> " · code $c" } ?: "") else "Yarışma oluşturuldu" + (it.inviteCode?.let { c -> " · kod $c" } ?: ""))
                                    name = ""; description = ""
                                    reload()
                                }.onFailure { onMessage(userMessage(it, en)) }
                                busy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (en) "Create contest" else "Yarışma oluştur") }
                }
            }
        }
        items(list, key = { it.id }) { c ->
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val shownName = c.displayName(en)
                    Text(shownName, color = AppText, fontWeight = FontWeight.SemiBold)
                    if (shownName != c.name) Text((if (en) "Stored name: " else "Kayıtlı ad: ") + c.name, color = Muted, fontSize = 11.sp)
                    Text("${c.status} · ${c.participants} ${if (en) "participants" else "katılımcı"} · ${c.recurrence}", color = Muted, fontSize = 11.sp)
                    c.inviteCode?.let { Text((if (en) "Invite code: " else "Davet kodu: ") + it, color = Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = AppText, fontSize = 13.sp)
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
private fun AdminLessons(api: ArgentApi, en: Boolean, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var lessons by remember { mutableStateOf(emptyList<LessonContentDto>()) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var json by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var editorError by remember { mutableStateOf<String?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    LaunchedEffect(Unit) {
        runCatching { api.adminLessons() }.onSuccess { lessons = it }.onFailure { onMessage(it.message ?: "Error") }
    }
    // The editor sits at the top of the list; bring it into view whenever a lesson is opened for editing.
    LaunchedEffect(editingId) {
        if (editingId != null) listState.animateScrollToItem(0)
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (editingId != null) {
            item(key = "editor") {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text((if (en) "EDIT LESSON " else "DERSİ DÜZENLE ") + editingId, color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            (if (en) "Categories: " else "Kategoriler: ") + LearnCats.joinToString(", ") { it.id } +
                                (if (en) " · level 1-3 · 3-10 questions" else " · seviye 1-3 · 3-10 soru"),
                            color = Muted, fontSize = 10.sp,
                        )
                        OutlinedTextField(json, { json = it }, modifier = Modifier.fillMaxWidth(), minLines = 10, maxLines = 24, textStyle = androidx.compose.ui.text.TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 11.sp))
                        editorError?.let { Text(it, color = Red, fontSize = 12.sp) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    editorError = null
                                    runCatching {
                                        val parsed = adminJson.decodeFromString(LessonContentDto.serializer(), json)
                                        api.saveAdminLesson(parsed)
                                    }.onSuccess { saved ->
                                        lessons = if (lessons.any { it.id == saved.id }) lessons.map { if (it.id == saved.id) saved else it } else lessons + saved
                                        editingId = null
                                        onMessage(if (en) "Lesson saved" else "Ders kaydedildi")
                                    }.onFailure {
                                        val reason = (if (en) "Invalid JSON or save failed: " else "Geçersiz JSON veya kayıt hatası: ") + (it.message ?: "")
                                        editorError = reason
                                        onMessage(reason)
                                    }
                                    busy = false
                                }
                            }) { Text(if (en) "Save" else "Kaydet") }
                            OutlinedButton(onClick = { editingId = null; editorError = null }) { Text(if (en) "Cancel" else "Vazgeç") }
                        }
                    }
                }
            }
        }
        item(key = "new") {
            OutlinedButton(onClick = {
                val blank = LessonContentDto(
                    id = "custom-${System.currentTimeMillis() / 1000}", category = "basics", level = 1,
                    titleTr = "Yeni ders", titleEn = "New lesson", bodyTr = listOf("..."), bodyEn = listOf("..."),
                    questions = (1..4).map { LessonQuestionContentDtoBlank(it) },
                )
                editorError = null
                editingId = blank.id
                json = adminJson.encodeToString(LessonContentDto.serializer(), blank)
            }, modifier = Modifier.fillMaxWidth()) { Text(if (en) "+ New lesson" else "+ Yeni ders") }
        }
        items(lessons, key = { it.id }) { l ->
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (en) l.titleEn else l.titleTr, color = AppText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("${l.category} · L${l.level} · ${l.questions.size}Q" + if (l.active) "" else " · off", color = Muted, fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { editorError = null; editingId = l.id; json = adminJson.encodeToString(LessonContentDto.serializer(), l); scope.launch { listState.animateScrollToItem(0) } }) { Text(if (en) "Edit" else "Düzenle", fontSize = 11.sp) }
                }
            }
        }
    }
}

private fun LessonQuestionContentDtoBlank(n: Int) = com.argent.client.core.LessonQuestionContentDto(
    id = "q$n", promptTr = "Soru $n", promptEn = "Question $n",
    optionsTr = listOf("A", "B", "C"), optionsEn = listOf("A", "B", "C"), correctIndex = 0,
    explanationTr = "Açıklama", explanationEn = "Explanation",
)
