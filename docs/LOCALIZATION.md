# Localization — how NourTube speaks Arabic

_Written for v1.15.3, the round that fixed "the app is set to Arabic but the menus are English"._

## The bug, and what it actually was

The owner reported two screenshots on a phone set to Arabic:

1. **The YouTube per-video action menu** in English end to end — Play, Download, Go to channel,
   Start playing in the background, Start playing in a popup, Add to playlist, Enqueue, Add to Watch
   Later, Like, Not interested, Don't recommend channel.
2. **The Live TV / category screen** mixing Arabic and English — "Search in categories", "Continue
   Watching", "Recently Added", "Categories", and the whole bottom bar (Home, TikTok, Subs, Library,
   Browser, Live TV, Services).

**None of it was a missing translation.** It was three separate faults that all look identical from
the outside:

| # | Fault | Example | Fix |
|---|---|---|---|
| 1 | **Hard-coded English literals in Kotlin.** No translation can reach a `"Play"` written in a Compose call — there is nothing to translate. | `VideoOption("play", "Play", …)` in `VideoActionsViewModel` | ~700 strings moved into `values/` + `values-ar/`, with the call sites rewritten to `stringResource` |
| 2 | **`ViewModel`s building finished sentences.** A `ViewModel` has no `Context`, so it cannot resolve a resource and cannot see the chosen language. Anything it produced was frozen in English. | `IptvViewModel.loginFailureMessage()` | the ViewModel now names the text (a resource id, or `UiText`) and the screen resolves it |
| 3 | **Only the Activity was locale-wrapped.** Services and the Application build their own contexts, so every notification stayed in the phone's language. | the IPTV background-playback notification | `NourTubeApplication` and all four services override `attachBaseContext` |

The first screenshot was fault 1 + 2. The second was fault 1. The media notifications — which the
owner had not reported yet — were fault 3, and would have surfaced next.

## What is app-owned, and what is not

The line that matters most on the Live TV screens:

- **App-owned** — every label this app wrote: the five special sidebar buckets (ALL, FAVOURITES,
  CHANNELS HISTORY, CONTINUE WATCHING, RECENTLY ADDED), the section cards, the player controls, the
  errors, the empty states, the bottom navigation. All translated.
- **Provider data** — everything the IPTV portal sent: **category names** ("English Movies 2026",
  "Arabic Movies 2026", "English Horror 2026"), channel names, film and series titles, the portal
  username, EPG programme names. **Never translated.** They are content, not UI; translating them
  would invent data the provider never sent, and would break the name matching that
  `IptvCategoryIcons` and the search box both do on the raw name.

`IptvLabels.kt` is the seam: `iptvSidebarRowLabelRes(rowId)` returns a resource id for a bucket we
own and `null` for anything off the wire, and the UI renders `labelRes?.let { stringResource(it) }
?: row.name`. `LocalizedScreensTest` pins that shape so it cannot quietly become "translate
everything".

The same rule applies elsewhere: YouTube video titles and channel names, TikTok usernames, URLs,
file names, and the build editions on the install-QR screen (Personal / Shared / Plus) are all left
exactly as they are.

## How a string reaches the screen

```
values/strings.xml            (English default)
values-ar/strings.xml         (Arabic)
        │
        │  resolved against a Context whose configuration carries the chosen locale
        ▼
AppLocaleWrapper.wrap(base)   ← :core-ui, the one implementation
        │
        ├── MainActivity.attachBaseContext      → every Compose screen, dialog, sheet, player
        ├── NourTubeApplication.attachBaseContext → workers, @ApplicationContext, alerts
        ├── IptvPlaybackService                 → the Live TV background-audio notification
        ├── PlaybackService (:player)           → the YouTube media notification
        ├── PopupPlayerService                  → the floating player
        └── ScreenRecordService                 → the recording notification
```

`AppLocaleWrapper` lives in `:core-ui` rather than `:app` because `:player`'s `PlaybackService`
needs it and cannot see `:app`. It reads the setting straight out of `SharedPreferences` — every
caller runs in `attachBaseContext`, before Hilt exists. `:app`'s `SETTINGS_PREFS` / `KEY_LANGUAGE`
are **aliases** of its constants, not separate literals: two spellings of that key would not fail to
compile, the service would simply keep showing English.

### RTL

