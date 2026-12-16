# -*- coding: utf-8 -*-
"""Publish NourTube v1.11.8 (versionCode 72) -- PERSONAL forced, shared + plus held at 69.

Copy of publish_v1117.py with TAG/VERSION_CODE/MESSAGE changed. Standing test-first rule (HANDOFF):
the owner's own build is forced first; shared and plus are promoted only when they say so. All three
APKs ride the release regardless, because every download_url reads releases/latest/download/... --
a release missing one flavour's APK would 404 that flavour's update the moment it IS promoted.

Never print MESSAGE: Windows cp1252 stdout dies on the Arabic/emoji.
"""
import base64
import json
import os
import subprocess
import urllib.error
import urllib.request

REPO = "Eslamfoka/nourtubeapk"
TAG = "v1.11.8"
VERSION_CODE = 72

APKS = {
    "personal": (r"E:\cloud\nourtube\app\build\outputs\apk\personal\release\NourTubeV1-Personal-arm64-v8a.apk",
                 "NourTubeV1-arm64-v8a.apk"),
    "shared": (r"E:\cloud\nourtube\app\build\outputs\apk\shared\release\NourTubeV1-Shared-arm64-v8a.apk",
               "NourTubeV1-Shared-arm64-v8a.apk"),
    "plus": (r"E:\cloud\nourtube\app\build\outputs\apk\plus\release\NourTubeV1-Plus-arm64-v8a.apk",
             "NourTubeV1-Plus-arm64-v8a.apk"),
}

