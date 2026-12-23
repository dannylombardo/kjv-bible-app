// JVM calls the shared code makes that Kotlin/Native has no version of. The build adds an import of this package
// to every shared file (see generateIosSources in ios/build.gradle.kts).
package app.kjvbible.ios

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.TimeSource

object System {
    private val start = TimeSource.Monotonic.markNow()
    fun currentTimeMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()
    fun nanoTime(): Long = start.elapsedNow().inWholeNanoseconds
}

object Math {
    fun round(x: Float): Int = x.roundToInt()
    fun round(x: Double): Long = x.roundToLong()
    fun log(x: Double): Double = kotlin.math.ln(x)
    fun exp(x: Double): Double = kotlin.math.exp(x)
}

class Thread private constructor(val name: String) {
    fun interface UncaughtExceptionHandler {
        fun uncaughtException(thread: Thread, error: Throwable)
    }

    companion object {
        /** iOS ends the app by itself after the handler below has run. */
        fun getDefaultUncaughtExceptionHandler(): UncaughtExceptionHandler? = null

        fun setDefaultUncaughtExceptionHandler(handler: (Thread, Throwable) -> Unit) {
            setUnhandledExceptionHook { e ->
                val name = platform.Foundation.NSThread.currentThread.run { if (isMainThread) "main" else name.orEmpty().ifEmpty { "background" } }
                handler(Thread(name), e)
            }
        }
    }
}

/** Sorted once; nothing here adds to the result. */
fun <T : Comparable<T>> Iterable<T>.toSortedSet(): Set<T> = sorted().toSet()
fun <K : Comparable<K>, V> Map<K, V>.toSortedMap(): Map<K, V> = entries.sortedBy { it.key }.associate { it.key to it.value }

fun String.Companion.format(format: String, vararg args: Any?): String = format.format(*args)

private val SPEC = Regex("%([+0]*)(\\d*)(?:\\.(\\d+))?([dfsX%])")

/** printf-style formatting for the few forms the app uses: %d, %s, %X, %.Nf, with "+", "0" and a width. */
fun String.format(vararg args: Any?): String {
    var next = 0
    return SPEC.replace(this) { m ->
        val (flags, width, precision, type) = m.destructured
        if (type == "%") return@replace "%"
        val arg = args[next++]
        var body = when (type) {
            "d" -> (arg as Number).toLong().toString()
            "X" -> (arg as Number).toLong().toString(16).uppercase()
            "f" -> fixed((arg as Number).toDouble(), if (precision.isEmpty()) 6 else precision.toInt())
            else -> arg.toString()
        }
        if ('+' in flags && !body.startsWith("-")) body = "+$body"
        val w = width.toIntOrNull() ?: 0
        if ('0' in flags && body.length < w) {
            val sign = body.takeWhile { it == '+' || it == '-' }
            sign + body.drop(sign.length).padStart(w - sign.length, '0')
        } else {
            body.padStart(w)
        }
    }
}

private fun fixed(x: Double, digits: Int): String {
    val scale = 10.0.pow(digits).toLong()
    val n = (abs(x) * scale).roundToLong()
    val whole = "${n / scale}"
    val text = if (digits == 0) whole else whole + "." + "${n % scale}".padStart(digits, '0')
    return if (x < 0 && n != 0L) "-$text" else text
}