`Configuration.setLayoutDirection(locale)` in the wrapper, plus `android:supportsRtl="true"` in the
manifest, is what makes Arabic lay out right-to-left. Compose reads `LocalLayoutDirection` from the
same configuration, so Compose screens mirror with it and `Icons.AutoMirrored.*` (already used for
the back arrows) flip. `setLocales` rather than `setLocale`: with only the first entry replaced, a
resource missing in Arabic could resolve through the *phone's* language instead of falling back to
the app's own English default.

## Producing text from a place that has no Context

Three shapes, in order of preference:

1. **A composable** — `stringResource(R.string.x)`. Always this, when you are in one.
2. **A resource id carried in state** — `VideoOption(key, labelRes, icon)`,
   `VideoActionEvent.ShowSnackbar(messageRes)`, `PlayerUiEvent.Message(textRes)`,
   `SubscriptionsTab(labelRes)`, `NavStyle(labelRes)`, `PlayerSkin(labelRes)`. The ViewModel names
   it; the screen resolves it.
3. **`UiText`** (`:core-ui`) — when the message is more than one id: a plain resource with
   arguments, a classified `NetworkFailureKind`, or `UiText.Raw` for text that is deliberately not
   ours. `IptvViewModel.loginError`, `IptvPlayerViewModel.stallMessage()`,
   `FootballUiState.Empty.reason` and `TikTokUiState.Empty.message` all use it.

Never inject a `Context` into a ViewModel *just* to format a message: the sentence would then carry
the language in force when the failure happened rather than when it is read.

## The failure vocabulary, and why it is split

`:core-common`'s `networkFailureMessage` / `networkFailureHeadline` still return **English**, and
that is deliberate: **the desktop build compiles that module's source** (see
`desktop/build.gradle.kts`'s `sharedCoreSources`) and has no Android resource system, and its unit
tests pin the wording. An `R` reference there would break that build.

So the split is: **classification** stays shared in `:core-common`; **wording** is looked up in
`:core-ui`'s `NetworkFailureStrings.kt`, which has an Arabic translation. `AppError` and
`PlayerUiState.Error` now carry the `NetworkFailureKind` alongside the English sentence, so a screen
can show the translated version and fall back to the English one when no kind was recorded. One
place still decides what a failure *means*; two places say it, in two languages.

## The tests

| Test | What it stops |
|---|---|
| `StringResourcesTest` | a key with no Arabic entry (Android falls back silently — this is how a screen ends up half-translated); an Arabic-only stranded key; duplicate keys; **format specifiers that differ between the two**, which crash only in Arabic and only on that screen; an Arabic value that is still English |
| `LocalizedScreensTest` | a user-facing English literal reappearing in the reported screens; a `VideoOption` built from a literal again; provider categories becoming translated; a Service losing its `attachBaseContext`; the English resources drifting |
| `AppLocaleTest` | `ar` not being treated as RTL; `:app` and `:core-ui` disagreeing about where the setting is stored |

They are source- and resource-level checks rather than instrumented UI tests on purpose: this repo
has no instrumentation set-up (`gradlew test` is the gate — see HANDOFF.md §5), the checks run in
seconds, and they catch each fault at the place that causes it rather than three screens later.

## Still English (deliberate, and worth knowing)

- **The resolver diagnostic vocabulary** — `TikTokLookupPlan.tikTokFailureMessage` and
  `ResolveOutcome`'s failure sentences. They interpolate raw provider reasons, have their own unit
  tests, and reach the screen through `UiText.Raw`, which is where to start if they are translated
  later.
- **`:core-common`'s English wording**, for the desktop-build reason above. The phone shows the
  `:core-ui` translation instead; the English is what the desktop prints and what those tests pin.
- **Provider and platform text** — anything an IPTV portal, YouTube, TikTok or the Android system
  itself produced. Not ours to reword.
- **The welcome tour's feature list** — already an explicit bilingual pair (`FEATURES_EN` /
  `FEATURES_AR`) kept in step with `docs/welcome_message.md`. Only its heading, subtitle and button
  moved to resources.

## Adding a string

1. Add it to `<module>/src/main/res/values/strings.xml` **and** `values-ar/strings.xml`. Both, in
   the same commit — `StringResourcesTest` fails otherwise, which is the point.
2. Use `stringResource` / `getString`, or one of the three shapes above.
3. If it is provider data, do not add a resource at all; render it verbatim.

`app/build.gradle.kts` keeps `resourceConfigurations += listOf("en", "ar")`, so only those two
locales are packaged — AndroidX and Compose otherwise ship ~80 of them. Arabic resources **are** in
the APK; `aapt2 dump resources` on the personal build shows the `-ar` configuration for every key.
