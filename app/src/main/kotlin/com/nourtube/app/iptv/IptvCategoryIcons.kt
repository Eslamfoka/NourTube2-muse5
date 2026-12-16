package com.nourtube.app.iptv

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Brightness3
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.Church
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FiberNew
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Hd
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SatelliteAlt
import androidx.compose.material.icons.outlined.Sd
import androidx.compose.material.icons.outlined.SentimentVerySatisfied
import androidx.compose.material.icons.outlined.SportsMma
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Every category division gets an icon + signature tint derived from its NAME, so a wall of plain
 * text rows becomes a wall of recognizable tiles. All icons come from the OUTLINED Material set —
 * the unified line style the rest of the app switched to — so no tile looks hand-drawn or alien.
 *
 * Matching is keyword-based over lowercased names and handles BOTH English and Arabic (the user's
 * portal mixes them: "BEIN SPORT HD", "أفلام رمضان", "قنوات إخبارية"…). Most-specific rules first:
 * RECENTLY ADDED before content types ("أفلام اضيفت حديثا" is a recency shelf, not a generic movie
 * shelf), content types before languages ("ENGLISH HORROR 2026" is horror, not English), languages
 * before quality tiers ("ENGLISH MOVIES 2026" is movies, not a 2026 tier). Pure and unit-tested.
 */
data class CategoryVisual(val icon: ImageVector, val tint: Color)

fun categoryVisual(id: String, name: String): CategoryVisual {
    when (id) {
        SPECIAL_ALL -> return CategoryVisual(Icons.Outlined.GridView, IptvPalette.AccentRed)
        SPECIAL_FAVOURITES -> return CategoryVisual(Icons.Outlined.Star, IptvPalette.AccentGold)
        SPECIAL_HISTORY -> return CategoryVisual(Icons.Outlined.History, Color(0xFF29B6F6))
        SPECIAL_CONTINUE -> return CategoryVisual(Icons.Outlined.PlayArrow, IptvPalette.AccentGold)
        SPECIAL_RECENT -> return CategoryVisual(Icons.Outlined.NewReleases, Color(0xFF00BFA5))
    }
    val n = name.lowercase()
    return CATEGORY_RULES.firstOrNull { rule -> rule.keywords.any { it in n } }?.visual
        ?: CategoryVisual(Icons.Outlined.Tv, IptvPalette.TextSecondary)
}

private class CategoryRule(val keywords: List<String>, val visual: CategoryVisual)

/** TV-network bouquets (MBC, Rotana, Nova, ART…): a satellite dish, not a country flag. */
private val NETWORK_KEYWORDS = listOf(
    "mbc", "rotana", "nova", "art ", "majd", "majestic", "osn", "orbit", "showtime", "max ",
)

