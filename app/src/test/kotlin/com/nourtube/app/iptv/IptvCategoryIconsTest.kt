package com.nourtube.app.iptv

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.FiberNew
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Brightness3
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Sd
import androidx.compose.material.icons.outlined.SportsMma
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.Tv
import org.junit.Assert.assertEquals
import org.junit.Test

class IptvCategoryIconsTest {

    @Test
    fun `special buckets match by id regardless of name`() {
        assertEquals(Icons.Outlined.GridView, categoryVisual(SPECIAL_ALL, "ALL").icon)
        assertEquals(Icons.Outlined.Star, categoryVisual(SPECIAL_FAVOURITES, "FAVOURITES").icon)
    }

    @Test
    fun `english sports categories get the soccer icon`() {
        assertEquals(Icons.Outlined.SportsSoccer, categoryVisual("12", "BEIN SPORT HD").icon)
    }

    @Test
    fun `sports beats the quality tier in mixed names`() {
        // "BEIN SPORT SD 2M" carries both — content type must win over tier.
        assertEquals(Icons.Outlined.SportsSoccer, categoryVisual("12", "BEIN SPORT SD 2M").icon)
    }

    @Test
    fun `wwe is combat sports, not soccer`() {
        assertEquals(Icons.Outlined.SportsMma, categoryVisual("13", "WWE + UFC").icon)
    }

    @Test
    fun `arabic movie categories match`() {
        assertEquals(Icons.Outlined.Movie, categoryVisual("20", "أفلام رمضان").icon)
        assertEquals(Icons.Outlined.Movie, categoryVisual("21", "افلام اجنبي").icon)
    }

    @Test
    fun `arabic series kids news and religious categories match`() {
        assertEquals(Icons.Outlined.Theaters, categoryVisual("30", "مسلسلات عربية").icon)
        assertEquals(Icons.Outlined.ChildCare, categoryVisual("31", "قنوات الأطفال").icon)
        assertEquals(Icons.Outlined.Newspaper, categoryVisual("32", "قنوات الأخبار").icon)
        assertEquals(Icons.Outlined.Brightness3, categoryVisual("33", "قنوات إسلامية").icon)
    }

    @Test
    fun `genre beats language in mixed names`() {
        // The owner's real portal categories: "ENGLISH HORROR 2026" is horror, not English.
        assertEquals(Icons.Outlined.NightsStay, categoryVisual("60", "ENGLISH HORROR 2026").icon)
        assertEquals(Icons.Outlined.LocalFireDepartment, categoryVisual("61", "ENGLISH ACTION 2026").icon)
    }

    @Test
    fun `content type beats language in mixed names`() {
        assertEquals(Icons.Outlined.Movie, categoryVisual("62", "ENGLISH MOVIES 2026").icon)
    }

    @Test
    fun `recency shelves match before content types`() {
        assertEquals(Icons.Outlined.FiberNew, categoryVisual("63", "أفلام اضيفت حديثا").icon)
        assertEquals(Icons.Outlined.FiberNew, categoryVisual("64", "Recently Added").icon)
    }

    @Test
    fun `news is not misread as a recency shelf`() {
        // "NOVA NEWS" contains " new" as a substring — it must stay news.
        assertEquals(Icons.Outlined.Newspaper, categoryVisual("65", "NOVA NEWS").icon)
    }

    @Test
    fun `pure quality tiers get tier icons`() {
        assertEquals(Icons.Outlined.Sd, categoryVisual("40", "GENERAL LOW 1M").icon)
    }

    @Test
    fun `unknown categories fall back to the tv icon and neutral tint`() {
        val visual = categoryVisual("50", "SOMETHING ODD")
        assertEquals(Icons.Outlined.Tv, visual.icon)
        assertEquals(IptvPalette.TextSecondary, visual.tint)
    }

    @Test
    fun `tints differ per family`() {
        val sports = categoryVisual("1", "SPORTS").tint
        val movies = categoryVisual("2", "MOVIES").tint
        val kids = categoryVisual("3", "KIDS").tint
        assertEquals(3, setOf(sports, movies, kids).size)
    }
}

