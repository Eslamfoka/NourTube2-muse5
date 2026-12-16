# -*- coding: utf-8 -*-
"""Release notes for v1.15.0 (versionCode 84) on the SHARED and PLUS tracks.

Deliberately NOT the same text as message_v1150.py (personal). Personal is coming from 83, so for
it this is "the VPN round". Shared and plus have been sitting on **77 (v1.11.13)** since
2026-08-17, so for them this single update also brings v1.12.0, v1.12.1, v1.13.0 and v1.14.0 —
Cast to TV, Chromecast, data saver, kids mode, voice search, restart-after-update and YouTube Kids
Mode. Describing only the VPN work would leave someone wondering where the other six versions went.

The one deliberate difference in the text: PLUS has no bundled IPTV line, so the IPTV paragraph is
written to apply only to people who signed in with their own portal, and never promises a service
that build does not carry.

Never print these from a Windows console: cp1252 stdout dies on the Arabic and the emoji.
"""

_VPN_AR = (
    "🔌 عندما يكون الـ VPN مفتوحًا: الآن يقول لك السبب الحقيقي\n\n"
    "• **المشكلة لم تكن في التطبيق.** تم قياسها على جهاز حقيقي: يوتيوب يرفض عنوان سيرفر الـ VPN "
    "نفسه ويرد بـ «سجّل الدخول لتأكيد أنك لست روبوت».\n"
    "• قبل هذا التحديث كان التطبيق يقول «لم يرد يوتيوب بالتفاصيل هذه المرة. اضغط للمحاولة مجددًا» "
    "— نصيحة **مستحيل** أن تنجح، لأن الرفض متعلق بعنوان الإنترنت وليس باللحظة.\n"
    "• الآن يقول بوضوح: **«سيرفر الـ VPN هذا مرفوض من يوتيوب. جرّب سيرفر/موقع VPN آخر، أو أغلق "
    "الـ VPN»**.\n"
    "• **نصيحة عملية:** بدّل من «Auto Select Server» إلى سيرفر محدد وجرّب عدة سيرفرات.\n"
    "• بصراحة: **لا يستطيع التطبيق تشغيل الفيديو عبر سيرفر يرفضه يوتيوب** بدون تسجيل دخول. ما تم "
    "إصلاحه هو أن التطبيق كان يعطيك سببًا خاطئًا.\n"
    "• الروابط المخزنة تُمسح تلقائيًا عند تغيير الشبكة، والرابط الميت يُجدَّد نفسه مرة واحدة.\n"
    "• أخطاء التشغيل لم تعد صامتة: كان هناك نوع كامل من الأعطال لا ينتج عنه أي رسالة إطلاقًا.\n"
    "• **كل اتصالات التطبيق تبقى داخل الـ VPN الخاص بك** — لا تجاوز ولا تسريب.\n\n"
)

_CATCHUP_AR = (
    "📦 هذا التحديث يجمع كل ما فاتك منذ 1.11.13\n\n"
    "• **البث للتلفزيون** عبر DLNA و**Chromecast**، مع تحسين العثور على الأجهزة.\n"
    "• **وضع توفير البيانات**.\n"
    "• **وضع الأطفال** (قفل الأقسام برمز) و**وضع أطفال يوتيوب**: ٣٧ قناة عربية ومصرية مُتحقق منها "
    "— أغاني ورسوم متحركة وتعليم وقصص وقرآن وتجويد. اشتراكاتك لا تُحذف أبدًا.\n"
    "• **البحث الصوتي** في يوتيوب و TikTok والقنوات.\n"
    "• **التطبيق يفتح نفسه بعد التحديث** (أو يرسل إشعارًا بلمسة واحدة إن رفض أندرويد ذلك).\n"
    "• إصلاح روابط فيسبوك المشاركة، وثبات فحص التحديثات.\n\n"
)

