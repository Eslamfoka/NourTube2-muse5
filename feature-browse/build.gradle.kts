plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.nourtube.app.feature.browse"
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
    implementation(project(":core-common"))
    implementation(project(":core-ui"))
    implementation(project(":extractor-api"))
    implementation(project(":library-api"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    // SAF file-picker launcher for Takeout subscriptions import (see SubscriptionsScreen).
    implementation(libs.androidx.activity.compose)
    ksp(libs.hilt.compiler)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    // SearchScreen's back arrow; the base material3 artifact doesn't bundle an icon pack (see
    // core-ui's/player's build.gradle.kts for the same dependency, added for the same reason).
    implementation(libs.compose.material.icons.extended)
    // Real thumbnail loading for the Browse list; coil-network-okhttp provides the actual
    // http(s) fetch engine -- coil-compose alone only wires up the `AsyncImage` composable and
    // in-memory/disk caching, not network fetching (Coil 3.x moved networking to a separate,
    // swappable artifact).
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
