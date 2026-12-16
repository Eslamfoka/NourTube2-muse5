# -*- coding: utf-8 -*-
"""Publish NourTube v1.11.4 (versionCode 69) -- PERSONAL forced, shared + plus held at 67.

Same shape as publish_v1113.py, which was written but never run: v1.11.3 (68) was never built or
released, so this goes 67 -> 69 and the message covers both rounds.

The owner first asked for all three, then for their own build first ("i need new update first in my
personal virsion") -- the standing test-first rule. So only update.json moves; shared and plus stay
at 67 until they say to promote. All three APKs still ride the release (see the note by put_config).

Never print MESSAGE: Windows cp1252 stdout dies on the Arabic/emoji.
"""
import base64
import json
import os
import subprocess
import urllib.error
import urllib.request

REPO = "Eslamfoka/nourtubeapk"
TAG = "v1.11.4"
VERSION_CODE = 69

APKS = {
    "personal": (r"E:\cloud\nourtube\app\build\outputs\apk\personal\release\NourTubeV1-Personal-arm64-v8a.apk",
                 "NourTubeV1-arm64-v8a.apk"),
    "shared": (r"E:\cloud\nourtube\app\build\outputs\apk\shared\release\NourTubeV1-Shared-arm64-v8a.apk",
               "NourTubeV1-Shared-arm64-v8a.apk"),
    "plus": (r"E:\cloud\nourtube\app\build\outputs\apk\plus\release\NourTubeV1-Plus-arm64-v8a.apk",
             "NourTubeV1-Plus-arm64-v8a.apk"),
}

MESSAGE = (
    "🛠️ إصلاح إغلاق التطبيق المفاجئ وقائمة التشغيل\n\n"
    "• كان التطبيق يُغلق نفسه فجأة أثناء التشغيل في الخلفية. السبب: زر التشغيل في الإشعار يطلب من "
    "أندرويد خدمة تشغيل، وإذا لم يبدأ شيء فعلياً بعدها (مثلاً لأن رابط الفيديو انتهت صلاحيته) يقوم "
    "النظام بقتل التطبيق. الآن لا يحدث ذلك أبداً.\n"
    "• قائمة التشغيل: عند انتهاء الفيديو لم يكن ينتقل إلى التالي إلا إذا كانت واجهة التطبيق مفتوحة. "
    "صار الانتقال يعمل دائماً — والشاشة مقفلة، أو وأنت في تطبيق آخر.\n"
    "• زر التالي ⏭ في الإشعار يعمل الآن في نفس الحالات.\n\n"
    "🔍 ورسائل أوضح عند تعذّر التشغيل\n\n"
    "• عندما لا يعمل فيديو، صار التطبيق يخبرك بالسبب الحقيقي بدل جملة عامة واحدة: هل رفضه يوتيوب، "
    "أم انقطع الاتصال، أم أنه بث مباشر بصيغة لا يستطيع المشغّل دمجها بعد.\n"
    "• البث المباشر: يوتيوب يقدّمه أحياناً كصوت وصورة منفصلين. صار لذلك شرح واضح بدل ما يبدو كعطل.\n"
    "• أضفنا تسجيلاً داخلياً لأسباب الفشل، ليصبح تشخيص أي مشكلة تشغيل سريعاً بدل ساعات بحث.\n\n"
    "🛠️ Fixed: the app closing itself, and the play queue\n\n"
    "• The app could be killed mid-playback in the background. Cause: the notification's play button "
    "asks Android for a foreground service, and when nothing then actually started playing (an "
    "expired video link, for instance) Android killed the app for not keeping that promise. It now "
    "always keeps it.\n"
    "• Play queue: when a video finished, the next one only started if the app's screen was still "
    "alive. Advancing now works with the screen off or while you're in another app.\n"
    "• The notification's ⏭ button works in those same situations now.\n\n"
    "🔍 Clearer messages when a video won't play\n\n"
    "• A failed video now tells you the real reason instead of one generic sentence — whether "
    "YouTube refused it, the connection dropped, or it's a live broadcast in a format the player "
    "can't combine yet.\n"
    "• Live broadcasts: YouTube sometimes serves these as separate video and audio. That now gets an "
    "explanation instead of looking like a fault.\n"
    "• Added internal logging of failure reasons, so a playback problem can be diagnosed quickly "
    "instead of taking hours."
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
                               f"shared and plus APKs included but their update configs stay at 67 "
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


# PERSONAL ONLY this round. The owner asked to have it on their own build first ("i need new update
# first in my personal virsion"), which is the standing test-first rule in HANDOFF section 4 --
# shared and plus stay where they are until they say to promote it.
#
# Both other configs are LIVE at min_version_code 67 and are deliberately NOT touched below, so
# nobody on shared or plus is prompted. All three APKs are still uploaded to the release above: the
# download_urls all read releases/latest/download/..., so a release that carried only the personal
# APK would leave the other two 404ing whenever they are eventually promoted.
put_config("update.json", MESSAGE, "NourTubeV1-arm64-v8a.apk", r"E:\cloud\nourtube\update.json")

print("update-shared.json: NOT bumped, held at 67 (awaiting owner approval)")
print("update-plus.json:   NOT bumped, held at 67 (awaiting owner approval)")
