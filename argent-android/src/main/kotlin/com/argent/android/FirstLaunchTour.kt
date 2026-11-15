package com.argent.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun FirstLaunchTour(onComplete: () -> Unit) {
    val english = LocalUiLanguage.current == "en"
    var step by remember { mutableIntStateOf(0) }
    val titles = if (english) listOf("Follow markets", "Practice safely", "Your choice") else listOf("Piyasaları takip edin", "Güvenli şekilde deneyin", "Karar sizin")
    val descriptions = if (english) {
        listOf(
            "Follow market data, charts, public trades and news in one place.",
            "ARGENT uses a virtual portfolio and an internal paper matching engine.",
            "This is a simulation. No real money is traded. All prices are simulated and are not real market data. Not investment advice.",
        )
    } else {
        listOf(
            "Piyasa verilerini, grafikleri, açık işlemleri ve haberleri tek yerde izleyin.",
            "ARGENT sanal portföy ve dahili paper trading eşleştirme motoru kullanır.",
            "Bu bir simülasyondur. Gerçek para ile işlem yapılmaz. Fiyatlar simülasyondur ve gerçek piyasa verisi değildir. Yatırım tavsiyesi değildir.",
        )
    }
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("ARGENT", color = Gold, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(28.dp))
        Text(titles[step], color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(descriptions[step], color = AppText, textAlign = TextAlign.Center, lineHeight = 22.sp)
        Spacer(Modifier.height(24.dp))
        Button(onClick = { if (step < titles.lastIndex) step++ else onComplete() }) {
            Text(if (step < titles.lastIndex) { if (english) "Next" else "İleri" } else { if (english) "Continue" else "Devam et" })
        }
    }
}
