// iOS build of the KJV Bible app: a separate Gradle build (like desktop/), so the Android build in the
// repository root is never affected. It compiles the Android app's own Kotlin sources (../app/src/main/java)
// for iOS, together with iOS versions of the few Android APIs they use.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}
// -PlocalRepo=/path adds a local Maven folder first (used where Google Maven can't be reached).
val localRepo: String? = providers.gradleProperty("localRepo").orNull

dependencyResolutionManagement {
    repositories {
        if (localRepo != null) maven(localRepo)
        mavenCentral()
        google()
    }
}
rootProject.name = "kjv-bible-ios"
