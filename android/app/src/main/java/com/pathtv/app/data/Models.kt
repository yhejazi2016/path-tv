package com.pathtv.app.data

import kotlinx.serialization.Serializable

// Mirrors the JSON written by sync/sync.mjs.

@Serializable
data class Source(
    val url: String,
    val q: String? = null,
    val ua: String? = null,
    val ref: String? = null,
    val labels: List<String> = emptyList(),
)

@Serializable
data class Channel(
    val id: String,
    val name: String,
    val country: String,
    val categories: List<String> = emptyList(),
    val logo: String? = null,
    val website: String? = null,
    val sources: List<Source> = emptyList(),
)

@Serializable
data class Country(
    val code: String,
    val name: String,
    val flag: String = "",
    val count: Int = 0,
)

/** One row of search.json: [id, name, country, logo, categories]. */
data class SearchHit(val id: String, val name: String, val country: String, val logo: String?)

fun flagUrl(code: String) = "https://flagcdn.com/w80/${code.lowercase()}.png"

private val regionNames = HashMap<String, String>()

@Suppress("DEPRECATION")
/** Arabic country name from the system's locale data, falling back to the English name. */
fun countryNameAr(code: String, fallback: String = code): String =
    regionNames.getOrPut(code) {
        val n = java.util.Locale("", code).getDisplayCountry(java.util.Locale("ar"))
        if (n.isBlank() || n == code) fallback else n
    }

val CATEGORY_AR = mapOf(
    "animation" to "رسوم متحركة", "auto" to "سيارات", "business" to "أعمال", "classic" to "كلاسيكي",
    "comedy" to "كوميديا", "cooking" to "طبخ", "culture" to "ثقافة", "documentary" to "وثائقي",
    "education" to "تعليم", "entertainment" to "ترفيه", "family" to "عائلة", "general" to "عامة",
    "interactive" to "تفاعلي", "kids" to "أطفال", "legislative" to "برلمان", "lifestyle" to "أسلوب حياة",
    "movies" to "أفلام", "music" to "موسيقى", "news" to "أخبار", "outdoor" to "طبيعة",
    "public" to "عامة رسمية", "relax" to "استرخاء", "religious" to "دينية", "science" to "علوم",
    "series" to "مسلسلات", "shop" to "تسوق", "sports" to "رياضة", "travel" to "سفر", "weather" to "طقس",
)

fun categoryAr(id: String) = CATEGORY_AR[id] ?: id
