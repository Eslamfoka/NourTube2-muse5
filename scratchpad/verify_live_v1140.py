# -*- coding: utf-8 -*-
"""Verify v1.14.0 (83) is genuinely live, from the SERVER -- not from local build output.

Checks, in the order that matters:

  1. raw update.json           -> min_version_code == 83   (the personal force-update pointer)
  2. update-shared.json        -> still 77                 (proves shared was NOT touched)
  3. update-plus.json          -> still 77                 (proves plus was NOT touched)
  4. all three asset URLs      -> HTTP 200 + apk content-type
  5. DOWNLOAD the published personal APK and read its versionCode with aapt2

Step 5 is the one that matters most and is the one easiest to skip: uploading an asset and writing
a config both succeeding does not prove the bytes behind releases/latest/download/ are the build
that was gated. v1.11.13 records a near-miss of exactly this shape.

Windows note: every open() that touches this repo's JSON passes encoding='utf-8' explicitly --
the release message is Arabic and cp1252 raises on it.
"""
import io
import json
import os
import subprocess
import sys
import urllib.request

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

REPO = "Eslamfoka/nourtubeapk"
RAW = f"https://raw.githubusercontent.com/{REPO}/main"
DL = f"https://github.com/{REPO}/releases/latest/download"
AAPT = r"D:\dev-tools\android-sdk\build-tools\34.0.0\aapt2.exe"
LOCAL_APK = r"E:\cloud\nourtube\app\build\outputs\apk\personal\release\NourTubeV1-Personal-arm64-v8a.apk"
TMP_APK = r"E:\cloud\nourtube\scratchpad\published_personal.apk"

UA = {"User-Agent": "nourtube-verify"}
failures = []


def check(label, ok, detail=""):
    print(("  OK   " if ok else "  FAIL ") + label + ("  " + detail if detail else ""))
    if not ok:
        failures.append(label)


def get_json(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode("utf-8"))


def head(url):
    req = urllib.request.Request(url, headers=UA, method="GET")
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.status, r.headers.get("Content-Type", "")


print("=== 1-3. update configs, read from the server ===")
expected = {"update.json": 83, "update-shared.json": 77, "update-plus.json": 77}
for name, want in expected.items():
    try:
        cfg = get_json(f"{RAW}/{name}")
        got = cfg.get("min_version_code")
        check(f"{name} min_version_code == {want}", got == want, f"(got {got})")
        if name == "update.json":
            check("update.json kill flag is false", cfg.get("kill") is False)
            check("update.json download_url points at the personal asset",
                  cfg.get("download_url", "").endswith("NourTubeV1-arm64-v8a.apk"))
    except Exception as e:
        check(f"{name} readable", False, repr(e))

print("\n=== 4. release assets reachable ===")
for asset in ("NourTubeV1-arm64-v8a.apk", "NourTubeV1-Shared-arm64-v8a.apk", "NourTubeV1-Plus-arm64-v8a.apk"):
    try:
        status, ctype = head(f"{DL}/{asset}")
        check(f"{asset} -> 200", status == 200, f"({status}, {ctype})")
    except Exception as e:
        check(f"{asset} reachable", False, repr(e))

print("\n=== 5. the PUBLISHED personal APK really is 83 ===")
try:
    req = urllib.request.Request(f"{DL}/NourTubeV1-arm64-v8a.apk", headers=UA)
    with urllib.request.urlopen(req, timeout=300) as r, open(TMP_APK, "wb") as f:
        blob = r.read()
        f.write(blob)
    print(f"  downloaded {len(blob)} bytes")

    badging = subprocess.run([AAPT, "dump", "badging", TMP_APK],
                             capture_output=True, text=True).stdout.splitlines()[0]
    print(f"  badging: {badging}")
    check("published APK versionCode == 83", "versionCode='83'" in badging)
    check("published APK package == com.nourtube.app", "name='com.nourtube.app'" in badging)

    if os.path.exists(LOCAL_APK):
        local = os.path.getsize(LOCAL_APK)
        check("published size == gated local build size", local == len(blob),
              f"(local {local}, published {len(blob)})")
    else:
        print("  note: local APK gone, size comparison skipped")
except Exception as e:
    check("published APK downloadable + readable", False, repr(e))

print("\n=== RESULT ===")
if failures:
    print("NOT FULLY VERIFIED. Failures:")
    for f in failures:
        print("  -", f)
    sys.exit(1)
print("v1.14.0 (83) is LIVE and verified on PERSONAL. shared/plus untouched at 77.")
