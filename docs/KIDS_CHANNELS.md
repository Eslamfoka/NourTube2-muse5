# YouTube Kids Mode — the approved channel list

**Feature:** YouTube Kids Mode (v1.14.0). Applies to the **YouTube subscriptions feed and Home
only**. Live TV, IPTV and every other section of NourTube are deliberately untouched.

**Catalogue:** `feature-browse/.../KidsChannels.kt` (`KIDS_CHANNEL_CATALOG`).
**Verified:** 2026-08-18 — **37 / 37 channels resolved and answered HTTP 200.**

---

## How each channel was verified

Every entry was checked against **YouTube's own public feed** for that channel:

```
https://www.youtube.com/feeds/videos.xml?channel_id=<UC…>
```

That endpoint is the authority for three things at once, which is why it was used instead of
trusting a search result:

1. **The id resolves.** A wrong or mistyped id returns 404, so a channel that would silently never
   load in the app cannot reach this list.
2. **The identity.** The feed's `<title>` is the channel's real name, so the name recorded in the
   catalogue is the channel's own, not a search snippet.
3. **The content and the language.** The feed lists recent uploads with their titles and dates, so
   the actual, current output was read — Arabic or not, children's material or not, still active or
   dormant.

Ids are stored as stable `UC…` ids, never `@handles`: a handle can be reassigned by its owner, and
a renamed handle silently becomes a **different channel**. That is precisely the failure a
children's allowlist must not have.

### The three rules applied

- **A name is never evidence.** Content was read before anything was added.
- **Official, or consistently child-only.** Brand channels are the operator's own Arabic channel.
  Independent channels were accepted only where the recent uploads were *all* children's material.
