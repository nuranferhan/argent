package com.argent.android

import android.os.Bundle
import android.app.ActivityManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.ArgentApi
import com.argent.client.core.MeResponse
import com.argent.client.core.me

class MainActivity : FragmentActivity() {
    private val notificationOrderId = mutableStateOf<String?>(null)
    // Where a home-screen widget tap wants to go: "page:portfolio", "symbol:THYAO", ...
    private val widgetTarget = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!protectActivity()) return
        // Chat history is wiped each time the app is opened (a rotation keeps it: savedInstanceState != null).
        if (savedInstanceState == null) AssistantSessions.clearAll()
        captureNotificationIntent(intent)
        // A rotation recreates the activity with the same intent; only a fresh launch may jump to the widget target.
        if (savedInstanceState == null) captureWidgetIntent(intent)
        setContent {
            ArgentMobile(
                notificationOrderId.value,
                { notificationOrderId.value = null },
                widgetTarget.value,
                { widgetTarget.value = null },
            )
        }
        // Create the chart WebView once the first frame is idle so the market chart opens instantly later.
        android.os.Looper.myQueue().addIdleHandler {
            runCatching { ChartWebViewPool.prewarm(applicationContext) }
            false
        }
    }

    /** Release-only hardening; returns false when the device is unsafe and the app must not start. */
    private fun protectActivity(): Boolean {
        if (BuildConfig.DEBUG) return true
        // Keeps balances out of screenshots, screen recordings and the recent-apps preview.
        if (!BuildConfig.ALLOW_SCREENSHOTS) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        // Ignore taps while another app draws over this window (tapjacking).
        window.decorView.filterTouchesWhenObscured = true
        if (!DeviceIntegrity.isCompromised(this)) return true
        SecureSessionStore(this).save(null, null)
        ArgentHomeWidget.clearPrivate(this)
        val english = getSharedPreferences("argent-ui", 0).getString("language", "tr") == "en"
        android.app.AlertDialog.Builder(this)
            .setTitle("ARGENT")
            .setMessage(
                if (english) "This device or app copy is not secure (root, debugger or tampering). ARGENT will close."
                else "Bu cihaz veya uygulama kopyası güvenli değil (root, hata ayıklayıcı veya değiştirilmiş uygulama). ARGENT kapatılacak.",
            )
            .setCancelable(false)
            .setPositiveButton(if (english) "Close" else "Kapat") { _, _ -> finishAndRemoveTask() }
            .show()
        return false
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureNotificationIntent(intent)
        captureWidgetIntent(intent)
    }

    private fun captureWidgetIntent(intent: android.content.Intent?) {
        val data = intent?.data?.takeIf { it.scheme == "argent" } ?: return
        val value = data.lastPathSegment?.takeIf { it.length in 1..32 } ?: return
        widgetTarget.value =
            when (data.host) {
                "page" -> if (value in setOf("market", "portfolio", "orders", "assistant")) "page:$value" else null
                "symbol" -> if (value.matches(Regex("[A-Za-z0-9._-]{1,24}"))) "symbol:$value" else null
                else -> null
            }
    }

    private fun captureNotificationIntent(intent: android.content.Intent?) {
        notificationOrderId.value = intent?.data?.takeIf { it.scheme == "argent" && it.host == "orders" }
            ?.lastPathSegment?.takeIf { it.length in 1..128 }
    }
}

