package com.argent.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.biometric.BiometricManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.argent.client.core.MeResponse
import com.argent.client.core.NotificationPreferencesDto
import com.argent.client.core.UiStrings
import com.argent.client.core.UiTextKey
import com.argent.client.core.ArgentApi
import com.argent.client.core.resetPaperAccount
import com.argent.client.core.PersonalPortfolioDto
import com.argent.client.core.personalPortfolios
import com.argent.client.core.createPersonalPortfolio
import com.argent.client.core.activatePersonalPortfolio
import com.argent.client.core.saveSimulationPreferences
import com.argent.client.core.simulationPreferences
import kotlinx.coroutines.launch

@Composable
internal fun SettingsPage(
    me: MeResponse,
    api: ArgentApi,
    isGuest: Boolean,
    dark: Boolean,
    fontScale: Float,
    refresh: Int,
    marketRefresh: Int,
    onPreview: (Boolean, Float) -> Unit,
    onLanguagePreview: (String) -> Unit,
    onSave: (Boolean, Float, Int, Int, String) -> Unit,
    onOpenWorkspace: () -> Unit,
    onNotificationPreferencesChanged: (NotificationPreferencesDto) -> Unit,
    onSecureLogout: () -> Unit,
    onRequestAccountDeletion: () -> Unit,
    onBiometricLockChanged: (Boolean) -> Unit,
    onPortfolioChanged: () -> Unit,
) {
    val currentLanguage = LocalUiLanguage.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notificationPrefs = remember { context.getSharedPreferences(ArgentNotifications.PREFS, 0) }
    var d by remember { mutableStateOf(dark) }
    var size by remember { mutableStateOf(fontScale) }
    var interval by remember { mutableStateOf(refresh) }
    var marketInterval by remember { mutableStateOf(marketRefresh) }
    var language by remember { mutableStateOf(currentLanguage) }
    var resetPassword by remember { mutableStateOf("") }
    var resetMessage by remember { mutableStateOf<String?>(null) }
    var commissionBps by remember { mutableStateOf("0") }
    var slippageBps by remember { mutableStateOf("0") }
    var simMessage by remember { mutableStateOf<String?>(null) }
    var simMessageIsError by remember { mutableStateOf(false) }
    var portfolios by remember { mutableStateOf<List<PersonalPortfolioDto>>(emptyList()) }
    var newPortfolioName by remember { mutableStateOf("") }
    var portfolioMessage by remember { mutableStateOf<String?>(null) }
    var orderNotifications by remember { mutableStateOf(notificationPrefs.getBoolean("enabled_orders", false)) }
    var priceNotifications by remember { mutableStateOf(notificationPrefs.getBoolean("enabled_price_alerts", false)) }
    var securityNotifications by remember { mutableStateOf(notificationPrefs.getBoolean("enabled_security", false)) }
    var dailySummary by remember { mutableStateOf(notificationPrefs.getBoolean("daily_summary", false)) }
    var performanceReports by remember { mutableStateOf(notificationPrefs.getBoolean("performance_reports", false)) }
    var contestUpdates by remember { mutableStateOf(notificationPrefs.getBoolean("contest_updates", false)) }
    var streakReminders by remember { mutableStateOf(notificationPrefs.getBoolean("streak_reminders", false)) }
    var watchlistMovements by remember { mutableStateOf(notificationPrefs.getBoolean("watchlist_movements", false)) }
    var productNews by remember { mutableStateOf(notificationPrefs.getBoolean("product_news", false)) }
    var assistantCreditRenewal by remember { mutableStateOf(notificationPrefs.getBoolean("assistant_credit_renewal", false)) }
    var marketing by remember { mutableStateOf(notificationPrefs.getBoolean("marketing", false)) }
    var biometricLock by remember { mutableStateOf(context.getSharedPreferences("argent-ui", 0).getBoolean("biometric_lock", false)) }
    val biometricAvailable = remember(context) {
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    }
    var quietHours by remember { mutableStateOf(notificationPrefs.getBoolean("quiet_enabled", false)) }
    var quietStart by remember { mutableStateOf(notificationPrefs.getInt("quiet_start", 22 * 60) / 60) }
    var quietEnd by remember { mutableStateOf(notificationPrefs.getInt("quiet_end", 7 * 60) / 60) }
    // Every change is saved immediately; there is no separate save button.
    fun commit() = onSave(d, size, interval, marketInterval, language)
    fun notifyPreferences() = onNotificationPreferencesChanged(
        NotificationPreferencesDto(
            orderUpdates = orderNotifications,
            priceAlerts = priceNotifications,
            securityNotices = securityNotifications,
            dailySummary = dailySummary,
            performanceReports = performanceReports,
            contestUpdates = contestUpdates,
            streakReminders = streakReminders,
            watchlistMovements = watchlistMovements,
            productNews = productNews,
            assistantCreditRenewal = assistantCreditRenewal,
            marketing = marketing,
        ),
    )
    androidx.compose.runtime.LaunchedEffect(api, isGuest) {
        if (!isGuest) runCatching { portfolios = api.personalPortfolios() }
        if (!isGuest) runCatching { api.simulationPreferences() }.onSuccess { commissionBps = it.commissionBps; slippageBps = it.slippageBps }
    }
    var notificationsOpen by remember { mutableStateOf(false) }
    if (notificationsOpen) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { notificationsOpen = false },
            containerColor = Panel,
            title = { Text(if (language == "en") "Notifications" else "Bildirimler", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(if (language == "en") "Push notifications require Firebase configuration on the app and gateway." else "Push bildirimleri için uygulama ve gateway tarafında Firebase yapılandırması gerekir.", color = Muted, fontSize = 11.sp)
                    NotificationPreference(if (language == "en") "Order updates" else "Emir güncellemeleri", orderNotifications) {
                        orderNotifications = it
                        notificationPrefs.edit().putBoolean("enabled_orders", it).apply()
                        notifyPreferences()
                    }
                    NotificationPreference(if (language == "en") "Price alerts" else "Fiyat alarmları", priceNotifications) {
                        priceNotifications = it
                        notificationPrefs.edit().putBoolean("enabled_price_alerts", it).apply()
                        notifyPreferences()
                    }
                    NotificationPreference(if (language == "en") "Security notices" else "Güvenlik bildirimleri", securityNotifications) {
                        securityNotifications = it
                        notificationPrefs.edit().putBoolean("enabled_security", it).apply()
                        notifyPreferences()
                    }
                    val optionalPrefs = listOf(
                        Triple(if (language == "en") "Daily summary" else "Gün sonu özeti", dailySummary, { value: Boolean -> dailySummary = value; "daily_summary" }),
                        Triple(if (language == "en") "Performance reports" else "Performans raporları", performanceReports, { value: Boolean -> performanceReports = value; "performance_reports" }),
                        Triple(if (language == "en") "Contest updates" else "Yarışma güncellemeleri", contestUpdates, { value: Boolean -> contestUpdates = value; "contest_updates" }),
                        Triple(if (language == "en") "Learning streak reminders" else "Öğrenme serisi hatırlatmaları", streakReminders, { value: Boolean -> streakReminders = value; "streak_reminders" }),
                        Triple(if (language == "en") "Watchlist movements" else "İzleme listesi hareketleri", watchlistMovements, { value: Boolean -> watchlistMovements = value; "watchlist_movements" }),
                        Triple(if (language == "en") "Product news" else "Ürün haberleri", productNews, { value: Boolean -> productNews = value; "product_news" }),
                        Triple(if (language == "en") "Assistant credit renewal" else "Asistan kredisi yenileme", assistantCreditRenewal, { value: Boolean -> assistantCreditRenewal = value; "assistant_credit_renewal" }),
                        Triple(if (language == "en") "Occasional product updates" else "Ara sıra ürün güncellemeleri", marketing, { value: Boolean -> marketing = value; "marketing" }),
                    )
                    optionalPrefs.forEach { (label, checked, change) ->
                        NotificationPreference(label, checked) { enabled ->
                            val key = change(enabled)
                            notificationPrefs.edit().putBoolean(key, enabled).apply()
                            notifyPreferences()
                        }
                    }
                    NotificationPreference(if (language == "en") "Quiet hours" else "Sessiz saatler", quietHours) {
                        quietHours = it
                        notificationPrefs.edit().putBoolean("quiet_enabled", it).apply()
                    }
                    if (quietHours) {
                        Text(if (language == "en") "Quiet start · ${quietStart.toString().padStart(2, '0')}:00" else "Sessiz başlangıç · ${quietStart.toString().padStart(2, '0')}:00", color = Muted, fontSize = 11.sp)
                        Slider(value = quietStart.toFloat(), onValueChange = {
                            quietStart = it.toInt()
                            notificationPrefs.edit().putInt("quiet_start", quietStart * 60).apply()
                        }, valueRange = 0f..23f, steps = 22)
                        Text(if (language == "en") "Quiet end · ${quietEnd.toString().padStart(2, '0')}:00" else "Sessiz bitiş · ${quietEnd.toString().padStart(2, '0')}:00", color = Muted, fontSize = 11.sp)
                        Slider(value = quietEnd.toFloat(), onValueChange = {
                            quietEnd = it.toInt()
                            notificationPrefs.edit().putInt("quiet_end", quietEnd * 60).apply()
                        }, valueRange = 0f..23f, steps = 22)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { notificationsOpen = false }) { Text(if (language == "en") "Close" else "Kapat", color = Gold) }
            },
        )
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(
                UiStrings.text(UiTextKey.SETTINGS, language).uppercase(),
                color = Gold,
                fontWeight = FontWeight.Bold,
            )
        }
        item {
            val enabledCount = listOf(orderNotifications, priceNotifications, securityNotifications, dailySummary, performanceReports, contestUpdates, streakReminders, watchlistMovements, productNews, assistantCreditRenewal, marketing).count { it }
            Card(
                modifier = Modifier.fillMaxWidth().clickable { notificationsOpen = true },
                colors = CardDefaults.cardColors(containerColor = Panel),
            ) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (language == "en") "Notifications" else "Bildirimler", fontWeight = FontWeight.Bold)
                        Text(
                            if (language == "en") "$enabledCount of 11 enabled" else "11 bildirimden $enabledCount tanesi açık",
                            color = Muted,
                            fontSize = 11.sp,
                        )
                    }
                    Text("›", color = Gold, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (!isGuest) item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (language == "en") "Portfolios" else "Portföyler", fontWeight = FontWeight.Bold)
                    portfolios.forEach { portfolio ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(portfolio.name, color = Muted)
                            if (portfolio.active) Text(if (language == "en") "Active" else "Etkin", color = Gold)
                            else OutlinedButton(onClick = { scope.launch {
                                runCatching { api.activatePersonalPortfolio(portfolio.tenantId); onPortfolioChanged(); portfolios = api.personalPortfolios() }
                                    .onFailure { portfolioMessage = userMessage(it) }
                            } }) { Text(if (language == "en") "Select" else "Seç") }
                        }
                    }
                    OutlinedTextField(newPortfolioName, { newPortfolioName = it }, modifier = Modifier.fillMaxWidth(), label = { Text(if (language == "en") "New portfolio name" else "Yeni portföy adı") }, singleLine = true)
                    Button(enabled = newPortfolioName.isNotBlank(), onClick = { scope.launch {
                        runCatching { api.createPersonalPortfolio(newPortfolioName.trim()); newPortfolioName = ""; onPortfolioChanged(); portfolios = api.personalPortfolios() }
                            .onFailure { portfolioMessage = userMessage(it) }
                    } }) { Text(if (language == "en") "Create portfolio" else "Portföy oluştur") }
                    portfolioMessage?.let { Text(it, color = Red, fontSize = 11.sp) }
                    Text(if (language == "en") "Up to four additional paper portfolios. Each starts with separate virtual balances." else "En fazla dört ek sanal portföy oluşturulabilir. Her biri ayrı sanal bakiyeyle başlar.", color = Muted, fontSize = 11.sp)
                }
            }
        }
        if (!isGuest) item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (language == "en") "Reset paper account" else "Sanal hesabı sıfırla", fontWeight = FontWeight.Bold)
                    Text(if (language == "en") "Cancels open orders and restores the starting virtual balances. Every position and hold must be closed first. This cannot be undone." else "Açık emirleri iptal eder ve başlangıç sanal bakiyelerini geri yükler. Önce tüm pozisyonlar ve rezervler kapatılmalıdır. Bu işlem geri alınamaz.", fontSize = 11.sp)
                    OutlinedTextField(resetPassword, { resetPassword = it }, modifier = Modifier.fillMaxWidth(), label = { Text(if (language == "en") "Confirm with account password" else "Hesap parolasıyla onayla") }, singleLine = true)
                    Button(enabled = resetPassword.isNotBlank(), onClick = { scope.launch {
                        runCatching { api.resetPaperAccount(resetPassword) }
                            .onSuccess { resetMessage = if (language == "en") "Virtual account reset." else "Sanal hesap sıfırlandı."; resetPassword = "" }
                            .onFailure { resetMessage = userMessage(it, language == "en") }
                    } }, colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text(if (language == "en") "Reset account" else "Hesabı sıfırla") }
                    resetMessage?.let { Text(it, color = Muted, fontSize = 11.sp) }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(UiStrings.text(UiTextKey.ACCOUNT, language), fontWeight = FontWeight.Bold)
                    Text(argentAiName(me.userId, me.displayName), color = Muted)
                    Text(me.email, color = Muted)
                    Text("${UiStrings.text(UiTextKey.ROLE, language)}: ${me.tenantRole}", color = Muted)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (language == "en") "Privacy and device security" else "Gizlilik ve cihaz güvenliği", fontWeight = FontWeight.Bold)
                    NotificationPreference(
                        if (language == "en") "Biometric app lock" else "Biyometrik uygulama kilidi",
                        biometricLock,
                        onCheckedChange = { enabled ->
                            if (!enabled || biometricAvailable) {
                                biometricLock = enabled
                                context.getSharedPreferences("argent-ui", 0).edit().putBoolean("biometric_lock", enabled).apply()
                                onBiometricLockChanged(enabled)
                            }
                        },
                    )
                    if (!biometricAvailable) Text(
                        if (language == "en") "Enroll a strong biometric to enable this feature." else "Bu özelliği kullanmak için güçlü biyometri kaydedin.",
                        color = Muted,
                        fontSize = 11.sp,
                    )
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (language == "en") "Home-screen widget" else "Ana ekran widget'ı", fontWeight = FontWeight.Bold)
                    Text(
                        if (language == "en") "Watched price, daily change, mini chart, portfolio summary and quick shortcuts. Resize it to show more."
                        else "İzlenen fiyat, günlük değişim, mini grafik, portföy özeti ve hızlı kısayollar. Büyüttükçe daha fazla bilgi gösterir.",
                        color = Muted,
                        fontSize = 12.sp,
                    )
                    OutlinedButton(onClick = {
                        val ok = runCatching { ArgentHomeWidget.requestPin(context) }.getOrDefault(false)
                        if (!ok) {
                            android.widget.Toast.makeText(
                                context,
                                if (language == "en") "Long-press the home screen, then choose Widgets > ARGENT." else "Ana ekrana uzun basın, ardından Widget'lar > ARGENT'i seçin.",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    }) { Text(if (language == "en") "Add widget to home screen" else "Widget'ı ana ekrana ekle") }
                }
            }
        }
        item {
            androidx.compose.runtime.remember { MascotPrefs.load(context) }
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (language == "en") "AI mascot" else "AI maskotu", fontWeight = FontWeight.Bold)
                    NotificationPreference(
                        if (language == "en") "Show mascot" else "Maskotu göster",
                        MascotPrefs.visible,
                        onCheckedChange = { MascotPrefs.setVisible(context, it) },
                    )
                    NotificationPreference(
                        if (language == "en") "Mascot sounds" else "Maskot sesleri",
                        MascotPrefs.soundOn,
                        onCheckedChange = { MascotPrefs.setSound(context, it) },
                    )
                    OutlinedButton(onClick = { MascotPrefs.resetPosition(context) }) {
                        Text(if (language == "en") "Reset position" else "Konumu sıfırla")
                    }
                    Text(
                        if (language == "en") "Tap the mascot to open ARGENT AI. Drag it to move it anywhere on the screen." else "Maskota dokununca ARGENT AI açılır. Ekranda istediğiniz yere sürükleyebilirsiniz.",
                        color = Muted,
                        fontSize = 11.sp,
                    )
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(UiStrings.text(UiTextKey.LANGUAGE, language), fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Choice(if (language == "tr") "✓ Türkçe" else "Türkçe", language == "tr") {
                            language = "tr"
                            onLanguagePreview(language)
                            commit()
                        }
                        Choice(if (language == "en") "✓ English" else "English", language == "en") {
                            language = "en"
                            onLanguagePreview(language)
                            commit()
                        }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(UiStrings.text(UiTextKey.APPEARANCE, language), fontWeight = FontWeight.Bold)
                    Row {
                        Choice(
                            if (d) {
                                "✓ ${UiStrings.text(
                                    UiTextKey.DARK,
                                    language,
                                )}"
                            } else {
                                UiStrings.text(UiTextKey.DARK, language)
                            },
                            d,
                        ) {
                            d = true
                            onPreview(d, size)
                            commit()
                        }
                        Choice(
                            if (!d) {
                                "✓ ${UiStrings.text(
                                    UiTextKey.LIGHT,
                                    language,
                                )}"
                            } else {
                                UiStrings.text(UiTextKey.LIGHT, language)
                            },
                            !d,
                        ) {
                            d = false
                            onPreview(d, size)
                            commit()
                        }
                    }
                    Text(UiStrings.formatted(UiTextKey.TEXT_SIZE, language, (size * 100).toInt()))
                    Slider(value = size, onValueChange = {
                        size = it
                        onPreview(d, size)
                    }, onValueChangeFinished = { commit() }, valueRange = .85f..1.3f)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(UiStrings.text(UiTextKey.MARKET_DATA, language), fontWeight = FontWeight.Bold)
                    Text(UiStrings.text(UiTextKey.MARKET_AUTO_REFRESH, language), color = Muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            60 to UiTextKey.MINUTE_1,
                            300 to UiTextKey.MINUTES_5,
                            900 to UiTextKey.MINUTES_15,
                        ).forEach {
                                (seconds, key) ->
                            val label = UiStrings.text(key, language)
                            Choice(
                                if (marketInterval == seconds) "✓ $label" else label,
                                marketInterval == seconds,
                            ) {
                                marketInterval = seconds
                                commit()
                            }
                        }
                    }
                    Text(
                        UiStrings.formatted(UiTextKey.GENERAL_REFRESH, language, interval),
                        color = Muted,
                        fontSize = 11.sp,
                    )
                    Slider(value = interval.toFloat(), onValueChange = {
                        interval = it.toInt().coerceAtLeast(1)
                    }, onValueChangeFinished = { commit() }, valueRange = 1f..10f, steps = 8)
                }
            }
        }
        if (!isGuest) item {
            val en = language == "en"
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (en) "Simulation costs" else "Simülasyon maliyetleri", fontWeight = FontWeight.Bold)
                    Text(
                        if (en) "Commission and slippage are used to calculate your net results in performance reports and badges. 1 bps = 0.01%. Allowed range: 0–1000."
                        else "Komisyon ve kayma, performans raporlarındaki ve rozetlerdeki net sonucunuzu hesaplamak için kullanılır. 1 bps = %0,01. İzin verilen aralık: 0–1000.",
                        color = Muted, fontSize = 11.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            commissionBps, { commissionBps = it.replace(',', '.').filter { c -> c.isDigit() || c == '.' }.take(7) },
                            Modifier.weight(1f), label = { Text(if (en) "Commission (bps)" else "Komisyon (bps)") }, singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        )
                        OutlinedTextField(
                            slippageBps, { slippageBps = it.replace(',', '.').filter { c -> c.isDigit() || c == '.' }.take(7) },
                            Modifier.weight(1f), label = { Text(if (en) "Slippage (bps)" else "Kayma (bps)") }, singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        )
                    }
                    Button(onClick = {
                        val commission = commissionBps.toDoubleOrNull()
                        val slippage = slippageBps.toDoubleOrNull()
                        if (commission == null || slippage == null || commission !in 0.0..1000.0 || slippage !in 0.0..1000.0) {
                            simMessageIsError = true
                            simMessage = if (en) "Enter values between 0 and 1000." else "0 ile 1000 arasında değer girin."
                        } else {
                            scope.launch {
                                runCatching { api.saveSimulationPreferences(commissionBps, slippageBps) }
                                    .onSuccess {
                                        commissionBps = it.commissionBps; slippageBps = it.slippageBps
                                        simMessageIsError = false
                                        simMessage = if (en) "Saved." else "Kaydedildi."
                                    }
                                    .onFailure { simMessageIsError = true; simMessage = userMessage(it, en) }
                            }
                        }
                    }) { Text(if (en) "Save costs" else "Maliyetleri kaydet") }
                    simMessage?.let { Text(it, color = if (simMessageIsError) Red else Green, fontSize = 11.sp) }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(UiStrings.text(UiTextKey.ORDER_SAFETY, language), fontWeight = FontWeight.Bold)
                    Text(UiStrings.text(UiTextKey.AI_ORDER_CONFIRMATION, language), color = Muted, fontSize = 11.sp)
                }
            }
        }
        item {
            OutlinedButton(onClick = onOpenWorkspace, modifier = Modifier.fillMaxWidth()) {
                Text(UiStrings.text(UiTextKey.WORKSPACE_SETTINGS, language))
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (language == "en") "Delete account" else "Hesabı sil", fontWeight = FontWeight.Bold)
                    Text(
                        if (language == "en") "A confirmation link will be sent to your account email. Ledger and audit records are retained according to the retention policy." else "Hesap e-postana onay bağlantısı gönderilir. Ledger ve denetim kayıtları saklama politikasına göre tutulur.",
                        color = Muted,
                        fontSize = 11.sp,
                    )
                    OutlinedButton(onClick = onRequestAccountDeletion, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Red)) {
                        Text(if (language == "en") "Request account deletion" else "Hesap silme bağlantısı gönder")
                    }
                }
            }
        }
        item { Text(UiStrings.text(UiTextKey.MARKET_COVERAGE, language), color = Gold, fontWeight = FontWeight.Bold) }
        item { Text(UiStrings.text(UiTextKey.MARKET_COVERAGE_DESCRIPTION, language), color = Muted) }
        item {
            OutlinedButton(
                onClick = onSecureLogout,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Red),
            ) {
                Text(UiStrings.text(UiTextKey.SECURE_SIGN_OUT, language))
            }
        }
    }
}

@Composable
private fun NotificationPreference(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
