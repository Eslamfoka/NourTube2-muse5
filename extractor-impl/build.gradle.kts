plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.nourtube.app.extractor.impl"
    compileSdk = 34
    defaultConfig { minSdk = 26 }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":core-common"))
    implementation(project(":extractor-api"))
    // Muse 5: yt-dlp playback fallback when YouTube refuses the primary client (VPN).
    implementation(project(":ytdlp-engine"))
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.newpipe.extractor)
    implementation(libs.squareup.okhttp)
    // StreamInfoCache uses Mutex + async to de-duplicate concurrent fetches for the same video id.
    implementation(libs.kotlinx.coroutines.core)
    // NewPipeExtractor requires core library desugaring on minSdk < 33; the "_nio" artifact adds
    // java.nio API desugaring on top of the base set, which NewPipeExtractor also relies on.
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
