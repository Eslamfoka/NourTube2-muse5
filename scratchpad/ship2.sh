#!/usr/bin/env bash
# v1.11.4 pipeline, attempt 2. The first attempt was killed mid-flight at 00:31 with no verdict
# written, which is why this one stamps a heartbeat file: a log that simply stops growing is
# indistinguishable from a slow build, and that ambiguity cost ~3.5 hours of apparent "progress".
#
# Gate 0 (the flaky StartupMessageViewModelTest) is NOT repeated in isolation: it passed 3/3 with the
# fixture fix before the kill, and the full `gradlew test` below runs that class once per variant --
# six more observations, on the exact variants that matter, rather than five reruns of one.
set -u

SCRATCH="/e/cloud/nourtube/scratchpad"
LOG="$SCRATCH/build3_v1114.log"
BEAT="$SCRATCH/pipeline.heartbeat"
BASELINE=1786000000
cd /e/cloud/nourtube || exit 3

# Liveness stamp: refreshed every 30s for as long as this script is alive. The watcher treats a stamp
# older than a few minutes as "the pipeline died", instead of waiting forever on a dead process.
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
    [ "$(stat -c %Y "$f")" -gt "$BASELINE" ] || { echo "GATE 3 FAILED: $f is stale"; exit 4; }
done
echo "gate 3 OK: all three APKs are from this build"

AAPT=$(ls -d "$ANDROID_HOME"/build-tools/*/aapt2.exe 2>/dev/null | tail -1)
[ -n "$AAPT" ] || { echo "GATE 4 FAILED: no aapt2, cannot verify versionCode -- refusing"; exit 5; }
for f in app/build/outputs/apk/*/release/NourTubeV1-*-arm64-v8a.apk; do
    vc=$("$AAPT" dump badging "$f" 2>/dev/null | grep -o "versionCode='[0-9]*'" | head -1 | grep -o "[0-9]*")
    [ "$vc" = "69" ] || { echo "GATE 4 FAILED: $(basename "$f") versionCode '$vc', expected 69"; exit 5; }
done
echo "gate 4 OK: all three APKs report versionCode 69"

echo "PHASE=publish $(date '+%F %T')"
git add -A
git commit -F "$SCRATCH/commit_v1114.txt" || echo "(nothing to commit)"
git push origin master || { echo "PUSH FAILED -- stopping before publish"; exit 6; }
echo "pushed to Eslamfoka/nourtube"

python "$SCRATCH/publish_v1114.py"
echo "PUBLISH EXIT=$?"
echo "PHASE=complete $(date '+%F %T')"
