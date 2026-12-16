package com.nourtube.app

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val CRASH_FILE = "last_crash.txt"

/** Keep reports readable — a full trace is long, and only the top of it identifies the fault. */
private const val MAX_TRACE_CHARS = 6_000

/**
 * Records why the app died, so the next launch can say so.
 *
 * NourTube is sideloaded onto one phone with no adb attached and no crash service behind it. When
 * something takes the process down, all the owner can report is "the app close" — which is not
 * enough to fix anything, and cost a whole round of guessing on the 0.20.0 VPN crash. This installs
 * an uncaught-exception handler that writes the stack trace to the app's private storage before the
 * process goes, then hands off to the platform's handler so the system still does its normal thing.
 *
 * [readAndClear] is called once on the next launch; the UI shows the report and the file is deleted,
 * so the same crash is never reported twice.
 *
 * Nothing here leaves the device.
 */
object CrashReporter {

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Wrapped: a failure while recording the crash must not replace the crash, and must
            // never stop the platform handler from running.
            runCatching { write(appContext, thread.name, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun write(context: Context, threadName: String, error: Throwable) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        // Read the version from the package rather than BuildConfig: this module doesn't enable the
        // buildConfig feature, and turning it on just for two strings isn't worth the build change.
        val version = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (build ${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)})"
        }.getOrDefault("unknown version")

        val report = buildString {
            appendLine("NourTube $version")
            appendLine("$stamp · thread \"$threadName\"")
            appendLine("Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine()
            append(trace.take(MAX_TRACE_CHARS))
            if (trace.length > MAX_TRACE_CHARS) appendLine("… (trace truncated)")
        }
        File(context.filesDir, CRASH_FILE).writeText(report)
    }

    /** The last crash report, or null. Deletes the file, so it's shown exactly once. */
    fun readAndClear(context: Context): String? {
        val file = File(context.applicationContext.filesDir, CRASH_FILE)
        if (!file.exists()) return null
        val report = runCatching { file.readText() }.getOrNull()
        runCatching { file.delete() }
        return report?.takeIf { it.isNotBlank() }
    }
}
