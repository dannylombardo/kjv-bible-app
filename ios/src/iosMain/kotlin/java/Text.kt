@file:Suppress("PackageDirectoryMismatch")

package java.text

import java.util.Date
import java.util.Locale
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.dateWithTimeIntervalSince1970

class SimpleDateFormat(pattern: String, locale: Locale) {
    private val f = NSDateFormatter().apply {
        this.locale = locale.ns
        dateFormat = pattern
    }

    fun format(date: Date): String = f.stringFromDate(NSDate.dateWithTimeIntervalSince1970(date.time / 1000.0))
}
