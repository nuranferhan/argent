package com.argent.android

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.argent.client.core.ArgentApi
import com.argent.client.core.registerNotificationToken
import kotlinx.coroutines.tasks.await

internal object ArgentNotifications {
    const val PREFS = "argent-notifications"
    const val ORDERS = "orders"
    const val PRICES = "price_alerts"
    const val SECURITY = "security"
    const val CONTESTS = "contest_updates"
    private val optionalCategories = setOf("daily_summary", "performance_reports", CONTESTS, "streak_reminders", "watchlist_movements", "product_news", "assistant_credit_renewal", "marketing")

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(ORDERS, if (isEnglish(context)) "Order updates" else "Emir güncellemeleri", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(PRICES, if (isEnglish(context)) "Price alerts" else "Fiyat alarmları", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(SECURITY, if (isEnglish(context)) "Security" else "Güvenlik", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CONTESTS, if (isEnglish(context)) "Contest updates" else "Yarışma güncellemeleri", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("daily_summary", if (isEnglish(context)) "Daily summaries" else "Günlük özetler", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("performance_reports", if (isEnglish(context)) "Performance reports" else "Performans raporları", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("streak_reminders", if (isEnglish(context)) "Learning reminders" else "Öğrenme hatırlatmaları", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("watchlist_movements", if (isEnglish(context)) "Watchlist updates" else "İzleme listesi güncellemeleri", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("product_news", if (isEnglish(context)) "Product news" else "Ürün haberleri", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("assistant_credit_renewal", if (isEnglish(context)) "Assistant updates" else "Asistan güncellemeleri", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("marketing", if (isEnglish(context)) "ARGENT news" else "ARGENT duyuruları", NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    suspend fun syncToken(context: Context, api: ArgentApi) {
        if (api.token == null || FirebaseApp.getApps(context).isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val optedIn = prefs.getBoolean("enabled_orders", false) ||
            prefs.getBoolean("enabled_price_alerts", false) || prefs.getBoolean("enabled_security", false) ||
            optionalCategories.any { prefs.getBoolean(it, false) }
        if (!optedIn) return
        val token = prefs.getString("pending_token", null)
            ?: com.google.firebase.messaging.FirebaseMessaging.getInstance().token.await()
        api.registerNotificationToken(token)
        prefs.edit().putString("registered_token", token).remove("pending_token").apply()
    }

    private fun isEnglish(context: Context): Boolean =
        context.getSharedPreferences("argent-ui", Context.MODE_PRIVATE).getString("language", "tr") == "en"

    fun show(context: Context, message: RemoteMessage) {
        val category = message.data["category"]?.lowercase()?.takeIf { it in (setOf(ORDERS, PRICES, SECURITY) + optionalCategories) } ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val enabledKey = when (category) {
            ORDERS -> "enabled_orders"
            PRICES -> "enabled_price_alerts"
            SECURITY -> "enabled_security"
            else -> category
        }
        if (!prefs.getBoolean(enabledKey, false)) return
        if (category != SECURITY && prefs.getBoolean("quiet_enabled", false) && isQuietNow(prefs)) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannels(context)
        val english = isEnglish(context)
        val id = message.data["orderId"]?.takeIf { it.length in 1..128 }
        val title = when (category) {
            PRICES -> if (english) "Price alert" else "Fiyat alarmı"
            SECURITY -> if (english) "Security notice" else "Güvenlik bildirimi"
            CONTESTS -> if (english) "Contest update" else "Yarışma güncellemesi"
            ORDERS -> if (english) "Order update" else "Emir güncellemesi"
            "daily_summary" -> if (english) "Daily summary" else "Günlük özet"
            "performance_reports" -> if (english) "Performance report" else "Performans raporu"
            "streak_reminders" -> if (english) "Learning reminder" else "Öğrenme hatırlatması"
            "watchlist_movements" -> if (english) "Watchlist update" else "İzleme listesi güncellemesi"
            "product_news" -> if (english) "Product news" else "Ürün haberi"
            "assistant_credit_renewal" -> if (english) "Assistant credits" else "Asistan kredileri"
            "marketing" -> if (english) "ARGENT news" else "ARGENT duyurusu"
            else -> if (english) "ARGENT update" else "ARGENT güncellemesi"
        }
        val body = when (category) {
            PRICES -> if (english) "A watched price reached an alert condition." else "İzlediğiniz fiyat bir alarm koşuluna ulaştı."
            SECURITY -> if (english) "There is an update about your account security." else "Hesap güvenliğinizle ilgili bir güncelleme var."
            CONTESTS -> if (english) "A contest you joined has started." else "Katıldığınız bir yarışma başladı."
            ORDERS -> if (english) "An order status changed. Open ARGENT to view the latest details." else "Bir emir durumu değişti. Son ayrıntılar için ARGENT'i açın."
            "daily_summary" -> if (english) "Your daily account summary is ready." else "Günlük hesap özetiniz hazır."
            "performance_reports" -> if (english) "Your latest performance report is ready." else "Güncel performans raporunuz hazır."
            "streak_reminders" -> if (english) "Continue your learning activity in ARGENT." else "ARGENT'te öğrenme etkinliğinize devam edin."
            "watchlist_movements" -> if (english) "A symbol on your watchlist has a new update." else "İzleme listenizdeki bir varlıkta yeni bir güncelleme var."
            "product_news" -> if (english) "There is a new ARGENT product update." else "Yeni bir ARGENT ürün güncellemesi var."
            "assistant_credit_renewal" -> if (english) "Your assistant allowance has been renewed." else "Asistan kullanım hakkınız yenilendi."
            "marketing" -> if (english) "There is an ARGENT announcement." else "Bir ARGENT duyurusu var."
            else -> if (english) "There is a new update. Open ARGENT to view it." else "Yeni bir güncelleme var. Görmek için ARGENT'i açın."
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (category == ORDERS && id != null) data = Uri.parse("argent://orders/${Uri.encode(id)}")
        }
        val pending = PendingIntent.getActivity(context, id?.hashCode() ?: category.hashCode(), openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, category)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id?.hashCode() ?: System.currentTimeMillis().toInt(), notification) }
    }

    private fun isQuietNow(prefs: android.content.SharedPreferences): Boolean {
        val start = prefs.getInt("quiet_start", 22 * 60)
        val end = prefs.getInt("quiet_end", 7 * 60)
        val now = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        return if (start <= end) now in start until end else now >= start || now < end
    }
}

class ArgentMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        getSharedPreferences(ArgentNotifications.PREFS, Context.MODE_PRIVATE).edit().putString("pending_token", token).apply()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        ArgentNotifications.show(this, message)
    }
}
