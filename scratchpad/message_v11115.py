# -*- coding: utf-8 -*-
"""Owner-facing release notes for v1.11.15 (versionCode 79). Arabic first, then English.

Never print this from a Windows console: cp1252 stdout dies on the Arabic and the emoji.
"""

MESSAGE = (
    "🔄 «تعذّر التحقق الآن» — تم إصلاحه\n\n"
    "• عند الضغط على «التحقق من التحديثات» كانت تظهر رسالة «تعذّر التحقق الآن» رغم وجود التحديث "
    "فعلاً على الموقع.\n"
    "• السبب: التطبيق كان يسأل خادمًا واحدًا فقط، مرة واحدة فقط. وعندما يكون خادم GitHub مشغولاً أو "
    "متوقفًا مؤقتًا (قِيس فعليًا: انتهاء مهلة، ثم 429، ثم 503) كانت آلية التحديث تتوقف تمامًا — وهي "
    "الآلية التي تصل بها كل الإصلاحات إليك.\n"
    "• الآن يجرّب التطبيق ثلاثة مسارات لنفس الملف (نفس المستودع ونفس المحتوى، لا مصدر جديد): الرابط "
    "الأصلي، ثم مرآة jsDelivr، ثم واجهة GitHub. أول واحد ينجح يكفي.\n"
    "• تم التأكد عمليًا وقت الإصلاح: الرابط الأصلي كان يعطي 503، والمرآة أعطت التحديث بنجاح.\n\n"
    "ℹ️ ملاحظة\n\n"
    "• لا شيء تغيّر في ما يثق به التطبيق: نفس الملف من نفس المستودع، فقط طرق وصول متعددة إليه.\n"
    "• الروابط المخصّصة (لو ضبطت خادمًا خاصًا) تُستخدم كما هي تمامًا بدون أي بدائل.\n\n"
    "---\n\n"
    "🔄 \"Couldn't check right now\" — fixed\n\n"
    "• Tapping \"Check for updates\" reported \"Couldn't check right now\" even though the update was "
    "genuinely published.\n"
    "• The cause: the app asked ONE host, ONCE. When GitHub's raw CDN was busy or briefly down "
    "(measured: a timeout, then 429, then 503 on consecutive tries) the whole update mechanism "
    "stopped — the very mechanism every fix reaches you through.\n"
    "• It now tries three routes to the SAME file (same repository, same content — not a new "
    "source): the original URL, then a jsDelivr mirror, then the GitHub API. The first that answers "
    "wins.\n"
    "• Verified live while fixing it: the original URL returned 503 and the mirror delivered the "
    "update successfully.\n\n"
    "ℹ️ Note\n\n"
    "• Nothing changed about what the app trusts: the same file from the same repository, just more "
    "than one way to reach it.\n"
    "• A custom resolver/config URL, if you set one, is used exactly as given with no fallbacks.\n"
)
