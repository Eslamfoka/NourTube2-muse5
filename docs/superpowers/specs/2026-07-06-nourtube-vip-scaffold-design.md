# NourTube — Project Scaffold & VIP Module Design

Status: Approved
Date: 2026-07-06

## Background

The starting point for this project was `GreenTuber_0.1.9.5_MOD.apk`, a cracked build of a
closed-source YouTube alternative client ("GreenTuber", package `by.green.tuber`). Static
analysis of the APK (manifest strings, resource/asset listing, file timestamps) established:

- It's a YouTube browsing/playback/download client with a paid "VIP" tier (ads removed,
  presumably other unlocks) monetized via Google Play Billing, AdMob, Facebook Audience
  Network, and Yandex Ads.
- Its download engine (`us.shandian.giga`) is NewPipe's open-source (GPLv3) downloader
  library, indicating GreenTuber is a closed-source derivative built on NewPipe.
- This specific APK is a crack: `classes.dex` has a newer mtime than the rest of the
  archive, and the manifest shows `disabled_com.android.vending.BILLING`, the standard
  signature of a patched billing check unlocking VIP for free.

We are **not** decompiling or reusing any of GreenTuber's code. This spec covers a clean,
from-scratch Android project ("NourTube") that recreates the *category* of app (YouTube
client with a VIP tier) under the user's own, legal, closed-source implementation.

## Licensing & distribution decision

- **Distribution:** sideload (direct APK / GitHub releases / own website), not the Play
  Store. Apps that extract raw YouTube streams for background playback/downloads are
  routinely removed from Play as a ToS violation — this is why GreenTuber self-updates
  outside Play instead of shipping there.
- **Extractor:** clean-room implementation (not derived from NewPipeExtractor or any GPL
  code), so the app can remain fully closed-source. This was chosen deliberately over
  depending on NewPipeExtractor: GPLv3 is a copyleft license — if a GPL-licensed extractor
  were bundled into the same distributed binary as the VIP/business logic, the combined
  work would generally owe its *complete* source (VIP module included) to anyone who
  receives the APK. Splitting the extractor into its own Gradle module does not change
  this; only which concrete extractor is actually shipped does.
- **VIP monetization:** no Google Play Billing (not applicable outside the Play Store).
  Entitlements are granted via a pluggable `PurchaseProvider` — promo codes and a future
  backend/Stripe integration — designed so new purchase methods can be added without
  touching VIP core logic or any feature module.
- The extractor sits behind a stable interface (`extractor-api`) specifically so the
  concrete implementation can be swapped later (e.g. prototyped against a fake now,
  clean-room implementation dropped in later) without that decision touching VIP or UI
  code. This interface is good engineering practice independent of licensing, but it is
  not itself what keeps the app closed-source — that depends on what's shipped behind it.

## Scope of this spec

This spec covers **the project scaffold only**: Gradle multi-module setup, wiring between
stub modules, and a fully working VIP module (local/fake entitlement, promo-code
redemption, paywall UI, one sample gated action). It deliberately does not cover:

- The real clean-room YouTube extractor (next spec)
- Real player features: ExoPlayer integration, background/foreground playback, PiP, popup
  floating player (next spec, depends on extractor)
- Real browse/search/channel UI (next spec, depends on extractor)
- Real download manager (next spec, depends on extractor + player)
- A VIP backend service for promo code validation / Stripe webhooks (future spec; this
  scaffold uses local stand-ins)

## Module structure

```
com.nourtube.app (applicationId)

:app                  – composition root, Hilt DI graph, nav graph, MainActivity
:core-model           – domain models (Video, Stream, Channel, VipTier, Entitlement, Feature) – pure Kotlin
:core-common          – coroutine dispatchers, AppResult<T> wrapper, shared utils – pure Kotlin
:core-ui              – Compose theme, shared components
:extractor-api        – pure Kotlin interfaces: ContentSource, StreamResolver + models they return
:extractor-impl       – FakeContentSource (hardcoded sample data) for this scaffold; clean-room implementation lands here later
:player               – stub screen for this scaffold; ExoPlayer/MediaSessionService/PiP/popup player land here later
:feature-browse       – stub screen for this scaffold; real home/search/channel/video screens land here later
:feature-downloads    – stub screen for this scaffold; real WorkManager download manager lands here later
:vip-api              – pure Kotlin interfaces: EntitlementRepository, FeatureGate, PurchaseProvider, VipOffer, PurchaseResult
:vip-impl             – LocalEntitlementRepository (DataStore-backed), DefaultFeatureGate, VipRules, Hilt bindings
:vip-billing          – FakePurchaseProvider (debug-only instant grant), PromoCodePurchaseProvider (stubbed backend call)
:vip-ui               – VipViewModel, VipPaywallScreen, VipSettingsScreen, LockedFeatureGate composable
```

