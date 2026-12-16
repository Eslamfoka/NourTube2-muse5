# NourTube Scaffold Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Stand up the NourTube Android project skeleton — a multi-module Gradle/Kotlin structure with a fully working VIP entitlement system (local persistence, promo-code redemption, paywall UI, one live gated feature) and stub browse/player/downloads screens wired through a swappable fake content source.

**Architecture:** 13-module Gradle project. Pure-Kotlin `-api`/`-model`/`-common` modules define contracts with zero Android dependency; Android-library `-impl`/`-ui` modules provide concrete implementations; `:app` is the sole composition root that binds every interface to its implementation via Hilt. Feature modules (`:player`, `:feature-browse`, `:feature-downloads`) depend only on `-api` modules, never on `-impl`, so the extractor and the VIP backend can each be swapped later without touching feature code.

**Tech Stack:** Kotlin 2.0.21, Jetpack Compose (Material 3), Hilt 2.52 (via KSP), Jetpack DataStore (Preferences), Coroutines/Flow, AGP 8.6.1, Gradle 8.7, JUnit4 + kotlinx-coroutines-test + Turbine for tests.

## Global Constraints

- Package root / `applicationId`: `com.nourtube.app` — exact value approved by the user, do not change.
- `compileSdk = 34`, `minSdk = 26`, `targetSdk = 34` for every Android module (minSdk 26 means `java.time.*` is available on-device with no core-library-desugoring config needed).
- No Google Play Billing anywhere in this scaffold — distribution is sideload-only per the approved spec (`docs/superpowers/specs/2026-07-06-nourtube-vip-scaffold-design.md`). VIP purchase paths are promo-code and a future backend/Stripe integration only.
- Feature modules (`:player`, `:feature-browse`, `:feature-downloads`) may depend on `:core-*` modules freely, but for extractor/VIP access depend **only** on `:extractor-api` / `:vip-api` — never on `:extractor-impl`, `:vip-impl`, or `:vip-billing`. This is enforced by Gradle module dependencies (the `-impl` module is simply not on the classpath), not convention.
- All production Kotlin files use 4-space indentation, one top-level class/object per file, package matching directory path under `src/main/kotlin`.
- Toolchain versions are pinned and already validated together on this machine (see Prerequisites) — do not bump versions mid-plan without re-validating.

## Prerequisites (already done, described here for reproducibility)