MESSAGE = (
    "\U0001F4FA \u062a\u062d\u062f\u064a\u062b \u0643\u0628\u064a\u0631: \u0627\u0644\u0627\u0634\u062a\u0631\u0627\u0643\u0627\u062a + \u0642\u0633\u0645 \u0627\u0644\u0631\u0648\u0627\u0628\u0637\n\n"
    "\u2022 \u0631\u062a\u0651\u0628 \u0642\u0646\u0648\u0627\u062a\u0643 \u0628\u0646\u0641\u0633\u0643: \u0627\u0636\u063a\u0637 \u0645\u0637\u0648\u0644\u0627\u064b \u0648\u0627\u0633\u062d\u0628 \u0623\u0648 \u0627\u0633\u062a\u062e\u062f\u0645 \u0627\u0644\u0623\u0633\u0647\u0645. \u0627\u0644\u062a\u0631\u062a\u064a\u0628 \u064a\u064f\u062d\u0641\u0638 \u062a\u0644\u0642\u0627\u0626\u064a\u0627\u064b \u0648\u064a\u064f\u0633\u062a\u062e\u062f\u0645 \u0641\u064a \u0627\u0644\u0631\u0626\u064a\u0633\u064a\u0629 \u0648\u0627\u0644\u0627\u0634\u062a\u0631\u0627\u0643\u0627\u062a.\n"
    "\u2022 \u0643\u0644 \u0641\u064a\u062f\u064a\u0648 \u0646\u064f\u0634\u0631 \u062e\u0644\u0627\u0644 \u0622\u062e\u0631 48 \u0633\u0627\u0639\u0629 \u2014 \u0628\u062f\u0648\u0646 \u062d\u062f \u0623\u0642\u0635\u0649. \u0642\u0628\u0644 \u0627\u0644\u064a\u0648\u0645 \u0643\u0627\u0646 \u0627\u0644\u062a\u0637\u0628\u064a\u0642 \u064a\u0639\u0631\u0636 3 \u0641\u0642\u0637 \u0645\u0646 \u0643\u0644 \u0642\u0646\u0627\u0629 \u060c \u0648\u064a\u062a\u0648\u0642\u0641 \u0639\u0646\u062f 50.\n"
    "\u2022 \u0634\u0627\u0631\u0629 \u062c\u062f\u064a\u062f / \u063a\u064a\u0631 \u0645\u0634\u0627\u0647\u064e\u062f\u060c \u0648\u0639\u0646\u062f \u0645\u0634\u0627\u0647\u062f\u062a\u0643 \u0627\u0644\u0641\u0639\u0644\u064a\u0629 \u064a\u0646\u062a\u0642\u0644 \u0627\u0644\u0641\u064a\u062f\u064a\u0648 \u0625\u0644\u0649 \u0642\u0627\u0626\u0645\u0629 (\u0645\u0634\u0627\u0647\u064e\u062f) \u0641\u064a \u0627\u0644\u0645\u0643\u062a\u0628\u0629. \u0644\u0627 \u064a\u064f\u062d\u0630\u0641 \u0634\u064a\u0621.\n"
    "\u2022 \u0641\u064a\u0644\u0645 \u0637\u0648\u064a\u0644 \u0644\u0627 \u064a\u064f\u062d\u0633\u0628 \u0645\u0634\u0627\u0647\u064e\u062f\u0627\u064b \u0628\u0639\u062f \u062f\u0642\u064a\u0642\u062a\u064a\u0646: \u0641\u0648\u0642 10 \u062f\u0642\u0627\u0626\u0642 \u064a\u062d\u062a\u0627\u062c 60%.\n"
    "\u2022 \u0627\u0644\u0642\u0627\u0626\u0645\u0629 \u062a\u0641\u062a\u062d \u0641\u0648\u0631\u0627\u064b \u0645\u0646 \u0627\u0644\u0630\u0627\u0643\u0631\u0629 \u0648\u062a\u062a\u062d\u062f\u0651\u062b \u0641\u064a \u0627\u0644\u062e\u0644\u0641\u064a\u0629 \u0641\u0642\u0637 \u0625\u0630\u0627 \u0645\u0631\u0651 \u0648\u0642\u062a \u2014 \u0644\u0623\u0646 \u062a\u062d\u062f\u064a\u062b 20 \u0642\u0646\u0627\u0629 \u0641\u064a \u0643\u0644 \u0645\u0631\u0629 \u0647\u0648 \u0645\u0627 \u0643\u0627\u0646 \u064a\u062c\u0639\u0644 \u0627\u0644\u062a\u0637\u0628\u064a\u0642 \u062b\u0642\u064a\u0644\u0627\u064b.\n\n"
    "\U0001F517 \u0642\u0633\u0645 \u062c\u062f\u064a\u062f: \u0627\u0644\u0631\u0648\u0627\u0628\u0637 \u0648\u0627\u0644\u0645\u0634\u0627\u0631\u064e\u0643\n\n"
    "\u2022 \u0627\u0644\u0635\u0642 \u0631\u0627\u0628\u0637 \u062a\u064a\u0643 \u062a\u0648\u0643 \u0623\u0648 \u0641\u064a\u0633\u0628\u0648\u0643 \u0623\u0648 \u0625\u0646\u0633\u062a\u062c\u0631\u0627\u0645 \u0623\u0648 \u0623\u064a \u0645\u0648\u0642\u0639 \u0639\u0627\u0645\u060c \u0623\u0648 \u0627\u0636\u063a\u0637 \u0645\u0634\u0627\u0631\u0643\u0629 \u0641\u064a \u062a\u0637\u0628\u064a\u0642 \u0622\u062e\u0631 \u0648\u0627\u062e\u062a\u0631 NourTube.\n"
    "\u2022 \u0643\u0644 \u0634\u064a\u0621 \u064a\u064f\u0634\u063a\u0651\u0644 \u0628\u0640 \u0645\u0634\u063a\u0651\u0644 NourTube \u0646\u0641\u0633\u0647 \u2014 \u0646\u0641\u0633 \u0627\u0644\u062a\u0635\u0645\u064a\u0645\u060c \u0627\u0644\u0625\u064a\u0645\u0627\u0621\u0627\u062a\u060c \u0645\u062a\u0627\u0628\u0639\u0629 \u0645\u0646 \u062d\u064a\u062b \u062a\u0648\u0642\u0641\u062a\u060c \u0627\u0644\u062a\u0634\u063a\u064a\u0644 \u0641\u064a \u0627\u0644\u062e\u0644\u0641\u064a\u0629\u060c \u0627\u0644\u0646\u0627\u0641\u0630\u0629 \u0627\u0644\u0639\u0627\u0626\u0645\u0629\u060c \u0627\u0644\u0633\u0631\u0639\u0629 \u0648\u0627\u0644\u062a\u0631\u062c\u0645\u0629.\n"
    "\u2022 \u0642\u0627\u0626\u0645\u0629 \u062a\u0634\u063a\u064a\u0644 \u0648\u0627\u062d\u062f\u0629 \u062a\u062c\u0645\u0639 \u064a\u0648\u062a\u064a\u0648\u0628 \u0648\u062a\u064a\u0643 \u062a\u0648\u0643 \u0648\u0627\u0644\u0631\u0648\u0627\u0628\u0637\u060c \u0645\u0639 \u062e\u0644\u0637 \u0648\u062a\u0643\u0631\u0627\u0631 \u0648\u0627\u0644\u0633\u0627\u0628\u0642.\n"
    "\u2022 \u062d\u0627\u0644\u0627\u062a \u0648\u0627\u062a\u0633\u0627\u0628 \u0627\u0644\u0645\u062d\u0641\u0648\u0638\u0629 \u0639\u0644\u0649 \u062c\u0647\u0627\u0632\u0643 \u062a\u0638\u0647\u0631 \u0647\u0646\u0627 \u0623\u064a\u0636\u0627\u064b.\n\n"
    "\u0645\u0644\u0627\u062d\u0638\u0629: \u0627\u0644\u0645\u062d\u062a\u0648\u0649 \u0627\u0644\u062e\u0627\u0635 \u0623\u0648 \u0627\u0644\u0630\u064a \u064a\u062a\u0637\u0644\u0628 \u062a\u0633\u062c\u064a\u0644 \u062f\u062e\u0648\u0644 \u0644\u0627 \u064a\u0645\u0643\u0646 \u0641\u062a\u062d\u0647\u060c \u0648\u0647\u0630\u0627 \u0645\u0642\u0635\u0648\u062f.\n\n"
    "---\n\n"
    "\U0001F4FA Big update: subscriptions + a new Links section\n\n"
    "\u2022 Put your channels in your own order \u2014 long-press and drag, or use the arrows. It saves "
    "itself and is used on both Home and Subscriptions.\n"
    "\u2022 Every video your channels posted in the last 48 hours, with no maximum. The app used to "
    "show only 3 per channel and stop at 50 overall.\n"
    "\u2022 NEW / UNWATCHED badges, and once you've actually watched something it moves to a Watched "
    "list in your Library. Nothing is deleted.\n"
    "\u2022 A long film is no longer called 'watched' two minutes in: over 10 minutes it needs 60%.\n"
    "\u2022 The page opens instantly from what it already has and only refreshes in the background "
    "when it's actually out of date \u2014 refreshing 20 channels every single time is part of why the "
    "app felt heavy.\n\n"
    "\U0001F517 New section: Links & Shared\n\n"
    "\u2022 Paste a TikTok, Facebook, Instagram, X or any public link \u2014 or tap Share in another app "
    "and pick NourTube.\n"
    "\u2022 It all plays in the SAME NourTube player as YouTube: same design, gestures, resume, "
    "background playback, picture-in-picture, speed and subtitles.\n"
    "\u2022 One play queue mixing YouTube, TikTok and links, now with shuffle, repeat and previous.\n"
    "\u2022 WhatsApp Status videos already saved on your phone show up here too.\n\n"
    "Note: private or login-only content still can't be opened, by design."
)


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
                       "body": f"NourTube {TAG} (versionCode {VERSION_CODE}) - forced for PERSONAL; "
                               f"shared and plus APKs included but their update configs stay at 69 "
                               f"until the owner promotes them.",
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


def put_config(config_name, message, asset_name, local_copy=None):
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
    print(f"put {config_name}:", api(f"/repos/{REPO}/contents/{config_name}", "PUT", body)[0])
    if local_copy:
        with open(local_copy, "wb") as f:
            f.write(content + b"\n")


# PERSONAL ONLY, per the standing test-first rule AND this round's explicit instruction. Both other
# configs are LIVE at 69 and are deliberately NOT touched, so nobody on shared or plus is prompted
# until the owner approves -- promoting them later is scratchpad/promote_shared_plus.py, with
# nothing to rebuild.
put_config("update.json", MESSAGE, "NourTubeV1-arm64-v8a.apk", r"E:\cloud\nourtube\update.json")

print("update-shared.json: NOT bumped, held at 69 (awaiting owner approval)")
print("update-plus.json:   NOT bumped, held at 69 (awaiting owner approval)")
