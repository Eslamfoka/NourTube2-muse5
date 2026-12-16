plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.nourtube.app.core.ui"
    compileSdk = 34
    defaultConfig { minSdk = 26 }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core-model"))
    // NetworkFailureStrings maps :core-common's failure vocabulary onto this module's translated
    // resources, so the sentence the user reads follows the app language while the classification
    // stays where the extractor, the player and the IPTV client all share it.
    api(project(":core-common"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    // Voice search needs rememberLauncherForActivityResult to hand the query to the
    // SYSTEM recognizer -- this app never records audio itself.
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    // Shared VideoCard thumbnail/avatar loading; coil-network-okhttp provides the actual
    // http(s) fetch engine -- coil-compose alone only wires up the `AsyncImage` composable and
    // in-memory/disk caching, not network fetching (Coil 3.x moved networking to a separate,
    // swappable artifact). Same rationale as feature-browse's now-removed Coil dependencies.
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    testImplementation(libs.junit)
}
