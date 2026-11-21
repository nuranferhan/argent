package com.argent.android

import com.argent.client.core.ContestDto

/**
 * Contest names and rules are typed in by the administrator. A placeholder such as "order" or "test" must never be
 * shown to players, so these helpers display a stock-market style name (and a default rule text) in its place.
 * Real names are never changed, and the " #2" suffix of a recurring round is kept.
 */
private val placeholderNames =
    setOf("order", "orders", "emir", "test", "deneme", "contest", "new contest", "yarışma", "yeni yarışma", "tournament", "turnuva")

private val roundSuffix = Regex("\\s*#\\d+$")

private fun isPlaceholderName(name: String): Boolean {
    val base = name.replace(roundSuffix, "").trim().lowercase(java.util.Locale.ROOT)
    return base.isEmpty() || base in placeholderNames
}

internal fun contestDisplayName(name: String, recurrence: String, en: Boolean): String {
    if (!isPlaceholderName(name)) return name
    val suffix = roundSuffix.find(name)?.value?.trim()?.let { " $it" }.orEmpty()
    val base =
        when (recurrence) {
            "WEEKLY" -> if (en) "Weekly Bull Run" else "Haftalık Boğa Koşusu"
            "MONTHLY" -> if (en) "Monthly Market Masters League" else "Aylık Piyasa Ustaları Ligi"
            else -> if (en) "Profit Hunters Cup" else "Kâr Avcıları Kupası"
        }
    return base + suffix
}

/** The administrator's own rule text, or - when it is empty / a placeholder - how the ranking is really calculated. */
internal fun contestDisplayDescription(name: String, description: String, markets: List<String>, en: Boolean): String {
    val text = description.trim()
    if (text.isNotEmpty() && !(isPlaceholderName(name) && text.length < 20)) return text
    val allMarkets = markets.isEmpty() || markets.size >= 3
    val scope = markets.joinToString("/")
    return if (en) {
        if (allMarkets) {
            "Ranking is based on your total profit rate (% return) across all stocks and assets during the contest."
        } else {
            "Ranking is based on your total profit rate (% return) across the allowed markets ($scope) during the contest."
        }
    } else {
        if (allMarkets) {
            "Sıralama, yarışma süresince tüm hisse ve varlıklardaki toplam kâr oranına (% getiri) göre belirlenir."
        } else {
            "Sıralama, yarışma süresince izin verilen piyasalardaki ($scope) toplam kâr oranına (% getiri) göre belirlenir."
        }
    }
}

internal fun ContestDto.displayName(en: Boolean): String = contestDisplayName(name, recurrence, en)

internal fun ContestDto.displayDescription(en: Boolean): String = contestDisplayDescription(name, description, allowedMarkets, en)
