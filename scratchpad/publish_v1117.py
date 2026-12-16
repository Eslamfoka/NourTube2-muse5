# -*- coding: utf-8 -*-
"""Publish NourTube v1.11.7 (versionCode 70) -- PERSONAL forced, shared + plus held at 69.

Same shape as publish_v1115.py. Standing test-first rule (HANDOFF section 4): the owner's own build
is forced first; shared and plus are promoted only when they say so. All three APKs ride the release
regardless, because every download_url reads releases/latest/download/... -- a release missing one
flavour's APK would 404 that flavour's update the moment it IS promoted.

Never print MESSAGE: Windows cp1252 stdout dies on the Arabic/emoji.
"""
import base64
import json
import os
import subprocess
import urllib.error
import urllib.request

REPO = "Eslamfoka/nourtubeapk"
TAG = "v1.11.7"
VERSION_CODE = 71

APKS = {
    "personal": (r"E:\cloud\nourtube\app\build\outputs\apk\personal\release\NourTubeV1-Personal-arm64-v8a.apk",
                 "NourTubeV1-arm64-v8a.apk"),
    "shared": (r"E:\cloud\nourtube\app\build\outputs\apk\shared\release\NourTubeV1-Shared-arm64-v8a.apk",
               "NourTubeV1-Shared-arm64-v8a.apk"),
    "plus": (r"E:\cloud\nourtube\app\build\outputs\apk\plus\release\NourTubeV1-Plus-arm64-v8a.apk",
             "NourTubeV1-Plus-arm64-v8a.apk"),
}

MESSAGE = "🔎 إصلاح: البحث في تيك توك يعمل الآن\n\n• التحديث السابق كان يفترض أنه يعرض نتائج الهاشتاج عند البحث بالكلمات، لكنه كان يرسل الطلب بطريقة خاطئة، فيفشل دائماً ويظهر لك رسالة أن البحث محجوب. تم إصلاح ذلك، وتم اختباره فعلياً بالعربية والإنجليزية.\n• الرائج كان أيضاً يرجع فارغاً لسبب من نفس النوع، وتم إصلاحه.\n• البحث بكلمة يعرض فيديوهات الهاشتاج المطابق. هذه ليست نفس ترتيب بحث تيك توك، لكنها فيديوهات حقيقية بدل شاشة خطأ.\n\nروابط فيسبوك وإنستجرام تعمل كما هي، لم يتغير فيها شيء.\n\n🔎 Fixed: TikTok search actually works now\n\n• The previous update was meant to fall back to hashtag results for keyword searches, but it built the request with a parameter the service does not accept, so it failed every time and told you search was blocked. Fixed, and verified against the live service in Arabic and English.\n• Trending was coming back empty for a related reason, and is fixed too.\n• A keyword search shows videos from the matching hashtag. That is not TikTok's own ranking, but it is real videos instead of an error screen.\n\nFacebook and Instagram links are unchanged and still work."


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


# PERSONAL ONLY, per the standing test-first rule. Both other configs are LIVE at 69 and are
# deliberately NOT touched, so nobody on shared or plus is prompted until the owner approves --
# promoting them later is scratchpad/promote_shared_plus.py, with nothing to rebuild.
put_config("update.json", MESSAGE, "NourTubeV1-arm64-v8a.apk", r"E:\cloud\nourtube\update.json")

print("update-shared.json: NOT bumped, held at 69 (awaiting owner approval)")
print("update-plus.json:   NOT bumped, held at 69 (awaiting owner approval)")
