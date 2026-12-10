import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.gradle.api.artifacts.transform.InputArtifact
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input

private val NATIVE_EXT = Regex("""\.(so|dll|dylib|jnilib)(\.sha256)?$|\.so\.""")

/** Drops other operating systems' and CPUs' native libraries from a jar (see build.gradle.kts). */
abstract class StripForeignNatives : TransformAction<StripForeignNatives.Params> {
    interface Params : TransformParameters {
        @get:Input val os: Property<String>
    }

    @get:InputArtifact abstract val input: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val jar = input.get().asFile
        if (!jar.name.endsWith(".jar") || jar.length() < 2_000_000) {
            outputs.file(jar)
            return
        }
        val os = parameters.os.get()
        val foreignOs = setOf("linux", "windows", "win", "win32", "win64", "mac", "macos", "darwin", "osx", "freebsd", "android", "musl", "ios") -
            (if (os == "windows") setOf("windows", "win", "win64") else setOf("linux"))
        val foreignArch = setOf("x86", "i386", "i686", "aarch64", "arm64", "arm", "armv6", "armv7", "ppc64", "ppc64le", "riscv64", "s390x", "loongarch64")
        fun drop(name: String): Boolean {
            if (!NATIVE_EXT.containsMatchIn(name.lowercase())) return false
            val tokens = name.lowercase().split('/', '-', '.')
            return tokens.any { it in foreignOs || it in foreignArch }
        }
        val dropped = ZipFile(jar).use { z -> z.entries().asSequence().count { drop(it.name) } }
        if (dropped == 0) {
            outputs.file(jar)
            return
        }
        val out = outputs.file(jar.name)
        ZipFile(jar).use { z ->
            ZipOutputStream(out.outputStream()).use { zo ->
                z.entries().asSequence().filter { !drop(it.name) }.forEach { e ->
                    zo.putNextEntry(ZipEntry(e.name))
                    if (!e.isDirectory) z.getInputStream(e).use { it.copyTo(zo) }
                    zo.closeEntry()
                }
            }
        }
    }
}

