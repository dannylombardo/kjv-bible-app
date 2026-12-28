// The small part of java.io (and java.util.zip) the shared code uses, on top of Foundation and zlib.
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.io

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.posix.FILE
import platform.posix.errno
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.rename
import platform.posix.strerror

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)
class FileNotFoundException(message: String? = null) : IOException(message)

private fun lastError() = strerror(errno)?.toKString() ?: "error $errno"

abstract class InputStream : AutoCloseable {
    /** Reads up to [len] bytes; returns the count, or -1 at the end. */
    abstract fun read(b: ByteArray, off: Int = 0, len: Int = b.size - off): Int

    /** Streams here read in large blocks already. */
    fun buffered(@Suppress("UNUSED_PARAMETER") size: Int = 8192): InputStream = this

    fun copyTo(out: OutputStream, bufferSize: Int = 1 shl 16): Long {
        val buf = ByteArray(bufferSize)
        var total = 0L
        while (true) {
            val n = read(buf)
            if (n < 0) return total
            out.write(buf, 0, n)
            total += n
        }
    }

    fun readBytes(): ByteArray {
        val parts = ArrayList<ByteArray>()
        while (true) {
            val buf = ByteArray(1 shl 16)
            val n = read(buf)
            if (n < 0) break
            parts += if (n == buf.size) buf else buf.copyOf(n)
        }
        val out = ByteArray(parts.sumOf { it.size })
        parts.fold(0) { at, p -> p.copyInto(out, at); at + p.size }
        return out
    }

    override fun close() {}
}

abstract class OutputStream : AutoCloseable {
    abstract fun write(b: ByteArray, off: Int = 0, len: Int = b.size - off)
    fun buffered(@Suppress("UNUSED_PARAMETER") size: Int = 8192): OutputStream = this
    override fun close() {}
}

private class FileInput(path: String) : InputStream() {
    private var file: kotlinx.cinterop.CPointer<FILE>? = fopen(path, "rb") ?: throw FileNotFoundException("$path: ${lastError()}")

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val f = file ?: throw IOException("Stream closed")
        val n = b.usePinned { fread(it.addressOf(off), 1.convert(), len.convert(), f) }.toInt()
        if (n == 0 && ferror(f) != 0) throw IOException(lastError())
        return if (n == 0) -1 else n
    }

    override fun close() {
        file?.let { fclose(it) }
        file = null
    }
}

private class FileOutput(private val path: String) : OutputStream() {
    private var file: kotlinx.cinterop.CPointer<FILE>? = fopen(path, "wb") ?: throw IOException("$path: ${lastError()}")

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len == 0) return
        val f = file ?: throw IOException("Stream closed")
        val n = b.usePinned { fwrite(it.addressOf(off), 1.convert(), len.convert(), f) }.toInt()
        if (n != len) throw IOException("Could not write $path: ${lastError()}")
    }

    override fun close() {
        val f = file ?: return
        file = null
        // The last block is written here, so a full disk can show up only now.
        if (fclose(f) != 0) throw IOException("Could not write $path: ${lastError()}")
    }
}

class File(val path: String) {
    constructor(parent: File, child: String) : this("${parent.path}/$child")
    constructor(parent: String, child: String) : this("$parent/$child")

    private val fm get() = NSFileManager.defaultManager

    val absolutePath: String get() = path
    val name: String get() = path.substringAfterLast('/')
    val parentFile: File? get() = path.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let(::File)

    fun exists(): Boolean = fm.fileExistsAtPath(path)
    fun length(): Long = (fm.attributesOfItemAtPath(path, null)?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L
    fun mkdirs(): Boolean = fm.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)
    fun delete(): Boolean = fm.removeItemAtPath(path, null)
    fun list(): Array<String>? = fm.contentsOfDirectoryAtPath(path, null)?.map { it as String }?.toTypedArray()

    /** Replaces [dest] if it exists, like rename(2). */
    fun renameTo(dest: File): Boolean = rename(path, dest.path) == 0
    fun resolve(child: String) = File(this, child)

    fun inputStream(): InputStream = FileInput(path)
    fun outputStream(): OutputStream = FileOutput(path)

    fun readBytes(): ByteArray = inputStream().use { input ->
        val out = ByteArray(length().toInt())
        var at = 0
        while (at < out.size) {
            val n = input.read(out, at, out.size - at)
            if (n < 0) break
            at += n
        }
        if (at == out.size) out else out.copyOf(at)
    }

    fun readText(): String = readBytes().decodeToString()
    fun writeText(text: String) = outputStream().use { it.write(text.encodeToByteArray()) }

    override fun toString() = path
    override fun equals(other: Any?) = other is File && other.path == path
    override fun hashCode() = path.hashCode()
}
