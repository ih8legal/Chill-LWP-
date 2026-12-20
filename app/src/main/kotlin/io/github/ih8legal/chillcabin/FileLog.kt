// TEMPORARY debug file log — remove before release (user request).
// To remove: delete this file, the FileLog.* calls in Log.kt, FileLog.* in ChillCabinModule.kt,
// FileLogTest.kt and the README "Debug log (temporary)" section.
package io.github.ih8legal.chillcabin

import android.app.Application
import android.util.Log as AndroidLog
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random

/**
 * Appends every module log line to `<target app external files dir>/chillcabin.log` so the module's
 * own lines can be read when the framework's log export lacks them. Never throws.
 */
object FileLog {
    const val FILE_NAME = "chillcabin.log"
    const val OLD_NAME = "chillcabin.log.1"
    const val MAX_BYTES = 512 * 1024L
    const val MAX_BUFFERED = 200

    /** Short random id of this module generation (a hot reload loads FileLog again, so it changes). */
    val gen: String = java.lang.Long.toString(Random().nextLong() and 0xFFFFFFL, 16).padStart(6, '0')

    private val lock = Any()
    private val buffer = ArrayList<String>()
    private var dir: File? = null
    private var reportedFailure = false

    // Pure parts (unit tested).

    internal fun levelName(priority: Int): String = when (priority) {
        AndroidLog.INFO -> "I"
        AndroidLog.DEBUG -> "D"
        AndroidLog.WARN -> "W"
        else -> priority.toString()
    }

    internal fun formatLine(
        timeMs: Long, pid: Int, tid: Long, gen: String, level: String, msg: String, trace: String?,
    ): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(timeMs))
        val head = "$ts pid=$pid tid=$tid gen=$gen $level $msg"
        return if (trace.isNullOrEmpty()) head else head + "\n" + trace.trimEnd()
    }

    internal fun shouldRotate(currentBytes: Long, addBytes: Int, maxBytes: Long = MAX_BYTES): Boolean =
        currentBytes > 0 && currentBytes + addBytes > maxBytes

    // Public API.

    fun append(priority: Int, msg: String, t: Throwable? = null) {
        try {
            val trace = if (t != null && priority >= AndroidLog.WARN) {
                StringWriter().also { t.printStackTrace(PrintWriter(it)) }.toString()
            } else null
            val line = formatLine(
                System.currentTimeMillis(), android.os.Process.myPid(), Thread.currentThread().id,
                gen, levelName(priority), msg, trace,
            )
            synchronized(lock) {
                if (dir == null) dir = findDir()
                val d = dir
                if (d == null) {
                    if (buffer.size >= MAX_BUFFERED) buffer.removeAt(0)
                    buffer += line
                } else {
                    if (buffer.isNotEmpty()) {
                        val pending = buffer.toList()
                        buffer.clear()
                        pending.forEach { write(d, it) }
                    }
                    write(d, line)
                }
            }
        } catch (e: Throwable) {
            failed(e)
        }
    }

    /** Hands over the Application so the path is known right away (it is otherwise looked up lazily). */
    fun attach(app: Application) {
        try {
            synchronized(lock) { if (dir == null) dir = app.getExternalFilesDir(null) }
            append(AndroidLog.INFO, "file log attached")
        } catch (e: Throwable) {
            failed(e)
        }
    }

    fun header(processName: String, origin: String) {
        append(
            AndroidLog.INFO,
            "=== ChillCabin $origin: versionName=${BuildConfig.VERSION_NAME} version.code=${BuildConfig.VERSION_CODE} " +
                "buildId=${BuildConfig.BUILD_ID} process=$processName ===",
        )
    }

    // Internals.

    private fun findDir(): File? =
        try {
            val app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Application
            app?.getExternalFilesDir(null)
        } catch (e: Throwable) {
            null
        }

    private fun write(d: File, line: String) {
        try {
            d.mkdirs()
            val f = File(d, FILE_NAME)
            val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
            if (shouldRotate(f.length(), bytes.size)) {
                val old = File(d, OLD_NAME)
                old.delete()
                f.renameTo(old)
            }
            FileOutputStream(f, true).use { it.write(bytes) }
        } catch (e: Throwable) {
            failed(e)
        }
    }

    private fun failed(e: Throwable) {
        if (reportedFailure) return
        reportedFailure = true
        try {
            AndroidLog.w(Log.TAG, "FileLog failed (further errors suppressed)", e)
        } catch (_: Throwable) {
        }
    }
}
