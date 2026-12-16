// Standalone desktop build — deliberately NOT included by the root Android build.
// NourTube Desktop (Compose Multiplatform / JVM). Lives beside the Android app but shares no
// Gradle build with it, so nothing here can affect the APK source.
pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}
rootProject.name = "nourtube-desktop"
