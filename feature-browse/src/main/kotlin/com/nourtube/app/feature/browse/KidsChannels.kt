package com.nourtube.app.feature.browse

import com.nourtube.app.library.api.SubscribedChannel

/**
 * The approved children's-channel catalogue behind YouTube Kids Mode (v1.14.0).
 *
 * ## Scope
 *
 * **YouTube only.** Kids Mode filters the YouTube subscriptions feed and Home. Live TV, IPTV and
 * every other section are deliberately untouched -- that was the owner's explicit correction, and
 * nothing here is reachable from those features.
 *
 * Not to be confused with `com.nourtube.app.kids.KidsModeRules`, which is the older, separate
 * *navigation* lock (hide the browser/Live TV/settings behind a PIN). The two cooperate -- this
 * feature reuses that PIN -- but they answer different questions: that one asks "which screens may
 * a child open", this one asks "whose videos may a child see".
 *
 * ## How these channels were chosen, and how to check the work
 *
 * Every id below was resolved and then **verified against YouTube's own public feed**
 * (`https://www.youtube.com/feeds/videos.xml?channel_id=<id>`) on 2026-08-18: the id resolves, the
 * channel title matches the name recorded here, and the recent-uploads list was read to confirm the
 * language and the kind of content. All 37 answered `200`. `docs/KIDS_CHANNELS.md` records the
 * per-channel reason, the verification date and the channels that were **rejected**.
 *
 * Three rules were applied, and they matter more than the list itself:
 *
 * - **A name is not evidence.** One search hit called `قصص أطفال إسلاميه` ("Islamic children's
 *   stories") turned out to be re-uploaded *Tom & Jerry*. It is not here. Nothing was added on the
 *   strength of its title.
 * - **Official or consistently child-only.** Brand channels (Toyor Al Janah, BabyBus Arabic,
 *   Little Angel, CoComelon, Pinkfong, Ahlan Simsim, Omar & Hana) are the operators' own Arabic
 *   channels. Independent ones were kept only where every recent upload was children's material.
 * - **Unverifiable means candidate, not entry.** Dormant channels, re-upload accounts with unclear
 *   rights, and channels mixing family vlogs into "educational" playlists are listed in the doc for
 *   the owner to decide on. They are not shipped switched on by guesswork.
 *
 * ## Why ids are stored bare and the URL is built here
 *
 * `SubscribedChannel.channelId` is a canonical `https://www.youtube.com/channel/UC…` URL everywhere
 * in this app, which is what `ContentSource.fetchChannel` resolves. Storing the bare `UC…` and
 * building the URL in one place ([KidsChannel.channelId]) keeps the catalogue readable and makes
 * the "is this channel allowed?" comparison a single string equality against the same canonical
 * form the feed already carries -- no parsing, no second format to keep in step.
 *
 * A stable `UC…` id is also the only identifier that cannot rot: handles (`@name`) can be changed
 * by their owner, and a link to a renamed handle silently becomes someone else's channel. That is
 * precisely the failure a kids allowlist must not have.
 */

/** The canonical channel-URL prefix every `channelId` in this app uses. */
const val YOUTUBE_CHANNEL_URL_PREFIX = "https://www.youtube.com/channel/"

/**
 * The shelves the Kids channels screen groups by, and the order it shows them in.
 *
 * These follow the owner's brief: children's songs, then age-appropriate cartoons, then learning,
 * then stories, then religious education.
 *
 * The Arabic/English label is a **string resource**, because for this feature an Arabic-speaking
 * parent is the expected reader rather than the exception -- but it is looked up by
 * [kidsCategoryLabelRes] in `KidsCategoryLabels.kt` rather than carried on the enum. That keeps this
 * file free of `R`, which is what lets the **desktop build compile this exact allowlist** instead of
 * keeping a second copy of it. A second copy of a list that decides what a child may watch would
 * drift, and the drift would be silent.
 */
enum class KidsCategory {
    SONGS,
    CARTOONS,
    LEARNING,
    STORIES,
    RELIGION,
}

/** One approved channel. [id] is the bare `UC…`; [channelId] is what the rest of the app uses. */
data class KidsChannel(
    val id: String,
    val name: String,
    val category: KidsCategory,
) {
    val channelId: String get() = YOUTUBE_CHANNEL_URL_PREFIX + id
}