- **Unverifiable means candidate, not entry.** Anything dormant, ambiguous, or mixing in non-kids
  content is listed under [Candidates](#candidates--not-shipped-enabled) instead, for the owner to
  decide. Nothing was added on a guess.

---

## Approved channels (37)

`Latest` = newest upload seen at verification time.

### 1. Children's songs — Arabic & Egyptian (12)

| # | Channel | Channel ID | Latest | Why included |
|---|---|---|---|---|
| 1 | قناة طيور الجنة — Toyor Al Janah | `UCozAuGJZ5MPoijz8IE_1Gtw` | 2026-08-16 | The best-known Arabic children's-song network's official channel. Recent uploads are its own nasheed/song productions. |
| 2 | طيور بيبي — Toyor Baby | `UCHAbNxkU837UAkZ-OPtdUUw` | 2026-08-18 | Toyor Al Janah's official toddler channel. Uploads include du'ā' and songs for very young children. |
| 3 | قناة كراميش الفضائية | `UCNWsS7rY-pTN38bbRLkpybw` | 2026-08-17 | Official channel of the Karameesh children's satellite channel. |
| 4 | قناة كراميش — Karameesh | `UCZ7V5FSAdPkRjPf64pPx9-Q` | 2026-08-16 | Karameesh's main upload channel; current children's songs. |
| 5 | لونا وأغاني الأطفال | `UCfWxepvOQWaSKCBLqO2lesg` | 2026-07-30 | Arabic children's songs, learning-oriented (colours, numbers, road safety). |
| 6 | قناة طم طم — Tam Tam TV | `UChOQ_YphUJTEczNXMrUoucg` | 2026-08-15 | Arabic children's songs, including a music-free (بدون موسيقى) catalogue. |
| 7 | حبيبي بيبي — بدون إيقاع | `UCd9nBQ83XIokKAWI6N3neuQ` | 2026-08-17 | Children's songs **without instruments** — included specifically for families who prefer that. |
| 8 | وناسة — بدون ايقاع | `UCqRuLWyo6ovDsKTRgS8SuRg` | 2026-08-09 | The music-free edition of the Wanasah children's channel. |
| 9 | آدم ومشمش — Adam wa Mishmish | `UC2mcPN2YDX31oaLnfZScx_g` | 2026-08-18 | Well-known original Arabic children's animation/songs; official channel. |
| 10 | الملاك الصغير — Little Angel Arabic | `UCDTn8jzxZAfyYB2KT0AZ7HA` | 2026-08-18 | Little Angel's **official Arabic** channel. Verified against the several imitation "الملاك الصغير" channels, which are dormant and not included. |
| 11 | كوكوميلون بالعربي — CoComelon Arabic | `UCpcZREaNdYfSzpbQmo3IiZA` | 2026-08-18 | CoComelon's official Arabic channel (not one of the re-upload copies). |
| 12 | بيبي شارك — Pinkfong Baby Shark | `UCHIa4JmqvnCc7rQ5NADhqDA` | 2026-08-16 | Pinkfong/Baby Shark's official Arabic songs channel. |

### 2. Age-appropriate cartoons (3)

| # | Channel | Channel ID | Latest | Why included |
|---|---|---|---|---|
| 13 | بيبي باص — BabyBus Arabic TV | `UCHnhz7XCP6Zx6l22npF-yWA` | 2026-08-18 | BabyBus's official Arabic channel; preschool safety/habits cartoons. |
| 14 | نقيب لابرادور — Sheriff Labrador | `UC1ShKv0O7polu_tlhcqg4Xw` | 2026-08-18 | BabyBus's Arabic Sheriff Labrador channel — child-safety themed episodes. |
| 15 | بوبا — Booba | `UCD8qrSXQ3zJ61nYjXJwef4w` | 2026-08-18 | Non-verbal slapstick animation, official Arabic channel. No dialogue, so nothing language-inappropriate is possible. |

### 3. Learning (10)

| # | Channel | Channel ID | Latest | Why included |
|---|---|---|---|---|
| 16 | أهلًا سمسم — Ahlan Simsim | `UC48pfslXOUx-PZTLQxZjS4g` | 2026-08-18 | **Sesame Workshop's** Arabic production. Social-emotional learning; the most institutionally-backed entry in the list. |
| 17 | أبجد هوز — Abgad Hawaz | `UCFT2U4Qa5DcORgvW5dRxBXA` | 2026-08-18 | Speech and first-words teaching for toddlers, Egyptian Arabic. |
| 18 | تعلم — Learn | `UC4ctOayFRE8EIazA4-FUMLw` | 2026-08-17 | Arabic letters with vowel marks (تأسيس) — direct curriculum support. |
| 19 | Kids bel Arabi — تعليم النطق | `UCKXgG9_UMJrIR3L0_Cjva3Q` | 2026-06-17 | Speech, numbers, and simple age-appropriate Islamic explainers for young children. |
| 20 | تعلم مع نور — Learn with Noor | `UCoCDD5hipO8RhDkOkvwhe1Q` | 2026-08-16 | Arabic letter-by-letter teaching programme for children. |
| 21 | تعليم الاطفال بالعربية | `UC4JndFizV9KPYLW3iosqVAQ` | 2026-05-24 | Numbers and colours, interactive style, Arabic throughout. |
| 22 | عالم سَمسَم | `UCUFec-zyxhoUUwuqkaGN2hQ` | 2026-08-17 | Egyptian **primary-school curriculum** songs (الصف الأول الابتدائي). See the note below on its name. |
| 23 | قناة يمان للأطفال | `UCmp7NZw5uwyPJuSolTB5UWA` | 2026-08-15 | Behavioural/values cartoons for children (honesty, manners). |
| 24 | أناشيد الروضة | `UCGAWwx_VrdiBawxxaQMBPug` | 2025-07-06 | Kindergarten nasheed and matching games. Lower upload frequency; content verified age-appropriate. |
| 25 | بليبي بالعربي — Blippi Arabic | `UCu7WS26vJdvMwHajtXoijSQ` | 2026-01-30 | Blippi's official Arabic channel; educational field-trip format. |

> **Note on #22 (عالم سَمسَم).** This is **not** Sesame Workshop's 1990s Egyptian *Alam Simsim* and
> is not presented as such. It is an independent Egyptian educational channel that happens to share
> the name. It is included on the strength of its **content** — consistently first-grade curriculum
> songs — not its name. The Sesame Workshop entry in this list is #16, أهلًا سمسم.

### 4. Stories (3)

| # | Channel | Channel ID | Latest | Why included |
|---|---|---|---|---|
| 26 | زاد الحروف | `UCvr9YT7AwMTxKDqou3e_OUQ` | 2026-08-17 | Original animated Arabic bedtime stories (زين وزينة series). |
| 27 | زاد الحروف — نحسب | `UCB0L5lK2-31VzMKmZIb_dqg` | 2026-04-08 | The same publisher's second channel; moral stories for children. |
| 28 | قصص الجدة | `UC2Fj7q-U1WlZN121aL9IOsw` | 2026-07-04 | Classic fables retold for children (the lion and the mouse, etc.). |

### 5. Quran, hadith, tajweed and Islamic education for children (9)

| # | Channel | Channel ID | Latest | Why included |
|---|---|---|---|---|
| 29 | عمر وهنا — Omar & Hana Arabic | `UCr3XqrfFHRy25Dcrm7RVD0w` | 2026-08-17 | The official Arabic channel of the well-known Islamic children's animation brand. |
| 30 | قناة ريحانة للأطفال — Rayhana Kids | `UCEzDlTbKkx5rqDZJp01qHcQ` | 2026-08-18 | Islamic nasheed and Qur'an-themed learning for children; very active. |
| 31 | قناة داوود للأطفال | `UClzEuix0DYhYTAgb1_kONpQ` | 2026-08-18 | **Qur'an memorisation for children** — repeat-after-me sūrah lessons. Directly covers the brief's "Quran learning". |
| 32 | قناة المصحف المعلم | `UCsciiPEQCUN-uos-crZAsPg` | 2026-06-01 | The teaching-muṣḥaf format plus animated manners lessons for children. |
| 33 | التجويد الميسر للأطفال | `UCbSsvw4UyJDAkbmumKArxAA` | 2025-04-16 | **Tajweed taught to children.** Lower upload frequency, but it is the clearest on-topic match for the brief's tajweed requirement. |
| 34 | قناة الأحاديث للأطفال | `UCu4hZKKrH1rI0VfhmbU60cA` | 2025-05-03 | **Hadith for children**, repeated for memorisation. Covers the brief's hadith requirement. |
| 35 | ونيس — كرتون إسلامي | `UCbId7e_Z7C63T8xmeeoyyGg` | 2026-08-15 | Purposeful Islamic animation for children, produced without music. |
| 36 | كرتونات إسلامية للأطفال | `UC8dAu_h3LN-NQmuC95qKZ9A` | 2026-03-19 | Serialised Islamic stories in animation (السابقون). |
| 37 | أطفال — شؤون إسلامية | `UC9uyAFvbiPHm06CqI-n_qBQ` | 2026-08-04 | Islamic nasheed and short lessons aimed at children. |

> **Stories of the Prophets** — the brief names this explicitly. It is covered by #29, #35 and #36,
> which serialise prophets' and companions' stories in animation. A dedicated
> *"قصص الأنبياء"* channel is **not** included: see the rejection note below.

---

## Rejected — and why

These are worth recording, because each one is a way the list could have gone wrong.

| Channel | Why NOT included |
|---|---|
| `قصص أطفال إسلاميه` (`UCSw-n0m46a4f1HuLf35gRbA`) | **Named "Islamic children's stories", actually uploads re-uploaded Tom & Jerry.** The single clearest proof that a channel name is not evidence. |
| `Learn with Zakaria` (`UCtlcIZVBdFPSAtCoNZsTusg`) | Presents as educational but recent uploads are family prank/vlog content ("أبي الفخ اتغلق عليه"). Not an educational channel in practice. |
| `قصص الأنبياء الكرتونية` (`UCENFbtFbJyj_-jvRKh0OHiA`) | Dormant since 2023 and mixes unrelated material. |
| `ATA Animation Studio` (`UCIDUMksgo7FO2ZujxTcpGLQ`) | Dramatic religious storytelling, not aimed at children. |
| `المصحف المعلم للمنشاوى` (`UCY0zjvQQ3AXzDVnKu4QeUOA`) | Dormant since 2023; recitation re-uploads with unclear rights. |
| `التجويد الميسر للنساء` (`UC0t7Pso6djZvU-2ZpvDdYhQ`) | Real and active, but for women — not a children's channel. |
| Various `بوجي وطمطم` channels | Every one found is a fan/re-upload account with unclear ownership. The genuine Egyptian programme has no verifiable official channel. |
| `اغانى اطفال مصرية` (`UCqxx5dGCqjZcSbeHMxUQUfg`) | Compilation/re-upload channel; ownership unclear. |
| Several `Toyor Baby` / `طيور الجنة` look-alikes | Dormant duplicates of the official channels already included. |

## Candidates — not shipped enabled

Real and plausibly suitable, but not auto-added. The owner can decide; adding one means appending to
`KIDS_CHANNEL_CATALOG`.

| Channel | Channel ID | Why held back |
|---|---|---|
| Spacetoon | `UCuQKih3Ac3NABADQKQdeV6A` | A legitimate, official, licensed Arabic children's network — but its current uploads include action anime (Kamen Rider, Dragon Ball). Fine for older children, not obviously right for the toddler end of this list. **A judgement call for the parent, not for me.** |
| براعم / Baraem | `UCde9U_zi5qPCPffmSPwpbXA` | Dormant since 2025-11, and two channels use the Baraem name; which is the operator's current one could not be settled. |
| Baraem | `UC0ibUmXF-NuJN58wLusRIpA` | The other Baraem candidate; last upload 2026-02. |
| Luna TV | `UCTp6f61AxWIn3Ugj9bsY1Pw` | Genuine children's channel, but no uploads for about a year. |
| قناة ميمي — القرآن الكريم للأطفال | `UC94lzMzPtee8ESGX1kXIcZA` | Exactly on-topic (Qur'an for children) but dormant since 2024-10. |
| Nafham — نفهم | `UChXGb5nQemm79sUjjll5Qkg` | Egyptian education, but school-exam material rather than young children's, and dormant since 2023. |

---

## Reproducing the verification

```bash
# Any channel id -> title, latest upload, recent video titles
curl -s "https://www.youtube.com/feeds/videos.xml?channel_id=UCozAuGJZ5MPoijz8IE_1Gtw"
```

A 404 means the id is wrong. An old newest-`<published>` means the channel is dormant. The
`<media:title>` entries show what it actually publishes.

`KidsChannelsTest` checks the catalogue's **shape** offline — id format, no duplicates, every
category populated, ordering. It deliberately makes **no network calls**: tying the unit suite to
YouTube's availability is the exact fragility recorded in v1.11.3, where a throttled IP produced
failures that had nothing to do with the code.

---

## Safety, stated plainly

Kids Mode is a **content filter, not complete parental control**, and the UI says so. It restricts
which channels the YouTube subscriptions feed and Home will show. It does not review individual
videos on an approved channel, and it does not stop a determined child who can clear the app's data.
Turning it off is gated by the existing kids-mode PIN when one is set — a convenience lock, on the
same honest terms as the navigation lock it borrows the PIN from.