@Composable
private fun ArgentMobile(
    notificationOrderId: String?,
    consumeNotificationOrder: () -> Unit,
    widgetTarget: String? = null,
    consumeWidgetTarget: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("argent-ui", 0) }
    var dark by remember { mutableStateOf(prefs.getBoolean("dark", true)) }
    var scale by remember { mutableStateOf(prefs.getFloat("scale", 1f)) }
    var refresh by remember { mutableStateOf(prefs.getInt("refresh", 4)) }
    var marketRefresh by remember { mutableStateOf(prefs.getInt("marketRefresh", 60).coerceIn(60, 900)) }
    var language by remember {
        mutableStateOf((prefs.getString("language", "tr") ?: "tr").takeIf { it in setOf("tr", "en") } ?: "tr")
    }
    var savedLanguage by remember { mutableStateOf(language) }
    var savedDark by remember { mutableStateOf(dark) }
    var savedScale by remember { mutableStateOf(scale) }
    var savedRefresh by remember { mutableStateOf(refresh) }
    var savedMarketRefresh by remember { mutableStateOf(marketRefresh) }
    var biometricEnabled by remember { mutableStateOf(prefs.getBoolean("biometric_lock", false)) }
    val density = LocalDensity.current
    val palette =
        if (dark) {
            MobilePalette(
                Color(0xFF0B0E12),
                Color(0xFF151A21),
                Color(0xFF29313C),
                Color(0xFFE0B82F),
                Color(0xFF00C98A),
                Color(0xFFFF5065),
                Color(0xFF98A3B3),
                Color(0xFFE5E8ED),
            )
        } else {
            MobilePalette(
                Color(0xFFF3F5F8),
                Color.White,
                Color(0xFFD1D8E0),
                Color(0xFF86600A),
                Color(0xFF087F55),
                Color(0xFFC6283D),
                Color(0xFF566271),
                Color(0xFF1B2530),
            )
        }
    MobilePaletteHolder.current = palette
    MaterialTheme(
        colorScheme =
            if (dark) {
                darkColorScheme(
                    primary = Gold,
                    onPrimary = Ink,
                    onSurfaceVariant = Muted,
                    background = Ink,
                    surface = Panel,
                    onBackground = AppText,
                    onSurface = AppText,
                    error = Red,
                )
            } else {
                lightColorScheme(
                    primary = Gold,
                    onPrimary = Color.White,
                    background = Ink,
                    surface = Panel,
                    surfaceVariant = Ink,
                    onBackground = AppText,
                    onSurface = AppText,
                    onSurfaceVariant = Muted,
                    outline = Line,
                    secondaryContainer = Gold.copy(alpha = .18f),
                    onSecondaryContainer = AppText,
                    error = Red,
                )
            },
    ) {
        // Error texts on the sign-in screen (before MainScreen exists) must follow the chosen language too.
        androidx.compose.runtime.SideEffect { uiLanguageSnapshot = language }
        CompositionLocalProvider(
            LocalDensity provides Density(density = density.density, fontScale = scale),
            LocalUiLanguage provides language,
        ) {
            val sessionStore = remember { SecureSessionStore(context) }
            val api = remember {
                ArgentApi(
                    baseUrl = BuildConfig.GATEWAY_URL,
                    initialTokens = sessionStore.load(),
                    tokenPersistence = sessionStore::save,
                    deviceId = sessionStore.deviceId(),
                )
            }
            var me by remember { mutableStateOf<MeResponse?>(null) }
            var guest by remember { mutableStateOf(false) }
            var restoringSession by remember { mutableStateOf(api.token != null) }
            LaunchedEffect(api, me?.userId) {
                ArgentNotifications.ensureChannels(context)
                if (me != null) runCatching { ArgentNotifications.syncToken(context, api) }
            }
            // Lets every screen recognise the signed-in administrator account (ARGENT AI) straight away.
            LaunchedEffect(me?.userId, me?.role) { ArgentAiIdentity.noteSession(me) }
            LaunchedEffect(restoringSession, guest, me?.userId) {
                if (!restoringSession && (guest || me != null)) {
                    (context as? MainActivity)?.reportFullyDrawn()
                }
            }
            LaunchedEffect(api) {
                if (api.token != null) me = runCatching { api.me() }.getOrNull()
                restoringSession = false
            }
            if (restoringSession) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.CircularProgressIndicator()
                }
            } else if (me == null && !guest) {
                LoginScreen(api, onLogin = { me = it }, onGuest = { guest = true })
            } else {
                val activeUser = me ?: MeResponse("guest", "", if (language == "en") "Guest" else "Misafir", "GUEST")
                val mainContent: @Composable () -> Unit = { MainScreen(api, activeUser, isGuest = guest, notificationOrderId = notificationOrderId, onConsumeNotificationOrder = consumeNotificationOrder, widgetTarget = widgetTarget, onConsumeWidgetTarget = consumeWidgetTarget, isLowRam = (context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true), onBiometricLockChanged = { enabled -> biometricEnabled = enabled; prefs.edit().putBoolean("biometric_lock", enabled).apply() }, onMeChanged = {
                    me = it
                    guest = false
                }, onLogout = {
                    ArgentHomeWidget.clearPrivate(context)
                    AssistantSessions.clearAll()
                    MascotSession.reset()
                    if (guest) guest = false else me = null
                }, dark = dark, fontScale = scale, refreshSeconds = refresh, marketRefreshSeconds = marketRefresh, onSettingsPreview = {
                        d,
                        s,
                    ->
                    dark = d
                    scale = s
                }, onLanguagePreview = { language = it }, onSettingsCancel = {
                    dark = savedDark
                    scale = savedScale
                    refresh = savedRefresh
                    marketRefresh = savedMarketRefresh
                    language = savedLanguage
                }, onSettingsSave = {
                        d,
                        s,
                        r,
                        mr,
                        lang,
                    ->
                    dark = d
                    scale = s
                    refresh = r
                    marketRefresh = mr
                    language = lang
                    savedDark = d
                    savedScale = s
                    savedRefresh = r
                    savedMarketRefresh = mr
                    savedLanguage = lang
                    prefs.edit().putBoolean(
                        "dark",
                        d,
                    ).putFloat(
                        "scale",
                        s,
                    ).putInt("refresh", r).putInt("marketRefresh", mr).putString("language", lang).apply()
                }) }
                if (me != null && biometricEnabled) {
                    BiometricLockGate(
                        language = language,
                        onSignOut = {
                            api.clearSession()
                            MascotSession.reset()
                            me = null
                        },
                        content = mainContent,
                    )
                } else {
                    mainContent()
                }
            }
        }
    }
}

internal enum class Page(val title: String) {
    TRADE(
        "Piyasa",
    ),
    PORTFOLIO("Portföy"),
    ORDERS("Emirler"),
    ASSISTANT("AI"),
    SETTINGS("Ayarlar"),
}

internal fun Page.localizedTitle(language: String): String =
    when (this) {
        Page.TRADE -> if (language == "en") "Markets" else "Piyasa"
        Page.PORTFOLIO -> if (language == "en") "Portfolio" else "Portföy"
        Page.ORDERS -> if (language == "en") "Orders" else "Emirler"
        Page.ASSISTANT -> "AI"
        Page.SETTINGS -> if (language == "en") "Settings" else "Ayarlar"
    }

@Composable
internal fun GuestAccessPage(
    section: String,
    onLogin: () -> Unit,
) {
    val english = LocalUiLanguage.current == "en"
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (english) "Sign in required" else "Giriş yapmanız gerekiyor",
            color = Gold,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (english) {
                "Sign in to access $section."
            } else {
                "$section bölümüne erişmek için lütfen kullanıcı girişi yapın."
            },
            color = Muted,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        Button(onClick = onLogin) { Text(if (english) "Go to sign in" else "Giriş ekranına dön") }
    }
}