/**
 * The bundled catalogue: 37 Arabic and Egyptian children's channels, every one verified live.
 *
 * Order is meaningful -- it is the default feed order, since `fetchSubscriptionsFeedWindow` ranks
 * by the position of each channel in the list it is given. Songs lead because that is what the
 * youngest children open the app for.
 */
val KIDS_CHANNEL_CATALOG: List<KidsChannel> = listOf(
    // --- Children's songs: Arabic and Egyptian -------------------------------------------------
    KidsChannel("UCozAuGJZ5MPoijz8IE_1Gtw", "قناة طيور الجنة — Toyor Al Janah", KidsCategory.SONGS),
    KidsChannel("UCHAbNxkU837UAkZ-OPtdUUw", "طيور بيبي — Toyor Baby", KidsCategory.SONGS),
    KidsChannel("UCNWsS7rY-pTN38bbRLkpybw", "قناة كراميش الفضائية", KidsCategory.SONGS),
    KidsChannel("UCZ7V5FSAdPkRjPf64pPx9-Q", "قناة كراميش — Karameesh", KidsCategory.SONGS),
    KidsChannel("UCfWxepvOQWaSKCBLqO2lesg", "لونا وأغاني الأطفال", KidsCategory.SONGS),
    KidsChannel("UChOQ_YphUJTEczNXMrUoucg", "قناة طم طم — Tam Tam TV", KidsCategory.SONGS),
    KidsChannel("UCd9nBQ83XIokKAWI6N3neuQ", "حبيبي بيبي — بدون إيقاع", KidsCategory.SONGS),
    KidsChannel("UCqRuLWyo6ovDsKTRgS8SuRg", "وناسة — بدون إيقاع", KidsCategory.SONGS),
    KidsChannel("UC2mcPN2YDX31oaLnfZScx_g", "آدم ومشمش — Adam wa Mishmish", KidsCategory.SONGS),
    KidsChannel("UCDTn8jzxZAfyYB2KT0AZ7HA", "الملاك الصغير — Little Angel Arabic", KidsCategory.SONGS),
    KidsChannel("UCpcZREaNdYfSzpbQmo3IiZA", "كوكوميلون بالعربي — CoComelon Arabic", KidsCategory.SONGS),
    KidsChannel("UCHIa4JmqvnCc7rQ5NADhqDA", "بيبي شارك — Pinkfong Baby Shark", KidsCategory.SONGS),

    // --- Age-appropriate cartoons ---------------------------------------------------------------
    KidsChannel("UCHnhz7XCP6Zx6l22npF-yWA", "بيبي باص — BabyBus Arabic TV", KidsCategory.CARTOONS),
    KidsChannel("UC1ShKv0O7polu_tlhcqg4Xw", "نقيب لابرادور — Sheriff Labrador", KidsCategory.CARTOONS),
    KidsChannel("UCD8qrSXQ3zJ61nYjXJwef4w", "بوبا — Booba", KidsCategory.CARTOONS),

    // --- Learning -------------------------------------------------------------------------------
    KidsChannel("UC48pfslXOUx-PZTLQxZjS4g", "أهلًا سمسم — Ahlan Simsim", KidsCategory.LEARNING),
    KidsChannel("UCFT2U4Qa5DcORgvW5dRxBXA", "أبجد هوز — Abgad Hawaz", KidsCategory.LEARNING),
    KidsChannel("UC4ctOayFRE8EIazA4-FUMLw", "تعلم — Learn", KidsCategory.LEARNING),
    KidsChannel("UCKXgG9_UMJrIR3L0_Cjva3Q", "Kids bel Arabi — تعليم النطق", KidsCategory.LEARNING),
    KidsChannel("UCoCDD5hipO8RhDkOkvwhe1Q", "تعلم مع نور — Learn with Noor", KidsCategory.LEARNING),
    KidsChannel("UC4JndFizV9KPYLW3iosqVAQ", "تعليم الأطفال بالعربية", KidsCategory.LEARNING),
    KidsChannel("UCUFec-zyxhoUUwuqkaGN2hQ", "عالم سَمسَم", KidsCategory.LEARNING),
    KidsChannel("UCmp7NZw5uwyPJuSolTB5UWA", "قناة يمان للأطفال", KidsCategory.LEARNING),
    KidsChannel("UCGAWwx_VrdiBawxxaQMBPug", "أناشيد الروضة", KidsCategory.LEARNING),
    KidsChannel("UCu7WS26vJdvMwHajtXoijSQ", "بليبي بالعربي — Blippi Arabic", KidsCategory.LEARNING),

    // --- Stories --------------------------------------------------------------------------------
    KidsChannel("UCvr9YT7AwMTxKDqou3e_OUQ", "زاد الحروف", KidsCategory.STORIES),
    KidsChannel("UCB0L5lK2-31VzMKmZIb_dqg", "زاد الحروف — نحسب", KidsCategory.STORIES),
    KidsChannel("UC2Fj7q-U1WlZN121aL9IOsw", "قصص الجدة", KidsCategory.STORIES),

    // --- Quran, hadith, tajweed and Islamic education for children ------------------------------
    KidsChannel("UCr3XqrfFHRy25Dcrm7RVD0w", "عمر وهنا — Omar & Hana Arabic", KidsCategory.RELIGION),
    KidsChannel("UCEzDlTbKkx5rqDZJp01qHcQ", "قناة ريحانة للأطفال — Rayhana Kids", KidsCategory.RELIGION),
    KidsChannel("UClzEuix0DYhYTAgb1_kONpQ", "قناة داوود للأطفال — تحفيظ القرآن", KidsCategory.RELIGION),
    KidsChannel("UCsciiPEQCUN-uos-crZAsPg", "قناة المصحف المعلم", KidsCategory.RELIGION),
    KidsChannel("UCbSsvw4UyJDAkbmumKArxAA", "التجويد الميسر للأطفال", KidsCategory.RELIGION),
    KidsChannel("UCu4hZKKrH1rI0VfhmbU60cA", "قناة الأحاديث للأطفال", KidsCategory.RELIGION),
    KidsChannel("UCbId7e_Z7C63T8xmeeoyyGg", "ونيس — كرتون إسلامي", KidsCategory.RELIGION),
    KidsChannel("UC8dAu_h3LN-NQmuC95qKZ9A", "كرتونات إسلامية للأطفال", KidsCategory.RELIGION),
    KidsChannel("UC9uyAFvbiPHm06CqI-n_qBQ", "أطفال — شؤون إسلامية", KidsCategory.RELIGION),
)

