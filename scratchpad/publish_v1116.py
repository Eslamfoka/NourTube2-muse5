# -*- coding: utf-8 -*-
"""Publish NourTube v1.11.6 (versionCode 70) -- PERSONAL forced, shared + plus held at 69.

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
TAG = "v1.11.6"
VERSION_CODE = 70

APKS = {
    "personal": (r"E:\cloud\nourtube\app\build\outputs\apk\personal\release\NourTubeV1-Personal-arm64-v8a.apk",
                 "NourTubeV1-arm64-v8a.apk"),
    "shared": (r"E:\cloud\nourtube\app\build\outputs\apk\shared\release\NourTubeV1-Shared-arm64-v8a.apk",
               "NourTubeV1-Shared-arm64-v8a.apk"),
    "plus": (r"E:\cloud\nourtube\app\build\outputs\apk\plus\release\NourTubeV1-Plus-arm64-v8a.apk",
             "NourTubeV1-Plus-arm64-v8a.apk"),
}

MESSAGE = (
    "🎬 إصلاح: الفيلم كان يتوقف ويقول إنه انتهى وهو لم ينته\n\n"
    "• عندما ينقطع الاتصال أثناء فيلم أو مسلسل، كان التطبيق يظن أن الفيلم انتهى، "
    "فيغلقه ويقول \"انتهى تشغيل...\" — والأسوأ أنه كان يمسح مكانك في الفيلم، فتبدأ "
    "من البداية عند فتحه مرة أخرى.\n"
    "• الآن يعيد التطبيق الاتصال تلقائياً ويكمل من نفس اللحظة، غالباً دون أن تلاحظ شيئاً.\n"
    "• وإذا تعذر ذلك، تظهر رسالة \"انقطع الاتصال عند 42:15 — مكانك محفوظ\" مع زر "
    "للمتابعة، بدلاً من ادعاء أن الفيلم انتهى.\n"
    "• نفس الإصلاح يعمل أيضاً عند تشغيل الفيلم في الخلفية كصوت.\n\n"
    "🔧 وأيضاً: إصلاح تيك توك وروابط فيسبوك وإنستجرام\n\n"
    "• البحث في تيك توك توقف لأن الخدمة المجانية بدأت ترفض الطلبات التلقائية. "
    "لم تكن المشكلة في هاتفك ولا في الإنترنت. الآن يستخدم التطبيق المسارات التي "
    "لا تزال تعمل، ويحتفظ بالمحجوب كخيار أخير حتى يعود وحده إذا فُتح مرة أخرى.\n"
    "• روابط فيسبوك وإنستجرام وإكس: الخوادم الثلاثة توقفت أو صارت تطلب مفتاحاً. "
    "تم استبدالها بخادم تم اختباره فعلياً.\n"
    "• رسائل الخطأ صارت تقول السبب الحقيقي بدل اتهام شبكتك.\n\n"
    "البحث بالكلمات في تيك توك يعرض نتائج الهاشتاج، وهي ليست نفس ترتيب بحث تيك توك.\n\n"
    "🎬 Fixed: a movie stopping early and claiming it had finished\n\n"
    "• When the connection dropped during a movie or episode, the app assumed the film had ended, "
    "closed it and said \"Finished playing...\" — and worse, it erased your place, so reopening "
    "started from the beginning.\n"
    "• It now reconnects automatically and carries on from the same moment, usually without you "
    "noticing anything.\n"
    "• If it can't, you get \"Connection lost at 42:15 — your place is saved\" with a Resume "
    "button, instead of a false claim that the film ended.\n"
    "• The same fix applies when a movie is playing in the background as audio.\n\n"
    "🔧 Also: TikTok, and Facebook / Instagram links\n\n"
    "• TikTok keyword search stopped because the free TikTok service began refusing automated "
    "requests. It was never your phone or your connection. The app now leads with the routes that "
    "still answer, and keeps the blocked one as a last resort so it recovers by itself if that "
    "service reopens.\n"
    "• Facebook, Instagram and X links: all three servers the app relied on had gone down or now "
    "demand a key. Replaced with one verified working.\n"
    "• Error messages now name the real cause instead of blaming your network.\n\n"
    "TikTok keyword search falls back to hashtag results, which is not identical to TikTok's own "
    "ranking."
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


# PERSONAL ONLY, per the standing test-first rule. Both other configs are LIVE at 69 and are
# deliberately NOT touched, so nobody on shared or plus is prompted until the owner approves --
# promoting them later is scratchpad/promote_shared_plus.py, with nothing to rebuild.
put_config("update.json", MESSAGE, "NourTubeV1-arm64-v8a.apk", r"E:\cloud\nourtube\update.json")

print("update-shared.json: NOT bumped, held at 69 (awaiting owner approval)")
print("update-plus.json:   NOT bumped, held at 69 (awaiting owner approval)")
