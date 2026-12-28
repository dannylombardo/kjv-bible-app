// The small part of java.time the shared code uses. Text is formatted by NSDateFormatter, which reads the same
// patterns ("EEEE, MMMM d") and follows the phone's language.
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.time

import java.time.format.DateTimeFormatter
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.timeZoneForSecondsFromGMT

private fun now() = kotlin.time.Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

class LocalDate private constructor(private val date: kotlinx.datetime.LocalDate) {
    val year: Int get() = date.year

    fun toEpochDay(): Long = date.toEpochDays()
    fun plusDays(days: Long) = ofEpochDay(toEpochDay() + days)
    fun minusDays(days: Long) = ofEpochDay(toEpochDay() - days)
    fun format(f: DateTimeFormatter): String =
        f.text(NSDate.dateWithTimeIntervalSince1970(toEpochDay() * 86_400.0), NSTimeZone.timeZoneForSecondsFromGMT(0))

    override fun equals(other: Any?) = other is LocalDate && other.date == date
    override fun hashCode() = date.hashCode()
    override fun toString() = date.toString()

    companion object {
        fun now() = LocalDate(java.time.now().date)
        fun ofEpochDay(day: Long) = LocalDate(kotlinx.datetime.LocalDate.fromEpochDays(day))
        internal fun of(date: kotlinx.datetime.LocalDate) = LocalDate(date)
    }
}

class LocalTime private constructor(val hour: Int, val minute: Int) {
    companion object {
        fun now() = java.time.now().let { LocalTime(it.hour, it.minute) }
    }
}

class ZoneId private constructor(internal val zone: TimeZone) {
    companion object {
        fun systemDefault() = ZoneId(TimeZone.currentSystemDefault())
    }
}

class Instant private constructor(private val millis: Long) {
    fun atZone(zone: ZoneId) = ZonedDateTime(millis, zone)

    companion object {
        fun ofEpochMilli(millis: Long) = Instant(millis)
    }
}

/** A moment in the phone's own time zone (the only zone the app uses). */
class ZonedDateTime internal constructor(private val millis: Long, zone: ZoneId) {
    private val local = kotlin.time.Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone.zone)
    val year: Int get() = local.year
    fun toLocalDate() = LocalDate.of(local.date)
    fun format(f: DateTimeFormatter): String = f.text(NSDate.dateWithTimeIntervalSince1970(millis / 1000.0), NSTimeZone.localTimeZone)
}
