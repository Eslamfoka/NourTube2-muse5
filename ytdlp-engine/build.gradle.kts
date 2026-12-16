plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

/**
 * yt-dlp + FFmpeg engine (open-source `youtubedl-android`). It analyzes any public link into a list of
 * qualities and downloads one. It has no UI. The Analyze screen and the download worker live in
 * `:feature-downloads`. Parsing and error classification are pure Kotlin, so they are unit-tested on the JVM.
 */
android {
    namespace = "com.nourtube.app.ytdlp"
    compileSdk = 34
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(libs.youtubedl.android.library)
    api(libs.youtubedl.android.ffmpeg)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
}
