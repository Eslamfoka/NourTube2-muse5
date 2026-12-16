plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.nourtube.app"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.nourtube.app"
        minSdk = 26
        targetSdk = 34
        // Bump on every build shared with others so the Round 9 remote-update gate can compare
        // "installed vs required" (RemoteUpdateGate / RemoteUpdateConfig.min_version_code).
        /**
         * The app's Settings offer System / English / Arabic and nothing else, but AndroidX and
         * Compose ship translations for around eighty locales that all land in resources.arsc. This
         * keeps the two that can actually be selected.
         */
        resourceConfigurations += listOf("en", "ar")

        versionCode = (project.findProperty("ciVersionCode") as String?)?.toIntOrNull() ?: 94
        versionName = "1.18.0"
    }
    buildFeatures { compose = true }

    /**
     * Three audiences, one codebase (R27; `plus` added v1.11.0).
     *
     * - **personal** — the owner's own build. Ships no `default_subscriptions.json`, so the seeder
     *   finds no asset and does nothing. The only build that can read the usage dashboard.
     * - **shared** — the build handed to family. Bundles the owner's exported subscription
     *   list (`app/src/shared/assets/default_subscriptions.json`), which a brand-new install
     *   subscribes on first launch so Home and Subscriptions have content immediately, **and** the
     *   owner's IPTV line, so those users never see a sign-in screen.
     * - **plus** ("NourTube Plus") — everything `shared` has **except** the bundled IPTV line: its
     *   users sign in with their own subscription, so the normal login / sign-out / switch-account
     *   controls stay live. For handing the app to people who already pay for their own service
     *   without also handing them the owner's account.
     *
     *   Note the trap this flavour introduced: "has no bundled IPTV account" used to be a reliable
     *   test for "this is the owner's build", and `plus` breaks it. Anything owner-only must check
     *   `BuildAudience.isOwnerBuild` instead — see that class.
     *
     * Same applicationId, so either can upgrade over the other and the forced-update gate keeps
     * working unchanged. The seeder's own guards mean this split is belt-and-braces rather than
     * load-bearing: it never seeds an install that already has subscriptions, so even the shared
     * APK would leave the owner's library alone. The flavours exist so a shared APK can be handed
     * over with no doubt about what's in it.
     *
     * NOTE: adding flavours renames every variant task — `assembleRelease` becomes
     * `assemblePersonalRelease` / `assembleSharedRelease`, `testDebugUnitTest` becomes
     * `testPersonalDebugUnitTest`. See HANDOFF.md's runbook.
     */
    flavorDimensions += "audience"
    productFlavors {
        create("personal") {
            dimension = "audience"
            resValue("string", "app_name", "NourTube")
            resValue("bool", "auto_update_enabled", "true")
            resValue("string", "update_config_url",
                "https://raw.githubusercontent.com/Eslamfoka/nourtubeapk/main/update.json")
        }
        /**
         * NourTube Plus. Same hand-out shape as `shared` (own applicationId, own update config,
         * bundled subscription seed) minus the IPTV line — see this block's KDoc above.
         */
        create("plus") {
            dimension = "audience"
            versionNameSuffix = "-plus"
            applicationIdSuffix = ".plus"
            resValue("string", "app_name", "NourTube Plus")
            resValue("bool", "auto_update_enabled", "true")
            // Its own config for the same reason `shared` needs one: update.json points at the
            // personal APK, a different package this build must never install over itself.
            resValue("string", "update_config_url",
                "https://raw.githubusercontent.com/Eslamfoka/nourtubeapk/main/update-plus.json")
        }
        create("shared") {
            dimension = "audience"
            versionNameSuffix = "-shared"
            // A distinct applicationId makes this a separate app to Android, so both can be
            // installed side by side (R27, owner's request — they want to run the two together).
            //
            // Consequences, all handled: the FileProvider authority is already derived from
            // `${'$'}{applicationId}` in the manifest and `context.packageName` in code, so it follows
            // automatically; and the forced-update gate is DISABLED below, because update.json points
            // at the personal APK — a different package, which this build must never try to install
            // over itself. The shared build is handed out and updated by hand.
            applicationIdSuffix = ".shared"
            resValue("string", "app_name", "NourTube")  // label only; package stays .shared
            // Auto-update works here too now (R27): it just needs its OWN config, because
            // update.json points at the personal APK — a different package, which this build must
            // never install over itself. update-shared.json points at the Shared APK instead.
            resValue("bool", "auto_update_enabled", "true")
            resValue("string", "update_config_url",
                "https://raw.githubusercontent.com/Eslamfoka/nourtubeapk/main/update-shared.json")
        }
    }
    // Split the APK per ABI so each install carries only one architecture's native libraries
    // (the OpenVPN engine alone is ~34 MB across all 4 ABIs). arm64-v8a is the build for modern
    // phones; no universal APK, so the fat combined APK is no longer produced.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = false
        }
    }
    // Name the output APKs "NourTubeV1-<abi>.apk" instead of the Gradle default
    // ("app-<abi>-<buildtype>.apk"), so the installable file is recognizable at a glance.
    applicationVariants.all {
        outputs.all {
            val abi = filters.find { it.filterType == "ABI" }?.identifier
            // The flavour is part of the name so the personal and shared APKs can't overwrite each
            // other in the outputs folder — and so it's obvious which file is which when sharing one.
            val flavor = flavorName.replaceFirstChar { it.uppercase() }
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                if (abi != null) "NourTubeV1-$flavor-$abi.apk" else "NourTubeV1-$flavor.apk"
        }
    }
    // Self-signed release signing (personal-use app, sideloaded — not a store upload). The
    // keystore lives in-repo so any machine can rebuild an installable release; the passwords
    // protect nothing sensitive (the key only proves "same app" for upgrade installs).
    signingConfigs {
        // NourTube2: ONE fixed key for every CI debug build, so a new APK upgrades the previous one
        // in place. The keystore and its password live in GitHub Actions secrets, not in the repo.
        val ciKeystore = System.getenv("NT2_KEYSTORE_FILE")
        if (ciKeystore != null) {
            create("nt2ci") {
                storeFile = file(ciKeystore)
                storePassword = System.getenv("NT2_KEYSTORE_PASS")
                keyAlias = "nt2"
                keyPassword = System.getenv("NT2_KEYSTORE_PASS")
            }
        }
        create("release") {
            storeFile = rootProject.file("keystore/nourtube-release.jks")
            storePassword = "nourtube2026"
            keyAlias = "nourtube"
            keyPassword = "nourtube2026"
        }
    }
    buildTypes {
        // Debug builds install NEXT TO the real app as "NourTube Dev" (own package, own data), so a
        // test build never needs the owner's signed NourTube uninstalled. Releases are unaffected.
        debug {
            applicationIdSuffix = ".nourtube2"
            resValue("string", "app_name", "NourTube2")
            // NourTube2 updates itself from its OWN public feed (never the original app's).
            resValue("bool", "auto_update_enabled", "true")
            resValue("string", "update_config_url",
                "https://raw.githubusercontent.com/Eslamfoka/NourTube2-apk/main/update.json")
            signingConfigs.findByName("nt2ci")?.let { signingConfig = it }
        }
        release {
            // NourTube2 identity, same as debug: a release build must install OVER the feed's
            // debug builds (same package + same CI key) and keep updating from NourTube2's own
            // feed - never the original app's package or feed. The first R8 smoke test caught
            // the miss: the release APK installed as com.nourtube.app and could not be launched
            // as NourTube2 at all.
            applicationIdSuffix = ".nourtube2"
            resValue("string", "app_name", "NourTube2")
            resValue("bool", "auto_update_enabled", "true")
            resValue("string", "update_config_url",
                "https://raw.githubusercontent.com/Eslamfoka/NourTube2-apk/main/update.json")
            // R8 + resource shrinking: the debug APKs the user was installing were ~91 MB and
            // felt slow — most of that is unminified debug dex + uncompressed native libs.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Owner-approved R8 trial (2026-12-03): CI release builds must keep the FIXED CI key
            // (nt2ci) — the in-repo release key is a different signature, and his phone would
            // refuse the upgrade install over a CI-keyed build. The in-repo key is the local
            // fallback only.
            // NO fallback (2026-12-14): the in-repo key's password is committed above, and it is a
            // different signature from the CI key the installed NourTube2 carries, so an APK signed
            // with it can never update the owner's phone. Without the CI key the release builds
            // UNSIGNED — it cannot be installed by mistake, and a wrong key can never ship.
            signingConfig = signingConfigs.findByName("nt2ci")
        }
    }
    packaging {
        // Compress the native libs inside the APK (libVLC + OpenVPN are the bulk of the file).
        // Costs a one-time extraction at install; shrinks the sideloaded .apk dramatically.
        jniLibs.useLegacyPackaging = true
    }
    compileOptions {
        // :extractor-impl enables core library desugaring (required by NewPipeExtractor on
        // minSdk < 33); AGP requires every module that consumes a desugaring-enabled library to
        // also enable it, or :app:checkDebugAarMetadata fails the build outright.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":core-common"))
    implementation(project(":core-ui"))
    // Chromecast, for phones that HAVE Play Services (friends on shared/plus). Guarded at runtime
    // -- the owner's Huawei has no GMS, which is why DLNA exists beside this and stays the
    // primary path. See ChromecastController.
    implementation(libs.play.services.cast.framework)
    implementation(libs.androidx.mediarouter)
    implementation(project(":extractor-api"))
    implementation(project(":extractor-impl"))
    implementation(project(":player"))
    implementation(project(":feature-browse"))
    implementation(project(":feature-downloads"))
    implementation(project(":feature-library"))
    implementation(project(":vip-api"))
    implementation(project(":vip-impl"))
    implementation(project(":vip-billing"))
    implementation(project(":vip-ui"))
    implementation(project(":library-api"))
    implementation(project(":library-impl"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.android.material)
    // MediaStyle notification (music-player look) for IPTV background playback.
    implementation("androidx.media:media:1.7.0")
    // On-device OCR (Tesseract) for "Extract text from a status photo" — supports Arabic + English
    // offline. ML Kit was rejected because its on-device text recognition has no Arabic model.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.7.0")
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    // B6: parsing the VPN server API's JSON (pure, unit-tested parseVpnServers). Only the runtime is
    // needed -- JsonElement navigation, no @Serializable codegen -- so no serialization plugin.
    implementation(libs.kotlinx.serialization.json)
    // ics-openvpn native OpenVPN engine (de.blinkt.openvpn), with prebuilt .so for all 4 ABIs.
    //
    // **Local, patched AAR — deliberately not the Maven coordinate.** The published
    // `com.github.appstacks0:openvpn:1.0.9` predates Android 12 and creates every PendingIntent with
    // a hardcoded flags argument of 0. Since API 31 the platform requires FLAG_IMMUTABLE or
    // FLAG_MUTABLE and throws IllegalArgumentException otherwise — thrown from
    // OpenVPNService.onStartCommand, i.e. the instant a tunnel starts, which killed the whole app
    // every time a server was tapped (0.20.3/0.20.4, Android 12 / HONOR VNE-N41). Nothing in this
    // app can influence that argument: it's a constant in the library's bytecode.
    //
    // So `libs/openvpn-1.0.9-pi-patched.aar` is 1.0.9 with all 7 of those call sites rewritten to
    // pass FLAG_IMMUTABLE (none of them need mutability — they launch a fixed Activity/Service, no
    // inline replies or bubbles). The patch is reproducible: `tools/PatchPendingIntents.java`
    // performs it with ASM and fails loudly if the library shape ever changes such that it would be
    // a no-op. See `tools/README-openvpn-patch.md`.
    //
    // 1.0.9 is the newest published build (checked against JitPack; the `master` build is byte-identical
    // in this respect), so there is no upstream version to move to instead.
    implementation(files("libs/openvpn-1.0.9-pi-patched.aar"))
    // The AAR's declared transitive dependency, which a local file dependency doesn't carry.
    implementation("androidx.appcompat:appcompat:1.7.0")
    // EventBus is NOT in the library's POM — that's a packaging bug in the published artifact, not
    // something the local-AAR switch caused: `OpenVPNService.updateState` calls
    // `EventBus.getDefault().postSticky(...)`, so the Maven coordinate would have crashed here too.
    // Nothing reached that code until 0.20.6, because every earlier attempt died before the tunnel
    // came up. Then it connected and immediately took the app down with:
    //   NoClassDefFoundError: Failed resolution of: Lorg/greenrobot/eventbus/EventBus;
    //     at OpenVPNService.updateState  (thread "OpenVPNManagementThread")
    // The library only ever calls getDefault() + postSticky(), so the plain runtime is enough — no
    // annotation processor, no index. Verified by disassembling every class in the AAR: EventBus,
    // SpongyCastle and appstacks.vpn.core were the only third-party packages referenced, and of
    // those only EventBus is neither bundled in the AAR nor generated by AGP.
    implementation("org.greenrobot:eventbus:3.3.1")
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)
    // IptvDownloadWorker (P6 movie/series HLS download) is a @HiltWorker -- needs the androidx.hilt
    // codegen too, mirroring feature-downloads' DownloadWorker (see its build.gradle.kts).
    ksp(libs.androidx.hilt.compiler)

    // Round 5 Task 11's PopupPlayerService hosts a view-based androidx.media3.ui.PlayerView
    // directly (no Compose involved -- it's a raw WindowManager overlay window) and reads
    // PlayerConnection's androidx.media3.common.Player -- both media3-ui and media3-common need to
    // be on :app's own compile classpath since :player declares them as `implementation`, not `api`
    // (see the removed testImplementation comment below, which used to carry media3-common alone
    // for test-only use before this main dependency existed).
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    // v1.11.8: the TikTok feed's inline preview moved from libVLC to Media3, so :app now needs the
    // ExoPlayer artifact directly. Already in the APK via :player, so this adds no download and no
    // size -- it only makes the dependency explicit where it is now used. (libvlc-all STAYS: IPTV
    // live channels still require it, so this is not a size win and should not be sold as one.)
    implementation(libs.androidx.media3.exoplayer)

    // QR transfer (screen -> camera file transfer). ZXing rather than ML Kit deliberately: ML Kit's
    // barcode scanner needs Google Play Services in its usual form, and the owner's Huawei often
    // has none. ZXing is pure Java, encodes and decodes, and adds no Google dependency.
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    // External Browser tab's site-shortcut favicons (loaded from Google's favicon service).
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.squareup.okhttp)

    // Browser pull-to-refresh. The View-based SwipeRefreshLayout (rather than Compose's
    // PullToRefreshBox) because the thing being pulled IS a View: SwipeRefreshLayout asks its child
    // WebView directly whether it can still scroll up, so the gesture only arms at the top of the
    // page and never fights in-page scrolling. Compose's version would need nested-scroll interop
    // through AndroidView to learn the same thing.
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")

    // Phase 1 IPTV: libVLC (FFmpeg-based) plays live IPTV streams (raw MPEG-TS/RTMP/exotic codecs)
    // that ExoPlayer can't. Native .so libs ship per-ABI; the existing ABI split keeps install size sane.
    implementation(libs.libvlc.all)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    // media3-common no longer needs its own testImplementation line (Round 5 Task 9's reason for
    // it -- VideoActionsViewModelTest's PlayerConnection.player fake -- still applies, but
    // testImplementation already extends the main `implementation` above, which now carries it).

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
