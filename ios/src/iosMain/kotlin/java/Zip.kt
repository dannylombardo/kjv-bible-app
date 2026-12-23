@file:Suppress("PackageDirectoryMismatch")

package java.util.zip

import java.io.IOException
import java.io.InputStream
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.zlib.ZLIB_VERSION
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream

/** Unpacks a gzip stream (the bundled Bible database) with the system's zlib. */
class GZIPInputStream(private val source: InputStream, size: Int = 1 shl 16) : InputStream() {
    private val buf = ByteArray(size)
    private var at = 0
    private var end = 0
    private var finished = false
    private var closed = false
    private val z = nativeHeap.alloc<z_stream>().apply {
        zalloc = null
        zfree = null
        opaque = null
        next_in = null
        avail_in = 0u
    }

    init {
        // 15 window bits, +16 for a gzip header.
        val r = inflateInit2_(z.ptr, 15 + 16, ZLIB_VERSION, sizeOf<z_stream>().convert())
        if (r != Z_OK) {
            nativeHeap.free(z)
            closed = true
            throw IOException("zlib failed to start ($r)")
        }
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (closed) throw IOException("Stream closed")
        if (finished) return -1
        if (len == 0) return 0
        while (true) {
            if (at == end) {
                end = source.read(buf).also { if (it < 0) throw IOException("The compressed file ends early") }
                at = 0
            }
            val produced = buf.usePinned { src ->
                b.usePinned { dst ->
                    z.next_in = src.addressOf(at).reinterpret()
                    z.avail_in = (end - at).convert()
                    z.next_out = dst.addressOf(off).reinterpret()
                    z.avail_out = len.convert()
                    val r = inflate(z.ptr, Z_NO_FLUSH)
                    if (r != Z_OK && r != Z_STREAM_END) throw IOException("The compressed file is damaged ($r)")
                    if (r == Z_STREAM_END) finished = true
                    at = end - z.avail_in.toInt()
                    len - z.avail_out.toInt()
                }
            }
            if (produced > 0) return produced
            if (finished) return -1
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        inflateEnd(z.ptr)
        nativeHeap.free(z)
        source.close()
    }
}