/** Every approved channel URL, for the "is this allowed?" test. A `Set` -- this is checked per video. */
val KIDS_ALLOWED_CHANNEL_IDS: Set<String> = KIDS_CHANNEL_CATALOG.mapTo(LinkedHashSet()) { it.channelId }

/**
 * The catalogue minus [disabledIds], in catalogue order.
 *
 * Stored as *disabled* rather than *enabled* ids so a channel added to the catalogue in a future
 * release is **on** by default for existing users. The opposite default would mean shipping new
 * approved channels that silently never appear, and would make an empty preference (a fresh
 * install) mean "no channels at all" -- the one state Kids Mode must never boot into.
 */
fun activeKidsChannels(disabledIds: Set<String>): List<KidsChannel> =
    KIDS_CHANNEL_CATALOG.filterNot { it.channelId in disabledIds }

/**
 * The active catalogue as [SubscribedChannel]s, which is what the feed assembly consumes.
 *
 * These are **not** written to [com.nourtube.app.library.api.SubscriptionsRepository] and never
 * touch the user's real subscriptions -- that is the whole point of the separation. They are
 * synthesised per fetch and handed straight to `fetchSubscriptionsFeedWindow`, whose channel order
 * is the order of this list, so the Kids feed gets the catalogue's ordering while the user's own
 * drag-ordering stays untouched underneath for when the mode goes off again.
 *
 * `subscribedAtMillis` counts *down* from [nowMillis] so that any consumer sorting
 * newest-subscribed-first still sees catalogue order, matching what `DefaultSubscriptionsSeeder`
 * and the Takeout importer already do.
 */
fun kidsSubscriptions(disabledIds: Set<String>, nowMillis: Long): List<SubscribedChannel> =
    activeKidsChannels(disabledIds).mapIndexed { index, channel ->
        SubscribedChannel(
            channelId = channel.channelId,
            name = channel.name,
            avatarUrl = "",
            subscribedAtMillis = nowMillis - index,
        )
    }
