# -*- coding: utf-8 -*-
"""Promote v1.11.13 (versionCode 77) to SHARED and PLUS -- owner approved 2026-08-17.

Unlike scratchpad/promote_shared_plus.py (which was a pure config bump, because the APKs it pointed
at were already the right build), this round REBUILDS both flavours: the shared/plus assets on the
v1.11.13 release were the unchanged v1.11.12 binaries, attached only so releases/latest/download/...
kept resolving while those two tracks were held at 69. Forcing users onto 77 while the asset behind
the URL is 76 would hand them an APK the update gate immediately rejects again -- a permanent
update loop. So the assets are replaced first, then the configs are bumped.

Shared and plus have been held at 69 since v1.11.4, so their release notes cover 69 -> 77, not just
this round. That is why they are NOT read back off update.json the way the older script did.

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
TAG = "v1.11.13"
VERSION_CODE = 77

# config file -> (asset name, freshly built APK to upload)
TARGETS = {
    "update-shared.json": (
        "NourTubeV1-Shared-arm64-v8a.apk",
        r"E:\cloud\nourtube\app\build\outputs\apk\shared\release\NourTubeV1-Shared-arm64-v8a.apk",
    ),
    "update-plus.json": (
        "NourTubeV1-Plus-arm64-v8a.apk",
        r"E:\cloud\nourtube\app\build\outputs\apk\plus\release\NourTubeV1-Plus-arm64-v8a.apk",
    ),
}

from message_shared_plus_77 import MESSAGE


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
            "User-Agent": "nourtube-promote"}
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


# --- preflight ---------------------------------------------------------------------------------
for cfg, (asset, src) in TARGETS.items():
    if not os.path.exists(src):
        raise SystemExit(f"missing built APK for {cfg}: {src}")

status, latest = api(f"/repos/{REPO}/releases/latest")
if status != 200:
    raise SystemExit(f"cannot read latest release: {status}")
if latest["tag_name"] != TAG:
    raise SystemExit(f"latest release is {latest['tag_name']}, expected {TAG} -- refusing")
print(f"preflight OK: latest release is {TAG}")
release_id = latest["id"]

# --- replace the stale assets with the freshly built ones --------------------------------------
for cfg, (asset, src) in TARGETS.items():
    for a in latest.get("assets", []):
        if a["name"] == asset:
            print(f"delete stale {asset} ({a['size']:,} bytes):",
                  api(f"/repos/{REPO}/releases/assets/{a['id']}", "DELETE")[0])
    with open(src, "rb") as f:
        blob = f.read()
    status, _ = api(f"/repos/{REPO}/releases/{release_id}/assets?name={asset}", "POST",
                    raw=blob, headers={"Content-Type": "application/vnd.android.package-archive"},
                    host="uploads.github.com")
    print(f"upload {asset} ({len(blob):,} bytes): {status}")

# --- bump the two configs ----------------------------------------------------------------------
for cfg, (asset, _src) in TARGETS.items():
    payload = {
        "min_version_code": VERSION_CODE,
        "kill": False,
        "message": MESSAGE,
        "download_url": f"https://github.com/{REPO}/releases/latest/download/{asset}",
    }
    content = json.dumps(payload, ensure_ascii=False, indent=2).encode("utf-8")
    status, existing = api(f"/repos/{REPO}/contents/{cfg}")
    body = {"message": f"{cfg} -> min_version_code {VERSION_CODE} (promote {TAG})",
            "content": base64.b64encode(content).decode("ascii")}
    if status == 200 and isinstance(existing, dict):
        body["sha"] = existing["sha"]
    print(f"put {cfg}:", api(f"/repos/{REPO}/contents/{cfg}", "PUT", body)[0])

# --- verify against the live raw files, not our own assumptions --------------------------------
print("--- live verification ---")
ok = True
for cfg in ["update.json"] + list(TARGETS):
    with urllib.request.urlopen(f"https://raw.githubusercontent.com/{REPO}/main/{cfg}") as r:
        d = json.loads(r.read().decode("utf-8"))
    ok = ok and d["min_version_code"] == VERSION_CODE
    print(f"  {cfg:20s} min_version_code={d['min_version_code']}  url={d['download_url'].rsplit('/', 1)[-1]}")
print("ALL THREE AT 77" if ok else "MISMATCH -- CHECK ABOVE")
