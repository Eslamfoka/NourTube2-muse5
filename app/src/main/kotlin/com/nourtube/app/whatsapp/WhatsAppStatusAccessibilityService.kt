package com.nourtube.app.whatsapp

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Reads **text** WhatsApp statuses off the screen while the user views them, because WhatsApp — unlike
 * photo and video statuses — never writes text statuses to storage, so there is no file to read. The
 * captured text lands in [CapturedTextStore], where the WhatsApp-saver screen shows it with Copy and
 * Share.
 *
 * **This is best-effort and deliberately narrow.** It only ever runs against WhatsApp
 * ([WhatsAppSource.packageName]s, enforced again in the service config), only reads text already
 * visible on screen, stores nothing else, and sends nothing anywhere. WhatsApp's status viewer has no
 * stable, non-obfuscated identifier, so the heuristic below (a full-screen view with a dominant text
 * block and no text input) can occasionally miss a status or catch other text — the user curates the
 * list. It can also break when WhatsApp changes its UI; that was disclosed before this was built.
 */
class WhatsAppStatusAccessibilityService : AccessibilityService() {

    private val store by lazy { CapturedTextStore(this) }
    private var lastCaptured: String? = null
    private var lastCaptureAtMs = 0L
    // Whether the foreground WhatsApp screen is the STATUS viewer (not a chat). Updated on every
    // window change; capture only happens while true — that's what keeps chat messages out.
    private var inStatusViewer = false

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != WhatsAppSource.Standard.packageName && pkg != WhatsAppSource.Business.packageName) return

        // Track which WhatsApp screen is open. The status player activity's class name contains
        // "status" (e.g. com.whatsapp.status.playback.StatusPlaybackActivity); the chat screen
        // (com.whatsapp.Conversation) and everything else do not — so this cleanly excludes chats.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString().orEmpty()
            inStatusViewer = cls.contains("status", ignoreCase = true) &&
                !cls.contains("StatusesActivity", ignoreCase = true) // that's "My status" list, not a viewer
        }
        if (!inStatusViewer) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        val root = rootInActiveWindow ?: return
        val texts = mutableListOf<String>()
        collect(root, texts)

        // A text status is one dominant text block. Take the longest visible line, skipping the
        // reply-box hint and other chrome. (The status viewer's reply field is fine — we no longer
        // gate on text input; being in the status window is the gate.)
        val candidate = texts
            .map { it.trim() }
            .filter { it.length in 2..1000 && it.lowercase() !in UI_NOISE }
            .maxByOrNull { it.length } ?: return

        val now = System.currentTimeMillis()
        if (candidate == lastCaptured && now - lastCaptureAtMs < 3_000) return
        lastCaptured = candidate
        lastCaptureAtMs = now
        store.add(candidate)
    }

    override fun onInterrupt() = Unit

    /** Depth-first gather of visible on-screen text (skipping edit fields — that's the reply box). */
    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        node ?: return
        val className = node.className?.toString().orEmpty()
        if (node.isVisibleToUser && !TextUtils.isEmpty(node.text) && !className.contains("EditText")) {
            out += node.text.toString()
        }
        for (i in 0 until node.childCount) collect(node.getChild(i), out)
    }

    companion object {
        /** Short UI words that are never a status but often the longest visible text on some screens. */
        private val UI_NOISE = setOf(
            "reply", "mute", "forward", "share", "delete", "add status", "tap for more",
            "type a reply", "reply privately",
        )

        private val COMPONENT_SUFFIX =
            WhatsAppStatusAccessibilityService::class.java.name

        /**
         * Whether this build declares the service at all. Only the personal flavour does (see
         * src/personal/AndroidManifest.xml for why) — Plus and Shared hide the Text tab.
         */
        fun isDeclared(context: Context): Boolean =
            context.packageManager.queryIntentServices(
                Intent(SERVICE_INTERFACE).setPackage(context.packageName), 0,
            ).isNotEmpty()

        /** Whether the user has switched this service on in Accessibility settings. */
        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            return enabled.split(':').any { it.substringAfterLast('/').endsWith(COMPONENT_SUFFIX) ||
                it.contains(COMPONENT_SUFFIX) }
        }
    }
}
