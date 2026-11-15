package com.argent.android

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class Attribution(val name: String, val license: String, val noticeTr: String, val noticeEn: String, val url: String?, val nameEn: String? = null)

private val attributions = listOf(
    Attribution(
        "TradingView Lightweight Charts™",
        "Apache License 2.0",
        "Piyasa grafikleri TradingView Lightweight Charts™ ile çizilir. Telif hakkı © 2025 TradingView, Inc. https://www.tradingview.com/",
        "Market charts are rendered with TradingView Lightweight Charts™. Copyright © 2025 TradingView, Inc. https://www.tradingview.com/",
        "https://www.tradingview.com/",
    ),
    Attribution("Kotlin, kotlinx.coroutines, kotlinx.serialization", "Apache License 2.0", "JetBrains s.r.o. ve katkıda bulunanlar.", "JetBrains s.r.o. and contributors.", "https://kotlinlang.org/"),
    Attribution("Ktor", "Apache License 2.0", "Ağ istemcisi ve sunucu altyapısı. JetBrains s.r.o.", "Networking client and server framework. JetBrains s.r.o.", "https://ktor.io/"),
    Attribution("Jetpack Compose, AndroidX, Material 3", "Apache License 2.0", "Arayüz bileşenleri. The Android Open Source Project.", "UI components. The Android Open Source Project.", "https://developer.android.com/jetpack"),
    Attribution("Firebase, Google Play services, Credential Manager", "Apache License 2.0 / Google Terms", "Bildirimler, Google ile giriş ve Play hizmetleri. Google LLC.", "Notifications, Sign in with Google and Play services. Google LLC.", "https://firebase.google.com/"),
    Attribution("Frankfurter", "Açık API", "Döviz çevrimlerinde kullanılan günlük referans kurları Frankfurter API'sinden alınır; yalnızca gösterim içindir, işlem fiyatı değildir.", "Daily reference exchange rates used for currency conversion come from the Frankfurter API; they are for display only and are not trading prices.", "https://frankfurter.dev/"),
    Attribution("T.C. Merkez Bankası (TCMB)", "Kaynak göstererek kullanım", "Resmî duyuru başlıkları TCMB'nin RSS beslemesinden alınır.", "Official announcement headlines are taken from the TCMB RSS feed.", "https://www.tcmb.gov.tr/", "Central Bank of the Republic of Türkiye (TCMB)"),
    Attribution("Haber başlıkları", "Yayıncı koşulları", "Haber başlıkları, her haberin altında belirtilen yayıncının RSS beslemesinden alınır. İçeriğin hakları ilgili yayıncıya aittir; çeviriler otomatiktir ve orijinali gösterilebilir.", "Headlines come from the RSS feed of the publisher named under each item. Rights belong to the publisher; translations are automatic and the original can be shown.", null, "News headlines"),
    Attribution("AI sağlayıcısı (varsayılan Groq)", "Sağlayıcı koşulları", "AI asistanı ve haber başlığı çevirisi, yapılandırılmış AI sağlayıcısına (varsayılan Groq) gönderilen asgari bağlamla çalışır. Adınız, e-postanız ve hesap kimliğiniz gönderilmez.", "The AI assistant and headline translation work with the minimum context sent to the configured AI provider (Groq by default). Your name, email and account ID are not sent.", null, "AI provider (Groq by default)"),
    Attribution("Bağımsızlık beyanı", "—", "Argent Paper Trading bağımsız bir simülasyondur; Argent Labs / Ready (kripto cüzdan) ile bağlantılı değildir.", "Argent Paper Trading is an independent simulator; it is not affiliated with Argent Labs / Ready (crypto wallet).", null, "Independence notice"),
    Attribution("Bu bir simülasyondur", "—", "Bu bir simülasyondur. Gerçek para ile işlem yapılmaz. Tüm fiyatlar simülasyondur, gerçek piyasa verisi değildir. Yatırım tavsiyesi değildir.", "This is a simulation. No real money is traded. All prices are simulated and are not real market data. Not investment advice.", null, "This is a simulation"),
)

@Composable
internal fun LicensesPage() {
    val en = LocalUiLanguage.current == "en"
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "title") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (en) "Licenses & attributions" else "Lisanslar ve atıflar", color = Gold, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(
                    if (en) "ARGENT is built with open-source software and third-party data. Thank you to everyone listed below."
                    else "ARGENT açık kaynak yazılımlar ve üçüncü taraf verilerle geliştirilmiştir. Aşağıdaki herkese teşekkürler.",
                    color = Muted, fontSize = 12.sp,
                )
            }
        }
        items(attributions, key = { it.name }) { item ->
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (en) item.nameEn ?: item.name else item.name, color = AppText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(item.license, color = Gold, fontSize = 11.sp)
                    Text(if (en) item.noticeEn else item.noticeTr, color = Muted, fontSize = 12.sp)
                    item.url?.let { url ->
                        OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }) {
                            Text(if (en) "Open website" else "Web sitesini aç", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        item(key = "oss") {
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(context, com.google.android.gms.oss.licenses.OssLicensesMenuActivity::class.java)
                                .putExtra("title", if (en) "Open-source licenses" else "Açık kaynak lisansları"),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (en) "All library licenses" else "Tüm kütüphane lisansları") }
        }
    }
}
