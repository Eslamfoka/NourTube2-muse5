import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.File

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}

group = "com.nourtube.desktop"

// Tracks the phone's versionName so "which desktop build is this?" maps onto a known phone round.
version = "1.15.0"

repositories {
    google()
    mavenCentral()
    maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    maven("https://jitpack.io") // NewPipeExtractor
    maven("https://jogamp.org/deployment/maven") // JogAmp (JCEF/KCEF native bindings)
}

// personal (owner) vs shared (handed out) — mirrors the Android flavors. Pick with -Pflavor=shared.
val flavor: String = (project.findProperty("flavor") as String?)?.takeIf { it == "shared" } ?: "personal"

// Bake the flavor into a generated Kotlin constant so the app knows which build it is at runtime.
val generateFlavor by tasks.registering {
    val outDir = layout.buildDirectory.dir("generated/flavor")
    outputs.dir(outDir)
    val f = flavor
    doLast {
        val pkgDir = File(outDir.get().asFile, "com/nourtube/desktop")
        pkgDir.mkdirs()
        File(pkgDir, "BuildFlavor.kt").writeText(
            """
            package com.nourtube.desktop

            /** Which build this is — the desktop equivalent of the Android product flavors. */
            object BuildFlavor {
                const val FLAVOR = "$f"
                val isShared: Boolean get() = FLAVOR == "shared"
            }
            """.trimIndent() + "\n",
        )
    }
}


/**
 * The QR-transfer fountain codec is compiled from the ANDROID module's source, not copied.
 *
 * Sender and receiver must derive byte-identical block subsets from a sequence number; if the two
 * implementations drift by a single bit, transfers fail *silently* — the progress bar simply never
 * finishes, with nothing to point at. A duplicated copy of this code would drift eventually. These
 * three files are pure Kotlin with no Android imports (checked), so the desktop build can compile
 * the very same source and the two halves cannot disagree by construction.
 */
val qrCodecSources by tasks.registering(Copy::class) {
    from("../app/src/main/kotlin/com/nourtube/app/qrtransfer") {
        // WifiTransferClient rides along: it is pure java.net + coroutines, and the URL guard it
        // carries is a security boundary that must behave identically on both platforms.
        include("FountainCode.kt", "FountainDecoder.kt", "FrameFormat.kt", "WifiTransferClient.kt")
    }
    into(layout.buildDirectory.dir("generated/qrcodec/com/nourtube/app/qrtransfer"))
}

/**
 * The failure vocabulary and stream-selection logic are compiled from the ANDROID modules' source,
 * for the same reason as [qrCodecSources] above and with a different failure mode.
 *
 * These files decide *what the app tells the owner when something breaks* — which of ten kinds a
 * failure is, and which sentence that kind earns. If the phone's copy and the desktop's copy ever
 * drifted, one machine would explain a failure one way and the other machine another way, and the
 * one that had gone wrong would not announce it. A duplicated copy drifts eventually; compiled from
 * one source, the two cannot disagree by construction.
 *
 * Every file here is pure Kotlin — no Android import anywhere in the set (checked). **Keep it that
 * way**: an `android.*` import in any of them breaks this build, and the failure will surface here
 * rather than in the module that introduced it.
 *
 * `from(<module>/src/main/kotlin)` keeps each file's package directories, so what lands in the
 * generated tree already matches its `package` line.
 *
 * A `Sync`, not a `Copy`: a file dropped from the include list must disappear from the generated
 * tree, or it keeps compiling from a stale snapshot that nothing is updating any more.
 */