class IptvCategoryFlagsTest {

    @Test
    fun `country-named categories get their flag`() {
        assertEquals(isoToFlagEmoji("KW"), countryFlagEmoji("KUWAIT CHANNELS"))
        assertEquals(isoToFlagEmoji("IT"), countryFlagEmoji("ITALY CHANNELS"))
        assertEquals(isoToFlagEmoji("DE"), countryFlagEmoji("Germany Channels"))
        assertEquals(isoToFlagEmoji("US"), countryFlagEmoji("USA CHANNELS"))
        assertEquals(isoToFlagEmoji("PT"), countryFlagEmoji("PORTUGAL CHANNELS"))
        assertEquals(isoToFlagEmoji("ES"), countryFlagEmoji("SPANISH CHANNELS"))
    }

    @Test
    fun `arabic country names get their flag`() {
        assertEquals(isoToFlagEmoji("EG"), countryFlagEmoji("قنوات مصر"))
        assertEquals(isoToFlagEmoji("SA"), countryFlagEmoji("قنوات السعودية"))
    }

    @Test
    fun `portal spellings match too`() {
        assertEquals(isoToFlagEmoji("SA"), countryFlagEmoji("SAUDIA CHANNELS"))
        assertEquals(isoToFlagEmoji("YE"), countryFlagEmoji("YAMEN CHANNELS"))
        assertEquals(isoToFlagEmoji("LB"), countryFlagEmoji("LEBANAN CHANNELS"))
        assertEquals(isoToFlagEmoji("AE"), countryFlagEmoji("DUBAI CHANNELS"))
    }

    @Test
    fun `network bouquets get no flag even with a country in the name`() {
        assertEquals(null, countryFlagEmoji("ART AMERICA"))
        assertEquals(null, countryFlagEmoji("MBC CHANNELS"))
    }

    @Test
    fun `word matching does not trip on substrings`() {
        // "ROMANIA" contains "oman" — it must stay Romania.
        assertEquals(isoToFlagEmoji("RO"), countryFlagEmoji("ROMANIA CHANNELS"))
        assertEquals(isoToFlagEmoji("OM"), countryFlagEmoji("OMAN CHANNELS"))
    }

    @Test
    fun `non-country categories get no flag`() {
        assertEquals(null, countryFlagEmoji("BEIN SPORT SD 2M"))
        assertEquals(null, countryFlagEmoji("ARABIC KIDS CHANNELS"))
    }

    @Test
    fun `owner portal spellings get flags and Arabic mix gets the globe`() {
        assertEquals(isoToFlagEmoji("TR"), countryFlagEmoji("TURKY CHANNELS"))
        assertEquals(isoToFlagEmoji("NL"), countryFlagEmoji("Nederland CHANNELS"))
        assertEquals("\uD83C\uDF0D", countryFlagEmoji("ARABIC MIX CHANNELS"))
    }

