import java.util.TreeMap
import java.util.zip.ZipFile
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.compose") version "1.13.0"
}

val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
val appVersion = "1.0.$buildNumber"

// The on-device assistant runtime (LiteRT-LM) is only published on Google Maven. Pass -PnoAi to build
// without it (a stand-in assistant that explains it is unavailable), e.g. where Google Maven is blocked.
val withAi = !project.hasProperty("noAi")

// Shared code: the Android app's sources, minus the few files that only make sense on Android.
// Each excluded file has a desktop version in src/main/kotlin with the same package and public API.
val androidSrc = file("../app/src/main/java")
val androidOnly = listOf(
    "app/kjvbible/MainActivity.kt",
    "app/kjvbible/ai/Models.kt",
    "app/kjvbible/ui/screens/MapScreen.kt",
    "app/kjvbible/ui/screens/JourneysScreen.kt",
    // Rewritten at build time (generateDesktopSources) to load the same font files on the desktop.
    "app/kjvbible/ui/theme/Fonts.kt",
)

val generatedSrc = layout.buildDirectory.dir("generated/desktop")

// Android generates R.font.* ids from res/font; generate the same names here so Fonts.kt compiles unchanged.
val generateDesktopSources by tasks.registering {
    val fontDir = file("../app/src/main/res/font")
    val fontsKt = file("../app/src/main/java/app/kjvbible/ui/theme/Fonts.kt")
    val out = generatedSrc
    inputs.dir(fontDir)
    inputs.file(fontsKt)
    inputs.property("version", appVersion)
    outputs.dir(out)
    doLast {
        val fonts = fontDir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }
        val dir = out.get().asFile.resolve("app/kjvbible").apply { mkdirs() }
        dir.resolve("R.kt").writeText(
            buildString {
                appendLine("package app.kjvbible")
                appendLine()
                appendLine("/** Generated from app/src/main/res/font. */")
                appendLine("object R {")
                appendLine("    object font {")
                fonts.forEachIndexed { i, f -> appendLine("        const val ${f.nameWithoutExtension} = ${i + 1}") }
                appendLine("    }")
                appendLine()
                appendLine("    val fontFiles: Map<Int, String> = mapOf(")
                fonts.forEachIndexed { i, f -> appendLine("        ${i + 1} to \"font/${f.name}\",") }
                appendLine("    )")
                appendLine("}")
            },
        )
        // Android's Font(R.font.x, ...) only exists for Android resources; use the desktop loader (resFont) instead.
        val theme = out.get().asFile.resolve("app/kjvbible/ui/theme").apply { mkdirs() }
        theme.resolve("GeneratedFonts.kt").writeText(
            "// Generated from app/src/main/java/app/kjvbible/ui/theme/Fonts.kt for the desktop.\n" +
                fontsKt.readText().replace(Regex("(?<![A-Za-z0-9_.])Font\\((?=\\s*(res|r|R\\.font\\.|italicRes))"), "resFont("),
        )
        dir.resolve("BuildInfo.kt").writeText(
            """
            |package app.kjvbible
            |
            |object BuildInfo {
            |    const val VERSION = "$appVersion"
            |    const val STAMP = ${System.currentTimeMillis()}L
            |}
            |""".trimMargin(),
        )
    }
}

sourceSets {
    main {
        kotlin {
            srcDir(androidSrc)
            srcDir(generatedSrc)
            if (!withAi) srcDir("src/noAi/kotlin")
            exclude(androidOnly)
        }
        resources {
            // bible.dat (the gzipped Bible database) and the reading fonts, straight from the Android app.
            srcDir("../app/src/main/assets")
            srcDir("../app/src/main/res")
            include("bible.dat", "font/**", "icons/**")
        }
    }
}

tasks.named("compileKotlin") { dependsOn(generateDesktopSources) }

// Downloads every dependency (used by CI to cache them).
tasks.register("resolveDependencies") {
    doLast {
        listOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath", "kotlinCompilerPluginClasspathMain")
            .mapNotNull { configurations.findByName(it) }
            .forEach { c -> println("${c.name}: ${c.resolve().size} files") }
    }
}

// Java 25 is what the map engine needs; -Pjdk=21 compiles without the map's native runtime (for checks only).
val jdk = providers.gradleProperty("jdk").map(String::toInt).getOrElse(25)

kotlin {
    jvmToolchain(jdk)
    compilerOptions {
        freeCompilerArgs.addAll("-Xskip-prerelease-check", "-opt-in=kotlin.RequiresOptIn")
    }
}

val mapRuntime = providers.gradleProperty("mapRuntime").getOrElse("vulkan")