- JDK 17 installed at `D:\dev-tools\jdk-17`.
- Android SDK installed at `D:\dev-tools\android-sdk` with `platform-tools`, `platforms;android-34`, `build-tools;34.0.0`, licenses accepted.
- Gradle 8.7 installed standalone at `D:\dev-tools\gradle-8.7` (in addition to the project's own Gradle wrapper — see note below).
- `JAVA_HOME`, `ANDROID_HOME`, and `PATH` (including `D:\dev-tools\jdk-17\bin`, `D:\dev-tools\android-sdk\platform-tools`, `D:\dev-tools\gradle-8.7\bin`) are set as persistent Windows User environment variables. Open a **new** shell for these to take effect.
- **Use the `gradle` command (not `./gradlew`) for every command in this plan.** The checked-in Gradle wrapper (`gradlew`/`gradlew.bat`, pointing at the standard `https://services.gradle.org/...` distribution URL) is left in the repo for portability to other machines/CI, but its built-in downloader has a hardcoded 10-second read timeout that this network occasionally exceeds mid-download. The standalone `gradle` binary on PATH is the exact same Gradle 8.7 and has already been validated end-to-end against this project's plugin/library versions (AGP 8.6.1, Kotlin 2.0.21, KSP 2.0.21-1.0.28, Hilt 2.52) with a successful `BUILD SUCCESSFUL`.
- `local.properties` (gitignored) must exist at the repo root with `sdk.dir=D:/dev-tools/android-sdk` — Task 1 creates it.

## Task 1: Root Gradle skeleton and module topology

**Files:**
- Create: `settings.gradle.kts`
- Create: `build.gradle.kts`
- Create: `gradle.properties`
- Create: `local.properties`
- Create: `gradle/libs.versions.toml`
- Create: `core-model/build.gradle.kts`
- Create: `core-common/build.gradle.kts`
- Create: `vip-api/build.gradle.kts`
- Create: `extractor-api/build.gradle.kts`
- Create: `core-ui/build.gradle.kts`, `core-ui/src/main/AndroidManifest.xml`
- Create: `extractor-impl/build.gradle.kts`, `extractor-impl/src/main/AndroidManifest.xml`
- Create: `vip-impl/build.gradle.kts`, `vip-impl/src/main/AndroidManifest.xml`
- Create: `vip-billing/build.gradle.kts`, `vip-billing/src/main/AndroidManifest.xml`
- Create: `vip-ui/build.gradle.kts`, `vip-ui/src/main/AndroidManifest.xml`
- Create: `player/build.gradle.kts`, `player/src/main/AndroidManifest.xml`
- Create: `feature-browse/build.gradle.kts`, `feature-browse/src/main/AndroidManifest.xml`
- Create: `feature-downloads/build.gradle.kts`, `feature-downloads/src/main/AndroidManifest.xml`
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Produces: the complete Gradle module graph (`:core-model`, `:core-common`, `:core-ui`, `:extractor-api`, `:extractor-impl`, `:player`, `:feature-browse`, `:feature-downloads`, `:vip-api`, `:vip-impl`, `:vip-billing`, `:vip-ui`, `:app`) with every module's final `build.gradle.kts` (pure-Kotlin modules never need another Gradle edit for the rest of this plan; Android modules only gain source files in later tasks).

- [ ] **Step 1: Create `gradle/libs.versions.toml`**

```toml
[versions]
agp = "8.6.1"
kotlin = "2.0.21"
ksp = "2.0.21-1.0.28"
coroutines = "1.9.0"
hilt = "2.52"
composeBom = "2024.09.03"
activityCompose = "1.9.2"
navigationCompose = "2.8.0"
lifecycle = "2.8.6"
datastore = "1.1.1"
junit = "4.13.2"
turbine = "1.1.0"
hiltNavigationCompose = "1.2.0"
coreKtx = "1.13.1"

[libraries]
kotlinx-coroutines-core = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-core", version.ref = "coroutines" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }
turbine = { module = "app.cash.turbine:turbine", version.ref = "turbine" }
junit = { module = "junit:junit", version.ref = "junit" }
androidx-core-ktx = { module = "androidx.core:core-ktx", version.ref = "coreKtx" }
androidx-lifecycle-viewmodel-compose = { module = "androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "lifecycle" }
androidx-lifecycle-runtime-compose = { module = "androidx.lifecycle:lifecycle-runtime-compose", version.ref = "lifecycle" }
androidx-activity-compose = { module = "androidx.activity:activity-compose", version.ref = "activityCompose" }
androidx-navigation-compose = { module = "androidx.navigation:navigation-compose", version.ref = "navigationCompose" }
androidx-datastore-preferences = { module = "androidx.datastore:datastore-preferences", version.ref = "datastore" }
compose-bom = { module = "androidx.compose:compose-bom", version.ref = "composeBom" }
compose-ui = { module = "androidx.compose.ui:ui" }
compose-ui-tooling = { module = "androidx.compose.ui:ui-tooling" }
compose-ui-tooling-preview = { module = "androidx.compose.ui:ui-tooling-preview" }
compose-material3 = { module = "androidx.compose.material3:material3" }
compose-material-icons-extended = { module = "androidx.compose.material:material-icons-extended" }
hilt-android = { module = "com.google.dagger:hilt-android", version.ref = "hilt" }
hilt-compiler = { module = "com.google.dagger:hilt-android-compiler", version.ref = "hilt" }
hilt-navigation-compose = { module = "androidx.hilt:hilt-navigation-compose", version.ref = "hiltNavigationCompose" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
android-library = { id = "com.android.library", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
hilt = { id = "com.google.dagger.hilt.android", version.ref = "hilt" }
```

- [ ] **Step 2: Create `settings.gradle.kts`**

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "NourTube"

include(
    ":app",
    ":core-model",
    ":core-common",
    ":core-ui",
    ":extractor-api",
    ":extractor-impl",
    ":player",
    ":feature-browse",
    ":feature-downloads",
    ":vip-api",
    ":vip-impl",
    ":vip-billing",
    ":vip-ui",
)
```

- [ ] **Step 3: Create root `build.gradle.kts`**

```kotlin
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}
```

- [ ] **Step 4: Create `gradle.properties`**

```properties
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
```

- [ ] **Step 5: Create `local.properties` (not committed — already gitignored)**

```properties
sdk.dir=D:/dev-tools/android-sdk
```

- [ ] **Step 6: Create the four pure-Kotlin module build files**

`core-model/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    testImplementation(libs.junit)
}
```

`core-common/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
```

`vip-api/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core-model"))
    implementation(libs.kotlinx.coroutines.core)
}
```

`extractor-api/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core-model"))
    implementation(libs.kotlinx.coroutines.core)
}
```

- [ ] **Step 7: Create the Android-library module build files and manifests**

For each of the following, create `src/main/AndroidManifest.xml` with this exact content:
```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android" />
```
in: `core-ui/`, `extractor-impl/`, `vip-impl/`, `vip-billing/`, `vip-ui/`, `player/`, `feature-browse/`, `feature-downloads/`.

`core-ui/build.gradle.kts`:
```kotlin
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
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
}
```

`extractor-impl/build.gradle.kts`:
```kotlin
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":extractor-api"))
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
```

`vip-impl/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.nourtube.app.vip.impl"
    compileSdk = 34
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":core-common"))
    implementation(project(":vip-api"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
```

`vip-billing/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.nourtube.app.vip.billing"
    compileSdk = 34
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":vip-api"))
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
```

`vip-ui/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.nourtube.app.vip.ui"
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
    implementation(project(":core-ui"))
    implementation(project(":vip-api"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
```

`player/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.nourtube.app.player"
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
    implementation(project(":core-ui"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
}
```

`feature-browse/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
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
    implementation(project(":core-ui"))
    implementation(project(":extractor-api"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
```

`feature-downloads/build.gradle.kts`:
```kotlin
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.nourtube.app.feature.downloads"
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
    implementation(project(":core-ui"))
    implementation(project(":vip-api"))
    implementation(project(":vip-ui"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
```

- [ ] **Step 8: Create `app/build.gradle.kts` and its placeholder manifest**

`app/src/main/AndroidManifest.xml` (placeholder — Task 14 replaces this with the real one):
```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android" />
```

`app/build.gradle.kts`:
```kotlin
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
        versionCode = 1
        versionName = "0.1.0"
    }
    buildFeatures { compose = true }
    buildTypes {
        release { isMinifyEnabled = false }
    }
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
    implementation(project(":extractor-impl"))
    implementation(project(":player"))
    implementation(project(":feature-browse"))
    implementation(project(":feature-downloads"))
    implementation(project(":vip-api"))
    implementation(project(":vip-impl"))
    implementation(project(":vip-billing"))
    implementation(project(":vip-ui"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
}
```

- [ ] **Step 9: Verify the whole module graph configures**

Run: `gradle help --no-daemon`
Expected: `BUILD SUCCESSFUL`, with no plugin resolution or dependency errors. (This exercises every module's `build.gradle.kts` and every `project(":...")` reference at once.)

- [ ] **Step 10: Commit**

```bash
git add settings.gradle.kts build.gradle.kts gradle.properties gradle/libs.versions.toml \
  core-model/build.gradle.kts core-common/build.gradle.kts vip-api/build.gradle.kts extractor-api/build.gradle.kts \
  core-ui/build.gradle.kts core-ui/src/main/AndroidManifest.xml \
  extractor-impl/build.gradle.kts extractor-impl/src/main/AndroidManifest.xml \
  vip-impl/build.gradle.kts vip-impl/src/main/AndroidManifest.xml \
  vip-billing/build.gradle.kts vip-billing/src/main/AndroidManifest.xml \
  vip-ui/build.gradle.kts vip-ui/src/main/AndroidManifest.xml \
  player/build.gradle.kts player/src/main/AndroidManifest.xml \
  feature-browse/build.gradle.kts feature-browse/src/main/AndroidManifest.xml \
  feature-downloads/build.gradle.kts feature-downloads/src/main/AndroidManifest.xml \
  app/build.gradle.kts app/src/main/AndroidManifest.xml
git commit -m "Scaffold NourTube multi-module Gradle project skeleton"
```

(`local.properties` is intentionally not committed — it's gitignored.)

---

## Task 2: core-model domain types

**Files:**
- Create: `core-model/src/main/kotlin/com/nourtube/app/core/model/VipTier.kt`
- Create: `core-model/src/main/kotlin/com/nourtube/app/core/model/Feature.kt`
- Create: `core-model/src/main/kotlin/com/nourtube/app/core/model/EntitlementSource.kt`
- Create: `core-model/src/main/kotlin/com/nourtube/app/core/model/Entitlement.kt`
- Create: `core-model/src/main/kotlin/com/nourtube/app/core/model/Video.kt`
- Create: `core-model/src/main/kotlin/com/nourtube/app/core/model/Stream.kt`
- Create: `core-model/src/main/kotlin/com/nourtube/app/core/model/Channel.kt`
- Test: `core-model/src/test/kotlin/com/nourtube/app/core/model/EntitlementTest.kt`

**Interfaces:**
- Produces: `VipTier` (enum: `FREE`, `VIP`), `Feature` (enum: `NO_ADS`, `BACKGROUND_PLAYBACK`, `POPUP_PLAYER`, `DOWNLOADS`, `HD_DOWNLOADS`), `EntitlementSource` (enum: `PROMO_CODE`, `BACKEND_LICENSE`, `STRIPE`, `DEBUG_FAKE`), `Entitlement(tier, expiresAt: Instant?, source, features: Set<Feature>)` with companion `Entitlement.free()`, `Video(id, title, channelName, thumbnailUrl, durationSeconds)`, `Stream(videoId, streamUrl, mimeType, isAudioOnly)`, `Channel(id, name, avatarUrl)`. All later tasks import these from `com.nourtube.app.core.model`.

- [ ] **Step 1: Write the failing test**

```kotlin
package com.nourtube.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntitlementTest {

    @Test
    fun `free entitlement has FREE tier and no features`() {
        val entitlement = Entitlement.free()

        assertEquals(VipTier.FREE, entitlement.tier)
        assertTrue(entitlement.features.isEmpty())
        assertEquals(EntitlementSource.DEBUG_FAKE, entitlement.source)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradle :core-model:test --tests "com.nourtube.app.core.model.EntitlementTest" --no-daemon`
Expected: FAIL — compilation error, `VipTier`/`Feature`/`EntitlementSource`/`Entitlement` are unresolved references.

- [ ] **Step 3: Write the model classes**

`VipTier.kt`:
```kotlin
package com.nourtube.app.core.model

enum class VipTier { FREE, VIP }
```

`Feature.kt`:
```kotlin
package com.nourtube.app.core.model

enum class Feature { NO_ADS, BACKGROUND_PLAYBACK, POPUP_PLAYER, DOWNLOADS, HD_DOWNLOADS }
```

`EntitlementSource.kt`:
```kotlin
package com.nourtube.app.core.model

enum class EntitlementSource { PROMO_CODE, BACKEND_LICENSE, STRIPE, DEBUG_FAKE }
```

`Entitlement.kt`:
```kotlin
package com.nourtube.app.core.model

import java.time.Instant

data class Entitlement(
    val tier: VipTier,
    val expiresAt: Instant?,
    val source: EntitlementSource,
    val features: Set<Feature>,
) {
    companion object {
        fun free(): Entitlement = Entitlement(
            tier = VipTier.FREE,
            expiresAt = null,
            source = EntitlementSource.DEBUG_FAKE,
            features = emptySet(),
        )
    }
}
```

`Video.kt`:
```kotlin
package com.nourtube.app.core.model

data class Video(
    val id: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
)
```

`Stream.kt`:
```kotlin
package com.nourtube.app.core.model

data class Stream(
    val videoId: String,
    val streamUrl: String,
    val mimeType: String,
    val isAudioOnly: Boolean,
)
```

`Channel.kt`:
```kotlin
package com.nourtube.app.core.model

data class Channel(
    val id: String,
    val name: String,
    val avatarUrl: String,
)
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradle :core-model:test --tests "com.nourtube.app.core.model.EntitlementTest" --no-daemon`
Expected: PASS (1 test).

- [ ] **Step 5: Commit**

```bash
git add core-model/src
git commit -m "Add core-model domain types (VipTier, Feature, Entitlement, Video, Stream, Channel)"
```

---

## Task 3: core-common result wrapper and dispatcher provider

**Files:**
- Create: `core-common/src/main/kotlin/com/nourtube/app/core/common/AppError.kt`
- Create: `core-common/src/main/kotlin/com/nourtube/app/core/common/AppResult.kt`
- Create: `core-common/src/main/kotlin/com/nourtube/app/core/common/DispatcherProvider.kt`
- Test: `core-common/src/test/kotlin/com/nourtube/app/core/common/AppResultTest.kt`
- Test: `core-common/src/test/kotlin/com/nourtube/app/core/common/DefaultDispatcherProviderTest.kt`

**Interfaces:**
- Produces: `sealed class AppResult<out T> { data class Success<T>(val value: T); data class Failure(val error: AppError) }`, `data class AppError(val message: String, val cause: Throwable? = null)`, `inline fun <T, R> AppResult<T>.fold(onSuccess: (T) -> R, onFailure: (AppError) -> R): R`, `interface DispatcherProvider { val io, default, main: CoroutineDispatcher }`, `class DefaultDispatcherProvider : DispatcherProvider`. `vip-api.EntitlementRepository.refresh()` (Task 4) and `vip-impl` (Task 6) depend on `AppResult`/`AppError`/`fold`; `vip-impl.DefaultFeatureGate` (Task 6) depends on `DispatcherProvider`.

- [ ] **Step 1: Write the failing tests**

`AppResultTest.kt`:
```kotlin
package com.nourtube.app.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class AppResultTest {

    @Test
    fun `fold calls onSuccess for Success`() {
        val result: AppResult<Int> = AppResult.Success(42)

        val output = result.fold(onSuccess = { it * 2 }, onFailure = { -1 })

        assertEquals(84, output)
    }

    @Test
    fun `fold calls onFailure for Failure`() {
        val result: AppResult<Int> = AppResult.Failure(AppError("boom"))

        val output = result.fold(onSuccess = { it }, onFailure = { -1 })

        assertEquals(-1, output)
    }
}
```

`DefaultDispatcherProviderTest.kt`:
```kotlin
package com.nourtube.app.core.common

import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultDispatcherProviderTest {

    @Test
    fun `exposes standard coroutine dispatchers`() {
        val provider = DefaultDispatcherProvider()

        assertEquals(Dispatchers.IO, provider.io)
        assertEquals(Dispatchers.Default, provider.default)
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `gradle :core-common:test --no-daemon`
Expected: FAIL — compilation error, `AppResult`/`AppError`/`DispatcherProvider`/`DefaultDispatcherProvider` are unresolved references.

- [ ] **Step 3: Write the implementation**

`AppError.kt`:
```kotlin
package com.nourtube.app.core.common

data class AppError(val message: String, val cause: Throwable? = null)
```

`AppResult.kt`:
```kotlin
package com.nourtube.app.core.common

sealed class AppResult<out T> {
    data class Success<T>(val value: T) : AppResult<T>()
    data class Failure(val error: AppError) : AppResult<Nothing>()
}

inline fun <T, R> AppResult<T>.fold(onSuccess: (T) -> R, onFailure: (AppError) -> R): R = when (this) {
    is AppResult.Success -> onSuccess(value)
    is AppResult.Failure -> onFailure(error)
}
```

`DispatcherProvider.kt`:
```kotlin
package com.nourtube.app.core.common

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

interface DispatcherProvider {
    val io: CoroutineDispatcher
    val default: CoroutineDispatcher
    val main: CoroutineDispatcher
}

class DefaultDispatcherProvider : DispatcherProvider {
    override val io: CoroutineDispatcher = Dispatchers.IO
    override val default: CoroutineDispatcher = Dispatchers.Default
    override val main: CoroutineDispatcher = Dispatchers.Main
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `gradle :core-common:test --no-daemon`
Expected: PASS (3 tests).

- [ ] **Step 5: Commit**

```bash
git add core-common/src
git commit -m "Add core-common AppResult wrapper and DispatcherProvider"
```

---

## Task 4: vip-api contracts

**Files:**
- Create: `vip-api/src/main/kotlin/com/nourtube/app/vip/api/EntitlementRepository.kt`
- Create: `vip-api/src/main/kotlin/com/nourtube/app/vip/api/EntitlementWriter.kt`
- Create: `vip-api/src/main/kotlin/com/nourtube/app/vip/api/FeatureGate.kt`
- Create: `vip-api/src/main/kotlin/com/nourtube/app/vip/api/PurchaseProvider.kt`
- Create: `vip-api/src/main/kotlin/com/nourtube/app/vip/api/VipOffer.kt`
- Create: `vip-api/src/main/kotlin/com/nourtube/app/vip/api/PurchaseResult.kt`

**Interfaces:**
- Consumes: `com.nourtube.app.core.model.{Entitlement, Feature, VipTier, EntitlementSource}` (Task 2), `com.nourtube.app.core.common.AppResult` (Task 3).
- Produces: `interface EntitlementRepository { fun observe(): Flow<Entitlement>; suspend fun refresh(): AppResult<Unit> }`, `interface EntitlementWriter { suspend fun grant(tier: VipTier, expiresAt: Instant?, source: EntitlementSource): Entitlement }`, `interface FeatureGate { fun isUnlocked(feature: Feature): Boolean; fun observeUnlocked(feature: Feature): Flow<Boolean> }`, `interface PurchaseProvider { suspend fun offers(): List<VipOffer>; suspend fun purchase(offer: VipOffer): PurchaseResult; suspend fun redeemPromoCode(code: String): PurchaseResult }`, `data class VipOffer(id: String, title: String, priceLabel: String, durationDays: Int)`, `sealed class PurchaseResult { data class Success(val entitlement: Entitlement); object Cancelled; data class Failed(val reason: String) }`. Task 6 implements `EntitlementRepository`+`EntitlementWriter`+`FeatureGate`; Task 7 implements `PurchaseProvider`; Task 10/11/12 consume `FeatureGate`/`EntitlementRepository`/`PurchaseProvider`.

This task has no behavior of its own (pure interfaces/data classes), so there is no red/green test cycle — verification is a successful compile.

- [ ] **Step 1: Write the interfaces and data classes**

`EntitlementRepository.kt`:
```kotlin
package com.nourtube.app.vip.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Entitlement
import kotlinx.coroutines.flow.Flow

interface EntitlementRepository {
    fun observe(): Flow<Entitlement>
    suspend fun refresh(): AppResult<Unit>
}
```

`EntitlementWriter.kt`:
```kotlin
package com.nourtube.app.vip.api

import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import java.time.Instant

interface EntitlementWriter {
    suspend fun grant(tier: VipTier, expiresAt: Instant?, source: EntitlementSource): Entitlement
}
```

`FeatureGate.kt`:
```kotlin
package com.nourtube.app.vip.api

import com.nourtube.app.core.model.Feature
import kotlinx.coroutines.flow.Flow

interface FeatureGate {
    fun isUnlocked(feature: Feature): Boolean
    fun observeUnlocked(feature: Feature): Flow<Boolean>
}
```

`VipOffer.kt`:
```kotlin
package com.nourtube.app.vip.api

data class VipOffer(
    val id: String,
    val title: String,
    val priceLabel: String,
    val durationDays: Int,
)
```

`PurchaseResult.kt`:
```kotlin
package com.nourtube.app.vip.api

import com.nourtube.app.core.model.Entitlement

sealed class PurchaseResult {
    data class Success(val entitlement: Entitlement) : PurchaseResult()
    object Cancelled : PurchaseResult()
    data class Failed(val reason: String) : PurchaseResult()
}
```

`PurchaseProvider.kt`:
```kotlin
package com.nourtube.app.vip.api

interface PurchaseProvider {
    suspend fun offers(): List<VipOffer>
    suspend fun purchase(offer: VipOffer): PurchaseResult
    suspend fun redeemPromoCode(code: String): PurchaseResult
}
```

- [ ] **Step 2: Verify it compiles**

Run: `gradle :vip-api:compileKotlin --no-daemon`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add vip-api/src
git commit -m "Add vip-api contracts: EntitlementRepository, EntitlementWriter, FeatureGate, PurchaseProvider"
```

---

## Task 5: extractor-api contracts

**Files:**
- Create: `extractor-api/src/main/kotlin/com/nourtube/app/extractor/api/ContentSource.kt`
- Create: `extractor-api/src/main/kotlin/com/nourtube/app/extractor/api/StreamResolver.kt`

**Interfaces:**
- Consumes: `com.nourtube.app.core.model.{Video, Stream}` (Task 2), `com.nourtube.app.core.common.AppResult` (Task 3).
- Produces: `interface ContentSource { suspend fun fetchHome(): AppResult<List<Video>>; suspend fun search(query: String): AppResult<List<Video>> }`, `interface StreamResolver { suspend fun resolveStream(videoId: String): AppResult<Stream> }`. Task 8 implements both; Task 11 (`BrowseViewModel`) consumes `ContentSource`.

No behavior of its own — verification is a successful compile.

- [ ] **Step 1: Write the interfaces**

`ContentSource.kt`:
```kotlin
package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video

interface ContentSource {
    suspend fun fetchHome(): AppResult<List<Video>>
    suspend fun search(query: String): AppResult<List<Video>>
}
```

`StreamResolver.kt`:
```kotlin
package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream

interface StreamResolver {
    suspend fun resolveStream(videoId: String): AppResult<Stream>
}
```

- [ ] **Step 2: Verify it compiles**

Run: `gradle :extractor-api:compileKotlin --no-daemon`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add extractor-api/src
git commit -m "Add extractor-api contracts: ContentSource, StreamResolver"
```

---

## Task 6: vip-impl — local entitlement storage, feature gate, VIP rules

**Files:**
- Create: `vip-impl/src/main/kotlin/com/nourtube/app/vip/impl/VipRules.kt`
- Create: `vip-impl/src/main/kotlin/com/nourtube/app/vip/impl/EntitlementPreferencesCodec.kt`
- Create: `vip-impl/src/main/kotlin/com/nourtube/app/vip/impl/LocalEntitlementRepository.kt`
- Create: `vip-impl/src/main/kotlin/com/nourtube/app/vip/impl/DefaultFeatureGate.kt`
- Create: `vip-impl/src/main/kotlin/com/nourtube/app/vip/impl/VipImplBindsModule.kt`
- Create: `vip-impl/src/main/kotlin/com/nourtube/app/vip/impl/VipImplProvidesModule.kt`
- Test: `vip-impl/src/test/kotlin/com/nourtube/app/vip/impl/VipRulesTest.kt`
- Test: `vip-impl/src/test/kotlin/com/nourtube/app/vip/impl/LocalEntitlementRepositoryTest.kt`
- Test: `vip-impl/src/test/kotlin/com/nourtube/app/vip/impl/DefaultFeatureGateTest.kt`

**Interfaces:**
- Consumes: `com.nourtube.app.vip.api.{EntitlementRepository, EntitlementWriter, FeatureGate}` (Task 4), `com.nourtube.app.core.model.*` (Task 2), `com.nourtube.app.core.common.{AppResult, AppError, DispatcherProvider, DefaultDispatcherProvider}` (Task 3).
- Produces: `internal object VipRules { fun featuresFor(tier: VipTier): Set<Feature> }`, `class LocalEntitlementRepository(dataStore: DataStore<Preferences>) : EntitlementRepository, EntitlementWriter` (constructor takes the DataStore directly — this is what makes it testable without Robolectric), `class DefaultFeatureGate(entitlementRepository: EntitlementRepository, dispatcherProvider: DispatcherProvider) : FeatureGate`. Task 14 (`:app`) relies on `VipImplBindsModule`/`VipImplProvidesModule` being picked up automatically by Hilt (it never references these classes by name).

- [ ] **Step 1: Write the failing tests**

`VipRulesTest.kt`:
```kotlin
package com.nourtube.app.vip.impl

import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.VipTier
import org.junit.Assert.assertEquals
import org.junit.Test

class VipRulesTest {

    @Test
    fun `VIP tier grants the full feature set`() {
        val features = VipRules.featuresFor(VipTier.VIP)

        assertEquals(
            setOf(
                Feature.NO_ADS,
                Feature.BACKGROUND_PLAYBACK,
                Feature.POPUP_PLAYER,
                Feature.DOWNLOADS,
                Feature.HD_DOWNLOADS,
            ),
            features,
        )
    }

    @Test
    fun `FREE tier grants no features`() {
        assertEquals(emptySet<Feature>(), VipRules.featuresFor(VipTier.FREE))
    }
}
```

`LocalEntitlementRepositoryTest.kt`:
```kotlin
package com.nourtube.app.vip.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class LocalEntitlementRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newRepository() = LocalEntitlementRepository(
        PreferenceDataStoreFactory.create(
            produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
        ),
    )

    @Test
    fun `observe returns a free entitlement before any grant`() = runTest {
        val repository = newRepository()

        val entitlement = repository.observe().first()

        assertEquals(VipTier.FREE, entitlement.tier)
        assertEquals(emptySet(), entitlement.features)
    }

    @Test
    fun `grant persists tier, expiry, source and derived features, and observe reflects it`() = runTest {
        val repository = newRepository()
        val expiresAt = Instant.now().plusSeconds(3600)

        val granted = repository.grant(VipTier.VIP, expiresAt, EntitlementSource.PROMO_CODE)

        assertEquals(VipTier.VIP, granted.tier)
        assertEquals(expiresAt.epochSecond, granted.expiresAt?.epochSecond)
        assertEquals(EntitlementSource.PROMO_CODE, granted.source)
        assertEquals(VipRules.featuresFor(VipTier.VIP), granted.features)

        val observed = repository.observe().first()
        assertEquals(granted, observed)
    }
}
```

`DefaultFeatureGateTest.kt`:
```kotlin
package com.nourtube.app.vip.impl

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.DispatcherProvider
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.Feature
import com.nourtube.app.vip.api.EntitlementRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultFeatureGateTest {

    private class FakeEntitlementRepository(initial: Entitlement) : EntitlementRepository {
        val state = MutableStateFlow(initial)
        override fun observe(): Flow<Entitlement> = state
        override suspend fun refresh(): AppResult<Unit> = AppResult.Success(Unit)
    }

    private class TestDispatchers(dispatcher: CoroutineDispatcher) : DispatcherProvider {
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
        override val main: CoroutineDispatcher = dispatcher
    }

    @Test
    fun `isUnlocked reflects the current entitlement synchronously`() = runTest {
        val repository = FakeEntitlementRepository(Entitlement.free())
        val gate = DefaultFeatureGate(repository, TestDispatchers(UnconfinedTestDispatcher(testScheduler)))

        assertFalse(gate.isUnlocked(Feature.DOWNLOADS))

        repository.state.value = Entitlement.free().copy(features = setOf(Feature.DOWNLOADS))

        assertTrue(gate.isUnlocked(Feature.DOWNLOADS))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `gradle :vip-impl:testDebugUnitTest --no-daemon`
Expected: FAIL — compilation error, `VipRules`/`LocalEntitlementRepository`/`DefaultFeatureGate` are unresolved references.

- [ ] **Step 3: Write the implementation**

`VipRules.kt`:
```kotlin
package com.nourtube.app.vip.impl

import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.VipTier

internal object VipRules {
    fun featuresFor(tier: VipTier): Set<Feature> = when (tier) {
        VipTier.FREE -> emptySet()
        VipTier.VIP -> setOf(
            Feature.NO_ADS,
            Feature.BACKGROUND_PLAYBACK,
            Feature.POPUP_PLAYER,
            Feature.DOWNLOADS,
            Feature.HD_DOWNLOADS,
        )
    }
}
```

`EntitlementPreferencesCodec.kt`:
```kotlin
package com.nourtube.app.vip.impl

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.VipTier
import java.time.Instant

private val KEY_TIER = stringPreferencesKey("vip_tier")
private val KEY_EXPIRES_AT = longPreferencesKey("vip_expires_at")
private val KEY_SOURCE = stringPreferencesKey("vip_source")
private val KEY_FEATURES = stringPreferencesKey("vip_features")

internal fun Preferences.toEntitlement(): Entitlement {
    val tier = this[KEY_TIER]?.let { VipTier.valueOf(it) } ?: VipTier.FREE
    val expiresAt = this[KEY_EXPIRES_AT]?.let { Instant.ofEpochSecond(it) }
    val source = this[KEY_SOURCE]?.let { EntitlementSource.valueOf(it) } ?: EntitlementSource.DEBUG_FAKE
    val features = this[KEY_FEATURES]
        ?.split(",")
        ?.filter { it.isNotBlank() }
        ?.map { Feature.valueOf(it) }
        ?.toSet()
        ?: emptySet()
    return Entitlement(tier, expiresAt, source, features)
}

internal fun MutablePreferences.fromEntitlement(entitlement: Entitlement) {
    this[KEY_TIER] = entitlement.tier.name
    if (entitlement.expiresAt != null) {
        this[KEY_EXPIRES_AT] = entitlement.expiresAt.epochSecond
    } else {
        remove(KEY_EXPIRES_AT)
    }
    this[KEY_SOURCE] = entitlement.source.name
    this[KEY_FEATURES] = entitlement.features.joinToString(",") { it.name }
}
```

`LocalEntitlementRepository.kt`:
```kotlin
package com.nourtube.app.vip.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.EntitlementWriter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalEntitlementRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : EntitlementRepository, EntitlementWriter {

    override fun observe(): Flow<Entitlement> = dataStore.data.map { it.toEntitlement() }

    override suspend fun refresh(): AppResult<Unit> = try {
        dataStore.data.first()
        AppResult.Success(Unit)
    } catch (e: IOException) {
        AppResult.Failure(AppError("Failed to read local entitlement", e))
    }

    override suspend fun grant(tier: VipTier, expiresAt: Instant?, source: EntitlementSource): Entitlement {
        val entitlement = Entitlement(tier, expiresAt, source, VipRules.featuresFor(tier))
        dataStore.edit { prefs -> prefs.fromEntitlement(entitlement) }
        return entitlement
    }
}
```

`DefaultFeatureGate.kt`:
```kotlin
package com.nourtube.app.vip.impl

import com.nourtube.app.core.common.DispatcherProvider
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.Feature
import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.FeatureGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultFeatureGate @Inject constructor(
    entitlementRepository: EntitlementRepository,
    dispatcherProvider: DispatcherProvider,
) : FeatureGate {

    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.default)

    private val currentEntitlement: StateFlow<Entitlement> = entitlementRepository.observe()
        .stateIn(scope, SharingStarted.Eagerly, Entitlement.free())

    override fun isUnlocked(feature: Feature): Boolean =
        feature in currentEntitlement.value.features

    override fun observeUnlocked(feature: Feature): Flow<Boolean> =
        currentEntitlement.map { feature in it.features }.distinctUntilChanged()
}
```

`VipImplBindsModule.kt`:
```kotlin
package com.nourtube.app.vip.impl

import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.EntitlementWriter
import com.nourtube.app.vip.api.FeatureGate
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class VipImplBindsModule {

    @Binds
    @Singleton
    abstract fun bindEntitlementRepository(impl: LocalEntitlementRepository): EntitlementRepository

    @Binds
    @Singleton
    abstract fun bindEntitlementWriter(impl: LocalEntitlementRepository): EntitlementWriter

    @Binds
    @Singleton
    abstract fun bindFeatureGate(impl: DefaultFeatureGate): FeatureGate
}
```

`VipImplProvidesModule.kt`:
```kotlin
package com.nourtube.app.vip.impl

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import com.nourtube.app.core.common.DefaultDispatcherProvider
import com.nourtube.app.core.common.DispatcherProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object VipImplProvidesModule {

    @Provides
    @Singleton
    fun provideEntitlementDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile("vip_entitlement") },
        )

    @Provides
    @Singleton
    fun provideDispatcherProvider(): DispatcherProvider = DefaultDispatcherProvider()
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `gradle :vip-impl:testDebugUnitTest --no-daemon`
Expected: PASS (5 tests), all running as plain JVM tests (no Robolectric/emulator).

- [ ] **Step 5: Commit**

```bash
git add vip-impl/src
git commit -m "Implement local VIP entitlement storage, feature gate, and VIP rules"
```

---

## Task 7: vip-billing — promo code and fake purchase providers

**Files:**
- Create: `vip-billing/src/main/kotlin/com/nourtube/app/vip/billing/PromoCodePurchaseProvider.kt`
- Create: `vip-billing/src/main/kotlin/com/nourtube/app/vip/billing/FakePurchaseProvider.kt`
- Create: `vip-billing/src/main/kotlin/com/nourtube/app/vip/billing/VipBillingModule.kt`
- Test: `vip-billing/src/test/kotlin/com/nourtube/app/vip/billing/PromoCodePurchaseProviderTest.kt`
- Test: `vip-billing/src/test/kotlin/com/nourtube/app/vip/billing/FakePurchaseProviderTest.kt`

**Interfaces:**
- Consumes: `com.nourtube.app.vip.api.{PurchaseProvider, PurchaseResult, VipOffer, EntitlementWriter}` (Task 4), `com.nourtube.app.core.model.{VipTier, EntitlementSource, Entitlement}` (Task 2). Neither class touches `VipRules` or any `vip-impl` type — feature computation happens inside `EntitlementWriter.grant()` (Task 6), keeping `vip-billing` dependent only on `vip-api`.
- Produces: `class PromoCodePurchaseProvider(entitlementWriter: EntitlementWriter) : PurchaseProvider` (the one bound as the real `PurchaseProvider` in the Hilt graph), `class FakePurchaseProvider(entitlementWriter: EntitlementWriter) : PurchaseProvider` (implemented and unit-tested, intentionally **not** bound in `VipBillingModule` — reserved for a future debug-menu wiring, per the approved spec).

- [ ] **Step 1: Write the failing tests**

`PromoCodePurchaseProviderTest.kt`:
```kotlin
package com.nourtube.app.vip.billing

import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementWriter
import com.nourtube.app.vip.api.PurchaseResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class PromoCodePurchaseProviderTest {

    private class FakeEntitlementWriter : EntitlementWriter {
        var lastTier: VipTier? = null
        var lastSource: EntitlementSource? = null

        override suspend fun grant(tier: VipTier, expiresAt: Instant?, source: EntitlementSource): Entitlement {
            lastTier = tier
            lastSource = source
            return Entitlement(tier, expiresAt, source, emptySet())
        }
    }

    @Test
    fun `redeeming a valid code grants VIP from a promo code source`() = runTest {
        val writer = FakeEntitlementWriter()
        val provider = PromoCodePurchaseProvider(writer)

        val result = provider.redeemPromoCode("NOURTUBE30")

        assertTrue(result is PurchaseResult.Success)
        assertEquals(VipTier.VIP, writer.lastTier)
        assertEquals(EntitlementSource.PROMO_CODE, writer.lastSource)
    }

    @Test
    fun `redeeming an invalid code fails without granting anything`() = runTest {
        val writer = FakeEntitlementWriter()
        val provider = PromoCodePurchaseProvider(writer)

        val result = provider.redeemPromoCode("NOT-A-REAL-CODE")

        assertTrue(result is PurchaseResult.Failed)
        assertEquals(null, writer.lastTier)
    }
}
```

`FakePurchaseProviderTest.kt`:
```kotlin
package com.nourtube.app.vip.billing

import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementWriter
import com.nourtube.app.vip.api.PurchaseResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FakePurchaseProviderTest {

    private class FakeEntitlementWriter : EntitlementWriter {
        override suspend fun grant(tier: VipTier, expiresAt: Instant?, source: EntitlementSource): Entitlement =
            Entitlement(tier, expiresAt, source, emptySet())
    }

    @Test
    fun `purchase grants VIP instantly from a debug fake source`() = runTest {
        val provider = FakePurchaseProvider(FakeEntitlementWriter())
        val offer = provider.offers().first()

        val result = provider.purchase(offer)

        assertTrue(result is PurchaseResult.Success)
        assertEquals(VipTier.VIP, (result as PurchaseResult.Success).entitlement.tier)
        assertEquals(EntitlementSource.DEBUG_FAKE, result.entitlement.source)
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `gradle :vip-billing:testDebugUnitTest --no-daemon`
Expected: FAIL — compilation error, `PromoCodePurchaseProvider`/`FakePurchaseProvider` are unresolved references.

- [ ] **Step 3: Write the implementation**

`PromoCodePurchaseProvider.kt`:
```kotlin
package com.nourtube.app.vip.billing

import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementWriter
import com.nourtube.app.vip.api.PurchaseProvider
import com.nourtube.app.vip.api.PurchaseResult
import com.nourtube.app.vip.api.VipOffer
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

class PromoCodePurchaseProvider @Inject constructor(
    private val entitlementWriter: EntitlementWriter,
) : PurchaseProvider {

    override suspend fun offers(): List<VipOffer> = emptyList()

    override suspend fun purchase(offer: VipOffer): PurchaseResult =
        PurchaseResult.Failed("Direct purchase is not supported yet; redeem a promo code instead")

    override suspend fun redeemPromoCode(code: String): PurchaseResult {
        val durationDays = VALID_CODES[code.uppercase()]
            ?: return PurchaseResult.Failed("Invalid promo code")
        val expiresAt = Instant.now().plus(durationDays.toLong(), ChronoUnit.DAYS)
        val entitlement = entitlementWriter.grant(VipTier.VIP, expiresAt, EntitlementSource.PROMO_CODE)
        return PurchaseResult.Success(entitlement)
    }

    companion object {
        private val VALID_CODES = mapOf(
            "NOURTUBE30" to 30,
            "NOURTUBE365" to 365,
        )
    }
}
```

`FakePurchaseProvider.kt`:
```kotlin
package com.nourtube.app.vip.billing

import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementWriter
import com.nourtube.app.vip.api.PurchaseProvider
import com.nourtube.app.vip.api.PurchaseResult
import com.nourtube.app.vip.api.VipOffer
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/**
 * Not bound in [VipBillingModule] - available for a future debug-menu "grant VIP instantly"
 * wiring, but the production Hilt graph currently injects [PromoCodePurchaseProvider].
 */
class FakePurchaseProvider @Inject constructor(
    private val entitlementWriter: EntitlementWriter,
) : PurchaseProvider {

    override suspend fun offers(): List<VipOffer> = listOf(
        VipOffer(id = "debug-instant", title = "Debug: Instant VIP", priceLabel = "Free (debug)", durationDays = 3650),
    )

    override suspend fun purchase(offer: VipOffer): PurchaseResult {
        val expiresAt = Instant.now().plus(offer.durationDays.toLong(), ChronoUnit.DAYS)
        val entitlement = entitlementWriter.grant(VipTier.VIP, expiresAt, EntitlementSource.DEBUG_FAKE)
        return PurchaseResult.Success(entitlement)
    }

    override suspend fun redeemPromoCode(code: String): PurchaseResult =
        PurchaseResult.Failed("FakePurchaseProvider does not support promo codes")
}
```

`VipBillingModule.kt`:
```kotlin
package com.nourtube.app.vip.billing

import com.nourtube.app.vip.api.PurchaseProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class VipBillingModule {

    @Binds
    @Singleton
    abstract fun bindPurchaseProvider(impl: PromoCodePurchaseProvider): PurchaseProvider
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `gradle :vip-billing:testDebugUnitTest --no-daemon`
Expected: PASS (3 tests).

- [ ] **Step 5: Commit**

```bash
git add vip-billing/src
git commit -m "Implement promo-code and debug-fake VIP purchase providers"
```

---

## Task 8: extractor-impl — fake content source

**Files:**
- Create: `extractor-impl/src/main/kotlin/com/nourtube/app/extractor/impl/FakeContentSource.kt`
- Create: `extractor-impl/src/main/kotlin/com/nourtube/app/extractor/impl/FakeStreamResolver.kt`
- Create: `extractor-impl/src/main/kotlin/com/nourtube/app/extractor/impl/ExtractorImplModule.kt`
- Test: `extractor-impl/src/test/kotlin/com/nourtube/app/extractor/impl/FakeContentSourceTest.kt`

**Interfaces:**
- Consumes: `com.nourtube.app.extractor.api.{ContentSource, StreamResolver}` (Task 5), `com.nourtube.app.core.model.{Video, Stream}` (Task 2), `com.nourtube.app.core.common.AppResult` (Task 3).
- Produces: `class FakeContentSource : ContentSource`, `class FakeStreamResolver : StreamResolver` — the stand-ins that `:app` (Task 14) binds to `ContentSource`/`StreamResolver`. Sample data uses public-domain Blender Foundation demo films (Big Buck Bunny, Sintel, Elephants Dream) with Google's public sample-media URLs — no YouTube scraping involved, even as a stub.

- [ ] **Step 1: Write the failing test**

```kotlin
package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeContentSourceTest {

    @Test
    fun `fetchHome returns a non-empty sample list`() = runTest {
        val result = FakeContentSource().fetchHome()

        assertTrue(result is AppResult.Success)
        assertTrue((result as AppResult.Success).value.isNotEmpty())
    }

    @Test
    fun `search filters sample videos by title case-insensitively`() = runTest {
        val result = FakeContentSource().search("sintel")

        assertTrue(result is AppResult.Success)
        val titles = (result as AppResult.Success).value.map { it.title }
        assertTrue(titles.all { it.contains("Sintel", ignoreCase = true) })
        assertTrue(titles.isNotEmpty())
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradle :extractor-impl:testDebugUnitTest --no-daemon`
Expected: FAIL — compilation error, `FakeContentSource` is an unresolved reference.

- [ ] **Step 3: Write the implementation**

`FakeContentSource.kt`:
```kotlin
package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import javax.inject.Inject

class FakeContentSource @Inject constructor() : ContentSource {

    override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(SAMPLE_VIDEOS)

    override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(
        SAMPLE_VIDEOS.filter { it.title.contains(query, ignoreCase = true) },
    )

    companion object {
        val SAMPLE_VIDEOS = listOf(
            Video(
                id = "big-buck-bunny",
                title = "Big Buck Bunny",
                channelName = "Blender Foundation",
                thumbnailUrl = "",
                durationSeconds = 596,
            ),
            Video(
                id = "elephants-dream",
                title = "Elephants Dream",
                channelName = "Blender Foundation",
                thumbnailUrl = "",
                durationSeconds = 653,
            ),
            Video(
                id = "sintel",
                title = "Sintel",
                channelName = "Blender Foundation",
                thumbnailUrl = "",
                durationSeconds = 888,
            ),
        )
    }
}
```

`FakeStreamResolver.kt`:
```kotlin
package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream
import com.nourtube.app.extractor.api.StreamResolver
import javax.inject.Inject

class FakeStreamResolver @Inject constructor() : StreamResolver {

    override suspend fun resolveStream(videoId: String): AppResult<Stream> {
        val streamUrl = SAMPLE_STREAM_URLS[videoId]
            ?: return AppResult.Failure(AppError("No sample stream for videoId=$videoId"))
        return AppResult.Success(Stream(videoId = videoId, streamUrl = streamUrl, mimeType = "video/mp4", isAudioOnly = false))
    }

    companion object {
        private const val SAMPLE_BUCKET = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample"
        private val SAMPLE_STREAM_URLS = mapOf(
            "big-buck-bunny" to "$SAMPLE_BUCKET/BigBuckBunny.mp4",
            "elephants-dream" to "$SAMPLE_BUCKET/ElephantsDream.mp4",
            "sintel" to "$SAMPLE_BUCKET/Sintel.mp4",
        )
    }
}
```

`ExtractorImplModule.kt`:
```kotlin
package com.nourtube.app.extractor.impl

import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.extractor.api.StreamResolver
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ExtractorImplModule {

    @Binds
    @Singleton
    abstract fun bindContentSource(impl: FakeContentSource): ContentSource

    @Binds
    @Singleton
    abstract fun bindStreamResolver(impl: FakeStreamResolver): StreamResolver
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradle :extractor-impl:testDebugUnitTest --no-daemon`
Expected: PASS (2 tests).

- [ ] **Step 5: Commit**

```bash
git add extractor-impl/src
git commit -m "Implement fake content source and stream resolver for the extractor scaffold"
```

---

## Task 9: core-ui theme

**Files:**
- Create: `core-ui/src/main/kotlin/com/nourtube/app/core/ui/theme/Color.kt`
- Create: `core-ui/src/main/kotlin/com/nourtube/app/core/ui/theme/Type.kt`
- Create: `core-ui/src/main/kotlin/com/nourtube/app/core/ui/theme/Theme.kt`

**Interfaces:**
- Produces: `@Composable fun NourTubeTheme(content: @Composable () -> Unit)`. Consumed by `:app` (Task 14) as the top-level theme wrapper.

Pure Compose theming has no unit-testable behavior — verification is a successful compile.

- [ ] **Step 1: Write the theme files**

`Color.kt`:
```kotlin
package com.nourtube.app.core.ui.theme

import androidx.compose.ui.graphics.Color

val NourTubeRed = Color(0xFFE53935)
val NourTubeRedDark = Color(0xFFB71C1C)
val NourTubeBackground = Color(0xFF0F0F0F)
val NourTubeSurface = Color(0xFF1A1A1A)
```

`Type.kt`:
```kotlin
package com.nourtube.app.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

val NourTubeTypography = Typography(
    titleLarge = TextStyle(fontSize = 22.sp),
    bodyLarge = TextStyle(fontSize = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp),
)
```

`Theme.kt`:
```kotlin
package com.nourtube.app.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = NourTubeRed,
    secondary = NourTubeRedDark,
    background = NourTubeBackground,
    surface = NourTubeSurface,
)

private val LightColors = lightColorScheme(
    primary = NourTubeRed,
    secondary = NourTubeRedDark,
)

@Composable
fun NourTubeTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, typography = NourTubeTypography, content = content)
}
```

- [ ] **Step 2: Verify it compiles**

Run: `gradle :core-ui:compileDebugKotlin --no-daemon`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add core-ui/src
git commit -m "Add NourTube Compose theme"
```

---

## Task 10: vip-ui — VipViewModel, paywall/settings screens, LockedFeatureGate

**Files:**
- Create: `vip-ui/src/main/kotlin/com/nourtube/app/vip/ui/VipViewModel.kt`
- Create: `vip-ui/src/main/kotlin/com/nourtube/app/vip/ui/VipUiEvent.kt`
- Create: `vip-ui/src/main/kotlin/com/nourtube/app/vip/ui/LockedFeatureGate.kt`
- Create: `vip-ui/src/main/kotlin/com/nourtube/app/vip/ui/VipPaywallScreen.kt`
- Create: `vip-ui/src/main/kotlin/com/nourtube/app/vip/ui/VipSettingsScreen.kt`
- Test: `vip-ui/src/test/kotlin/com/nourtube/app/vip/ui/VipViewModelTest.kt`

**Interfaces:**
- Consumes: `com.nourtube.app.vip.api.{EntitlementRepository, PurchaseProvider, PurchaseResult}` (Task 4), `com.nourtube.app.core.model.Entitlement` (Task 2).
- Produces: `@HiltViewModel class VipViewModel(entitlementRepository, purchaseProvider) : ViewModel()` exposing `val entitlement: StateFlow<Entitlement>`, `val events: SharedFlow<VipUiEvent>`, `fun redeemPromoCode(code: String)`; `sealed class VipUiEvent { data class Message(val text: String) }`; `@Composable fun LockedFeatureGate(unlocked: Boolean, onLockedClick: () -> Unit, content: @Composable () -> Unit)` (dumb/presentational — takes the unlocked flag from the caller, does not inject `FeatureGate` itself); `@Composable fun VipPaywallScreen(onDone: () -> Unit)`; `@Composable fun VipSettingsScreen()`. Task 12 (`:feature-downloads`) consumes `LockedFeatureGate`.

- [ ] **Step 1: Write the failing test**

```kotlin
package com.nourtube.app.vip.ui

import app.cash.turbine.test
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.PurchaseProvider
import com.nourtube.app.vip.api.PurchaseResult
import com.nourtube.app.vip.api.VipOffer
import com.nourtube.app.core.common.AppResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VipViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeEntitlementRepository(initial: Entitlement) : EntitlementRepository {
        val state = MutableStateFlow(initial)
        override fun observe(): Flow<Entitlement> = state
        override suspend fun refresh(): AppResult<Unit> = AppResult.Success(Unit)
    }

    private class FakePurchaseProvider(private val result: PurchaseResult) : PurchaseProvider {
        override suspend fun offers(): List<VipOffer> = emptyList()
        override suspend fun purchase(offer: VipOffer): PurchaseResult = result
        override suspend fun redeemPromoCode(code: String): PurchaseResult = result
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `entitlement reflects the repository state`() = runTest {
        val repository = FakeEntitlementRepository(Entitlement.free())
        val viewModel = VipViewModel(repository, FakePurchaseProvider(PurchaseResult.Cancelled))

        assertEquals(VipTier.FREE, viewModel.entitlement.value.tier)

        repository.state.value = Entitlement.free().copy(tier = VipTier.VIP, source = EntitlementSource.PROMO_CODE)

        assertEquals(VipTier.VIP, viewModel.entitlement.value.tier)
    }

    @Test
    fun `redeemPromoCode success emits a message event`() = runTest {
        val repository = FakeEntitlementRepository(Entitlement.free())
        val granted = Entitlement.free().copy(tier = VipTier.VIP)
        val viewModel = VipViewModel(repository, FakePurchaseProvider(PurchaseResult.Success(granted)))

        viewModel.events.test {
            viewModel.redeemPromoCode("NOURTUBE30")
            val event = awaitItem()
            assertTrue(event is VipUiEvent.Message)
        }
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradle :vip-ui:testDebugUnitTest --no-daemon`
Expected: FAIL — compilation error, `VipViewModel`/`VipUiEvent` are unresolved references.

- [ ] **Step 3: Write the implementation**

`VipUiEvent.kt`:
```kotlin
package com.nourtube.app.vip.ui

sealed class VipUiEvent {
    data class Message(val text: String) : VipUiEvent()
}
```

`VipViewModel.kt`:
```kotlin
package com.nourtube.app.vip.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.PurchaseProvider
import com.nourtube.app.vip.api.PurchaseResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class VipViewModel @Inject constructor(
    entitlementRepository: EntitlementRepository,
    private val purchaseProvider: PurchaseProvider,
) : ViewModel() {

    val entitlement: StateFlow<Entitlement> = entitlementRepository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Entitlement.free())

    private val _events = MutableSharedFlow<VipUiEvent>()
    val events: SharedFlow<VipUiEvent> = _events

    fun redeemPromoCode(code: String) {
        viewModelScope.launch {
            when (val result = purchaseProvider.redeemPromoCode(code)) {
                is PurchaseResult.Success -> _events.emit(VipUiEvent.Message("VIP unlocked until ${result.entitlement.expiresAt}"))
                is PurchaseResult.Failed -> _events.emit(VipUiEvent.Message("Failed: ${result.reason}"))
                PurchaseResult.Cancelled -> _events.emit(VipUiEvent.Message("Cancelled"))
            }
        }
    }
}
```

`LockedFeatureGate.kt`:
```kotlin
package com.nourtube.app.vip.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun LockedFeatureGate(
    unlocked: Boolean,
    onLockedClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (unlocked) {
        content()
    } else {
        Text(
            text = "VIP only — tap to unlock",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .padding(16.dp)
                .clickable(onClick = onLockedClick),
        )
    }
}
```

`VipPaywallScreen.kt`:
```kotlin
package com.nourtube.app.vip.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun VipPaywallScreen(onDone: () -> Unit, viewModel: VipViewModel = hiltViewModel()) {
    var code by remember { mutableStateOf("") }
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()

    Column(modifier = Modifier.padding(16.dp)) {
        Text("Unlock NourTube VIP")
        Text("Current tier: ${entitlement.tier}")
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Promo code") })
        Button(onClick = { viewModel.redeemPromoCode(code) }) { Text("Redeem") }
        Button(onClick = onDone) { Text("Close") }
    }
}
```

`VipSettingsScreen.kt`:
```kotlin
package com.nourtube.app.vip.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun VipSettingsScreen(viewModel: VipViewModel = hiltViewModel()) {
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()

    Column(modifier = Modifier.padding(16.dp)) {
        Text("Tier: ${entitlement.tier}")
        Text("Source: ${entitlement.source}")
        Text("Expires: ${entitlement.expiresAt ?: "never"}")
        Text("Unlocked features: ${entitlement.features.joinToString()}")
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradle :vip-ui:testDebugUnitTest --no-daemon`
Expected: PASS (2 tests).

- [ ] **Step 5: Commit**

```bash
git add vip-ui/src
git commit -m "Implement VipViewModel, paywall/settings screens, and LockedFeatureGate"
```

---

## Task 11: feature-browse

**Files:**
- Create: `feature-browse/src/main/kotlin/com/nourtube/app/feature/browse/BrowseViewModel.kt`
- Create: `feature-browse/src/main/kotlin/com/nourtube/app/feature/browse/BrowseScreen.kt`
- Test: `feature-browse/src/test/kotlin/com/nourtube/app/feature/browse/BrowseViewModelTest.kt`

**Interfaces:**
- Consumes: `com.nourtube.app.extractor.api.ContentSource` (Task 5), `com.nourtube.app.core.model.Video` (Task 2), `com.nourtube.app.core.common.AppResult` (Task 3).
- Produces: `@HiltViewModel class BrowseViewModel(contentSource: ContentSource) : ViewModel()` exposing `val videos: StateFlow<List<Video>>`; `@Composable fun BrowseScreen()`.

- [ ] **Step 1: Write the failing test**

```kotlin
package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BrowseViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeContentSource(private val videos: List<Video>) : ContentSource {
        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(videos)
        override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(emptyList())
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `videos are populated from fetchHome on init`() = runTest {
        val sample = listOf(Video("1", "Sample", "Channel", "", 100))
        val viewModel = BrowseViewModel(FakeContentSource(sample))

        assertEquals(sample, viewModel.videos.value)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradle :feature-browse:testDebugUnitTest --no-daemon`
Expected: FAIL — compilation error, `BrowseViewModel` is an unresolved reference.

- [ ] **Step 3: Write the implementation**

`BrowseViewModel.kt`:
```kotlin
package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val contentSource: ContentSource,
) : ViewModel() {

    private val _videos = MutableStateFlow<List<Video>>(emptyList())
    val videos: StateFlow<List<Video>> = _videos.asStateFlow()

    init {
        viewModelScope.launch {
            when (val result = contentSource.fetchHome()) {
                is AppResult.Success -> _videos.value = result.value
                is AppResult.Failure -> _videos.value = emptyList()
            }
        }
    }
}
```

`BrowseScreen.kt`:
```kotlin
package com.nourtube.app.feature.browse

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun BrowseScreen(viewModel: BrowseViewModel = hiltViewModel()) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()

    LazyColumn {
        items(videos) { video ->
            ListItem(
                headlineContent = { Text(video.title) },
                supportingContent = { Text(video.channelName) },
            )
        }
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradle :feature-browse:testDebugUnitTest --no-daemon`
Expected: PASS (1 test).

- [ ] **Step 5: Commit**

```bash
git add feature-browse/src
git commit -m "Implement browse feature wired to ContentSource"
```

---

## Task 12: feature-downloads (VIP gating demo)

**Files:**
- Create: `feature-downloads/src/main/kotlin/com/nourtube/app/feature/downloads/DownloadsViewModel.kt`
- Create: `feature-downloads/src/main/kotlin/com/nourtube/app/feature/downloads/DownloadsScreen.kt`
- Test: `feature-downloads/src/test/kotlin/com/nourtube/app/feature/downloads/DownloadsViewModelTest.kt`

**Interfaces:**
- Consumes: `com.nourtube.app.vip.api.FeatureGate` (Task 4), `com.nourtube.app.core.model.Feature` (Task 2), `com.nourtube.app.vip.ui.LockedFeatureGate` (Task 10).
- Produces: `@HiltViewModel class DownloadsViewModel(featureGate: FeatureGate) : ViewModel()` exposing `val downloadsUnlocked: StateFlow<Boolean>`; `@Composable fun DownloadsScreen(onUpgradeClick: () -> Unit)` — this is the concrete, demoable proof that flipping the local entitlement (Task 6/7) live-updates a real feature gate in the UI.

- [ ] **Step 1: Write the failing test**

```kotlin
package com.nourtube.app.feature.downloads

import com.nourtube.app.core.model.Feature
import com.nourtube.app.vip.api.FeatureGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeFeatureGate : FeatureGate {
        val unlockedState = MutableStateFlow(false)
        override fun isUnlocked(feature: Feature): Boolean = unlockedState.value
        override fun observeUnlocked(feature: Feature): Flow<Boolean> = unlockedState
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `downloadsUnlocked reflects the feature gate and updates live`() = runTest {
        val gate = FakeFeatureGate()
        val viewModel = DownloadsViewModel(gate)

        assertFalse(viewModel.downloadsUnlocked.value)

        gate.unlockedState.value = true

        assertTrue(viewModel.downloadsUnlocked.value)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradle :feature-downloads:testDebugUnitTest --no-daemon`
Expected: FAIL — compilation error, `DownloadsViewModel` is an unresolved reference.

- [ ] **Step 3: Write the implementation**

`DownloadsViewModel.kt`:
```kotlin
package com.nourtube.app.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Feature
import com.nourtube.app.vip.api.FeatureGate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    featureGate: FeatureGate,
) : ViewModel() {

    val downloadsUnlocked: StateFlow<Boolean> = featureGate.observeUnlocked(Feature.DOWNLOADS)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), featureGate.isUnlocked(Feature.DOWNLOADS))
}
```

`DownloadsScreen.kt`:
```kotlin
package com.nourtube.app.feature.downloads

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.vip.ui.LockedFeatureGate

@Composable
fun DownloadsScreen(onUpgradeClick: () -> Unit, viewModel: DownloadsViewModel = hiltViewModel()) {
    val unlocked by viewModel.downloadsUnlocked.collectAsStateWithLifecycle()

    Column(modifier = Modifier.padding(16.dp)) {
        Text("Downloads")
        LockedFeatureGate(unlocked = unlocked, onLockedClick = onUpgradeClick) {
            Button(onClick = { /* real download flow lands in a future spec */ }) {
                Text("Download sample video")
            }
        }
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradle :feature-downloads:testDebugUnitTest --no-daemon`
Expected: PASS (1 test).

- [ ] **Step 5: Commit**

```bash
git add feature-downloads/src
git commit -m "Implement downloads feature demonstrating live VIP feature gating"
```

---

## Task 13: player stub

**Files:**
- Create: `player/src/main/kotlin/com/nourtube/app/player/PlayerScreen.kt`

**Interfaces:**
- Produces: `@Composable fun PlayerScreen()` — placeholder only; real ExoPlayer/PiP/popup-player implementation is a future spec per the approved design doc.

No behavior to unit-test — a placeholder Composable. Verification is a successful compile.

- [ ] **Step 1: Write the stub screen**

```kotlin
package com.nourtube.app.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
fun PlayerScreen() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Player — coming in a future spec")
    }
}
```

- [ ] **Step 2: Verify it compiles**

Run: `gradle :player:compileDebugKotlin --no-daemon`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add player/src
git commit -m "Add player screen placeholder"
```

---

## Task 14: app — composition root, navigation, DI wiring

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/NourTubeApplication.kt`
- Create: `app/src/main/kotlin/com/nourtube/app/MainActivity.kt`
- Create: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt`
- Modify: `app/src/main/AndroidManifest.xml` (replace the Task 1 placeholder)

**Interfaces:**
- Consumes every module's public API: `core-ui.NourTubeTheme` (Task 9), `feature-browse.BrowseScreen` (Task 11), `feature-downloads.DownloadsScreen` (Task 12), `player.PlayerScreen` (Task 13), `vip-ui.{VipPaywallScreen, VipSettingsScreen}` (Task 10). This is the only module where `extractor-impl` and `vip-impl`/`vip-billing` are on the compile classpath — Hilt discovers their `@Module`s automatically because they're all in the final dependency graph, with no explicit wiring code needed beyond what Tasks 6-8 already wrote.

- [ ] **Step 1: Replace the placeholder manifest**

`app/src/main/AndroidManifest.xml`:
```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <application
        android:name=".NourTubeApplication"
        android:allowBackup="true"
        android:label="NourTube"
        android:theme="@style/Theme.Material3.DayNight.NoActionBar">

        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>

</manifest>
```

- [ ] **Step 2: Write the Application class**

`NourTubeApplication.kt`:
```kotlin
package com.nourtube.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class NourTubeApplication : Application()
```

- [ ] **Step 3: Write the top-level app Composable with navigation**

`NourTubeApp.kt`:
```kotlin
package com.nourtube.app

import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nourtube.app.core.ui.theme.NourTubeTheme
import com.nourtube.app.feature.browse.BrowseScreen
import com.nourtube.app.feature.downloads.DownloadsScreen
import com.nourtube.app.vip.ui.VipPaywallScreen
import com.nourtube.app.vip.ui.VipSettingsScreen

private const val ROUTE_BROWSE = "browse"
private const val ROUTE_DOWNLOADS = "downloads"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_PAYWALL = "paywall"

@Composable
fun NourTubeApp() {
    NourTubeTheme {
        val navController = rememberNavController()
        Scaffold(
            bottomBar = { NourTubeBottomBar(navController) },
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = ROUTE_BROWSE,
                modifier = Modifier.padding(padding),
            ) {
                composable(ROUTE_BROWSE) { BrowseScreen() }
                composable(ROUTE_DOWNLOADS) {
                    DownloadsScreen(onUpgradeClick = { navController.navigate(ROUTE_PAYWALL) })
                }
                composable(ROUTE_SETTINGS) { VipSettingsScreen() }
                composable(ROUTE_PAYWALL) { VipPaywallScreen(onDone = { navController.popBackStack() }) }
            }
        }
    }
}

@Composable
private fun NourTubeBottomBar(navController: NavHostController) {
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    NavigationBar {
        NavigationBarItem(
            selected = currentRoute == ROUTE_BROWSE,
            onClick = { navController.navigate(ROUTE_BROWSE) },
            icon = { Icon(Icons.Filled.Home, contentDescription = "Browse") },
            label = { Text("Browse") },
        )
        NavigationBarItem(
            selected = currentRoute == ROUTE_DOWNLOADS,
            onClick = { navController.navigate(ROUTE_DOWNLOADS) },
            icon = { Icon(Icons.Filled.CloudDownload, contentDescription = "Downloads") },
            label = { Text("Downloads") },
        )
        NavigationBarItem(
            selected = currentRoute == ROUTE_SETTINGS,
            onClick = { navController.navigate(ROUTE_SETTINGS) },
            icon = { Icon(Icons.Filled.Star, contentDescription = "VIP") },
            label = { Text("VIP") },
        )
    }
}
```

- [ ] **Step 4: Write MainActivity**

`MainActivity.kt`:
```kotlin
package com.nourtube.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NourTubeApp()
        }
    }
}
```

`Icons.Filled.Home`/`CloudDownload`/`Star` come from `androidx.compose.material:material-icons-extended`, which was already added to `gradle/libs.versions.toml` and `app/build.gradle.kts` in Task 1 (Step 1 and Step 8 respectively) — no further dependency changes needed here.

- [ ] **Step 5: Verify the full app compiles and assembles**

Run: `gradle :app:assembleDebug --no-daemon`
Expected: `BUILD SUCCESSFUL`, producing `app/build/outputs/apk/debug/app-debug.apk`.

- [ ] **Step 6: Commit**

```bash
git add app/src app/src/main/AndroidManifest.xml
git commit -m "Wire NourTubeApplication, MainActivity, and navigation across all feature screens"
```

---

## Task 15: full verification pass

**Files:** none (verification only).

- [ ] **Step 1: Run every module's unit tests**

Run: `gradle test --no-daemon`
Expected: `BUILD SUCCESSFUL`. This runs `core-model`, `core-common` JVM tests plus every Android module's `testDebugUnitTest` (`vip-impl`, `vip-billing`, `extractor-impl`, `vip-ui`, `feature-browse`, `feature-downloads`) in one pass — expect `core-model` 1 + `core-common` 3 + `vip-impl` 5 + `vip-billing` 3 + `extractor-impl` 2 + `vip-ui` 2 + `feature-browse` 1 + `feature-downloads` 1 = 18 tests total, all passing.

- [ ] **Step 2: Assemble the full debug APK**

Run: `gradle :app:assembleDebug --no-daemon`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Manual smoke test (requires an emulator or device — not available in this environment)**

If an Android emulator or physical device is connected:
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.nourtube.app/.MainActivity
```
Expected: app launches to the Browse tab showing three sample videos (Big Buck Bunny, Elephants Dream, Sintel); the Downloads tab shows a locked badge; entering promo code `NOURTUBE30` on the VIP tab and tapping Redeem unlocks the Downloads tab's button live, without restarting the app.

If no device/emulator is available, this step is skipped — the `assembleDebug` success in Step 2 is the environment's ceiling for automated verification, and the manual smoke test should be run by the user when they have a device available.

- [ ] **Step 4: Final commit**

```bash
git add -A
git commit -m "Verify NourTube scaffold: all unit tests pass, debug APK assembles"
```