    @Test
    fun `brand groups map to their logo and look-alikes do not`() {
        val base = "https://raw.githubusercontent.com/Eslamfoka/NourTube2-apk/main/logos/"
        assertEquals(base + "bein-movies.png", brandLogoUrl("BEIN MOVIES 4K H265"))
        assertEquals(base + "osn.png", brandLogoUrl("OSN 4K H265"))
        assertEquals(base + "art.png", brandLogoUrl("ART AMERICA"))
        assertEquals(base + "almajd.png", brandLogoUrl("Al MAJD TV"))
        assertEquals(base + "rotana.png", brandLogoUrl("ROTANA CHANNELS"))
        assertEquals(base + "mbc.png", brandLogoUrl("MBC CHANNELS"))
        assertEquals(null, brandLogoUrl("SMART TV"))
        assertEquals(null, brandLogoUrl("ARTE FRANCE"))
        assertEquals(base + "nova-edu.png", brandLogoUrl("NoVa Educational"))
        assertEquals(base + "nova-sports.png", brandLogoUrl("NoVa Sports"))
        assertEquals(base + "nova-stars.png", brandLogoUrl("NOVA STARS"))
        assertEquals(base + "shahid.png", brandLogoUrl("SHAHID LIVE HD"))
        assertEquals(base + "wm-mix.png", brandLogoUrl("MiX Live Club"))
        assertEquals(base + "wm-play.png", brandLogoUrl("PLAY CHANNELS"))
        assertEquals(base + "wm-max.png", brandLogoUrl("MAX CHANNELS"))
        assertEquals(base + "wm-majestic.png", brandLogoUrl("MAJESTIC CHANNELS"))
        assertEquals(base + "watchit.png", brandLogoUrl("WATCH CHANNELS H265"))
        assertEquals(base + "wm-gobox.png", brandLogoUrl("GO BOX CINEMA"))
        assertEquals(base + "news.png", brandLogoUrl("NEWS CHANNELS"))
        assertEquals(base + "stc.png", brandLogoUrl("STC TV"))
        assertEquals(base + "netflix.png", brandLogoUrl("NETFLIX MOVIES"))
        assertEquals(base + "marvel-dc.png", brandLogoUrl("MARVEL & DC"))
        assertEquals(base + "marvel.png", brandLogoUrl("MARVEL"))
        assertEquals(base + "wwe.png", brandLogoUrl("WWE + UFC"))
        assertEquals(base + "tom-jerry.png", brandLogoUrl("TOM AND JERRY"))
        assertEquals(base + "tom-jerry.png", brandLogoUrl("\u062A\u0648\u0645 \u0648\u062C\u064A\u0631\u064A"))
        assertEquals(base + "ramadan.png", brandLogoUrl("\u0623\u0641\u0644\u0627\u0645 \u0631\u0645\u0636\u0627\u0646"))
        assertEquals(base + "theatre.png", brandLogoUrl("\u0645\u0633\u0631\u062D\u064A\u0627\u062A"))
        assertEquals(base + "discovery.png", brandLogoUrl("DISCOVERY CHANNELS"))
        assertEquals(base + "fifa-2026.png", brandLogoUrl("FIFA WORLD CUP 2026"))
        assertEquals(base + "islamic.png", brandLogoUrl("ISLAMIC CHANNELS"))
        assertEquals(base + "christian.png", brandLogoUrl("CHRISTIAN CHANNELS"))
        assertEquals(base + "nova-movies.png", brandLogoUrl("CINEMA NOVA - CAM"))
        assertEquals(base + "nova-music.png", brandLogoUrl("NOVA MUSIC"))
        assertEquals(base + "nova-vip.png", brandLogoUrl("NOVA VIP H265"))
        assertEquals(base + "nova-plain.png", brandLogoUrl("NOVA CHANNELS"))
        assertEquals(base + "arabic-kids.png", brandLogoUrl("ARABIC KIDS CHANNELS"))
        assertEquals(base + "status.png", brandLogoUrl("STATUS"))
        assertEquals(base + "arabic-palestine.png", brandLogoUrl("ARABIC SPORTS"))
        assertEquals(base + "arabic-palestine.png", brandLogoUrl("Arabic Series"))
        assertEquals(base + "arabic-palestine.png", brandLogoUrl("\u0639\u0631\u0628\u064A \u0623\u0641\u0644\u0627\u0645"))
        assertEquals(base + "osn.png", brandLogoUrl("ARABIC OSN"))
        assertEquals(base + "world-sports.png", brandLogoUrl("WORLD SPORTS"))
        assertEquals(base + "thmanayh.png", brandLogoUrl("THMANAYH SPORTS"))
        assertEquals(base + "sport-mix-it-de.png", brandLogoUrl("SPORT MIX IT&DE"))
        assertEquals(base + "sports-ball.png", brandLogoUrl("SPORT MIX FR"))
        assertEquals(base + "bein.png", brandLogoUrl("BEIN SPORTS XTRA"))
    }
}
