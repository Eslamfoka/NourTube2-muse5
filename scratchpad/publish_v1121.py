# -*- coding: utf-8 -*-
"""Publish NourTube v1.12.1 (versionCode 81) -- PERSONAL ONLY; shared + plus stay at 77.

Copy of publish_v11112.py with TAG/VERSION_CODE/MESSAGE changed, and ONE structural difference
that this round required:

  This round built the PERSONAL variant only, on the owner's explicit instruction. But every
  update config points at `releases/latest/download/<asset>`, so the newest release must still
  carry a shared and a plus asset or those two flavours' download URLs 404 the moment anyone on
  them updates. The shared/plus assets attached here are the UNCHANGED v1.11.12 binaries -- not
  rebuilt, not modified, and their configs stay at 69, so nobody on shared or plus is prompted.
  Rebuilding them is what was forbidden; leaving the release incomplete would have broken them.

Never print MESSAGE: Windows cp1252 stdout dies on the Arabic/emoji.
"""
import base64
import json
import os
import subprocess
import urllib.error
import urllib.request
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

REPO = "Eslamfoka/nourtubeapk"
TAG = "v1.12.1"
VERSION_CODE = 81

KEEP = r"C:\Users\ISLAM\AppData\Local\Temp\claude\E--cloud-nourtube\17a86002-ff22-41d8-94e6-e96f2d871b57\scratchpad\keep_v11113"

APKS = {
    # REBUILT this round.
    "personal": (r"E:\cloud\nourtube\app\build\outputs\apk\personal\release\NourTubeV1-Personal-arm64-v8a.apk",
                 "NourTubeV1-arm64-v8a.apk"),
    # UNCHANGED v1.11.13 (77) binaries, re-attached only so releases/latest/download/... keeps
    # resolving for shared/plus, whose configs deliberately stay at 77 this round.
    "shared": (os.path.join(KEEP, "NourTubeV1-Shared-arm64-v8a.apk"), "NourTubeV1-Shared-arm64-v8a.apk"),
    "plus": (os.path.join(KEEP, "NourTubeV1-Plus-arm64-v8a.apk"), "NourTubeV1-Plus-arm64-v8a.apk"),
}

from message_v1121 import MESSAGE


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
                       "body": f"NourTube {TAG} (versionCode {VERSION_CODE}) - forced for PERSONAL. "
                               f"The shared and plus assets are the UNCHANGED v1.11.12 binaries, "
                               f"attached only so releases/latest/download/... keeps resolving; "
                               f"their update configs stay at 77 this round.",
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
    status, cur = api(f"/repos/{REPO}/contents/{config_name}")
    body = {"message": f"{config_name} -> min_version_code {VERSION_CODE}",
            "content": base64.b64encode(content).decode("ascii")}
    if status == 200 and isinstance(cur, dict):
        body["sha"] = cur["sha"]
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


# PERSONAL ONLY, per the standing test-first rule AND this round's explicit instruction. Both other
# configs are LIVE at 69 and are deliberately NOT touched.
put_config("update.json", MESSAGE, "NourTubeV1-arm64-v8a.apk", r"E:\cloud\nourtube\update.json")

print("update-shared.json: NOT bumped, stays at 77 (personal-only round)")
print("update-plus.json:   NOT bumped, stays at 77 (personal-only round)")
