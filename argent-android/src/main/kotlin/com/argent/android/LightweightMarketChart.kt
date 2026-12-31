package com.argent.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.argent.client.core.TechnicalAnalysisDto
import kotlinx.coroutines.delay

/** One price observation (epoch milliseconds, price). */
internal data class ChartTick(val t: Long, val p: Float)

/** One executed trade of the Argent order book; summed per candle to draw the volume bars. */
internal data class ChartTrade(val t: Long, val qty: Double)

/** Last chart observations per symbol, so reopening a symbol shows its chart immediately. */
internal object ChartCache {
    private val map = java.util.concurrent.ConcurrentHashMap<String, List<ChartTick>>()

    fun get(symbol: String): List<ChartTick> = map[symbol].orEmpty().withoutOutliers()

    fun put(symbol: String, ticks: List<ChartTick>) {
        if (ticks.size >= 2) map[symbol] = ticks.takeLast(600).withoutOutliers()
    }
}

/** Appends a live observation; out-of-order or repeated timestamps are ignored. */
internal fun MutableList<ChartTick>.addLive(tick: ChartTick, max: Int) {
    val last = lastOrNull()
    if (last != null && tick.t <= last.t) return
    add(tick)
    while (size > max) removeAt(0)
}

/** Merges server history in front of live observations in one atomic update (one recomposition, no empty flash). */
internal fun SnapshotStateList<ChartTick>.mergeHistory(history: List<ChartTick>, max: Int) {
    val merged = (history + toList()).sortedBy { it.t }.distinctBy { it.t }.takeLast(max).withoutOutliers()
    Snapshot.withMutableSnapshot {
        clear()
        addAll(merged)
    }
}

/**
 * A Lightweight Charts WebView that outlives a single screen. Creating a WebView and parsing the 180 KB library is
 * what made the chart slow to appear, so one is created ahead of time (see [ChartWebViewPool.prewarm]) and reused.
 */
internal class PooledChart(
    val web: WebView,
    val wrapper: MutableContextWrapper,
    val appContext: Context,
) {
    var loaded = false
    var broken = false

    /** True once the page has actually drawn candles (reported by the page itself through [ChartBridge]). */
    var rendered = false
    var onRendered: ((Boolean) -> Unit)? = null
    var onFailure: (() -> Unit)? = null
    private val pending = ArrayList<String>()

    fun run(js: String) {
        if (loaded) {
            web.evaluateJavascript(js, null)
        } else {
            if (pending.size > 64) pending.removeAt(0)
            pending.add(js)
        }
    }

    fun markLoaded() {
        loaded = true
        val queued = ArrayList(pending)
        pending.clear()
        queued.forEach { web.evaluateJavascript(it, null) }
    }

    fun fail() {
        broken = true
        onFailure?.invoke()
    }
}

/** Candles the page must hold before it is allowed to cover the always-visible native chart. */
internal const val MIN_WEB_CANDLES = 5

/** The only object the chart page can call; it reports how many candles are currently drawn. */
internal class ChartBridge(private val chart: PooledChart) {
    @JavascriptInterface
    fun rendered(candles: Int) {
        chart.web.post {
            val ready = candles >= MIN_WEB_CANDLES
            chart.rendered = ready
            chart.onRendered?.invoke(ready)
        }
    }
}

internal object ChartWebViewPool {
    private var warm: PooledChart? = null

    /** Call once early (main thread); the page loads in the background while the user is still on another screen. */
    fun prewarm(context: Context) {
        if (warm == null) warm = create(context.applicationContext)
    }

    fun obtain(activityContext: Context): PooledChart {
        val chart = warm?.takeUnless { it.broken } ?: create(activityContext.applicationContext)
        warm = null
        chart.wrapper.baseContext = activityContext
        chart.rendered = false
        chart.run("window.argentReset && window.argentReset()")
        return chart
    }

    fun recycle(chart: PooledChart) {
        (chart.web.parent as? ViewGroup)?.removeView(chart.web)
        chart.onFailure = null
        chart.onRendered = null
        chart.rendered = false
        chart.wrapper.baseContext = chart.appContext
        if (chart.broken || warm != null) {
            chart.web.destroy()
        } else {
            chart.run("window.argentReset && window.argentReset()")
            warm = chart
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun create(app: Context): PooledChart {
        val wrapper = MutableContextWrapper(app)
        val web = WebView(wrapper)
        val chart = PooledChart(web, wrapper, app)
        web.apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.setGeolocationEnabled(false)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            // Horizontal drags pan the chart; vertical drags keep scrolling the screen the chart sits in.
            var downX = 0f
            var downY = 0f
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    MotionEvent.ACTION_MOVE ->
                        v.parent?.requestDisallowInterceptTouchEvent(
                            kotlin.math.abs(event.x - downX) > kotlin.math.abs(event.y - downY),
                        )
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
            addJavascriptInterface(ChartBridge(chart), "ArgentBridge")
            webChromeClient =
                object : WebChromeClient() {
                    override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                        if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) chart.fail()
                        return true
                    }
                }
            webViewClient =
                object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        super.onPageFinished(view, url)
                        view.evaluateJavascript("typeof LightweightCharts") { result ->
                            if (result?.contains("undefined") != false) chart.fail()
                        }
                        chart.markLoaded()
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) chart.fail()
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        // The page holds a JavaScript bridge, so it never navigates anywhere. The one
                        // attribution link opens in the browser instead.
                        if (request.url.scheme == "https" && request.url.host == "www.tradingview.com") {
                            runCatching {
                                chart.appContext.startActivity(
                                    Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                        return true
                    }
                }
            loadDataWithBaseURL("https://appassets.argent.local/", chartHtml(app), "text/html", "UTF-8", null)
        }
        return chart
    }
}

