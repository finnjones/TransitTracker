@file:OptIn(ExperimentalForeignApi::class)

package app.transittracker.timetable

import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSFileManager

/** iOS entry point for opening downloaded timetable pack files (the iOS twin of `AndroidTimetables.open`). */
object IosTimetables {
    /**
     * Opens the uncompressed pack at [path] read-only. The file is never modified (see
     * [IosReadOnlySqliteDriver]); queries may run from several threads at once.
     */
    fun open(path: String): TimetablePack {
        require(isFile(path)) { "No timetable pack at $path" }
        val driver = IosReadOnlySqliteDriver(path)
        return try {
            driver.verify()
            TimetablePack(driver)
        } catch (e: Throwable) {
            driver.close()
            throw e
        }
    }

    private fun isFile(path: String): Boolean = memScoped {
        val isDirectory = alloc<BooleanVar>()
        NSFileManager.defaultManager.fileExistsAtPath(path, isDirectory.ptr) && !isDirectory.value
    }
}
