import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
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
    "app/kjvbible/audio/AudioEngine.kt",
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
            .forEach { c ->
                // Only downloaded libraries (the slim icons jar is built later, from the compiled app).
                val files = c.incoming.artifactView { componentFilter { it is org.gradle.api.artifacts.component.ModuleComponentIdentifier } }.files
                println("${c.name}: ${files.files.size} files")
            }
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

// Native libraries in third-party jars come for every OS (skiko alone has six 11-20 MB copies). Each
// installer keeps only its own OS's x64 copies, through an artifact transform on the runtime classpath.
val nativeExt = Regex("""\.(so|dll|dylib|jnilib)(\.sha256)?$|\.so\.""")
fun isNative(name: String) = nativeExt.containsMatchIn(name.lowercase())

val nativesStripped: Attribute<Boolean> = Attribute.of("kjv.nativesStripped", Boolean::class.javaObjectType)
dependencies {
    attributesSchema { attribute(nativesStripped) }
    artifactTypes.getByName("jar") { attributes.attribute(nativesStripped, false) }
    registerTransform(StripForeignNatives::class) {
        from.attribute(nativesStripped, false).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "jar")
        to.attribute(nativesStripped, true).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "jar")
        parameters { os.set(osClassifier().substringBefore('-')) }
    }
}
configurations.runtimeClasspath { attributes.attribute(nativesStripped, true) }

val iconsFull: Configuration by configurations.creating { isTransitive = false }
val slimIconsJar = layout.buildDirectory.file("slim/material-icons-used.jar")

// Copies just the icon classes the compiled app refers to out of material-icons-extended.
val slimIcons = tasks.register("slimIcons") {
    val classes = layout.buildDirectory.dir("classes")
    dependsOn("compileKotlin", "compileJava")
    inputs.files(iconsFull)
    inputs.dir(classes)
    outputs.file(slimIconsJar)
    doLast {
        val ref = Regex("androidx/compose/material/icons/[A-Za-z0-9_/]+Kt")
        val used = HashSet<String>()
        classes.get().asFile.walkTopDown().filter { it.name.endsWith(".class") }.forEach { f ->
            ref.findAll(String(f.readBytes(), Charsets.ISO_8859_1)).forEach { used += it.value }
        }
        val out = slimIconsJar.get().asFile
        out.parentFile.mkdirs()
        var kept = 0
        ZipFile(iconsFull.singleFile).use { z ->
            ZipOutputStream(out.outputStream()).use { zo ->
                z.entries().asSequence().filter { e ->
                    val n = e.name
                    !e.isDirectory && (!n.endsWith(".class") || n.substringBefore('$').removeSuffix(".class") in used)
                }.forEach { e ->
                    zo.putNextEntry(ZipEntry(e.name))
                    z.getInputStream(e).use { it.copyTo(zo) }
                    zo.closeEntry()
                    if (e.name.endsWith(".class")) kept++
                }
            }
        }
        println("slimIcons: ${used.size} icons referenced, kept $kept classes, ${out.length() / 1024} KB")
    }
}

dependencies {
    iconsFull("org.jetbrains.compose.material:material-icons-extended-desktop:1.7.3")
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    // The full icon set is 38 MB; the app ships only the icons it uses (see slimIcons below).
    compileOnly("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    runtimeOnly(files(slimIconsJar).builtBy(slimIcons))
    runtimeOnly("org.jetbrains.compose.material:material-icons-core:1.7.3")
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
    dependsOn(slimIcons)
    doLast {
        configurations["runtimeClasspath"].resolve().sortedByDescending { it.length() }.take(25)
            .forEach { println("%8.1f MB  %s".format(it.length() / 1e6, it.name)) }
    }
}

// Prints what is inside the largest jars (to decide what can be left out per OS).
// Lists the native libraries left in the app's jars and the largest jars (to check the per-OS trimming).
tasks.register("printJarContents") {
    dependsOn(slimIcons)
    doLast {
        val jars = configurations["runtimeClasspath"].resolve()
        println("runtime jars: %.1f MB".format(jars.sumOf { it.length() } / 1e6))
        jars.sortedByDescending { it.length() }.take(12).forEach { println("%8.1f MB  %s".format(it.length() / 1e6, it.name)) }
        jars.filter { it.name.endsWith(".jar") }.forEach { jar ->
            ZipFile(jar).use { z ->
                z.entries().asSequence().filter { isNative(it.name) && it.size > 100_000 }
                    .forEach { println("   native %6.1f MB  %s!%s".format(it.size / 1e6, jar.name, it.name)) }
            }
        }
    }
}
