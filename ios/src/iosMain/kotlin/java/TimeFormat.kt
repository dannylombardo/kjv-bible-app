@file:Suppress("PackageDirectoryMismatch")

package java.time.format

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale

class DateTimeFormatter private constructor(private val pattern: String) {
    internal fun text(date: NSDate, zone: NSTimeZone): String = NSDateFormatter().run {
        locale = NSLocale.currentLocale
        timeZone = zone
        dateFormat = pattern
        stringFromDate(date)
    }

    companion object {
        fun ofPattern(pattern: String) = DateTimeFormatter(pattern)
    }
}