Dependency rule: `:player`, `:feature-browse`, `:feature-downloads` may depend on the
`:core-*` modules freely, but for extractor/VIP access they depend **only** on the `-api`
modules (`extractor-api`, `vip-api`) — never on `extractor-impl`, `vip-impl`, or
`vip-billing`. Concrete implementations are bound once, in `:app`'s Hilt graph. This is
enforced at compile time by Gradle module dependencies (an `-impl` module simply isn't on
those modules' classpath), not by convention or lint rules.

## VIP module detail

```
core-model/src/main/kotlin/com/nourtube/app/core/model/
  VipTier.kt           sealed class VipTier { object Free; object Vip }
  Feature.kt           enum class Feature { NO_ADS, BACKGROUND_PLAYBACK, POPUP_PLAYER, DOWNLOADS, HD_DOWNLOADS }
  Entitlement.kt       data class Entitlement(tier: VipTier, expiresAt: Instant?, source: EntitlementSource, features: Set<Feature>)
  EntitlementSource.kt enum class EntitlementSource { PROMO_CODE, BACKEND_LICENSE, STRIPE, DEBUG_FAKE }

vip-api/src/main/kotlin/com/nourtube/app/vip/
  EntitlementRepository.kt   interface { fun observe(): Flow<Entitlement>; suspend fun refresh(): AppResult<Unit> }
  FeatureGate.kt             interface { fun isUnlocked(feature: Feature): Boolean; fun observeUnlocked(feature: Feature): Flow<Boolean> }
  PurchaseProvider.kt        interface { suspend fun offers(): List<VipOffer>; suspend fun purchase(offer: VipOffer): PurchaseResult; suspend fun redeemPromoCode(code: String): PurchaseResult }
  VipOffer.kt                data class VipOffer(id: String, title: String, priceLabel: String, durationDays: Int)
  PurchaseResult.kt          sealed class { data class Success(entitlement: Entitlement); object Cancelled; data class Failed(reason: String) }

vip-impl/src/main/kotlin/com/nourtube/app/vip/impl/
  LocalEntitlementRepository.kt   EntitlementRepository backed by Jetpack DataStore — single source of truth on-device
  DefaultFeatureGate.kt           FeatureGate reading the current Entitlement from LocalEntitlementRepository
  VipRules.kt                     single map of VipTier -> Set<Feature>; the one place to edit "what VIP unlocks"
  VipModule.kt                    @Module/@InstallIn(SingletonComponent) Hilt bindings for the above

vip-billing/src/main/kotlin/com/nourtube/app/vip/billing/
  FakePurchaseProvider.kt         instant local grant, gated behind a debug-only setting, for dev/demo use
  PromoCodePurchaseProvider.kt    validates a code against a stubbed local list for now; swappable for a real backend call later

vip-ui/src/main/kotlin/com/nourtube/app/vip/ui/
  VipViewModel.kt              exposes entitlement state + purchase actions to Compose
  VipPaywallScreen.kt          shown when a locked feature is tapped
  VipSettingsScreen.kt         current tier/expiry, "enter promo code" field
  LockedFeatureGate.kt         @Composable that renders content if unlocked, else a lock badge opening the paywall
```

`VipRules.kt` is the single edit point for what VIP unlocks. `PurchaseProvider` is an
interface specifically so new purchase methods (Stripe, a licensing backend) are additive
— new implementations bound in `:app`'s Hilt graph — rather than changes to VIP core logic.

## Data flow

1. `LocalEntitlementRepository` (`vip-impl`) is the single source of truth, persisted via
   DataStore, exposed as `Flow<Entitlement>`.
2. `DefaultFeatureGate` reads the current `Entitlement` and answers `isUnlocked(feature)`
   using the `VipRules` map.
3. Feature modules (`:player`, `:feature-downloads`) inject `FeatureGate` (via `vip-api`,
   never `vip-impl` directly) and check `isUnlocked(Feature.X)` before enabling gated
   behavior, or wrap gated UI in `LockedFeatureGate`.
4. Purchases/redemptions go through `PurchaseProvider` (`vip-api`), whose concrete
   implementation (`FakePurchaseProvider` or `PromoCodePurchaseProvider` for now) is bound
   in `:app`. A successful `PurchaseResult` updates `LocalEntitlementRepository`, which
   flows automatically to every observer.
5. Similarly, `:player`/`:feature-browse`/`:feature-downloads` consume content only via
   `ContentSource`/`StreamResolver` (`extractor-api`); `:app` binds `FakeContentSource`
   (`extractor-impl`) today and will bind the real clean-room extractor later, with zero
   changes required in the consuming modules.

## Error handling

- `core-common` defines `AppResult<T>` (`Success<T>` / `Failure(AppError)`), used at every
  `-api` boundary so callers never need to catch implementation-specific exceptions.
- Entitlement refresh failures retain the last-known-good cached entitlement (from
  DataStore) rather than revoking VIP on a transient network error.

## Testing strategy

- `core-model`, `vip-api`, `extractor-api` are pure-JVM Kotlin modules: fast unit tests,
  no emulator/Robolectric required.
- `vip-impl` is unit-tested against a fake DataStore; `vip-ui`'s `VipViewModel` is tested
  against fake `EntitlementRepository`/`PurchaseProvider` implementations.
- Instrumented/UI tests are deferred to the feature specs that build real (non-stub)
  screens.

## Tech stack

- Kotlin, AndroidX, Jetpack Compose (incl. Navigation-Compose), Hilt for DI, Jetpack
  DataStore for local entitlement persistence, Gradle Kotlin DSL with a version catalog
  (`libs.versions.toml`).
- `applicationId`: `com.nourtube.app`.

## Follow-up specs (not covered here)

1. Clean-room YouTube extractor (`extractor-impl` real implementation).
2. Player: ExoPlayer integration, background/foreground playback service, PiP, popup
   floating player (`:player`, depends on #1).
3. Browse/search/channel/video UI (`:feature-browse`, depends on #1).
4. Download manager (`:feature-downloads`, depends on #1, #2).
5. VIP backend service: promo code validation, Stripe integration, license checks
   (replaces the local stand-ins in `:vip-billing`).
