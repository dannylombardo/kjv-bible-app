@file:Suppress("unused", "PackageDirectoryMismatch")

package android.content.pm

import app.kjvbible.BuildInfo

class PackageInfo(val versionName: String, val lastUpdateTime: Long)

object PackageManager {
    /** lastUpdateTime is the build time, so a new version re-extracts the Bible database once. */
    fun getPackageInfo(packageName: String, flags: Int) = PackageInfo(BuildInfo.VERSION, BuildInfo.STAMP)
}
