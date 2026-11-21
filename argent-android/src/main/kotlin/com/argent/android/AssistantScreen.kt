package com.argent.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.AssistantAnswerDto
import com.argent.client.core.AssistantUiMessage
import com.argent.client.core.AssistantViewModel
import com.argent.client.core.AssistantQuotaDto
import com.argent.client.core.UiStrings
import com.argent.client.core.UiTextKey
import com.argent.client.core.askAssistant
import com.argent.client.core.assistantStatus
import com.argent.client.core.assistantQuota
import com.argent.client.core.setAssistantConsent
import com.argent.client.core.confirmAssistantOrderDraft
import com.argent.client.core.createAssistantOrderDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal sealed interface AssistantBlock {
    data class Heading(val text: String, val level: Int) : AssistantBlock

    data class Paragraph(val text: String) : AssistantBlock

    data class Bullet(val text: String) : AssistantBlock

    data class Table(val headers: List<String>, val rows: List<List<String>>) : AssistantBlock
}

/**
 * In-memory chat history, one conversation per signed-in user. It survives page changes inside the app but is never
 * written to disk, and it is wiped every time the app is opened ([MainActivity.onCreate]) and on sign-out.
 */
internal object AssistantSessions {
    private val byUser = HashMap<String, AssistantViewModel>()

    fun forUser(userId: String): AssistantViewModel = byUser.getOrPut(userId) { AssistantViewModel() }

    fun clearAll() {
        byUser.clear()
    }
}

/** The gateway itself gives up on the AI provider after ~40 s, so waiting longer than this only freezes the screen. */
private const val ASSISTANT_WAIT_MS = 50_000L

/** Wording of the gateway's own "temporary provider problem" answers (it refunds the credit when it sends one). */
private val assistantTransientMarkers =
    listOf(
        "gecikti", "geçici", "erişilemedi", "ulaşılamadı", "bağlanamadı",
        "took too long", "rate-limited", "unavailable", "could not be reached", "could not connect",
    )

/**
 * Asks ARGENT AI with a bounded wait. If the gateway answers with a temporary provider problem (credit already
 * refunded by the server) the question is sent once more automatically. A request that simply timed out on the
 * phone is NOT repeated, because the server may still be finishing it and the credit could be spent twice.
 */
private suspend fun askAssistantResilient(
    api: ArgentApi,
    question: String,
    symbol: String?,
    side: String?,
    type: String?,
    quantity: String?,
    price: String?,
    language: String,
): AssistantAnswerDto {
    val first = runCatching { withTimeoutOrNull(ASSISTANT_WAIT_MS) { api.askAssistant(question, symbol, side, type, quantity, price, language) } }
    first.getOrNull()?.let { return it }
    val error = first.exceptionOrNull()
    if (error is CancellationException) throw error
    if (error == null) {
        throw IllegalStateException(
            if (language == "en") "ARGENT AI took too long this time. Please try again in a moment." else "ARGENT AI bu kez çok geç yanıt verdi. Lütfen birazdan tekrar deneyin.",
        )
    }
    val text = error.message.orEmpty().lowercase()
    if (error !is IllegalStateException || assistantTransientMarkers.none { text.contains(it) }) throw error
    delay(1_500)
    return api.askAssistant(question, symbol, side, type, quantity, price, language)
}