/** Offline TradingView Lightweight Charts renderer (candles, coloured volume, EMA/Bollinger/VWAP/MACD). */
@Composable
internal fun LightweightMarketChart(
    symbol: String,
    ticks: List<ChartTick>,
    trades: List<ChartTrade>,
    analysis: TechnicalAnalysisDto?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val language = LocalUiLanguage.current
    var failed by remember { mutableStateOf(false) }
    if (failed) {
        Box(modifier) {
            NativeMarketChart(ticks.withoutOutliers().map { it.p }.let { if (it.size == 1) listOf(it[0], it[0]) else it }, Modifier.fillMaxSize())
        }
        return
    }
    val chart = remember { ChartWebViewPool.obtain(context) }
    var webReady by remember(chart) { mutableStateOf(false) }
    DisposableEffect(chart) {
        chart.onFailure = { failed = true }
        chart.onRendered = { webReady = it }
        if (chart.broken) failed = true
        onDispose { ChartWebViewPool.recycle(chart) }
    }

    val panel = Panel.toArgb()
    val themeJs =
        "window.argentSetTheme('${panel.toHex()}','${Muted.toArgb().toHex()}','${Line.toArgb().toHex()}'," +
            "'${Gold.toArgb().toHex()}','${Green.toArgb().toHex()}','${Red.toArgb().toHex()}','${AppText.toArgb().toHex()}')"
    LaunchedEffect(chart, themeJs) { chart.run(themeJs) }
    LaunchedEffect(chart, compact, language) { chart.run("window.argentSetMode(${compact},'${language}')") }

    // Declared before the trade effect on purpose: the reset must run before the new symbol's trades are pushed.
    LaunchedEffect(chart, symbol, ticks) {
        chart.run("window.argentReset()")
        var lastSent = Long.MIN_VALUE
        var firstSent = Long.MAX_VALUE
        snapshotFlow { ticks.size to ticks.lastOrNull()?.t }.collect {
            val snap = ticks.toList().withoutOutliers()
            if (snap.size < 2) return@collect
            val full = lastSent == Long.MIN_VALUE || snap.first().t < firstSent || snap.last().t < lastSent
            if (full) {
                chart.run("window.argentSetTicks(${ticksJson(snap)})")
                lastSent = snap.last().t
            } else {
                val fresh = snap.filter { it.t > lastSent }
                if (fresh.isNotEmpty()) {
                    chart.run("window.argentTicks(${ticksJson(fresh)})")
                    lastSent = fresh.last().t
                }
            }
            firstSent = snap.first().t
        }
    }
    LaunchedEffect(chart, symbol, trades) { chart.run("window.argentSetTrades(${tradesJson(trades)})") }
    val vwap = analysis?.vwap?.toDoubleOrNull()?.takeIf(Double::isFinite)
    LaunchedEffect(chart, vwap) { chart.run("window.argentSetVwap(${vwap ?: "null"})") }

    // Watchdog: the native chart below is always visible, so a slow WebView never leaves an empty box. Only a page
    // that is given plenty of data and still draws nothing is discarded (the native chart simply stays).
    LaunchedEffect(chart) {
        delay(600)
        chart.run("window.argentRelayout && window.argentRelayout()")
        var waited = 0L
        while (!webReady && waited < 12_000L) {
            delay(500)
            waited += 500
            if (waited == 3_000L) chart.run("window.argentRelayout && window.argentRelayout()")
        }
        if (!webReady && ticks.size >= 30) chart.fail()
    }
    Box(modifier) {
        // Instant, dependency-free chart: visible as soon as two observations exist.
        NativeMarketChart(ticks.withoutOutliers().map { it.p }.let { if (it.size == 1) listOf(it[0], it[0]) else it }, Modifier.fillMaxSize())
        // The interactive candle chart fades in over it once it has drawn its first frame.
        AndroidView(
            modifier = Modifier.fillMaxSize().alpha(if (webReady) 1f else 0f),
            factory = {
                chart.web.apply { setBackgroundColor(panel) }
            },
            update = { it.setBackgroundColor(panel) },
        )
    }
}

private fun ticksJson(list: List<ChartTick>): String {
    val sb = StringBuilder(list.size * 24 + 2)
    sb.append('[')
    list.forEachIndexed { i, tick ->
        if (i > 0) sb.append(',')
        sb.append('[').append(tick.t).append(',').append(tick.p.toString()).append(']')
    }
    return sb.append(']').toString()
}

private fun tradesJson(list: List<ChartTrade>): String {
    val sb = StringBuilder(list.size * 24 + 2)
    sb.append('[')
    list.forEachIndexed { i, trade ->
        if (i > 0) sb.append(',')
        sb.append('[').append(trade.t).append(',').append(trade.qty).append(']')
    }
    return sb.append(']').toString()
}

private fun Int.toHex(): String = String.format("#%06X", 0xFFFFFF and this)

@Volatile private var cachedHtml: String? = null

private fun chartHtml(context: Context): String =
    cachedHtml ?: CHART_TEMPLATE.replace(
        "__LIBRARY__",
        context.assets.open("lightweight-charts.standalone.production.js").bufferedReader().use { it.readText() },
    ).also { cachedHtml = it }
