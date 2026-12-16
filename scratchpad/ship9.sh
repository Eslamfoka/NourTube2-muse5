#!/usr/bin/env bash
# v1.11.11 (versionCode 75) pipeline. Same four gates as ship2.sh, which shipped 69 cleanly.
#
# BASELINE is stamped at start rather than hard-coded: gate 3 asks "are these APKs from THIS build",
# and last round's literal epoch would silently pass yesterday's 69 APKs the moment it went stale.
set -u

SCRATCH="/e/cloud/nourtube/scratchpad"
LOG="$SCRATCH/build_v11111.log"
BEAT="$SCRATCH/pipeline.heartbeat"
BASELINE=$(date +%s)
EXPECT_VC=75
cd /e/cloud/nourtube || exit 3

# Liveness stamp: a log that stops growing is indistinguishable from a slow build, and that
# ambiguity once cost ~3.5 hours. Stale by >5 min = the pipeline is dead, not slow.
( while true; do date +%s > "$BEAT"; sleep 30; done ) &
BEAT_PID=$!
trap 'kill $BEAT_PID 2>/dev/null; rm -f "$BEAT"' EXIT

echo "PHASE=build start $(date '+%F %T')"
./gradlew.bat test assemblePersonalRelease assembleSharedRelease assemblePlusRelease \
    -x lintVitalPersonalRelease -x lintVitalSharedRelease -x lintVitalPlusRelease \
    --no-daemon --console=plain "-Pkotlin.compiler.execution.strategy=in-process" > "$LOG" 2>&1
echo "PHASE=build done exit=$? $(date '+%F %T')"

grep -q "^BUILD SUCCESSFUL" "$LOG" || {
    echo "GATE 1 FAILED: build not green -- not publishing."
    grep -E "FAILED|^\* What went wrong" -A 4 "$LOG" | head -40; exit 1
}
echo "gate 1 OK: BUILD SUCCESSFUL (full test suite included)"

python - <<'PY' || exit 2
import glob, re, io, sys
bad, total, files = [], 0, 0
for f in glob.glob('*/build/test-results/test*UnitTest/TEST-*.xml'):
    s = io.open(f, encoding='utf-8').read(4000)
    m = re.search(r'tests="(\d+)" skipped="(\d+)" failures="(\d+)" errors="(\d+)"', s)
    if not m: continue
    files += 1
    t, sk, fl, er = map(int, m.groups())
    total += t
    if fl or er: bad.append((f, fl, er))
if not total: print("GATE 2 FAILED: no test results"); sys.exit(2)
if bad: print("GATE 2 FAILED:", bad); sys.exit(2)
print(f"gate 2 OK: {total} tests across {files} classes, 0 failures, 0 errors")
PY

for f in app/build/outputs/apk/personal/release/NourTubeV1-Personal-arm64-v8a.apk \
         app/build/outputs/apk/shared/release/NourTubeV1-Shared-arm64-v8a.apk \
         app/build/outputs/apk/plus/release/NourTubeV1-Plus-arm64-v8a.apk; do
    [ -f "$f" ] || { echo "GATE 3 FAILED: missing $f"; exit 4; }
    [ "$(stat -c %Y "$f")" -gt "$BASELINE" ] || { echo "GATE 3 FAILED: $f predates this build"; exit 4; }
done
echo "gate 3 OK: all three APKs are from this build"

# The load-bearing gate. Publishing an APK whose versionCode is BELOW min_version_code makes every
# install re-download and reinstall it on every launch, forever, unfixable from the phone. A missing
# aapt2 fails the gate rather than skipping it.
AAPT=$(ls -d "$ANDROID_HOME"/build-tools/*/aapt2.exe 2>/dev/null | tail -1)
[ -n "$AAPT" ] || { echo "GATE 4 FAILED: no aapt2, cannot verify versionCode -- refusing"; exit 5; }
for f in app/build/outputs/apk/*/release/NourTubeV1-*-arm64-v8a.apk; do
    vc=$("$AAPT" dump badging "$f" 2>/dev/null | grep -o "versionCode='[0-9]*'" | head -1 | grep -o "[0-9]*")
    [ "$vc" = "$EXPECT_VC" ] || { echo "GATE 4 FAILED: $(basename "$f") versionCode '$vc', expected $EXPECT_VC"; exit 5; }
done
echo "gate 4 OK: all three APKs report versionCode $EXPECT_VC"

echo "PHASE=publish $(date '+%F %T')"
git add -A
git commit -F "$SCRATCH/commit_v11111.txt" || echo "(nothing to commit)"
git push origin master || { echo "PUSH FAILED -- stopping before publish"; exit 6; }
echo "pushed to Eslamfoka/nourtube"

python "$SCRATCH/publish_v11111.py"
echo "PUBLISH EXIT=$?"
echo "PHASE=complete $(date '+%F %T')"
