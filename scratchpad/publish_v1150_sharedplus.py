# -*- coding: utf-8 -*-
"""Promote SHARED and PLUS to v1.15.0 (versionCode 84), at the owner's explicit request.

This is the second half of the v1.15.0 round. Personal went live at 84 first and was verified from
the server; the owner then asked for shared and plus to get the same update.

What makes this run different from publish_v1150.py:

  * The shared/plus assets on the v1.15.0 release are currently the UNCHANGED v1.11.13 (77)
    binaries, attached only so `releases/latest/download/...` kept resolving while their configs
    stayed at 77. This run REPLACES them with freshly built 84 binaries and THEN writes their
    configs. Order matters for exactly the same reason it did for personal: the config points at
    `releases/latest/download/<asset>`, so writing 84 while a 77 binary sits behind that URL would
    force every install to download 77, install it, still be below 84, and block again -- a loop
    with no way out from inside the app.
  * Their release notes are NOT personal's text. Shared and plus are coming from 77, not 83, so
    this single update also carries v1.12.0/v1.12.1/v1.13.0/v1.14.0. See message_v1150_sharedplus.
  * update.json (personal) is NOT touched here. It is already live at 84 and correct.

Never print the MESSAGEs: Windows cp1252 stdout dies on the Arabic/emoji.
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
TAG = "v1.15.0"
VERSION_CODE = 84

APKS = {
    "shared": (r"E:\cloud\nourtube\app\build\outputs\apk\shared\release\NourTubeV1-Shared-arm64-v8a.apk",
               "NourTubeV1-Shared-arm64-v8a.apk"),
    "plus": (r"E:\cloud\nourtube\app\build\outputs\apk\plus\release\NourTubeV1-Plus-arm64-v8a.apk",
             "NourTubeV1-Plus-arm64-v8a.apk"),
}

from message_v1150_sharedplus import SHARED_MESSAGE, PLUS_MESSAGE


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


missing = [name for name, (src, _) in APKS.items() if not os.path.exists(src)]
if missing:
    raise SystemExit(f"missing APKs, refusing to publish: {missing}")

# Independent gate: refuse to upload anything that is not actually 84. The whole hazard of this
# round is a config pointing at a stale binary, so the binary is checked here too, not only in the
# shell wrapper that calls this.
AAPT = r"D:\dev-tools\android-sdk\build-tools\36.0.0\aapt2.exe"
EXPECTED_PKG = {"shared": "com.nourtube.app.shared", "plus": "com.nourtube.app.plus"}
for name, (src, _) in APKS.items():
    badging = subprocess.run([AAPT, "dump", "badging", src], capture_output=True, text=True).stdout.splitlines()[0]
    if f"versionCode='{VERSION_CODE}'" not in badging:
        raise SystemExit(f"{name}: APK is NOT versionCode {VERSION_CODE} -- refusing.\n  {badging}")
    if f"name='{EXPECTED_PKG[name]}'" not in badging:
        raise SystemExit(f"{name}: wrong package -- refusing.\n  {badging}")
    print(f"gate ok  {name}: {badging.strip()}")

status, rel = api(f"/repos/{REPO}/releases/tags/{TAG}")
if status != 200:
    raise SystemExit(f"release {TAG} not found ({status}) -- personal must be published first")
release_id = rel["id"]
print("reusing release:", TAG, release_id)

# 1. Replace the 77 binaries with the 84 ones, BEFORE any config is written.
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
    if status not in (200, 201):
        raise SystemExit(f"upload of {asset_name} failed ({status}) -- NOT writing its config")

# 2. Only now the configs.
def put_config(config_name, message, asset_name, local_copy=None, attempts=8):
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


put_config("update-shared.json", SHARED_MESSAGE, "NourTubeV1-Shared-arm64-v8a.apk")
put_config("update-plus.json", PLUS_MESSAGE, "NourTubeV1-Plus-arm64-v8a.apk")

print("update.json (personal): NOT touched -- already live at 84")
