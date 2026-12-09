buildscript {
    repositories { google() }
    // The LiteRT-LM runtime ships Java 25 class files, which need a newer R8 than this AGP bundles.
    dependencies { classpath("com.android.tools:r8:9.6.1") }
}

plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
