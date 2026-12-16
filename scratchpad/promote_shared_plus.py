# -*- coding: utf-8 -*-
"""Promote v1.11.4 (versionCode 69) to SHARED and PLUS.

The owner tested nothing on device and said to send it anyway ("i well test later becouse i go
sleep but send the update for shared and plus"). Their call, made after being told the risk.

Nothing is rebuilt: both APKs were uploaded to the v1.11.4 release during the personal publish, so
this is purely a min_version_code bump 67 -> 69 in the two configs.

The release notes are NOT re-typed here -- they are read back off the live update.json, so all three
configs carry byte-identical text and the Arabic cannot drift between flavours.

Never print the message: Windows cp1252 stdout dies on the Arabic/emoji.
"""
import base64
import json
import subprocess
import urllib.error
import urllib.request

REPO = "Eslamfoka/nourtubeapk"
TAG = "v1.11.4"
VERSION_CODE = 69

TARGETS = {
    "update-shared.json": "NourTubeV1-Shared-arm64-v8a.apk",
    "update-plus.json": "NourTubeV1-Plus-arm64-v8a.apk",
}


def token() -> str:
    out = subprocess.run(["git", "credential", "fill"], input="protocol=https\nhost=github.com\n\n",
                         capture_output=True, text=True, check=True).stdout
    for line in out.splitlines():
        if line.startswith("password="):
            return line.split("=", 1)[1]
    raise SystemExit("no github token")


TOKEN = token()


def api(path, method="GET", body=None, host="api.github.com"):
    hdrs = {"Authorization": f"Bearer {TOKEN}", "Accept": "application/vnd.github+json",
            "User-Agent": "nourtube-promote"}
    data = json.dumps(body).encode("utf-8") if body else None
    if data is not None:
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


# --- preflight -------------------------------------------------------------------------------
# Every download_url reads releases/LATEST/download/..., so "is the APK attached to v1.11.4" is the
# wrong question -- it has to be attached to whatever GitHub currently calls latest. Forcing users
# onto a config whose URL 404s would leave them unable to update from the phone at all.
status, latest = api(f"/repos/{REPO}/releases/latest")
if status != 200:
    raise SystemExit(f"cannot read latest release: {status}")
if latest["tag_name"] != TAG:
    raise SystemExit(f"latest release is {latest['tag_name']}, expected {TAG} -- refusing")
assets = {a["name"]: a for a in latest.get("assets", [])}
for cfg, asset in TARGETS.items():
    a = assets.get(asset)
    if not a or a.get("state") != "uploaded":
        raise SystemExit(f"{asset} missing/incomplete on the latest release -- refusing ({cfg})")
    print(f"preflight OK: {asset} {a['size']:,} bytes, state={a['state']}")

status, cur = api(f"/repos/{REPO}/contents/update.json")
if status != 200:
    raise SystemExit(f"cannot read update.json: {status}")
personal = json.loads(base64.b64decode(cur["content"]).decode("utf-8"))
if personal["min_version_code"] != VERSION_CODE:
    raise SystemExit(f"update.json is at {personal['min_version_code']}, expected {VERSION_CODE}")
MESSAGE = personal["message"]
print(f"preflight OK: personal is at {VERSION_CODE}; reusing its release notes ({len(MESSAGE)} chars)")

# --- promote ---------------------------------------------------------------------------------
for cfg, asset in TARGETS.items():
    payload = {
        "min_version_code": VERSION_CODE,
        "kill": False,
        "message": MESSAGE,
        "download_url": f"https://github.com/{REPO}/releases/latest/download/{asset}",
    }
    content = json.dumps(payload, ensure_ascii=False, indent=2).encode("utf-8")
    status, existing = api(f"/repos/{REPO}/contents/{cfg}")
    body = {"message": f"{cfg} -> min_version_code {VERSION_CODE} (promote v1.11.4)",
            "content": base64.b64encode(content).decode("ascii")}
    if status == 200 and isinstance(existing, dict):
        body["sha"] = existing["sha"]
    code, _ = api(f"/repos/{REPO}/contents/{cfg}", "PUT", body)
    print(f"put {cfg}: {code}")

# --- verify against the live raw files, not our own assumptions --------------------------------
print("--- live verification ---")
ok = True
for cfg in ["update.json"] + list(TARGETS):
    with urllib.request.urlopen(
            f"https://raw.githubusercontent.com/{REPO}/main/{cfg}") as r:
        d = json.loads(r.read().decode("utf-8"))
    good = d["min_version_code"] == VERSION_CODE and TAG.lstrip("v") not in ("",)
    ok = ok and d["min_version_code"] == VERSION_CODE
    print(f"  {cfg:20s} min_version_code={d['min_version_code']}  url={d['download_url'].rsplit('/', 1)[-1]}")
print("ALL THREE AT 69" if ok else "MISMATCH -- CHECK ABOVE")
