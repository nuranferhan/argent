package com.argent.android

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.platform.LocalContext
import com.argent.client.core.MarketNewsDto
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/** State of the on-device translation model, shown to the user while headlines are being translated. */
internal enum class TranslationStatus { IDLE, DOWNLOADING, READY, FAILED }

/**
 * On-device headline translation (Google ML Kit). The gateway only translates headlines when an AI key is
 * configured on the server; without one the news stayed in English. This translates on the phone instead, so
 * Turkish mode always shows Turkish headlines.
 *
 * What makes it dependable:
 *  - the ~30 MB language model is downloaded once in the background ([warmUp]) as soon as the app is open,
 *    independently of any screen, so a screen leaving composition can no longer cancel the download;
 *  - translations are cached in memory and on disk, so a headline is only ever translated once;
 *  - [status] tells the UI whether the model is still downloading or failed, instead of silently showing English.
 */
internal object HeadlineTranslator {
    private const val PREFS = "argent_headline_translations"
    private const val MAX_STORED = 400

    private val cache = ConcurrentHashMap<String, String>()
    private val translators = ConcurrentHashMap<String, Translator>()
    private val ready = ConcurrentHashMap<String, Boolean>()
    private val downloadLock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile private var appContext: Context? = null

    /** Observable by Compose. */
    var status by mutableStateOf(TranslationStatus.IDLE)
        private set

    fun attach(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    private fun translator(target: String): Translator =
        translators.getOrPut(target) {
            val (from, to) =
                if (target == "tr") {
                    TranslateLanguage.ENGLISH to TranslateLanguage.TURKISH
                } else {
                    TranslateLanguage.TURKISH to TranslateLanguage.ENGLISH
                }
            Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
        }

    /** Starts the model download in the background (idempotent). Safe to call from any screen. */
    fun warmUp(context: Context, target: String) {
        attach(context)
        if (ready[target] == true) return
        scope.launch { ensureModel(target) }
    }

    private suspend fun ensureModel(target: String): Boolean {
        if (ready[target] == true) return true
        return downloadLock.withLock {
            if (ready[target] == true) return@withLock true
            status = TranslationStatus.DOWNLOADING
            val ok =
                try {
                    // Wi-Fi is not required: the model is small and is only fetched once.
                    translator(target).downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
            if (ok) ready[target] = true
            status = if (ok) TranslationStatus.READY else TranslationStatus.FAILED
            ok
        }
    }

    private fun prefs() = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun storeKey(target: String, text: String) = "$target|${text.hashCode()}|${text.length}"

    private fun stored(target: String, text: String): String? = runCatching { prefs()?.getString(storeKey(target, text), null) }.getOrNull()

    private fun store(target: String, text: String, translated: String) {
        runCatching {
            val p = prefs() ?: return
            if (p.all.size >= MAX_STORED) p.edit().clear().apply()
            p.edit().putString(storeKey(target, text), translated).apply()
        }
    }

    /** True when [text] has already been translated (memory or disk); no model is needed to show it. */
    fun cached(text: String, target: String): String? = cache["$target|$text"] ?: stored(target, text)?.also { cache["$target|$text"] = it }

    /**
     * Translates [text] into [target] ("tr" or "en"). Returns null when the model is not available yet so the
     * caller keeps the original and tries again a little later.
     */
    suspend fun translate(text: String, target: String): String? {
        cached(text, target)?.let { return it }
        if (!ensureModel(target)) return null
        return try {
            withTimeoutOrNull(20_000) { translator(target).translate(text).await() }
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals(text, ignoreCase = true) }
                ?.also {
                    cache["$target|$text"] = it
                    store(target, text, it)
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Local (on-device) titles for the headlines the gateway left untranslated, keyed by news id. Translates all
 * visible headlines in parallel, keeps retrying while the model is still downloading, and is not restarted by
 * the periodic news refresh (it only restarts when the set of headlines or the language changes).
 */
@Composable
internal fun rememberLocalHeadlineTitles(
    news: List<MarketNewsDto>,
    language: String,
): SnapshotStateMap<Long, String> {
    val context = LocalContext.current
    val titles = remember(language) { mutableStateMapOf<Long, String>() }
    val latest by rememberUpdatedState(news)
    LaunchedEffect(language) { HeadlineTranslator.warmUp(context, language) }
    LaunchedEffect(news.map { it.id }, language) {
        HeadlineTranslator.attach(context)
        // Anything already translated before (this session or an earlier one) shows at once.
        latest.forEach { n ->
            if (n.translatedHeadline == null && n.needsTranslationFor(language)) {
                HeadlineTranslator.cached(n.headline, language)?.let { titles[n.id] = it }
            }
        }
        var attempt = 0
        while (attempt < 40) {
            val pending = latest.filter { it.translatedHeadline == null && titles[it.id] == null && it.needsTranslationFor(language) }
            if (pending.isEmpty()) return@LaunchedEffect
            coroutineScope {
                pending.map { n ->
                    async { HeadlineTranslator.translate(n.headline, language)?.let { titles[n.id] = it } }
                }.awaitAll()
            }
            if (latest.none { it.translatedHeadline == null && titles[it.id] == null && it.needsTranslationFor(language) }) return@LaunchedEffect
            attempt++
            delay(if (attempt < 5) 2_000L else 6_000L)
        }
    }
    return titles
}

/** True while headlines in the wrong language are still waiting for their translation. */
internal fun headlinesPending(
    news: List<MarketNewsDto>,
    titles: Map<Long, String>,
    language: String,
): Boolean = news.any { it.translatedHeadline == null && titles[it.id] == null && it.needsTranslationFor(language) }