val sharedCoreSources by tasks.registering(Sync::class) {
    from("../core-common/src/main/kotlin") {
        include(
            // The 10-kind vocabulary, the cause-chain walk, and the wording for every kind.
            "com/nourtube/app/core/common/NetworkFailure.kt",
            // Read-only "should this message mention a VPN?" — its own doc names pure-JVM callers.
            "com/nourtube/app/core/common/VpnState.kt",
            "com/nourtube/app/core/common/AppResult.kt",
            "com/nourtube/app/core/common/AppError.kt",
        )
    }
    from("../core-model/src/main/kotlin") {
        include(
            "com/nourtube/app/core/model/Stream.kt",
            "com/nourtube/app/core/model/StreamOptions.kt",
        )
    }
    from("../extractor-impl/src/main/kotlin") {
        include(
            // NewPipe's exception vocabulary -> NetworkFailureKind, bot challenge included.
            "com/nourtube/app/extractor/impl/ExtractionFailureClassification.kt",
            // parseVideoResolution / bestVideoStream / bestAudioStream / toStreamVariants.
            "com/nourtube/app/extractor/impl/StreamSelection.kt",
            // StreamInfoItem -> Video needs both of these to fill uploadedAtMillis and thumbnailUrl.
            "com/nourtube/app/extractor/impl/UploadDateMapping.kt",
            "com/nourtube/app/extractor/impl/ThumbnailSelection.kt",
            // videoIdFromYoutubeUrl — the desktop's Video.id must be the same bare id the phone
            // uses, or a queue or feed written on one would not resolve on the other.
            "com/nourtube/app/extractor/impl/YoutubeUrlParsing.kt",
        )
    }
    // --- slice 2: the feed, the queue, kids mode and football ---
    from("../core-model/src/main/kotlin") {
        // The model every one of those features operates on. Carries uploadedAtMillis, which the
        // desktop's old YtResult had no equivalent of — the feed windows are unimplementable
        // without it.
        include("com/nourtube/app/core/model/Video.kt")
    }
    from("../library-api/src/main/kotlin") {
        include("com/nourtube/app/library/api/SubscribedChannel.kt")
    }
    from("../core-ui/src/main/kotlin") {
        // Only the badge enum, which uses nothing but multiplatform Compose Color. The card it used
        // to live inside drags in Coil and the rest of the Android UI.
        include("com/nourtube/app/core/ui/components/FeedBadge.kt")
    }
    from("../feature-browse/src/main/kotlin") {
        include(
            // The feed RULES: 24h window, the New category, ordering, badges. The fetching half
            // stays Android-side in SubscriptionsFeedAssembly.kt, which needs ContentSource.
            "com/nourtube/app/feature/browse/SubscriptionsFeedRules.kt",
            "com/nourtube/app/feature/browse/SubscriptionsFeedCache.kt",
            // The 38-channel kids allowlist and the filter over it. Shared rather than copied
            // because a safety list that exists twice drifts, and the drift is silent: a channel
            // switched off on the phone would stay watchable on the PC.
            "com/nourtube/app/feature/browse/KidsChannels.kt",
            "com/nourtube/app/feature/browse/KidsFeedFilter.kt",
        )
    }
    from("../app/src/main/kotlin") {
        include(
            // Which destinations a child may reach. Default-closed: an unrecognised one is refused.
            "com/nourtube/app/kids/KidsModeRules.kt",
            // The queue itself — order, repeat, shuffle, history, retainOnlyChannels.
            "com/nourtube/app/PlayQueue.kt",
            // Football: pure parsers plus the match -> Live TV channel matcher, which is the half
            // the owner called the real value and which the desktop's IptvChannel feeds directly.
            "com/nourtube/app/football/FootballModels.kt",
            "com/nourtube/app/football/ApiFootball.kt",
            "com/nourtube/app/football/MatchChannelFinder.kt",
            "com/nourtube/app/football/MatchDay.kt",
            "com/nourtube/app/football/FootballFollowMatching.kt",
            "com/nourtube/app/football/TeamForm.kt",
            "com/nourtube/app/football/FootballLiveMerge.kt",
            // How a saved queue is written down. Both platforms must encode it identically.
            "com/nourtube/app/PlayQueueCodec.kt",
        )
    }
    into(layout.buildDirectory.dir("generated/sharedcore"))
}

/**
 * Deliberately NOT shared: `SubscriptionsFeedRefresher.kt`.
 *
 * It is pure Kotlin, but it is written against `library-api`'s repository interfaces
 * (`SubscriptionsRepository`, `SubscriptionsFeedStore`, `KidsModeSettings`) and `extractor-api`'s
 * `ContentSource` — a dependency graph that exists to be satisfied by Hilt on Android. Dragging all
 * of that in to reuse ~130 lines would import the phone's whole storage architecture into a desktop
 * app that keeps its state in a JSON file. The desktop writes its own refresher over the shared
 * *assembly* functions, which are where the actual feed rules live.
 */

/**
 * The Android modules' own tests for the files above, compiled and run against the DESKTOP build.
 *
 * This is what makes [sharedCoreSources] more than a convenience: 654 lines of already-passing
 * tests must keep passing here, unchanged. The day the shared logic stops behaving identically on
 * the two platforms, this goes red — which is the only way "the two cannot disagree" stays a fact
 * rather than a comment. They are plain JUnit 4 with no Robolectric and no Android import, which is
 * why they run here at all.
 */
val sharedCoreTestSources by tasks.registering(Sync::class) {
    from("../core-common/src/test/kotlin") {
        include("com/nourtube/app/core/common/NetworkFailureTest.kt")
    }
    from("../extractor-impl/src/test/kotlin") {
        include(
            "com/nourtube/app/extractor/impl/ExtractionFailureClassificationTest.kt",
            "com/nourtube/app/extractor/impl/StreamSelectionTest.kt",
        )
    }
    from("../feature-browse/src/test/kotlin") {
        include(
            "com/nourtube/app/feature/browse/SubscriptionsFeedCacheTest.kt",
            "com/nourtube/app/feature/browse/SubscriptionsFeedAssemblyTest.kt",
            "com/nourtube/app/feature/browse/KidsFeedFilterTest.kt",
            "com/nourtube/app/feature/browse/KidsChannelsTest.kt",
        )
    }
    from("../app/src/test/kotlin") {
        include(
            "com/nourtube/app/kids/KidsModeRulesTest.kt",
            "com/nourtube/app/PlayQueueTest.kt",
            "com/nourtube/app/football/ApiFootballTest.kt",
            "com/nourtube/app/football/ApiFootballDetailTest.kt",
            "com/nourtube/app/football/FootballModelsTest.kt",
            "com/nourtube/app/football/MatchChannelFinderTest.kt",
            "com/nourtube/app/football/MatchDayTest.kt",
            )
    }
    into(layout.buildDirectory.dir("generated/sharedcoretest"))
}

