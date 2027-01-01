package com.ocarroeletrico.app

import java.util.Locale
import kotlin.math.roundToInt

/** pt-PT and en-GB number and price formatting: `11,14 €` / `€11.14`. */
fun formatDecimal(value: Double, decimals: Int, lang: String): String {
    val text = String.format(Locale.ROOT, "%.${decimals.coerceIn(0, 4)}f", value)
    return if (lang == "pt") text.replace('.', ',') else text
}

fun formatEur(value: Double, lang: String, decimals: Int = 2): String =
    if (lang == "pt") "${formatDecimal(value, decimals, lang)} €" else "€${formatDecimal(value, decimals, lang)}"

/** OMIE prices are in €/MWh: `41,2` or `41.2`. */
fun formatMwh(value: Double, lang: String): String = formatDecimal(value, 1, lang)

/** Metres to a short distance: `420 m` or `3,4 km`. */
fun formatDistance(metres: Double, lang: String): String =
    if (metres < 1000) "${metres.roundToInt()} m" else "${formatDecimal(metres / 1000.0, 1, lang)} km"

fun languageTagOf(language: String?): String {
    val lang = language ?: Locale.getDefault().language
    return if (lang.lowercase().startsWith("pt")) "pt" else "en"
}

/** BCP 47 tag for prompts and API calls: "pt-PT" or "en-GB". */
fun bcp47Of(language: String?): String = if (languageTagOf(language) == "pt") "pt-PT" else "en-GB"