fun osClassifier(): String {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase().let { if (it == "aarch64" || it == "arm64") "arm64" else "x64" }
    return when {
        os.contains("win") -> "windows-$arch"
        os.contains("mac") -> "macos-$arch"
        else -> "linux-$arch"
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains.compose.ui:ui-backhandler:1.13.0")
    implementation("org.jetbrains.androidx.navigation:navigation-compose:2.10.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.xerial:sqlite-jdbc:3.50.3.0")

    // Vector maps (the same MapLibre engine as on Android) for the map and the journeys.
    implementation("org.maplibre.compose:maplibre-compose:0.21.0")
    // To check for a Vulkan driver before showing a map (the map engine itself brings these at runtime).
    compileOnly("org.lwjgl:lwjgl:3.4.2")
    compileOnly("org.lwjgl:lwjgl-vulkan:3.4.2")
    if (jdk >= 25) runtimeOnly("org.maplibre.compose:maplibre-compose-runtime-$mapRuntime-${osClassifier()}:0.21.0")

    // Offline study assistant: the same LiteRT-LM runtime and models as the Android app.
    if (withAi) implementation("com.google.ai.edge.litertlm:litertlm-jvm:${providers.gradleProperty("litertlm").getOrElse("0.20.1")}")

    testImplementation(kotlin("test"))
    testImplementation(compose.desktop.uiTestJUnit4)
}

compose.desktop {
    application {
        mainClass = "app.kjvbible.desktop.MainKt"
        jvmArgs += listOf("--enable-native-access=ALL-UNNAMED", "-Xss8m")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Deb)
            packageName = "KJV Bible"
            packageVersion = appVersion
            description = "King James Bible with Greek and Hebrew, study tools, maps and an offline assistant"
            vendor = "dannylombardo"
            copyright = "KJV text public domain"
            modules("java.sql", "java.naming", "jdk.unsupported", "java.net.http", "jdk.crypto.ec", "java.management")

            linux {
                packageName = "kjv-bible"
                iconFile.set(project.file("icons/icon.png"))
                menuGroup = "Education"
                appCategory = "Education"
                shortcut = true
                debMaintainer = "dannylombardo@users.noreply.github.com"
            }
            windows {
                iconFile.set(project.file("icons/icon.ico"))
                menuGroup = "KJV Bible"
                shortcut = true
                menu = true
                perUserInstall = true
                dirChooser = true
                // Fixed so new versions upgrade the installed one in place.
                upgradeUuid = "6f1c2f3e-5b0e-4f3a-9a77-1b2d3c4e5f60"
            }
        }

        buildTypes.release.proguard {
            isEnabled.set(false)
        }
    }
}

// ./gradlew run -Proute=read/43/3 -Pshot=/tmp/a.png  (development screenshots)
tasks.withType<JavaExec>().configureEach {
    providers.gradleProperty("route").orNull?.let { systemProperty("kjv.route", it) }
    providers.gradleProperty("shot").orNull?.let { systemProperty("kjv.shot", it) }
    providers.gradleProperty("shotDelay").orNull?.let { systemProperty("kjv.shotDelay", it) }
    providers.gradleProperty("press").orNull?.let { systemProperty("kjv.press", it) }
}

// Lists the biggest runtime jars (to keep the installers small).
tasks.register("printRuntimeSizes") {
    doLast {
        configurations["runtimeClasspath"].resolve().sortedByDescending { it.length() }.take(25)
            .forEach { println("%8.1f MB  %s".format(it.length() / 1e6, it.name)) }
    }
}

// Prints what is inside the largest jars (to decide what can be left out per OS).
tasks.register("printJarContents") {
    doLast {
        configurations["runtimeClasspath"].resolve().filter { it.length() > 10_000_000 }.forEach { jar ->
            println("== ${jar.name}")
            val sizes = TreeMap<String, Long>()
            ZipFile(jar).use { z ->
                z.entries().asSequence().forEach { e ->
                    val parts = e.name.split('/')
                    val key = parts.take(minOf(parts.size - 1, 3)).joinToString("/").ifEmpty { "(root)" }
                    sizes[key] = (sizes[key] ?: 0L) + e.compressedSize
                }
            }
            sizes.entries.sortedByDescending { it.value }.take(25).forEach { (k, v) -> println("%8.1f MB  %s".format(v / 1e6, k)) }
        }
        configurations["runtimeClasspath"].resolvedConfiguration.firstLevelModuleDependencies
            .filter { it.moduleName.startsWith("litertlm") }
            .forEach { d -> println("litertlm deps: " + d.children.joinToString { it.name }) }
    }
}
