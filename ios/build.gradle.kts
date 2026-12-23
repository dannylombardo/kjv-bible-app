plugins {
    kotlin("multiplatform") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.compose") version "1.13.0"
}

val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
val appVersion = "1.0.$buildNumber"

val androidSrc = file("../app/src/main/java")
val desktopSrc = file("../desktop/src/main/kotlin")
val generatedSrc = layout.buildDirectory.dir("generated/ios")

// The shared code, minus the files that only make sense on Android; each has an iOS version in src/iosMain.
val androidOnly = listOf(
    "app/kjvbible/MainActivity.kt",
    "app/kjvbible/ai/Models.kt",
    "app/kjvbible/ui/screens/MapScreen.kt",
    "app/kjvbible/ui/screens/JourneysScreen.kt",
)

// The desktop build already has the two map screens on maplibre-compose, which draws the map on iOS too.
val fromDesktop = listOf(
    "app/kjvbible/ui/screens/DesktopMapScreen.kt",
    "app/kjvbible/ui/screens/DesktopJourneysScreen.kt",
    "app/kjvbible/ui/screens/MapData.kt",
    "app/kjvbible/ui/NavArgs.kt",
)

// Words that name Android in text people read. The build fails if one is no longer found, so this list
// can't silently go stale.
val rewording = mapOf(
    "app/kjvbible/BibleApp.kt" to listOf("· Android \$" to "· iOS \$"),
    "app/kjvbible/ui/theme/Fonts.kt" to listOf(
        "\"Noto Serif\", \"Android's system serif\"" to "\"New York\", \"Apple's system serif\"",
        "\"Roboto\", \"Android's system sans\"" to "\"San Francisco\", \"Apple's system sans\"",
    ),
)

// Copies the shared sources, adding imports for the few JVM-only calls (System.currentTimeMillis,
// String.format, Dispatchers.IO...) that Kotlin/Native lacks. See src/iosMain/kotlin/app/kjvbible/ios/Jvm.kt.
val generateIosSources by tasks.registering {
    val out = generatedSrc
    val fontDir = file("../app/src/main/res/font")
    inputs.dir(androidSrc)
    inputs.files(fromDesktop.map { desktopSrc.resolve(it) })
    inputs.dir(fontDir)
    inputs.property("version", appVersion)
    inputs.property("rewording", rewording.toString())
    outputs.dir(out)
    doLast {
        val root = out.get().asFile
        root.deleteRecursively()
        val extra = listOf(
            "app.kjvbible.ios.*",
            "kotlin.concurrent.Volatile",
            "kotlinx.coroutines.IO",
        ).joinToString("") { "import $it\n" }
        fun convert(base: File, path: String) {
            var text = base.resolve(path).readText()
            rewording[path]?.forEach { (from, to) ->
                check(from in text) { "$path no longer contains: $from (update rewording in ios/build.gradle.kts)" }
                text = text.replace(from, to)
            }
            // Android's Font(R.font.x, ...) only exists for Android resources; use the iOS loader (resFont).
            if (path.endsWith("theme/Fonts.kt")) {
                text = text.replace(Regex("(?<![A-Za-z0-9_.])Font\\((?=\\s*(res|r|R\\.font\\.|italicRes))"), "resFont(")
            }
            val pkg = Regex("(?m)^package .*$").find(text) ?: error("No package line in $path")
            text = text.substring(0, pkg.range.last + 1) + "\n\n" + extra + text.substring(pkg.range.last + 1)
            root.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
        }
        androidSrc.walkTopDown().filter { it.extension == "kt" }.map { it.relativeTo(androidSrc).invariantSeparatorsPath }
            .filter { it !in androidOnly }.forEach { convert(androidSrc, it) }
        fromDesktop.forEach { convert(desktopSrc, it) }

        val fonts = fontDir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }
        root.resolve("app/kjvbible/R.kt").writeText(
            buildString {
                appendLine("package app.kjvbible\n")
                appendLine("/** Generated from app/src/main/res/font. */")
                appendLine("object R {\n    object font {")
                fonts.forEachIndexed { i, f -> appendLine("        const val ${f.nameWithoutExtension} = ${i + 1}") }
                appendLine("    }\n\n    val fontFiles: Map<Int, String> = mapOf(")
                fonts.forEachIndexed { i, f -> appendLine("        ${i + 1} to \"${f.name}\",") }
                appendLine("    )\n}")
            },
        )
    }
}

kotlin {
    // Dynamic, so the libraries inside it (SQLite, MapLibre, Skia) are linked here and Xcode only embeds the result.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "KjvShared"
            isStatic = false
            binaryOption("bundleId", "app.kjvbible.shared")
        }

        // MapLibre carries its own SQLite, without full-text search, and the linker would keep whichever copy it
        // meets first. Force-loading androidx's copy, which has everything MapLibre calls, makes it the only one.
        val klibs = target.compilations.getByName("main").compileDependencyFiles
        val extractSqlite = tasks.register<Sync>("extractSqlite${target.name.replaceFirstChar { it.uppercase() }}") {
            from({
                klibs.filter { "androidXBundledSqlite" in it.name }.also { check(!it.isEmpty) { "No bundled SQLite" } }
                    .map { zipTree(it) }
            }) {
                include("**/libandroidXBundledSqlite.a")
                eachFile { path = name }
                includeEmptyDirs = false
            }
            into(layout.buildDirectory.dir("sqlite/${target.name}"))
        }
        target.binaries.configureEach {
            linkerOpts("-force_load", layout.buildDirectory.file("sqlite/${target.name}/libandroidXBundledSqlite.a").get().asFile.path)
            linkTaskProvider.configure { dependsOn(extractSqlite) }
        }
    }
    compilerOptions {
        optIn.addAll(
            "kotlinx.cinterop.ExperimentalForeignApi",
            "kotlinx.cinterop.BetaInteropApi",
            "kotlin.experimental.ExperimentalNativeApi",
        )
    }
    sourceSets {
        iosMain {
            kotlin.srcDir(generateIosSources)
            dependencies {
                implementation("org.jetbrains.compose.runtime:runtime:1.13.0")
                implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
                implementation("org.jetbrains.compose.ui:ui:1.13.0")
                implementation(compose.material3)
                implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
                implementation("org.jetbrains.compose.ui:ui-backhandler:1.13.0")
                implementation("org.jetbrains.androidx.navigation:navigation-compose:2.10.0")
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
                implementation("androidx.datastore:datastore-preferences-core:1.2.0")
                implementation("androidx.sqlite:sqlite-bundled:2.6.2")
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
                implementation("org.maplibre.compose:maplibre-compose:0.21.0")
            }
        }
        iosTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinTest>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
