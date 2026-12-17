// Desktop (Windows) version of TgMusic. A separate Gradle project, so the Android build
// in the repo root is not touched by it.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}
rootProject.name = "TgMusicDesktop"
