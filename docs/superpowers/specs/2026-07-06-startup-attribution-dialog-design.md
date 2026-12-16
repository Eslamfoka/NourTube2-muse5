# Startup Attribution Dialog — Design

Status: Approved
Date: 2026-07-06

## Background

This is the first of six features requested for NourTube. The other five (in-app
screenshot capture, partial video/clip download, clip recording, full
video/audio-only downloads, and clips-in-downloads-UX) all depend on
infrastructure that doesn't exist yet in the scaffold — a real YouTube extractor
and a real ExoPlayer-based player, both currently stubs/fakes. This feature has
no such dependency and is fully self-contained, so it ships first; the extractor
and player become their own specs afterward.

## Requirements

- On first launch, show a dialog: "This app (NourTube) was developed and
  customized by Eslam Mohamed," with a contact line.
- The contact line is a tappable link. Tapping it opens the Android dialer
  pre-filled with the developer's number via `ACTION_DIAL` + a `tel:` URI —
  this does not place the call automatically and requires no `CALL_PHONE`
  permission.
- The phone number lives in exactly one constant, easy to find and edit.
- Whether the dialog shows once ever, or every launch, is controlled by a
  single constant the developer can flip — not a user-facing setting (a
  settings-screen toggle is explicitly out of scope for this spec, per the
  user's "optionally on demand from settings later").
- The "has this been shown" state persists across app restarts via DataStore.
- Code lives somewhere obvious and dedicated — not scattered across existing
  files.

## Architecture

New package `com.nourtube.app.startup`, inside the existing `:app` module.
This is a single, self-contained, app-level concern with no cross-module
reuse — it does not warrant its own Gradle module.

```
app/src/main/kotlin/com/nourtube/app/startup/
  StartupMessageConfig.kt      the one file to edit: DEVELOPER_PHONE_NUMBER
                                and CURRENT_STARTUP_POLICY constants
  StartupMessagePolicy.kt      enum { ONCE, ALWAYS }
  StartupMessageViewModel.kt   @HiltViewModel; shouldShow: StateFlow<Boolean>; dismiss()
  StartupMessageDialog.kt      @Composable AlertDialog with the message + dial link
  StartupMessageModule.kt      Hilt: qualified DataStore<Preferences> provider + policy provider
```

**Why a qualified DataStore, not the existing one:** `:vip-impl` already
provides an unqualified `DataStore<Preferences>` binding (for VIP entitlement).
A second unqualified `DataStore<Preferences>` binding in `:app` would collide
with it at compile time — Dagger doesn't allow two unqualified bindings of the
same type in the same component. `StartupMessageModule` defines a Hilt
`@Qualifier` annotation (`@StartupPrefsDataStore`) and provides a *separate*
`DataStore<Preferences>` instance (a different file, `startup_prefs`) under
that qualifier. This keeps the two concerns (VIP entitlement vs. one-time
onboarding message) from sharing storage, which is correct — they have
nothing to do with each other and shouldn't be coupled by accident.

**Why no separate repository class:** the entire persisted state is one
boolean. Wrapping it in a repository interface/implementation pair (the
pattern used for VIP entitlement) would be abstraction with nothing to
abstract — `StartupMessageViewModel` reads/writes the qualified DataStore
directly.

**Testability of the policy constant:** `StartupMessageViewModel` takes
`policy: StartupMessagePolicy` as a constructor parameter (Hilt-injected from
`StartupMessageModule`, which reads `StartupMessageConfig.CURRENT_STARTUP_POLICY`)
rather than reading the top-level constant directly in its body. This keeps
the single edit-me constant as the real toggle, while letting a unit test
supply either policy value without touching global state.

## Data flow

1. `shouldShow: StateFlow<Boolean>` is computed as: `if (policy == ALWAYS) true
   else !hasBeenShownFlag`, where `hasBeenShownFlag` comes from the qualified
   DataStore.
2. `NourTubeApp.kt` collects `shouldShow` (via a small top-level
   `StartupMessageViewModel` instance, `hiltViewModel()`) and conditionally
   renders `StartupMessageDialog` on top of whatever screen/NavHost content is
   currently showing — not a separate nav destination, since that adds
   nav-graph plumbing for something transient and dismiss-once.
3. Tapping "Got it" **or** dismissing the dialog any other way (tapping
   outside it, pressing back — both route through Compose's
   `AlertDialog.onDismissRequest`) calls `dismiss()`, which always persists
   `hasBeenShownFlag = true` in the DataStore (harmless under `ALWAYS`, since
   `shouldShow` ignores that flag entirely under that policy) and closes the
   dialog. There's no "reject" path with different behavior — any dismissal
   counts as seen.
4. Tapping the contact link fires `Intent(Intent.ACTION_DIAL,
   Uri.parse("tel:$DEVELOPER_PHONE_NUMBER"))` via `context.startActivity(...)` —
   does not dismiss the dialog by itself; the user still taps "Got it"
   separately, or backs out.

## Error handling

None needed beyond what DataStore itself provides — a single boolean flag
with no remote dependency, no network, no user input to validate.

## Testing

- `StartupMessageViewModel` unit test (JVM, real `PreferenceDataStoreFactory`
  against a temp file, same pattern as `LocalEntitlementRepositoryTest`):
  `shouldShow` starts `true`; under `ONCE` policy, becomes `false` after
  `dismiss()`; under `ALWAYS` policy, stays `true` even after `dismiss()`.
- No Compose UI test for this spec (matches the scaffold's existing testing
  scope — UI composables are exercised manually, not via instrumented tests).

## Out of scope for this spec

- A settings-screen entry to re-trigger the dialog on demand (explicitly
  deferred by the user to a later "optionally" phase).
- Any VIP/ad-free interaction — this feature is unrelated to entitlements.
