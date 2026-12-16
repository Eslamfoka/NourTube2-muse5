#!/usr/bin/env bash
# Waits for the in-flight standalone `gradlew test` to release the Gradle lock, then runs the real
# pipeline. Chaining is safe rather than a shortcut: ship4.sh re-runs the full `test` task itself as
# gates 1 and 2, so a broken suite still stops the publish -- this only avoids two builds fighting
# over the same lock.
#
# Deliberately NOT killing the running build to start sooner: a killed Gradle run leaves an orphaned
# daemon holding the lock, and the next build then sits at zero executed tasks forever rather than
# failing (recorded in HANDOFF after it cost a previous session).
set -u
SCRATCH="/e/cloud/nourtube/scratchpad"
WAITLOG="$SCRATCH/wait_then_ship.out"

echo "waiting for standalone test to finish $(date '+%F %T')"
for _ in $(seq 1 240); do          # 240 x 15s = 60 min ceiling
    grep -q "^EXIT=" "$SCRATCH/test_v1116.out" 2>/dev/null && break
    sleep 15
done

if ! grep -q "^EXIT=" "$SCRATCH/test_v1116.out" 2>/dev/null; then
    echo "WAIT TIMEOUT: the standalone test never finished; NOT starting the pipeline."
    exit 9
fi

echo "standalone test finished $(date '+%F %T'): $(grep '^EXIT=' "$SCRATCH/test_v1116.out")"
grep -E "^BUILD" "$SCRATCH/test_v1116.out" || echo "(no BUILD line -- ship4.sh's own gates decide)"
echo "=== handing off to ship4.sh ==="
exec bash "$SCRATCH/ship4.sh"
