# -*- coding: utf-8 -*-
"""Release notes for v1.11.10, kept in their own module so the Arabic is written as literal text
rather than \\u escapes -- far easier to read and to correct.

NEVER print this from a Windows console: cp1252 stdout dies on the Arabic and the emoji. Import it
and hand it straight to the GitHub API, which takes UTF-8 bytes.
"""

MESSAGE = (
    "🔧 إصلاح: فيديو فيسبوك عام كان يُقال عنه محذوف\n\n"
    "• الخطأ كان في الرسالة نفسها: رد المُحلِّل (fetch.empty) كان يُترجم إلى «محذوف»، "
    "وهو لا يعني ذلك إطلاقاً.\n"
    "• الآن لا يُقال «محذوف» إلا إذا أكّد فيسبوك ذلك صراحةً.\n\n"
    "ℹ️ عن روابط المشاركة القصيرة (share/v و fb.watch)\n\n"
    "• فيسبوك يرد بصفحة خطأ على هذه الروابط لأي تطبيق غير مسجَّل دخول — فلا يستطيع "
    "أي تطبيق فتحها، وليس NourTube وحده.\n"
    "• الحل: افتح الفيديو داخل فيسبوك، اضغط على الفيديو نفسه، ثم انسخ ذلك الرابط "
    "(يحتوي على watch أو reel أو videos) والصقه هنا — هذه تعمل.\n"
    "• والتطبيق الآن يقول لك هذا بالضبط بدل «محذوف».\n\n"
    "---\n\n"
    "🔧 Fix: a public Facebook video was being reported as deleted\n\n"
    "• The bug was the message itself: the resolver's 'fetch.empty' answer was being translated as "
    "'deleted', which it never means.\n"
    "• Nothing is called deleted now unless Facebook says so explicitly.\n\n"
    "ℹ️ About short share links (share/v and fb.watch)\n\n"
    "• Facebook serves an error page for these to any app that isn't logged in, so no app can open "
    "them — not just NourTube.\n"
    "• What works: open the video inside Facebook, tap the video itself, then copy THAT link (it "
    "contains /watch/, /reel/ or /videos/) and paste it in.\n"
    "• The app now tells you exactly that, instead of claiming the video was deleted.\n\n"
    "Everything from v1.11.9 is included: the 24-hour subscriptions feed, the New · 48h category, "
    "and chronological channel pages."
)
