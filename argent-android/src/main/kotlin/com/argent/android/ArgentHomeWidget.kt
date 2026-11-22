package com.argent.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** One extra symbol shown under the main quote. */
internal data class WidgetRow(val symbol: String, val price: String, val changePercent: Double?)

/** Market data the widget shows. Built by the app while it is open; the widget never calls the network itself. */
internal data class WidgetMarket(
    val symbol: String,
    val price: String,
    val changePercent: Double? = null,
    val bid: String? = null,
    val ask: String? = null,
    val spark: List<Float> = emptyList(),
    val rows: List<WidgetRow> = emptyList(),
)

/** Account summary for the widget. Cleared on sign-out and never stored for guests. */
internal data class WidgetPortfolio(val equity: String, val pnl: String?, val currency: String)

/**
 * Home-screen widget: watched quote with daily change and a mini chart, portfolio summary (can be hidden with one tap),
 * a few more symbols, and shortcuts into the app. It adapts to the size the user gives it.
 */
class ArgentHomeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> render(context, manager, id) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        super.onAppWidgetOptionsChanged(context, manager, id, newOptions)
        render(context, manager, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TOGGLE_PRIVACY -> {
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_HIDDEN, !prefs.getBoolean(KEY_HIDDEN, false)).apply()
                refreshAll(context)
            }
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val PREFS = "argent-market-widget"
        private const val KEY_SYMBOL = "symbol"
        private const val KEY_PRICE = "price"
        private const val KEY_MARKET = "market_json"
        private const val KEY_PORTFOLIO = "portfolio_json"
        private const val KEY_UPDATED = "updated_at"
        private const val KEY_HIDDEN = "balances_hidden"
        private const val ACTION_TOGGLE_PRIVACY = "com.argent.android.widget.TOGGLE_PRIVACY"
        private const val STALE_AFTER_MS = 15 * 60_000L
        private const val MAX_SPARK_POINTS = 40
        private const val MAX_ROWS = 3

        /** Kept for older call sites: only the symbol and price are known. */
        fun update(context: Context, symbol: String, price: String) {
            if (symbol.isBlank() || price.isBlank()) return
            push(context, WidgetMarket(symbol = symbol, price = price))
        }

        internal fun push(context: Context, market: WidgetMarket, portfolio: WidgetPortfolio? = null) {
            if (market.symbol.isBlank() || market.price.isBlank()) return
            val json = JSONObject().apply {
                put("symbol", market.symbol.take(24))
                put("price", market.price.take(32))
                market.changePercent?.takeIf { it.isFinite() }?.let { put("change", it) }
                market.bid?.takeIf { it.isNotBlank() }?.let { put("bid", it.take(32)) }
                market.ask?.takeIf { it.isNotBlank() }?.let { put("ask", it.take(32)) }
                put("spark", JSONArray().also { arr -> sample(market.spark).forEach { arr.put(it.toDouble()) } })
                put(
                    "rows",
                    JSONArray().also { arr ->
                        market.rows.take(MAX_ROWS).forEach { row ->
                            arr.put(
                                JSONObject().apply {
                                    put("s", row.symbol.take(24))
                                    put("p", row.price.take(32))
                                    row.changePercent?.takeIf { it.isFinite() }?.let { put("c", it) }
                                },
                            )
                        }
                    },
                )
            }
            val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_SYMBOL, market.symbol.take(24))
                .putString(KEY_PRICE, market.price.take(32))
                .putString(KEY_MARKET, json.toString())
                .putLong(KEY_UPDATED, System.currentTimeMillis())
            if (portfolio != null) {
                edit.putString(
                    KEY_PORTFOLIO,
                    JSONObject().apply {
                        put("equity", portfolio.equity.take(32))
                        portfolio.pnl?.let { put("pnl", it.take(32)) }
                        put("ccy", portfolio.currency.take(8))
                    }.toString(),
                )
            }
            edit.apply()
            refreshAll(context)
        }

        /** Removes account figures from the widget (sign-out, guest mode). Market data stays. */
        fun clearPrivate(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PORTFOLIO).apply()
            refreshAll(context)
        }

        /** Asks the launcher to offer pinning the widget. Returns false when the launcher cannot do it. */
        fun requestPin(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return false
            return manager.requestPinAppWidget(ComponentName(context, ArgentHomeWidget::class.java), null, null)
        }

        private fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ArgentHomeWidget::class.java))
            ids.forEach { render(context, manager, it) }
        }

        private fun sample(values: List<Float>): List<Float> {
            val clean = values.filter { it.isFinite() }
            if (clean.size <= MAX_SPARK_POINTS) return clean
            val step = (clean.size - 1).toDouble() / (MAX_SPARK_POINTS - 1)
            return List(MAX_SPARK_POINTS) { clean[(it * step).toInt().coerceIn(0, clean.size - 1)] }
        }

        private class Theme(
            val bg: Int, val nav: Int,
            val text: Int, val muted: Int, val gold: Int, val up: Int, val down: Int,
        )

        private val darkTheme = Theme(
            R.drawable.widget_bg_dark, R.drawable.widget_nav_dark,
            0xFFE5E8ED.toInt(), 0xFF98A3B3.toInt(), 0xFFE0B82F.toInt(), 0xFF00C98A.toInt(), 0xFFFF5065.toInt(),
        )
        private val lightTheme = Theme(
            R.drawable.widget_bg_light, R.drawable.widget_nav_light,
            0xFF1B2530.toInt(), 0xFF566271.toInt(), 0xFF86600A.toInt(), 0xFF087F55.toInt(), 0xFFC6283D.toInt(),
        )

        private fun open(context: Context, code: Int, uri: String): PendingIntent {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun togglePrivacy(context: Context): PendingIntent {
            val intent = Intent(context, ArgentHomeWidget::class.java).setAction(ACTION_TOGGLE_PRIVACY)
            return PendingIntent.getBroadcast(
                context, 900, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun percentText(value: Double, locale: Locale): String =
            String.format(locale, "%s%.2f%%", if (value > 0.0) "+" else "", value)

        private fun money(value: String, locale: Locale): String {
            val number = value.toDoubleOrNull() ?: return value
            return String.format(locale, "%,.2f", number)
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int) {
            runCatching { renderUnsafe(context, manager, id) }
        }

        private fun renderUnsafe(context: Context, manager: AppWidgetManager, id: Int) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val ui = context.getSharedPreferences("argent-ui", Context.MODE_PRIVATE)
            val english = ui.getString("language", "tr") == "en"
            val theme = if (ui.getBoolean("dark", true)) darkTheme else lightTheme
            val locale = if (english) Locale.US else Locale("tr", "TR")
            val options = manager.getAppWidgetOptions(id)
            val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
            val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)

            val market = prefs.getString(KEY_MARKET, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            val portfolio = prefs.getString(KEY_PORTFOLIO, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            val updatedAt = prefs.getLong(KEY_UPDATED, 0L)
            val hidden = prefs.getBoolean(KEY_HIDDEN, false)

            val views = RemoteViews(context.packageName, R.layout.argent_widget)
            views.setInt(R.id.widget_root, "setBackgroundResource", theme.bg)
            views.setInt(R.id.widget_nav, "setBackgroundResource", theme.nav)
            views.setTextColor(R.id.widget_title, theme.gold)
            views.setTextColor(R.id.widget_status, theme.muted)
            views.setTextColor(R.id.widget_price, theme.text)
            views.setTextColor(R.id.widget_meta, theme.muted)
            views.setTextColor(R.id.widget_pf_label, theme.muted)
            views.setTextColor(R.id.widget_pf_equity, theme.text)
            views.setTextColor(R.id.widget_pf_toggle, theme.gold)
            listOf(R.id.widget_nav_markets, R.id.widget_nav_portfolio, R.id.widget_nav_orders, R.id.widget_nav_ai)
                .forEach { views.setTextColor(it, theme.gold) }

            // Size tiers: each step up in height reveals more of the widget.
            val showPortfolio = heightDp >= 110
            val showNav = heightDp >= 150
            val extraRows = when {
                heightDp >= 270 -> 3
                heightDp >= 230 -> 2
                heightDp >= 190 -> 1
                else -> 0
            }
            val showSpark = widthDp >= 200

            // Shortcuts
            val marketIntent = open(context, 1, "argent://page/market")
            views.setOnClickPendingIntent(R.id.widget_header, marketIntent)
            views.setOnClickPendingIntent(R.id.widget_price_row, marketIntent)
            views.setOnClickPendingIntent(R.id.widget_nav_markets, marketIntent)
            views.setOnClickPendingIntent(R.id.widget_nav_portfolio, open(context, 2, "argent://page/portfolio"))
            views.setOnClickPendingIntent(R.id.widget_nav_orders, open(context, 3, "argent://page/orders"))
            views.setOnClickPendingIntent(R.id.widget_nav_ai, open(context, 4, "argent://page/assistant"))
            views.setOnClickPendingIntent(R.id.widget_portfolio_row, open(context, 2, "argent://page/portfolio"))
            views.setOnClickPendingIntent(R.id.widget_pf_toggle, togglePrivacy(context))
            views.setOnClickPendingIntent(R.id.widget_root, marketIntent)

            if (market == null) {
                // First install, before the app has produced any data.
                views.setTextViewText(R.id.widget_title, if (english) "ARGENT markets" else "ARGENT piyasaları")
                views.setTextViewText(
                    R.id.widget_status,
                    if (english) "Open ARGENT for market details" else "Piyasa ayrıntıları için ARGENT'i açın",
                )
                views.setTextViewText(R.id.widget_price, "—")
                views.setViewVisibility(R.id.widget_change, View.GONE)
                views.setViewVisibility(R.id.widget_meta, View.GONE)
                views.setViewVisibility(R.id.widget_spark, View.GONE)
                views.setViewVisibility(R.id.widget_portfolio_row, View.GONE)
                views.setViewVisibility(R.id.widget_rows, View.GONE)
                views.setViewVisibility(R.id.widget_nav, if (showNav) View.VISIBLE else View.GONE)
                manager.updateAppWidget(id, views)
                return
            }

            val symbol = market.optString("symbol")
            val change = if (market.has("change")) market.optDouble("change") else null
            val trendColor = when {
                change == null || change == 0.0 -> theme.muted
                change > 0 -> theme.up
                else -> theme.down
            }

            views.setTextViewText(R.id.widget_title, "$symbol · ARGENT")
            views.setTextViewText(R.id.widget_price, market.optString("price"))

            // Update time; a quote older than 15 minutes is called out so nobody trades off a stale number.
            val timeText = if (updatedAt > 0) SimpleDateFormat("HH:mm", locale).format(Date(updatedAt)) else null
            val stale = updatedAt > 0 && System.currentTimeMillis() - updatedAt > STALE_AFTER_MS
            views.setTextViewText(
                R.id.widget_status,
                when {
                    timeText == null -> if (english) "Latest market reference" else "Son piyasa referansı"
                    stale -> if (english) "$timeText · open app to refresh" else "$timeText · yenilemek için uygulamayı açın"
                    else -> if (english) "Updated $timeText" else "Güncellendi $timeText"
                },
            )
            views.setTextColor(R.id.widget_status, if (stale) theme.down else theme.muted)

            if (change != null) {
                val arrow = when {
                    change > 0 -> "▲ "
                    change < 0 -> "▼ "
                    else -> ""
                }
                views.setTextViewText(R.id.widget_change, arrow + String.format(locale, "%.2f%%", abs(change)))
                views.setTextColor(R.id.widget_change, trendColor)
                views.setInt(
                    R.id.widget_change, "setBackgroundResource",
                    when {
                        change > 0 -> R.drawable.widget_chip_up
                        change < 0 -> R.drawable.widget_chip_down
                        else -> R.drawable.widget_chip_flat
                    },
                )
                views.setViewVisibility(R.id.widget_change, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_change, View.GONE)
            }

            // Bid / ask line
            val bid = market.optString("bid")
            val ask = market.optString("ask")
            if (showNav && bid.isNotBlank() && ask.isNotBlank()) {
                views.setTextViewText(
                    R.id.widget_meta,
                    if (english) "Bid $bid · Ask $ask" else "Alış $bid · Satış $ask",
                )
                views.setViewVisibility(R.id.widget_meta, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_meta, View.GONE)
            }

            // Mini chart
            val spark = market.optJSONArray("spark")?.let { arr -> List(arr.length()) { arr.optDouble(it).toFloat() } }.orEmpty()
            val bitmap = if (showSpark) sparkBitmap(spark, trendColor) else null
            if (bitmap != null) {
                views.setImageViewBitmap(R.id.widget_spark, bitmap)
                views.setViewVisibility(R.id.widget_spark, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_spark, View.GONE)
            }

            // Portfolio
            if (showPortfolio && portfolio != null) {
                val ccy = portfolio.optString("ccy")
                views.setTextViewText(R.id.widget_pf_label, if (english) "Equity" else "Özkaynak")
                val pnlRaw = portfolio.optString("pnl")
                val pnlValue = pnlRaw.toDoubleOrNull()
                if (hidden) {
                    views.setTextViewText(R.id.widget_pf_equity, "•••••• $ccy")
                    views.setTextViewText(R.id.widget_pf_pnl, "")
                    views.setTextViewText(R.id.widget_pf_toggle, "◌")
                } else {
                    views.setTextViewText(R.id.widget_pf_equity, "${money(portfolio.optString("equity"), locale)} $ccy")
                    views.setTextViewText(
                        R.id.widget_pf_pnl,
                        pnlValue?.let { (if (it > 0) "+" else "") + String.format(locale, "%,.2f", it) } ?: "",
                    )
                    views.setTextColor(
                        R.id.widget_pf_pnl,
                        when {
                            pnlValue == null || pnlValue == 0.0 -> theme.muted
                            pnlValue > 0 -> theme.up
                            else -> theme.down
                        },
                    )
                    views.setTextViewText(R.id.widget_pf_toggle, "◉")
                }
                views.setViewVisibility(R.id.widget_portfolio_row, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_portfolio_row, View.GONE)
            }

            // Extra symbols
            val rows = market.optJSONArray("rows")
            val rowIds = listOf(
                Triple(R.id.widget_row1, R.id.widget_row1_sym, Pair(R.id.widget_row1_price, R.id.widget_row1_chg)),
                Triple(R.id.widget_row2, R.id.widget_row2_sym, Pair(R.id.widget_row2_price, R.id.widget_row2_chg)),
                Triple(R.id.widget_row3, R.id.widget_row3_sym, Pair(R.id.widget_row3_price, R.id.widget_row3_chg)),
            )
            val available = minOf(extraRows, rows?.length() ?: 0)
            views.setViewVisibility(R.id.widget_rows, if (available > 0) View.VISIBLE else View.GONE)
            rowIds.forEachIndexed { index, (container, symView, priceChg) ->
                val row = if (index < available) rows?.optJSONObject(index) else null
                if (row == null) {
                    views.setViewVisibility(container, View.GONE)
                } else {
                    val rowSymbol = row.optString("s")
                    val rowChange = if (row.has("c")) row.optDouble("c") else null
                    views.setTextViewText(symView, rowSymbol)
                    views.setTextColor(symView, theme.text)
                    views.setTextViewText(priceChg.first, row.optString("p"))
                    views.setTextColor(priceChg.first, theme.text)
                    views.setTextViewText(priceChg.second, rowChange?.let { percentText(it, locale) } ?: "—")
                    views.setTextColor(
                        priceChg.second,
                        when {
                            rowChange == null || rowChange == 0.0 -> theme.muted
                            rowChange > 0 -> theme.up
                            else -> theme.down
                        },
                    )
                    views.setOnClickPendingIntent(
                        container,
                        open(context, 100 + index, "argent://symbol/${Uri.encode(rowSymbol)}"),
                    )
                    views.setViewVisibility(container, View.VISIBLE)
                }
            }

            views.setViewVisibility(R.id.widget_nav, if (showNav) View.VISIBLE else View.GONE)
            manager.updateAppWidget(id, views)
        }

        /** Draws a small filled line chart; returns null when there are too few points to be meaningful. */
        private fun sparkBitmap(points: List<Float>, color: Int): Bitmap? {
            val values = points.filter { it.isFinite() }
            if (values.size < 3) return null
            val width = 360
            val height = 110
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val min = values.min()
            val max = values.max()
            val span = (max - min).takeIf { it > 0f } ?: 1f
            val pad = 8f
            fun x(i: Int) = pad + (width - 2 * pad) * i / (values.size - 1)
            fun y(v: Float) = height - pad - (height - 2 * pad) * ((v - min) / span)

            val line = Path()
            values.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
            val fill = Path(line).apply {
                lineTo(x(values.size - 1), height.toFloat())
                lineTo(x(0), height.toFloat())
                close()
            }
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    Color.argb(90, Color.red(color), Color.green(color), Color.blue(color)),
                    Color.argb(0, Color.red(color), Color.green(color), Color.blue(color)),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(fill, fillPaint)
            canvas.drawPath(
                line,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                    this.color = color
                },
            )
            canvas.drawCircle(x(values.size - 1), y(values.last()), 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
            return bitmap
        }
    }
}