private val CATEGORY_RULES = listOf(
    // Recency shelves first — "أفلام اضيفت حديثا" / "RECENTLY ADDED" must not fall through to
    // movies. No bare English "new" keyword: "NOVA NEWS" contains " new" as a substring and
    // would be misread as a recency shelf.
    CategoryRule(
        listOf("اضيفت", "أضيفت", "حديثا", "حديثاً", "recently"),
        CategoryVisual(Icons.Outlined.FiberNew, Color(0xFF00BFA5)),
    ),
    // VIP tiers before everything else — "NOVA VIP H265" is a premium shelf, not just Nova.
    CategoryRule(
        listOf("vip"),
        CategoryVisual(Icons.Outlined.WorkspacePremium, IptvPalette.AccentGold),
    ),
    // Combat sports before the generic sports match ("WWE" must not fall through to soccer).
    CategoryRule(
        listOf("wwe", "ufc", "mma", "wrestl", "مصارع"),
        CategoryVisual(Icons.Outlined.SportsMma, Color(0xFFD32F2F)),
    ),
    CategoryRule(
        listOf("sport", "bein", "ssc", "koora", "kora", "كور", "رياض", "سبورت"),
        CategoryVisual(Icons.Outlined.SportsSoccer, IptvPalette.AccentRed),
    ),
    // Faith shelves.
    CategoryRule(
        listOf("christian", "مسيح"),
        CategoryVisual(Icons.Outlined.Church, Color(0xFF8D6E63)),
    ),
    CategoryRule(
        listOf("islam", "إسلام", "اسلام", "quran", "قرآن", "قران", "دين", "مكه", "مكة"),
        CategoryVisual(Icons.Outlined.Brightness3, Color(0xFF2E7D32)),
    ),
    // Genres before the generic movie/series match — "ENGLISH HORROR 2026" is horror.
    CategoryRule(
        listOf("horror", "رعب"),
        CategoryVisual(Icons.Outlined.NightsStay, Color(0xFF6A3FB5)),
    ),
    CategoryRule(
        listOf("action", "اكشن", "أكشن"),
        CategoryVisual(Icons.Outlined.LocalFireDepartment, Color(0xFFE64A19)),
    ),
    CategoryRule(
        listOf("comedy", "كوميد", "مضحك"),
        CategoryVisual(Icons.Outlined.SentimentVerySatisfied, Color(0xFFF9A825)),
    ),
    CategoryRule(
        listOf("drama", "دراما", "series", "مسلسل"),
        CategoryVisual(Icons.Outlined.Theaters, Color(0xFF00BFA5)),
    ),
    CategoryRule(
        listOf("movie", "cinema", "film", "افلام", "أفلام", "فيلم", "سينما"),
        CategoryVisual(Icons.Outlined.Movie, Color(0xFF3D5AFE)),
    ),
    CategoryRule(
        listOf("kid", "child", "cartoon", "اطفال", "أطفال", "كرتون"),
        CategoryVisual(Icons.Outlined.ChildCare, Color(0xFFFFB300)),
    ),
    CategoryRule(
        listOf("news", "اخبار", "أخبار", "إخبار"),
        CategoryVisual(Icons.Outlined.Newspaper, Color(0xFF29B6F6)),
    ),
    CategoryRule(
        listOf("music", "اغاني", "أغاني", "طرب", "موسيق"),
        CategoryVisual(Icons.Outlined.MusicNote, Color(0xFFAB47BC)),
    ),
    CategoryRule(
        listOf("doc", "وثائق"),
        CategoryVisual(Icons.Outlined.Explore, Color(0xFFFF7043)),
    ),
    // TV-network bouquets — before languages/countries so "ART AMERICA" is a network, not the US.
    CategoryRule(
        NETWORK_KEYWORDS,
        CategoryVisual(Icons.Outlined.SatelliteAlt, Color(0xFF7E57C2)),
    ),
    // Languages — after every content type so "ENGLISH MOVIES 2026" stays movies.
    CategoryRule(
        listOf("english", "انجليزي", "إنجليزي", "اجنبي", "أجنبي", "foreign", "franç", "french", "hindi", "هندي"),
        CategoryVisual(Icons.Outlined.Language, Color(0xFF5C6BC0)),
    ),
    CategoryRule(
        listOf("arabic", "عربي"),
        CategoryVisual(Icons.Outlined.Translate, Color(0xFF8D6E63)),
    ),
    // Countries/regions — after content types so "قنوات مصر أفلام" stays movies.
    CategoryRule(
        listOf(
            "egypt", "مصر", "saudi", "سعود", "arab", "عرب", "turk", "ترك", "maroc", "مغرب",
            "syria", "سوري", "leban", "لبنان", "iraq", "عراق", "gulf", "خليج",
        ),
        CategoryVisual(Icons.Outlined.Public, IptvPalette.AccentGold),
    ),
    // Quality tiers LAST among specifics — many portals name whole categories by tier.
    CategoryRule(
        listOf("4k", "uhd"),
        CategoryVisual(Icons.Outlined.HighQuality, Color(0xFF90A4AE)),
    ),
    CategoryRule(
        listOf("fhd", "full hd"),
        CategoryVisual(Icons.Outlined.Hd, Color(0xFF90A4AE)),
    ),
    CategoryRule(
        listOf("hd", "hq", "high"),
        CategoryVisual(Icons.Outlined.Hd, Color(0xFF90A4AE)),
    ),
    CategoryRule(
        listOf("sd", "low", "mini", "512", "1m", "2m"),
        CategoryVisual(Icons.Outlined.Sd, Color(0xFF90A4AE)),
    ),
)

