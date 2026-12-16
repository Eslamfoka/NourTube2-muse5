package com.nourtube.app.iptv

/**
 * Pure logic for the category-divisions screen (owner request, build 1028 feedback): portals
 * publish the same channel family many times at different qualities — "BEIN SPORT MINI 512K",
 * "BEIN SPORT LOW 1M", "BEIN SPORT SD 2M", "BEIN SPORT HQ 4M", "BEIN SPORT PURE 4/8M",
 * "BEIN SPORT H265 HD 2M" — and the owner wants ONE "BEIN SPORT" group that opens to its quality
 * variants, the way the reference app does it, instead of a page of near-identical tiles.
 *
 * A family is formed ONLY when two or more portal categories share the same base name after
 * stripping trailing quality tokens; a category whose stripped name is unique is shown as-is,
 * untouched. Nothing is merged across different bases, no categories are invented, and every
 * variant still opens the portal's own category. Pure and unit-tested.
 */

/** One tile on the divisions screen: a single category, or a merged multi-quality family. */
data class DivisionEntry(
    /** The tile title: the shared base name for a family, else the category's own name. */
    val title: String,
    /**
     * One row for a single category; 2+ rows (low to high quality) for a merged family. Each row
     * keeps its own portal category id and count — tapping one opens exactly that category.
     */
    val variants: List<IptvSidebarRow>,
) {
    val isFamily: Boolean get() = variants.size > 1

    /** Channels for a single category; quality options for a family. */
    val badgeCount: Int get() = if (isFamily) variants.size else variants.first().count
}

/** The variant's own label inside an opened family: its quality suffix ("MINI 512K"), else its full name. */
fun qualityVariantLabel(categoryName: String): String =
    splitQualitySuffix(categoryName).second.ifBlank { categoryName }

/**
 * Splits a category name into (base, trailing-quality-suffix). Tokens are stripped only from the
 * END, repeatedly, and at least one base token always remains — "HD" alone is a base, not a
 * suffix. Unrecognized words stop the stripping, so "BEIN SPORT EXTRA" keeps "EXTRA".
 */
fun splitQualitySuffix(name: String): Pair<String, String> {
    val tokens = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    var end = tokens.size
    while (end > 1 && QUALITY_TOKEN.matches(tokens[end - 1])) end--
    val base = tokens.subList(0, end).joinToString(" ")
    val suffix = tokens.subList(end, tokens.size).joinToString(" ")
    return base to suffix
}

private val QUALITY_TOKEN = Regex(
    "^(mini|nano|low|sd|hd|hq|fhd|uhd|hevc|h265|h\\.265|pure|\\d{3,4}k|\\d+m|\\d+/\\d+m)$",
    RegexOption.IGNORE_CASE,
)

/**
 * Coarse bitrate rank for ordering a family's variants low to high quality. Bitrate tokens win
 * (512k < 1m < 2m < 4m < 8m); word tiers fill the gaps; unknown suffixes sort last, keeping the
 * portal's relative order among themselves.
 */
internal fun qualityRank(categoryName: String): Int {
    val suffix = splitQualitySuffix(categoryName).second.lowercase()
    if (suffix.isBlank()) return 50
    var rank = 0
    for (token in suffix.split(Regex("\\s+"))) {
        rank = maxOf(
            rank,
            when {
                token.matches(Regex("\\d{3,4}k")) -> token.dropLast(1).toInt() / 1000
                token.matches(Regex("\\d+/\\d+m")) -> token.substringAfter('/').dropLast(1).toIntOrNull()?.plus(1) ?: 9
                token.matches(Regex("\\d+m")) -> token.dropLast(1).toIntOrNull() ?: 5
                token == "mini" || token == "nano" -> 1
                token == "low" -> 2
                token == "sd" -> 3
                token == "hd" -> 6
                token == "hq" -> 7
                token == "fhd" -> 8
                token == "uhd" || token == "4k" -> 10
                token == "8k" -> 12
                token == "h265" || token == "h.265" || token == "hevc" -> 4
                token == "pure" -> 9
                else -> 5
            },
        )
    }
    return rank
}

/**
 * Merges multi-quality portal categories into families (see file doc). Input order is preserved
 * for the families themselves (first-seen base name wins its slot); variants inside a family are
 * ordered low to high quality.
 */
fun groupDivisions(rows: List<IptvSidebarRow>): List<DivisionEntry> {
    val byBase = LinkedHashMap<String, MutableList<IptvSidebarRow>>()
    val baseTitle = HashMap<String, String>()
    rows.forEach { row ->
        val base = splitQualitySuffix(row.name).first
        val key = base.lowercase()
        byBase.getOrPut(key) { mutableListOf() }.add(row)
        baseTitle.getOrPut(key) { base }
    }
    return byBase.map { (key, variants) ->
        if (variants.size == 1) {
            DivisionEntry(title = variants.first().name, variants = variants)
        } else {
            DivisionEntry(
                title = baseTitle.getValue(key),
                variants = variants.sortedWith(compareBy({ qualityRank(it.name) }, { it.name })),
            )
        }
    }
}
