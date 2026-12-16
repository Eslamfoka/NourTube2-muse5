package com.nourtube.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/** One feature block on the welcome screen: an emoji + title line and a short description. */
private data class WelcomeFeature(val emoji: String, val title: String, val body: String)

private val FEATURES_EN = listOf(
    WelcomeFeature("🎬", "YouTube — no ads, ever",
        "Any YouTube video, zero ads, no sign-in and no account. Home feed, search, channels, and " +
            "your subscriptions newest-first, with a notification when someone you follow posts."),
    WelcomeFeature("▶️", "A player built for watching",
        "Swipe for brightness and volume, swipe across to seek, double-tap to skip 10s, pinch to " +
            "zoom, hold to speed up. Pick the quality, the subtitles and the speed. Lock the screen " +
            "so nothing reacts to your palm — the video keeps playing."),
    WelcomeFeature("🎧", "Keep listening, keep watching",
        "Play in the background or in a floating pop-up while you use other apps, with full controls " +
            "in the notification. Close the app and a video picks up where you stopped."),
    WelcomeFeature("📺", "Live TV, movies and series",
        "Live channels, films and full series with a TV guide, catch-up on what already aired, " +
            "next-episode autoplay, and a play queue with repeat and shuffle."),
    WelcomeFeature("🌙", "Nour TV — free channels",
        "Hundreds of free-to-air live channels from around the world. No login, nothing to buy."),
    WelcomeFeature("🌐", "Browser — the whole web, with a download button",
        "A real browser: tabs, private tabs, search suggestions, bookmarks, find-in-page, " +
            "pull-to-refresh. On almost any site, one tap saves the video you're watching."),
    WelcomeFeature("🎵", "TikTok & Reels",
        "Scroll TikTok in the app, and paste or share any public link — TikTok, Facebook, " +
            "Instagram, X — to watch it, keep it, or save it to your gallery."),
    WelcomeFeature("⬇️", "Downloads — all in one place",
        "Video or audio, any quality, or just a trimmed clip. YouTube, web videos and live TV all " +
            "land in one manager with progress you can watch and cancel."),
    WelcomeFeature("💬", "WhatsApp saver",
        "Save the statuses you've viewed before they disappear, plus chat photos and videos — one " +
            "tap to your gallery. It can even read the Arabic or English text off a status image."),
    WelcomeFeature("📚", "Your library",
        "History, Watch Later, liked videos, playlists and favourites — and a Continue row that " +
            "remembers exactly where you stopped in everything."),
    WelcomeFeature("🔒", "Built-in VPN", "Browse privately with a VPN built in. No extra app, no account."),
    WelcomeFeature("🎨", "Make it yours",
        "Six bottom-bar styles, player colours, light or dark, English or Arabic. Screen-record " +
            "anything you're watching. Updates arrive by themselves."),
)

