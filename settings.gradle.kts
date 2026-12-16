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
        // NewPipeExtractor is published on JitPack, not Maven Central.
        maven { url = uri("https://jitpack.io") }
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
    ":feature-library",
    ":vip-api",
    ":vip-impl",
    ":vip-billing",
    ":vip-ui",
    ":library-api",
    ":library-impl",
    ":ytdlp-engine",
)
