# -*- coding: utf-8 -*-
"""Publish NourTube v1.15.1 (versionCode 85) -- PERSONAL ONLY; shared + plus stay at 84.

Same shape as publish_v1140.py, and the same rule that keeps other people's installs working:

  Every update config points at `releases/latest/download/<asset>`, so the NEWEST release must
  carry a shared and a plus asset too, or those two flavours' download URLs 404 the moment anyone
  on them taps update. The shared/plus assets attached here are the UNCHANGED v1.15.0 (84)
  binaries from scratchpad/keep_v1150 -- not rebuilt -- and their configs are deliberately NOT
  touched, so nobody on shared or plus is prompted at all.

  NOTE the difference from last round: shared and plus are LIVE AT 84 now (they were promoted on
  2026-08-21), so the assets kept aside are the 84 ones, not 77. Re-attaching 77 here would push
  every shared/plus user BACKWARDS the next time they tapped update.
  Verified before upload: both read versionCode='84' via aapt2.

Never print MESSAGE: Windows cp1252 stdout dies on the Arabic/emoji.
"""
import base64
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

REPO = "Eslamfoka/nourtubeapk"
TAG = "v1.15.1"
VERSION_CODE = 85

KEEP = r"E:\cloud\nourtube\scratchpad\keep_v1150"

APKS = {
    # REBUILT this round.
    "personal": (r"E:\cloud\nourtube\app\build\outputs\apk\personal\release\NourTubeV1-Personal-arm64-v8a.apk",
                 "NourTubeV1-arm64-v8a.apk"),
    # UNCHANGED v1.15.0 (84) binaries, re-attached only so releases/latest/download/... keeps
    # resolving for shared/plus, whose configs deliberately stay at 84 this round.
    "shared": (os.path.join(KEEP, "NourTubeV1-Shared-arm64-v8a.apk"), "NourTubeV1-Shared-arm64-v8a.apk"),
    "plus": (os.path.join(KEEP, "NourTubeV1-Plus-arm64-v8a.apk"), "NourTubeV1-Plus-arm64-v8a.apk"),
}

from message_v1151 import MESSAGE

RELEASE_BODY = """NourTube v1.15.1 (versionCode 85) - forced for PERSONAL.

Live TV fullscreen fix.

A live channel played in the Live screen's mini preview but span forever on a black screen in
fullscreen; going back played it fine again. Cause: `:http-reconnect` and `:http-continuous`,
added in v1.11.6 to stop Xtream VOD ending mid-scene, were applied unconditionally - including to
live streams, which have no end and no range support, so the initial open never completed.

- `iptvMediaOptions(isLiveChannel)` now owns the live/VOD split, with regression tests that were
  confirmed to FAIL against the old behaviour before the fix went in.
- The mini preview and Multi-Screen cells (the two players that were never affected) now use the
  same definition instead of a third and fourth copy of it.
- VOD keeps the reconnection behaviour unchanged.
- A null stream URL used to return BEFORE the stall watchdog was armed, leaving an endless spinner
  with no timeout and no error at all. It now times out and explains itself.
- The stall message uses the app-wide NetworkFailure vocabulary instead of always guessing
  "the channel may be offline".

The shared and plus assets are the UNCHANGED v1.15.0 (84) binaries, attached only so
releases/latest/download/... keeps resolving; their update configs stay at 84.
"""




def token() -> str:
    out = subprocess.run(["git", "credential", "fill"], input="protocol=https\nhost=github.com\n\n",
                         capture_output=True, text=True, check=True).stdout
    for line in out.splitlines():
        if line.startswith("password="):
            return line.split("=", 1)[1]
    raise SystemExit("no github token")


TOKEN = token()


def api(path, method="GET", body=None, headers=None, raw=None, host="api.github.com"):
    hdrs = {"Authorization": f"Bearer {TOKEN}", "Accept": "application/vnd.github+json",
            "User-Agent": "nourtube-publish"}
    hdrs.update(headers or {})
    data = raw if raw is not None else (json.dumps(body).encode("utf-8") if body else None)
    if data is not None and "Content-Type" not in hdrs:
        hdrs["Content-Type"] = "application/json"
    req = urllib.request.Request(f"https://{host}{path}", data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(req) as r:
            payload = r.read()
            return r.status, (json.loads(payload) if payload else None)
    except urllib.error.HTTPError as e:
        payload = e.read()
        try:
            return e.code, json.loads(payload)
        except Exception:
            return e.code, payload.decode("utf-8", "replace")


# Refuse to publish a partial release: every config points at releases/latest/download/..., so a
# release missing one flavour's APK 404s that flavour's update for everyone on it.
missing = [name for name, (src, _) in APKS.items() if not os.path.exists(src)]
if missing:
    raise SystemExit(f"missing APKs, refusing to publish: {missing}")

status, rel = api(f"/repos/{REPO}/releases/tags/{TAG}")
if status == 404:
    status, rel = api(f"/repos/{REPO}/releases", "POST",
                      {"tag_name": TAG, "name": TAG,
                       "body": RELEASE_BODY,
                       "draft": False, "prerelease": False})
    print("create release:", status)
else:
    print("reusing release:", status)
release_id = rel["id"]

for name, (src, asset_name) in APKS.items():
    for asset in rel.get("assets", []):
        if asset["name"] == asset_name:
            print("delete old", asset_name, api(f"/repos/{REPO}/releases/assets/{asset['id']}", "DELETE")[0])
    with open(src, "rb") as f:
        blob = f.read()
    status, _ = api(f"/repos/{REPO}/releases/{release_id}/assets?name={asset_name}", "POST",
                    raw=blob, headers={"Content-Type": "application/vnd.android.package-archive"},
                    host="uploads.github.com")
    print(f"upload {asset_name} ({len(blob)} bytes):", status)


def put_config(config_name, message, asset_name, local_copy=None, attempts=8):
    """Writes the config, RETRYING: GitHub answered 503 five times running on the v1.12.0 publish.
    Without this the APK uploads and the pointer silently stays on the old build."""
    payload = {
        "min_version_code": VERSION_CODE,
        "kill": False,
        "message": message,
        "download_url": f"https://github.com/{REPO}/releases/latest/download/{asset_name}",
    }
    content = json.dumps(payload, ensure_ascii=False, indent=2).encode("utf-8")
    body = {"message": f"{config_name} -> min_version_code {VERSION_CODE}",
            "content": base64.b64encode(content).decode("ascii")}
    code = None
    for attempt in range(1, attempts + 1):
        status, cur = api(f"/repos/{REPO}/contents/{config_name}")
        if status == 200 and isinstance(cur, dict):
            body["sha"] = cur["sha"]
        code = api(f"/repos/{REPO}/contents/{config_name}", "PUT", body)[0]
        print(f"put {config_name} attempt {attempt}: {code}")
        if code in (200, 201):
            break
        import time as _t
        _t.sleep(5 * attempt)
    if code not in (200, 201):
        raise SystemExit(f"FAILED to write {config_name} after {attempts} attempts -- update NOT live")
    if local_copy:
        with open(local_copy, "wb") as f:
            f.write(content + b"\n")


# PERSONAL ONLY. Both other configs are LIVE at 84 and are deliberately NOT touched.
put_config("update.json", MESSAGE, "NourTubeV1-arm64-v8a.apk", r"E:\cloud\nourtube\update.json")

print("update-shared.json: NOT bumped, stays at 84 (personal-only round)")
print("update-plus.json:   NOT bumped, stays at 84 (personal-only round)")