@Composable
internal fun AssistantScreen(
    api: ArgentApi,
    userId: String,
    symbol: String,
    draftSide: String,
    draftType: String,
    draftQuantity: String,
    draftPrice: String,
) {
    val language = LocalUiLanguage.current
    val scope = rememberCoroutineScope()
    val viewModel = remember(userId) { AssistantSessions.forUser(userId) }
    val messages = viewModel.messages
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = messages.lastIndex.coerceAtLeast(0))
    var prompt by remember { viewModel.prompt }
    var enabled by remember { viewModel.enabled }
    var busy by remember { viewModel.busy }
    var pendingOrderDraft by remember { viewModel.pendingOrderDraft }
    var confirmOrderDraft by remember { viewModel.confirmOrderDraft }
    var orderConfirmPassword by remember { viewModel.orderConfirmPassword }
    var quota by remember { mutableStateOf<AssistantQuotaDto?>(null) }
    var consentBusy by remember { mutableStateOf(false) }
    var consentError by remember { mutableStateOf<String?>(null) }
    var consentDialog by remember { mutableStateOf(false) }
    // Seconds the current question has been waiting, so a slow answer is visibly "still working", not frozen.
    var waited by remember { mutableStateOf(0) }
    LaunchedEffect(busy) {
        waited = 0
        while (busy) {
            delay(1_000)
            waited++
        }
    }
    LaunchedEffect(Unit) {
        AssistantHandoff.prompt?.takeIf { it.isNotBlank() }?.let { prompt = it; AssistantHandoff.prompt = null }
    }
    DisposableEffect(viewModel) {
        // A request that was cancelled by leaving the page must not leave the saved conversation stuck on "busy",
        // and a typed account password must never stay in memory after the page is closed.
        busy = false
        onDispose {
            orderConfirmPassword = ""
            confirmOrderDraft = false
        }
    }
    LaunchedEffect(Unit) {
        runCatching { enabled = api.assistantStatus().enabled }
        runCatching { quota = api.assistantQuota() }
    }
    // The newest message is brought to the top of the list, so a long answer is read from its first line and the
    // whole history can be scrolled up and down freely.
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }
    Column(
        Modifier.fillMaxSize().background(Ink).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("ARGENT AI", color = Gold, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    UiStrings.formatted(UiTextKey.ASSISTANT_CONTEXT, language, symbol),
                    color = Muted,
                    fontSize = 10.sp,
                )
            }
            Surface(color = Color(0x2234D399), shape = RoundedCornerShape(50)) {
                Text(
                    UiStrings.text(UiTextKey.APPROVED, language),
                    color = Green,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                )
            }
        }
        // The long status line is only shown while there is no conversation yet (or when the assistant is unavailable),
        // so it never pushes the chat off the screen.
        if (messages.isEmpty() || enabled != true) {
            Text(
                when (enabled) {
                    true -> UiStrings.text(UiTextKey.ASSISTANT_ENABLED, language)
                    false -> UiStrings.text(UiTextKey.ASSISTANT_DISABLED, language)
                    null -> UiStrings.text(UiTextKey.ASSISTANT_CONNECTING, language)
                },
                color = Muted,
                fontSize = 10.sp,
                maxLines = 2,
            )
        }
        // Credits + consent in a single slim row; the full data-use notice opens in a dialog instead of a tall card.
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                if (language == "en") {
                    "AI credits: ${quota?.remainingCredits ?: "…"}"
                } else {
                    "AI kredisi: ${quota?.remainingCredits ?: "…"}"
                },
                color = Muted,
                fontSize = 10.sp,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (quota?.consented != true) {
                TextButton(
                    enabled = !consentBusy,
                    onClick = { consentDialog = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text(
                        if (language == "en") "Allow AI data use" else "AI veri kullanımına izin ver",
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            } else {
                TextButton(
                    enabled = !consentBusy,
                    onClick = {
                        consentBusy = true
                        consentError = null
                        scope.launch {
                            runCatching { api.setAssistantConsent(false) }
                                .onSuccess { quota = it }
                                .onFailure { consentError = userMessage(it) }
                            consentBusy = false
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text(
                        if (language == "en") "Withdraw consent" else "İzni geri çek",
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
        }
        consentError?.let { Text(it, color = Color(0xFFFF5B70), fontSize = 10.sp, maxLines = 2) }
        if (consentDialog) {
            AlertDialog(
                onDismissRequest = { if (!consentBusy) consentDialog = false },
                title = { Text(if (language == "en") "AI data use" else "AI veri kullanımı") },
                text = {
                    Text(
                        if (language == "en") {
                            "Before chat, your question and the minimum account, order and market context needed to answer it are sent to ARGENT's configured AI provider. Your name, email and account ID are not sent.\n\nCredits: 5 welcome credits + 1 per UTC day."
                        } else {
                            "Sohbet öncesinde sorunuz ve yanıt için gereken asgari hesap, emir ve piyasa bağlamı ARGENT'in yapılandırılmış AI sağlayıcısına gönderilir. Adınız, e-postanız ve hesap kimliğiniz gönderilmez.\n\nKredi: 5 başlangıç + UTC gününde 1."
                        },
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = !consentBusy,
                        onClick = {
                            consentBusy = true
                            consentError = null
                            scope.launch {
                                runCatching { api.setAssistantConsent(true) }
                                    .onSuccess { quota = it; consentDialog = false }
                                    .onFailure { consentError = userMessage(it); consentDialog = false }
                                consentBusy = false
                            }
                        },
                    ) { Text(if (language == "en") "Allow" else "İzin ver") }
                },
                dismissButton = {
                    TextButton(enabled = !consentBusy, onClick = { consentDialog = false }) {
                        Text(if (language == "en") "Cancel" else "Vazgeç")
                    }
                },
            )
        }
        if (messages.isEmpty()) {
            AssistantSuggestions(
                language,
                Modifier.weight(1f).fillMaxWidth(),
                onSuggestion = { prompt = it },
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                items(messages.size) { index ->
                    AssistantMessageBubble(messages[index])
                }
                if (busy) {
                    item {
                        Text(
                            UiStrings.text(UiTextKey.ASSISTANT_THINKING, language) +
                                (if (waited >= 6) " · ${waited} " + (if (language == "en") "s" else "sn") else "") +
                                (if (waited >= 15) (if (language == "en") " — busy right now, this may take a little longer." else " — yoğunluk var, biraz daha sürebilir.") else ""),
                            color = Muted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(start = 8.dp, top = 4.dp),
                        )
                    }
                }
            }
        }
        pendingOrderDraft?.let { draft ->
            Surface(color = Panel, shape = RoundedCornerShape(10.dp)) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("EMİR TASLAĞI · GÖNDERİLMEDİ", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (language == "en") {
                            "${draft.symbol} ${draft.side} LIMIT · " +
                                "${draft.quantity} @ ${draft.price} ${draft.quoteAsset}"
                        } else {
                            "${draft.symbol} ${if (draft.side == "BUY") "ALIŞ" else "SATIŞ"} LIMIT · " +
                                "${draft.quantity} @ ${draft.price} ${draft.quoteAsset}"
                        },
                        color = AppText,
                        fontSize = 11.sp,
                    )
                    val quoteTime =
                        java.text.SimpleDateFormat(
                            "dd.MM.yyyy HH:mm:ss",
                            java.util.Locale.getDefault(),
                        ).format(java.util.Date(draft.dataAsOf))
                    Text(
                        if (language == "en") {
                            "Estimated amount ${draft.quoteNotional} ${draft.quoteAsset} · " +
                                "${draft.source} · as of $quoteTime. ${if (draft.note.contains(
                                        "anlık",
                                    )
                                ) {
                                    "The limit price was taken from the current " +
                                        "${if (draft.side == "BUY") "ask" else "bid"} quote; " +
                                        "review it before submission."
                                } else {
                                    "The limit price came from your request; review it before submission."
                                }}"
                        } else {
                            "Tahmini tutar ${draft.quoteNotional} ${draft.quoteAsset} · ${draft.source} · " +
                                "veri $quoteTime. ${draft.note}"
                        },
                        color = Muted,
                        fontSize = 10.sp,
                    )
                    Button(onClick = {
                        confirmOrderDraft = true
                    }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)) {
                        Text("ÖZETİ ONAYLA VE PAROLAYLA GÖNDER")
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                enabled = !busy,
                placeholder = { Text("ARGENT'e sor…") },
                minLines = 1,
                maxLines = 4,
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = !busy && prompt.isNotBlank() && (looksLikeOrderDraftRequest(prompt) || (enabled != false && quota?.consented == true && (quota?.remainingCredits ?: 0) > 0)),
                onClick = {
                    val question = prompt.trim()
                    prompt = ""
                    messages.add(AssistantUiMessage(true, question))
                    busy = true
                    scope.launch {
                        try {
                            if (looksLikeOrderDraftRequest(question)) {
                                runCatching { api.createAssistantOrderDraft(question) }
                                    .onSuccess {
                                            draft ->
                                        pendingOrderDraft = draft
                                        messages.add(
                                            AssistantUiMessage(
                                                false,
                                                if (language == "en") {
                                                    "Draft ready: ${draft.side} LIMIT ${draft.quantity} " +
                                                        "${draft.symbol} at ${draft.price} ${draft.quoteAsset}. " +
                                                        "It has not been submitted; review the summary below " +
                                                        "and confirm it separately."
                                                } else {
                                                    "Taslağı hazırladım: ${draft.symbol} ${draft.side} LIMIT, " +
                                                        "${draft.quantity} @ ${draft.price} ${draft.quoteAsset}. " +
                                                        "Henüz gönderilmedi; alttaki özeti kontrol edip " +
                                                        "ayrıca onaylayabilirsin."
                                                },
                                            ),
                                        )
                                    }
                                    .onFailure {
                                        messages.add(
                                            AssistantUiMessage(
                                                false,
                                                com.argent.client.core.UiTranslations.translate(
                                                    userMessage(it, language == "en"),
                                                    language,
                                                ),
                                            ),
                                        )
                                    }
                            } else {
                                runCatching {
                                    askAssistantResilient(
                                        api,
                                        question,
                                        symbol,
                                        draftSide,
                                        draftType,
                                        draftQuantity,
                                        draftPrice,
                                        language,
                                    )
                                }
                                    .onSuccess { result ->
                                        messages.add(AssistantUiMessage(false, cleanAssistantAnswer(result.answer)))
                                    }
                                    .onFailure {
                                        messages.add(
                                            AssistantUiMessage(
                                                false,
                                                com.argent.client.core.UiTranslations.translate(
                                                    userMessage(it, language == "en"),
                                                    language,
                                                ),
                                            ),
                                        )
                                    }
                            }
                        } finally {
                            runCatching { quota = api.assistantQuota() }
                            busy = false
                        }
                    }
                },
                modifier =
                    Modifier.height(
                        54.dp,
                    ),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        Modifier.size(18.dp),
                        color = Ink,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text("Sor")
                }
            }
        }
    }
    if (confirmOrderDraft) {
        AlertDialog(
            onDismissRequest = {
                confirmOrderDraft = false
                orderConfirmPassword = ""
            },
            title = { Text("Emri son kez kontrol et") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pendingOrderDraft?.let {
                            d ->
                        Text(
                            if (language == "en") {
                                "${d.symbol} · ${d.side} LIMIT\n${d.quantity} @ ${d.price} ${d.quoteAsset}\n" +
                                    "Estimated amount: ${d.quoteNotional} ${d.quoteAsset}"
                            } else {
                                "${d.symbol} · ${d.side} LIMIT\n${d.quantity} adet @ ${d.price} ${d.quoteAsset}\n" +
                                    "Tahmini tutar: ${d.quoteNotional} ${d.quoteAsset}"
                            },
                            color = AppText,
                        )
                    }
                    Text("Bu onay emri ARGENT dahili eşleştirme motoruna gönderir.", color = Muted)
                    OutlinedTextField(orderConfirmPassword, {
                        orderConfirmPassword = it
                    }, label = {
                        Text(
                            "Hesap parolası",
                        )
                    }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(enabled = orderConfirmPassword.isNotBlank(), onClick = {
                    val draft = pendingOrderDraft ?: return@TextButton
                    confirmOrderDraft = false
                    busy = true
                    scope.launch {
                        runCatching { api.confirmAssistantOrderDraft(draft.draftId, orderConfirmPassword) }
                            .onSuccess {
                                    result ->
                                pendingOrderDraft = null
                                messages.add(
                                    AssistantUiMessage(
                                        false,
                                        if (language == "en") {
                                            "Order result: ${result.status} · ${result.filledQuantity} filled · " +
                                                "${result.remainingQuantity} remaining."
                                        } else {
                                            "Emir sonucu: ${result.status} · ${result.filledQuantity} doldu · " +
                                                "${result.remainingQuantity} kaldı."
                                        },
                                    ),
                                )
                            }
                            .onFailure {
                                messages.add(
                                    AssistantUiMessage(
                                        false,
                                        com.argent.client.core.UiTranslations.translate(
                                            userMessage(it, language == "en"),
                                            language,
                                        ),
                                    ),
                                )
                            }
                            .also {
                                orderConfirmPassword = ""
                                busy = false
                            }
                    }
                }) { Text("ONAYLA VE GÖNDER", color = Green) }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmOrderDraft = false
                    orderConfirmPassword = ""
                }) { Text("VAZGEÇ") }
            },
        )
    }
}