kotlin {
    jvmToolchain(17)
    sourceSets["main"].kotlin.srcDir(generateFlavor)
    sourceSets["main"].kotlin.srcDir(qrCodecSources)
    sourceSets["main"].kotlin.srcDir(sharedCoreSources)
    sourceSets["test"].kotlin.srcDir(sharedCoreTestSources)
}

// Headless smoke test of the non-GUI code paths (network, download, bundled data). See SmokeTest.kt.
tasks.register<JavaExec>("runSmokeTest") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.SmokeTestKt")
    classpath = sourceSets["main"].runtimeClasspath
    // Force the shared flavor's bundled account for the login test.
    systemProperty("nourtube.flavor", "shared")
}

// Diagnostic: real YouTube extraction, full exception chain. See ExtractDiagTest.kt.
tasks.register<JavaExec>("runExtractDiag") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.ExtractDiagTestKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Diagnostic: why YouTube playback fails under a device-level VPN. See VpnRoutingDiag.kt.
tasks.register<JavaExec>("runVpnRoutingDiag") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.VpnRoutingDiagKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Headless end-to-end test of the Wi-Fi fast path: real server, real client, real socket.
tasks.register<JavaExec>("runWifiTest") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.WifiTransferTestKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Headless test of the real VPN connect flow (needs NOURTUBE_OPENVPN pointing at openvpn.exe).
tasks.register<JavaExec>("runVpnTest") {
    group = "verification"
    mainClass.set("com.nourtube.desktop.VpnConnectTestKt")
    classpath = sourceSets["main"].runtimeClasspath
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")
    // YouTube search/extraction — the same library the Android app uses.
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.26.3")
    // IPTV playback via the same libVLC engine the Android app uses, through desktop bindings.
    implementation("uk.co.caprica:vlcj:4.8.3")
    // Embedded Chromium browser (JCEF wrapper) — downloads the CEF native bundle on first run.
    implementation("dev.datlag:kcef:2024.04.20.4")
    // Annotations only (2 KB). The shared PlayQueue and SubscriptionsFeedCache carry @Inject and
    // @Singleton because Hilt constructs them on the phone; the desktop just constructs them itself,
    // but the annotations still have to resolve at compile time.
    implementation("javax.inject:javax.inject:1")
    // The football parsers use kotlinx-serialization's JSON element API (no @Serializable classes,
    // so the runtime alone is enough — no compiler plugin).
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    // QR transfer: ZXing is pure Java, so the exact same encoder the phone uses runs here too.
    implementation("com.google.zxing:core:3.5.3")
    // Webcam capture for RECEIVING on the PC. Pure Java with bundled native drivers, no OpenCV --
    // JavaCV would have added ~100MB to a distributable that is already large.
    implementation("com.github.sarxos:webcam-capture:0.3.12")

    // JUnit 4, not 5: the Android modules' inherited tests are written against org.junit.Test and
    // org.junit.Assert, and the whole point of sharedCoreTestSources is that they compile UNCHANGED.
    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}

// Deterministic, offline verification of the logic. Kept separate from the live run*Test tasks
// below, which hit the real network and therefore pass or fail on YouTube's mood that day.
tasks.test {
    useJUnit()
    testLogging { events("passed", "skipped", "failed") }
}

compose.desktop {
    application {
        mainClass = "com.nourtube.desktop.MainKt"
        // The embedded Chromium browser (JCEF) reaches into java.desktop internals; open them up.
        jvmArgs += listOf(
            "--add-opens=java.base/java.lang=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-opens=java.desktop/java.awt.peer=ALL-UNNAMED",
        )
        nativeDistributions {
            // Bundle libVLC's native runtime (vlc-runtime/windows/vlc) so users need no VLC install —
            // the desktop app ships the same engine as the phone. Files under windows/ land next to
            // the app; found at runtime via compose.application.resources.dir (see Main.kt).
            appResourcesRootDir.set(project.layout.projectDirectory.dir("vlc-runtime"))
            // Msi = installer; the portable no-install build is `createDistributable` (an app image).
            targetFormats(TargetFormat.Msi)
            packageName = if (flavor == "shared") "NourTube" else "NourTube Personal"
            packageVersion = "1.15.0"
            description = "NourTube Desktop"
            vendor = "NourTube"
        }
    }
}