/**
 * Country-flag rules (owner request): a category named after a country — "KUWAIT CHANNELS",
 * "ITALY CHANNELS", "قنوات مصر" — shows that country's flag emoji instead of a line icon.
 *
 * Matching is whole-word (the name tokenized on non-letters), not substring: "ROMANIA" contains
 * "oman" and "TURKISH" contains "turk", and word matching keeps those straight. Both English and
 * Arabic country names are covered, including the owner's portal's own spellings (SAUDIA, YAMEN,
 * LEBANAN). A name that matches a TV network ("ART AMERICA") gets NO flag — it is a bouquet, not
 * a country.
 */
private class CountryFlagRule(val words: List<String>, val iso: String)

private val COUNTRY_FLAG_RULES = listOf(
    CountryFlagRule(listOf("egypt", "مصر"), "EG"),
    CountryFlagRule(listOf("saudi", "saudia", "سعود", "السعودية"), "SA"),
    CountryFlagRule(listOf("kuwait", "كويت", "الكويت"), "KW"),
    CountryFlagRule(listOf("uae", "dubai", "emirates", "دبي", "الإمارات", "امارات"), "AE"),
    CountryFlagRule(listOf("qatar", "قطر"), "QA"),
    CountryFlagRule(listOf("bahrain", "بحرين", "البحرين"), "BH"),
    CountryFlagRule(listOf("oman", "عمان", "سلطنة"), "OM"),
    CountryFlagRule(listOf("yemen", "yamen", "يمن", "اليمن"), "YE"),
    CountryFlagRule(listOf("iraq", "عراق", "العراق"), "IQ"),
    CountryFlagRule(listOf("syria", "سوريا"), "SY"),
    CountryFlagRule(listOf("lebanon", "lebanan", "لبنان"), "LB"),
    CountryFlagRule(listOf("jordan", "أردن", "اردن", "الأردن", "الاردن"), "JO"),
    CountryFlagRule(listOf("palestine", "فلسطين"), "PS"),
    CountryFlagRule(listOf("libya", "ليبيا"), "LY"),
    CountryFlagRule(listOf("sudan", "سودان", "السودان"), "SD"),
    CountryFlagRule(listOf("morocco", "maroc", "مغرب", "المغرب"), "MA"),
    CountryFlagRule(listOf("algeria", "جزائر", "الجزائر"), "DZ"),
    CountryFlagRule(listOf("tunisia", "تونس"), "TN"),
    CountryFlagRule(listOf("mauritania", "موريتانيا"), "MR"),
    CountryFlagRule(listOf("somalia", "صومال", "الصومال"), "SO"),
    CountryFlagRule(listOf("turkey", "turky", "turkiye", "turkish", "turk", "تركيا", "ترك"), "TR"),
    CountryFlagRule(listOf("italy", "italia", "italian", "إيطاليا", "ايطاليا"), "IT"),
    CountryFlagRule(listOf("germany", "deutschland", "german", "ألمانيا", "المانيا"), "DE"),
    CountryFlagRule(listOf("france", "french", "فرنسا"), "FR"),
    CountryFlagRule(listOf("spain", "espana", "spanish", "إسبانيا", "اسبانيا"), "ES"),
    CountryFlagRule(listOf("portugal", "portuguese", "برتغال", "البرتغال"), "PT"),
    CountryFlagRule(listOf("uk", "british", "britain", "england", "بريطانيا"), "GB"),
    CountryFlagRule(listOf("usa", "america", "american", "أمريكا", "امريكا"), "US"),
    CountryFlagRule(listOf("canada", "كندا"), "CA"),
    CountryFlagRule(listOf("netherlands", "nederland", "nederlands", "dutch", "holland", "هولندا"), "NL"),
    CountryFlagRule(listOf("belgium", "بلجيكا"), "BE"),
    CountryFlagRule(listOf("sweden", "سويد", "السويد"), "SE"),
    CountryFlagRule(listOf("norway", "نرويج", "النرويج"), "NO"),
    CountryFlagRule(listOf("denmark", "دنمارك", "الدنمارك"), "DK"),
    CountryFlagRule(listOf("finland", "فنلندا"), "FI"),
    CountryFlagRule(listOf("switzerland", "سويسرا"), "CH"),
    CountryFlagRule(listOf("austria", "نمسا", "النمسا"), "AT"),
    CountryFlagRule(listOf("greece", "greek", "يونان", "اليونان"), "GR"),
    CountryFlagRule(listOf("poland", "polish", "بولندا"), "PL"),
    CountryFlagRule(listOf("romania", "romanian", "رومانيا"), "RO"),
    CountryFlagRule(listOf("russia", "russian", "روسيا"), "RU"),
    CountryFlagRule(listOf("ukraine", "أوكرانيا", "اوكرانيا"), "UA"),
    CountryFlagRule(listOf("albania", "ألبانيا", "البانيا"), "AL"),
    CountryFlagRule(listOf("bosnia", "بوسنة", "البوسنة"), "BA"),
    CountryFlagRule(listOf("india", "indian", "hendy", "hindi", "bollywood", "هند", "الهند", "هندي", "rukh", "amitabh", "bachchan"), "IN"),
    CountryFlagRule(listOf("pakistan", "باكستان"), "PK"),
    CountryFlagRule(listOf("afghanistan", "أفغانستان", "افغانستان"), "AF"),
    CountryFlagRule(listOf("iran", "إيران", "ايران"), "IR"),
    CountryFlagRule(listOf("china", "chinese", "صين", "الصين"), "CN"),
    CountryFlagRule(listOf("japan", "japanese", "يابان", "اليابان"), "JP"),
    CountryFlagRule(listOf("korea", "korean", "كوريا"), "KR"),
    CountryFlagRule(listOf("brazil", "برازيل", "البرازيل"), "BR"),
    CountryFlagRule(listOf("argentina", "أرجنتين", "ارجنتين"), "AR"),
    CountryFlagRule(listOf("mexico", "مكسيك", "المكسيك"), "MX"),
    CountryFlagRule(listOf("australia", "أستراليا", "استراليا"), "AU"),
)

private val WORD_SPLIT = Regex("[^\\p{L}]+")

/** "US" -> the US flag emoji, via regional-indicator symbols. */
internal fun isoToFlagEmoji(iso: String): String {
    val flag = StringBuilder()
    for (c in iso) flag.appendCodePoint(0x1F1E6 + (c - 'A'))
    return flag.toString()
}

/** The flag for a country-named category, or null when the category isn't a plain country group. */
fun countryFlagEmoji(name: String): String? {
    val n = name.lowercase()
    if (NETWORK_KEYWORDS.any { it in n }) return null
    val words = n.split(WORD_SPLIT).filter { it.isNotBlank() }.toSet()
    // A plain "ARABIC MIX CHANNELS" group is the whole Arab world, not one country: globe flag.
    val meaningful = words - setOf("channels", "channel", "tv", "mix", "all", "قنوات")
    if (meaningful.isNotEmpty() && meaningful.all { it == "arabic" || it == "arab" || it == "عربي" || it == "عرب" }) return "\uD83C\uDF0D"
    val iso = COUNTRY_FLAG_RULES.firstOrNull { rule -> rule.words.any { it in words } }?.iso
        ?: return null
    return isoToFlagEmoji(iso)
}