private val FEATURES_AR = listOf(
    WelcomeFeature("🎬", "يوتيوب — بدون إعلانات نهائيًا",
        "أي فيديو على يوتيوب بلا إعلانات وبدون تسجيل دخول أو حساب. الصفحة الرئيسية والبحث والقنوات " +
            "واشتراكاتك بالأحدث أولًا، مع إشعار عند نزول فيديو جديد لمن تتابعه."),
    WelcomeFeature("▶️", "مشغّل مصنوع للمشاهدة",
        "اسحب للسطوع والصوت، واسحب أفقيًا للتقديم، وانقر مرتين لتخطي ١٠ ثوانٍ، وقرّص للتكبير، " +
            "واضغط مطولًا للتسريع. اختر الجودة والترجمة والسرعة. واقفل الشاشة فلا تستجيب لأي لمسة " +
            "بينما يكمل الفيديو."),
    WelcomeFeature("🎧", "استمر في السماع والمشاهدة",
        "شغّل في الخلفية أو في نافذة عائمة أثناء استخدامك تطبيقات أخرى، مع تحكّم كامل في الإشعار. " +
            "أغلق التطبيق وسيُكمل الفيديو من حيث توقفت."),
    WelcomeFeature("📺", "بث مباشر وأفلام ومسلسلات",
        "قنوات مباشرة وأفلام ومسلسلات كاملة، مع دليل القنوات وإعادة مشاهدة ما فاتك، وتشغيل تلقائي " +
            "للحلقة التالية، وقائمة تشغيل بالتكرار والعشوائي."),
    WelcomeFeature("🌙", "نور تي في — قنوات مجانية",
        "مئات القنوات المفتوحة من كل العالم. بدون تسجيل ولا اشتراك."),
    WelcomeFeature("🌐", "المتصفّح — كل الإنترنت مع زر تحميل",
        "متصفّح حقيقي: تبويبات، وتصفّح خفي، واقتراحات بحث، ومفضلة، وبحث داخل الصفحة، وسحب للتحديث. " +
            "وفي أغلب المواقع، ضغطة واحدة تحفظ الفيديو الذي تشاهده."),
    WelcomeFeature("🎵", "تيك توك و Reels",
        "تصفّح تيك توك داخل التطبيق، والصق أو شارك أي رابط عام — تيك توك، فيسبوك، إنستغرام، X — " +
            "لمشاهدته أو حفظه في معرضك."),
    WelcomeFeature("⬇️", "التنزيلات — كلها في مكان واحد",
        "فيديو أو صوت، بأي جودة، أو مقطع مقصوص فقط. يوتيوب وفيديوهات المواقع والبث المباشر كلها في " +
            "مدير واحد ترى فيه التقدّم وتستطيع الإلغاء."),
    WelcomeFeature("💬", "حافظ حالات واتساب",
        "احفظ الحالات التي شاهدتها قبل أن تختفي، وصور وفيديوهات محادثاتك — بضغطة واحدة إلى معرضك. " +
            "ويستطيع أيضًا قراءة النص العربي أو الإنجليزي من صورة الحالة."),
    WelcomeFeature("📚", "مكتبتك",
        "السجل، والمشاهدة لاحقًا، والفيديوهات المعجب بها، وقوائم التشغيل، والمفضلة — وصف «إكمال» " +
            "يتذكّر أين توقفت بالضبط في كل شيء."),
    WelcomeFeature("🔒", "VPN مدمج", "تصفّح بخصوصية عبر VPN مدمج. بدون تطبيق إضافي وبدون حساب."),
    WelcomeFeature("🎨", "على ذوقك",
        "ستة أشكال للشريط السفلي، وألوان للمشغّل، وفاتح أو داكن، وعربي أو إنجليزي. وسجّل شاشتك أثناء " +
            "المشاهدة. والتحديثات تصلك وحدها."),
)

/**
 * The first-run welcome screen (0.23.x) — a full-screen scroll of what the app does, shown once. The
 * owner is launching to friends, so the first thing a new user sees is a clear tour of every feature.
 * Language follows the app's current language ([isArabic]); the content is the bilingual copy in
 * `docs/welcome_message.md`.
 */
@Composable
fun WelcomeScreen(isArabic: Boolean, onStart: () -> Unit) {
    val features = if (isArabic) FEATURES_AR else FEATURES_EN
    val title = stringResource(R.string.welcome_title)
    // The heading, subtitle and button are resources now — one wording per language, chosen by the
    // app's locale. The FEATURE LIST below stays an explicit bilingual pair: it is long-form copy
    // kept in step with docs/welcome_message.md, and [isArabic] still selects it.
    val subtitle = stringResource(R.string.welcome_subtitle)
    val cta = stringResource(R.string.welcome_cta)

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            ) {
                Spacer(Modifier.height(12.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                features.forEach { feature ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
                        Text(feature.emoji, fontSize = 24.sp, modifier = Modifier.padding(end = 12.dp))
                        Column {
                            Text(feature.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(2.dp))
                            Text(feature.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().padding(24.dp).height(52.dp),
                colors = ButtonDefaults.buttonColors(contentColor = Color.White),
            ) {
                Text(cta, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
