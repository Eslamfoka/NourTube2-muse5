# -*- coding: utf-8 -*-
"""Release notes for v1.15.4 (versionCode 88) on the SHARED and PLUS tracks.

Both come from 87, so this update carries exactly one change: the Facebook fix. Same text as
personal minus the "tested on your own link" line, which only made sense for the owner.
Never print these from a Windows console: cp1252 stdout dies on the Arabic and the emoji.
"""

SHARED_MESSAGE = (
    "\U0001F517 روابط فيسبوك تعمل من جديد\n\n"
    "• **المشكلة:** نسخ رابط فيديو من فيسبوك أو "
    "مشاركته مع نورتيوب لم يعد يعمل.\n"
    "• **السبب — تغييران من فيسبوك وليس من "
    "التطبيق:** الخادم الذي كان يستخرج فيديو "
    "فيسبوك توقف عن ذلك، وفيسبوك نفسه أصبح "
    "يرفض أي طلب لا يبدو كمتصفح حقيقي يفتح الصفحة.\n"
    "• **الحل:** التطبيق يفتح صفحة الفيديو الآن "
    "كما يفتحها المتصفح تمامًا، ويعيد المحاولة "
    "تلقائيًا لأن فيسبوك لا يُظهر الفيديو في كل مرة.\n\n"
    "---\n\n"
    "\U0001F517 Facebook links work again\n\n"
    "• **The problem:** copying a Facebook video link, or sharing it to NourTube, stopped working.\n"
    "• **The cause — two changes on Facebook's side, not the app's:** the server that used to "
    "extract Facebook videos stopped doing it, and Facebook itself now rejects any request that "
    "does not look like a real browser opening the page.\n"
    "• **The fix:** the app now opens the video page exactly as a browser does, and retries "
    "automatically because Facebook does not include the video every time.\n"
)
PLUS_MESSAGE = SHARED_MESSAGE