_VPN_EN = (
    "🔌 With a VPN on: the app now tells you the real reason\n\n"
    "• **The problem was never the app.** Measured on a real device: YouTube refuses the VPN "
    "server's own exit address and answers \"Sign in to confirm that you're not a bot\".\n"
    "• Before this update the app said *\"YouTube didn't answer with the details this time. Tap to "
    "try again.\"* — advice that **cannot** work, because the verdict is about the IP address.\n"
    "• Now it says: **\"This VPN server is being rejected by YouTube. Try another VPN "
    "server/location, or turn off VPN.\"**\n"
    "• **Practical tip:** switch from \"Auto Select Server\" to a specific server and try a few.\n"
    "• Honestly: **the app cannot play a video through a server YouTube rejects** without signing "
    "in. What was fixed is that the app was giving you the wrong reason.\n"
    "• Stored links are cleared automatically on a network change, and a dead link refreshes "
    "itself once.\n"
    "• Playback errors are no longer silent — a whole class of failure produced no message at all.\n"
    "• **All app traffic stays inside your VPN** — no bypass, no leak.\n\n"
)

_CATCHUP_EN = (
    "📦 This one update brings everything since 1.11.13\n\n"
    "• **Cast to TV** over DLNA and **Chromecast**, with devices easier to find.\n"
    "• **Data saver**.\n"
    "• **Kids mode** (sections behind a PIN) and **YouTube Kids Mode**: 37 verified Arabic and "
    "Egyptian channels — songs, cartoons, learning, stories, Quran and tajweed. Your "
    "subscriptions are never deleted.\n"
    "• **Voice search** in YouTube, TikTok and channels.\n"
    "• **The app reopens itself after an update** (or posts a one-tap notification if Android "
    "refuses).\n"
    "• Facebook share links resolve, and the update check survives a bad host.\n\n"
)

_IPTV_AR_SHARED = (
    "📺 قسم الـ IPTV\n\n"
    "• كان يقول دائمًا «فشل الدخول — تحقق من السيرفر واسم المستخدم وكلمة المرور» حتى عندما تكون "
    "الثلاثة صحيحة والمشكلة أن السيرفر يرفض عنوان الـ VPN. الآن يفرّق بين رفض العنوان وفشل الـ DNS "
    "وانتهاء المهلة وخطأ حقيقي في البيانات.\n\n"
)
_IPTV_EN_SHARED = (
    "📺 IPTV\n\n"
    "• It always said \"Login failed — check the server URL, username and password\", even when all "
    "three were correct and the portal was refusing the VPN's address. It now tells a rejected "
    "address, a DNS failure, a timeout and genuinely wrong credentials apart.\n\n"
)

# PLUS carries no bundled IPTV line, so this is written for someone using their OWN portal and
# never implies the build ships one.
_IPTV_AR_PLUS = (
    "📺 لو كنت تستخدم اشتراك IPTV خاص بك\n\n"
    "• رسالة فشل الدخول كانت دائمًا «تحقق من السيرفر واسم المستخدم وكلمة المرور» حتى عندما تكون "
    "الثلاثة صحيحة والمشكلة في الشبكة أو الـ VPN. الآن تفرّق بين رفض العنوان وفشل الـ DNS وانتهاء "
    "المهلة وخطأ حقيقي في البيانات.\n\n"
)
_IPTV_EN_PLUS = (
    "📺 If you use your own IPTV subscription\n\n"
    "• The login failure message was always \"check the server URL, username and password\", even "
    "when all three were correct and the problem was the network or the VPN. It now tells a "
    "rejected address, a DNS failure, a timeout and genuinely wrong credentials apart.\n\n"
)

SHARED_MESSAGE = _VPN_AR + _IPTV_AR_SHARED + _CATCHUP_AR + "---\n\n" + _VPN_EN + _IPTV_EN_SHARED + _CATCHUP_EN
PLUS_MESSAGE = _VPN_AR + _IPTV_AR_PLUS + _CATCHUP_AR + "---\n\n" + _VPN_EN + _IPTV_EN_PLUS + _CATCHUP_EN
