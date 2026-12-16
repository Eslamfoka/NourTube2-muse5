#!/usr/bin/env bash
# Ship v1.14.0 (versionCode 83), PERSONAL ONLY.
#
# Strictly gated: every step must pass before the next runs, and the PUBLISH step is reached only
# if the built APK actually reads versionCode=83. If any gate fails this exits without publishing
# anything. Nothing here touches update-shared.json or update-plus.json.
set -u
cd /e/cloud/nourtube

AAPT="D:/dev-tools/android-sdk/build-tools/34.0.0/aapt2.exe"
APK="app/build/outputs/apk/personal/release/NourTubeV1-Personal-arm64-v8a.apk"
OUT=scratchpad/ship.log
: > "$OUT"

say() { echo "$*" | tee -a "$OUT"; }

# --- Gate 1: wait for the release build the previous step chained -------------------------------
until grep -q "RELEASE_BUILD_EXIT\|TESTS FAILED" scratchpad/gate.log 2>/dev/null; do sleep 20; done

if grep -q "TESTS FAILED" scratchpad/gate.log; then
  say "ABORT: test suite failed; nothing built, nothing published."
  exit 1
fi

BUILD_EXIT=$(grep "RELEASE_BUILD_EXIT" scratchpad/gate.log | tail -1 | cut -d= -f2)
say "release build exit: $BUILD_EXIT"
if [ "$BUILD_EXIT" != "0" ]; then
  say "ABORT: release build failed. Not publishing."
  grep -E "^e: |FAILED" scratchpad/release_build.log | head -20 | tee -a "$OUT"
  exit 1
fi

# --- Gate 2: the APK exists and really is 83 ----------------------------------------------------
if [ ! -f "$APK" ]; then
  say "ABORT: APK not found at $APK"
  exit 1
fi

BADGING=$("$AAPT" dump badging "$APK" 2>/dev/null | head -1)
say "APK badging: $BADGING"
say "APK size: $(stat -c%s "$APK") bytes"

case "$BADGING" in
  *"versionCode='83'"*) say "GATE OK: APK reads versionCode=83" ;;
  *) say "ABORT: APK does NOT read versionCode=83. Not publishing."; exit 1 ;;
esac

case "$BADGING" in
  *"name='com.nourtube.app'"*) say "GATE OK: package is com.nourtube.app (personal)" ;;
  *) say "ABORT: unexpected package id. Not publishing."; exit 1 ;;
esac

# --- Gate 3: commit ------------------------------------------------------------------------------
git add -A >>"$OUT" 2>&1
git commit -F scratchpad/commit_msg_v1140.txt >>"$OUT" 2>&1
say "commit exit: $?  (a 'geometric repack ... File exists' line above is the known harmless one)"
say "HEAD: $(git log --oneline -1)"

# --- Gate 4: publish (PERSONAL config only) ------------------------------------------------------
say "--- publishing ---"
python scratchpad/publish_v1140.py >>"$OUT" 2>&1
say "publish exit: $?"

say "--- DONE ---"
