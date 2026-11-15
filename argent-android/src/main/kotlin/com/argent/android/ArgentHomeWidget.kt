package com.argent.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class ArgentHomeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val launch = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            context,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.argent_widget)
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val symbol = prefs.getString(KEY_SYMBOL, null)
            val price = prefs.getString(KEY_PRICE, null)
            val english = context.getSharedPreferences("argent-ui", Context.MODE_PRIVATE)
                .getString("language", "tr") == "en"
            views.setTextViewText(
                R.id.widget_title,
                symbol?.let { "$it · ARGENT" } ?: if (english) "ARGENT markets" else "ARGENT piyasaları",
            )
            views.setTextViewText(
                R.id.widget_status,
                price?.let {
                    if (english) "Latest market reference · $it" else "Son piyasa referansı · $it"
                } ?: if (english) "Open ARGENT for market details" else "Piyasa ayrıntıları için ARGENT'i açın",
            )
            views.setOnClickPendingIntent(R.id.widget_title, pending)
            views.setOnClickPendingIntent(R.id.widget_status, pending)
            manager.updateAppWidget(id, views)
        }
    }

    companion object {
        private const val PREFS = "argent-market-widget"
        private const val KEY_SYMBOL = "symbol"
        private const val KEY_PRICE = "price"

        fun update(context: Context, symbol: String, price: String) {
            if (symbol.isBlank() || price.isBlank()) return
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_SYMBOL, symbol.take(24))
                .putString(KEY_PRICE, price.take(32))
                .apply()
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(android.content.ComponentName(context, ArgentHomeWidget::class.java))
            if (ids.isNotEmpty()) ArgentHomeWidget().onUpdate(context, manager, ids)
        }
    }
}
